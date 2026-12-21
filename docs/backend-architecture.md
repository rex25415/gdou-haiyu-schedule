# 海屿空间 · 后端架构说明（2026-12-20 后端攻坚后）

> 代码基线：v3.9.1（`0137587`）→ 本分支 `backend-overhaul/2026-12-20`。**本文档记录的是该轮未发布时点的快照**（后来该轮已作为 v3.9.2 发布）。
> 本文描述改造后的实际代码结构；行数为 `Measure-Object -Line` 口径（同一口径下 `GdouNativeSyncEngine.kt` 3515 → 2627 行，-25.3%）。
>
> **后续变更（2026-12-21，v3.10.0）**：本文描述的 IR-02「部分修复/延期」（构造期同步 `safetySnapshotStore.readInfo()`、主快照读取与迁移写回在主线程）已在 v3.10.0 关闭——新增 `HaiyuApplication` / `AppStartup` / `AppBootLoader` / `BootPrefs` 与 loading/error 壳，主快照、迁移写回、安全快照摘要全部在启动 IO 读取；`RepositoryBackupCoordinator` 的安全摘要改由 `initialSafetyInfo` 传入，`ensureDailyAutoBackupIfNeeded` 的目录扫描/哈希移出 `stateLock`；`RepositoryBackupOps` 仍负责每日快照提交与 revision 复核。v3.10.0 的完整变更、验证与已知边界见 `CHANGELOG.md` 的 v3.10.0 条目。

## 1. 总览

```
┌──────────────────────────── UI / 系统入口层（本轮只做线程与生命周期加固）─────────────────────────────┐
│ HaiyuApp / HaiyuAppActions       导入/示例/清空→ IO；分享码导入先 cancelHostSync 并持占位；persistError 自动补偿重试 │
│ HaiyuSyncController              beginHostSync：批量操作占位期间拒绝新同步；单飞/generation token 不变            │
│ SyncPortalScreen                 NeedsAuth 票 Cookie 判定切 IO                                                   │
│ ClassReminderReceiver + Widgets  goAsync()+IO；四个 widget 同时接管 APPWIDGET_UPDATE                              │
│ MainActivity                     onStart retryPersistNow；onStop flushBlocking(2000)                              │
└──────────────────────────────────────────────────────────────────────────────────────────────────────┘
                                      │ 调用公开 API（签名未变）
┌──────────────────────────── 同步引擎（门面 + 领域编排）────────────────────────────────────────────────┐
│ GdouNativeSyncEngine.kt (2627)                                                                        │
│   ├─ SyncHttpTransport.kt (848)      HTTP 重试/手动 302/逐跳 allowlist/hop cookie/gzip/4MB 上限/CAS 单跳/分页 fail-closed │
│   ├─ SyncSessionGuard.kt (139)       sessionEpoch、操作级 epoch、三张 singleFlight、commitIfEpoch 提交锁、isFresh       │
│   ├─ SyncCacheRepository.kt (177)    menu/termOptions/semester/working endpoints/empty-room/lastVerified 缓存与 TTL/持久化 │
│   ├─ SyncContracts.kt (153)          SyncChannel、SessionCheckResult、NativeCallResult、QuickRefreshNativeOutcome 等 DTO   │
│   └─ 纯解析：GdouSyncHtmlParser / GdouSyncCourseParsing / GdouSyncJsonMapping / GdouSyncScript / NetworkChannelProbe 等      │
└──────────────────────────────────────────────────────────────────────────────────────────────────────┘
                                      │ Repository 公共 API（未改既有签名）
┌──────────────────────────── 数据 / 持久化后端 ─────────────────────────────────────────────────────────┐
│ AppRepository.kt (≈900)             单写者 stateLock；StateFlow；协调器装配；grade authoritative 重载（待接）     │
│   ├─ PersistQueue.kt (322)          纯 Kotlin 合并写/失败保留+有界退避重试/再次触发/flushBlocking（可注入、可单测）│
│   ├─ RepositoryStorage.kt (≈375)    .tmp.new→.tmp→main 原子协议 + fd.sync + 目录 fsync 尽力 + 损坏隔离           │
│   ├─ RepositoryBackupCoordinator / AutoBackup / BackupPolicy.RestorePolicy / SafetySnapshot                        │
│   │    自动快照后台懒加载 + 单次扫描 save/list/delete；三条恢复路径统一 RestorePolicy；安全快照版本令牌防 TOCTOU   │
│   ├─ RepositoryTransferCoordinator + ImportValidation.kt (386)                                                   │
│   │    全量备份/分享码 inspect 与 import 共用校验/规范化；format/日期/星期/节次/域上限；周次数据域 1..40 不按 totalWeeks 裁 │
│   ├─ RepositoryCourseOps / CourseMutationPlans / CourseWeekMoves / GradeSyncMerge / SyncChangeHistory / …          │
│   │    删除单周调课副本→归还源周次；分享码作用域按接收方当前 termScope 重建；withTermScope 逐字段补齐               │
│   ├─ CsvExporter / IcsExporter / ExportRetention / EncryptedBackup / ScheduleImageExporter                        │
│   │    CSV 公式中和（输出层）；ICS 越界周次/星期安全跳过；导出保留策略（24h/最新 12 份）                              │
│   └─ CampusOfficialService (官方资讯)：Mutex+Deferred 单飞；逐跳 HTTPS gdou 白名单；2MB 响应上限；时钟回拨不命中 TTL   │
└──────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

## 2. 并发与一致性模型（本轮确立/加固的不变量）

### 2.1 数据写入（AppRepository）
1. **单写者**：所有修改 `_state` 的方法在 `synchronized(stateLock)` 内“重读当前快照 → 计算 → persist”。
2. **内存即时、落盘合并**：`persist(snapshot)` 在 `stateLock` 内更新 `_state` 并交给 `PersistQueue.enqueue`；同一时刻最多一个 drain 写盘，写盘期间到达的新快照必再写一轮。
3. **失败不丢**：写失败（返回 false/抛异常）→ 快照保留为 pending + `persistError` 置位 → 120/400/1000ms 有界退避重试；耗尽后退出循环但保留待写与错误；之后任何 `enqueue` / `retryPersistNow()` / `flushBlocking()` 触发新一轮。持久化成功才清空 `persistError`。
4. **锁序**：`stateLock → PersistQueue.lock / autoStoreLock`；队列回调与磁盘写均在锁外执行；不存在反向获取锁的路径。
5. **生命周期栅栏**：`MainActivity.onStop()` → `AppRepository.flushBlocking(2000)`；`onStart()`/UI 错误 5 秒后 → `retryPersistNow()`；`finally` 释放全部临时占位。
6. **掉电边界**：`RepositoryStorage.persistSnapshot` 先写 `.tmp.new` 并 `fd.sync()`，再 rename 为 `.tmp`，再 rename 为 main；copy 回退路径逐次补 `syncFile`，成功后尽力对父目录 `FileChannel.force(true)`（失败仅 warn，不影响成功返回）。

### 2.2 同步会话（GdouNativeSyncEngine / SyncSessionGuard / SyncHttpTransport）
1. **会话代次**：仅 `clearAllCookiesAndCache()` 递增 `sessionEpoch` 并清空三张 singleFlight 表（同一次登出内先 bump 再清 cookie/缓存）；`invalidateSessionCache(channel)` 不递增 epoch（鉴权失败/静默续期仍属同一代次）。
2. **提交门控**：Cookie 写入（HTTP Set-Cookie、CAS Set-Cookie）、warm 标记、options/menu/课表/空教室/校历缓存写入、暖端点写入，全部通过 `sessionGuard.commitIfEpoch(operationEpoch) { ... }` 在提交锁内“校验 epoch + 写入”；`clearAllCookiesAndCache` 在同一把锁内执行“bump → 清 flights → 清缓存 → 清 cookie”。退出与提交严格二选一。
3. **singleFlight**：按通道共享同代非强制请求结果；leader 取消/异常时 follower 重新竞选；`forceReverify/forceRefresh` 绕过单飞；登出清表后新会话不会加入旧代 flight。
4. **时间新鲜度**：统一 `isFresh(savedAt, ttl, now) = age in 0 until ttl`（负年龄=时钟回拨→不新鲜）；90s warm、options 10min、校历 30min、空教室 ctx 10min、查询结果 3min 全部使用它；持久化路径保持 age<0 拒绝。
5. **传输层**：手动逐跳重定向（最多 12 跳）、每跳 `isTrustedGdouOrigin`（HTTPS `*.gdou.edu.cn`，仅测试 allowLoopback）、显式 302 → GET 规则（307/308 保留方法）、逐跳 Cookie 覆盖层（Domain/Path/Max-Age/Expires/Secure）、gzip、4MB 响应上限、连接/读取超时、502/503/504 重试、日志仅 host/path/query key 名（不含 Cookie/ticket 值）。CAS 单票仍单跳 GET + Location 解析。
6. **分页 fail-closed**：后续页失败/非 JSON/空页 → 整个 `ok=false`（消息含“分页数据”）；无 `totalResult` 有 `totalPage` 必须抓满 totalPage 页；`totalPage > cap`、`totalResult` 矛盾、两字段全缺且 items 非空 → 失败；顶层 JSON 数组和空 items 保持成功。
7. **页面分类（真机校准版 SYNC-03）**：
   - 403 无权限 ≠ 过期；401/901 = 过期；
   - 强认证/表单/URL → NeedsAuth；MFA/WebVPN denied 标记与 resumeUrl 原样透传；
   - **已知正方评教/通知确认页**（`isEvalInterceptHtml`，真机 `index_initMenu.html` 会返回）→ 视为“会话有效”的降级 Ready；各业务端点若被评教拦截仍各自返回 `EvalIntercept`；
   - 完全未知的 200 页面（维护页、`{}` 等）→ `NetworkError`，不写 warm/menu。

### 2.3 数据语义与信任边界
1. **周次合法域 vs 展示范围**：导入校验的数据合法域为 **1..40**（与 `parseWeeks` 一致）；`totalWeeks` 仅夹逼 1..30 用作展示/排程范围，**不再裁剪**已存在的课程/调课周次。ICS 导出按 `totalWeeks` 安全跳过越界项，不崩、不丢数据。
2. **备份可恢复性**：`hasRecoverableBackupContent` / `backupContentSummary` 共用 `hasSignificantBackupSettings()`；忽略版本号、`lastSync*`、自动更新/已读公告/通道运行态、壁纸文件、引导关闭标记；默认推导学期字段（任意安装日）视为非个性化。新装空快照不写自动备份、不占 12 份名额。
3. **恢复策略**：`RestorePolicy.plan(current, migratedBackup)` 统一应用于撤销安全快照、自动快照恢复、全量备份导入：保留当前 `scheduleBgFileName`、`settingsVersion/schemaVersion` 取三者最大、旧备份缺档案时保留本机档案、课表颜色稳定重排。
4. **安全快照版本化**：`SafetySnapshotEnvelope.version` 每次保存生成新 UUID；撤销时锁内二次读取并比较 `versionToken`，不一致返回“撤销快照已更新…”，不消费新快照。
5. **导入信任边界**：`ImportValidation` 是唯一入口——`format=HAIYU_GDOU_V1`、开学日严格 ISO、totalWeeks 1..30、星期 1..7、节次 1..12 且 start≤end、文本码点截断、id 唯一/重生成、数量上限、原文大小上限（分享码 2MiB / 备份 8MiB）；分享码课程 id 一律重生成，move 作用域按接收方当前 `termScope` + 导入开学日重建；全量备份保留合法 id 并规范化。
6. **调课语义**：删除单周调课副本 = 删 move/副本 + 把 `sourceWeek` 归还匹配的基线课（同 term scope）；删除基线课仍清掉当前学期相应 move 与孤儿副本；`withTermScope` 逐字段补齐缺失 scope 字段。
7. **导出安全**：CSV 输出层对 `\t/\r` 开头或首非空白字符为 `= + - @` 的单元格前置 `'`（`escapeCsvField` RFC4180 纯函数不变）；ICS 展开跳过 `1..totalWeeks` 之外周次与非法星期；文件名/目录保持原样。
8. **导出保留**：`ExportRetention` 仅识别固定前缀+后缀的本应用导出；`cleanupDirectory` 删除既超过 24h 又不在最新 12 份的文件；24h 内文件不占用旧文件保留名额；其它文件永不触碰。

## 3. 主要新增/重构文件索引

| 文件 | 行数 | 职责 |
|---|---:|---|
| `sync/SyncHttpTransport.kt` | 848 | HTTP 传输、重定向、hop cookie、CAS 单跳、分页 fail-closed |
| `sync/SyncSessionGuard.kt` | 139 | epoch/操作级 epoch/singleFlight/commitIfEpoch/isFresh |
| `sync/SyncCacheRepository.kt` | 177 | 内存+持久暖缓存与失效 |
| `sync/SyncContracts.kt` | 153 | 同步公开 DTO（从引擎搬出） |
| `data/PersistQueue.kt` | 322 | 可注入持久化队列（合并/重试/flush） |
| `data/BackupPolicy.kt` | 40 | 统一恢复策略 RestorePolicy |
| `data/CourseMutationPlans.kt` | 88 | 删除课程计划、等级考决策纯函数 |
| `data/ImportValidation.kt` | 386 | 备份/分享码校验规范化 |
| `data/ExportRetention.kt` | 104 | 导出保留策略 |
| `widget/WidgetAsyncRunner.kt` | 25 | 小组件 goAsync+IO 执行器 |
| `model/Models.kt` | +≈100 | 备份可恢复性判定/摘要 |

同步引擎 `GdouNativeSyncEngine.kt` 从 3515 → 2627 行（`Measure-Object -Line`），保留公开构造器、公开 suspend 方法与 companion 静态委托全部签名。

## 4. 兼容性契约（必须保持）

- 磁盘主快照文件仍为 `filesDir/haiyu_schedule_v1.json`（`.tmp.new`/`.tmp`/`.corrupt` 名称不变）；`SNAPSHOT_SETTINGS_VERSION=4`、`SNAPSHOT_SCHEMA_VERSION=1` 未变；无新增强制字段。
- 自动快照仍 `auto_backups/auto-<ts>-<rand>.json`、最多 12 份，`AutoBackupEnvelope` 字段不变；安全快照仅新增可选 `version`（旧文件缺省兼容）。
- 全量备份/加密备份格式、`ScheduleShareBundle.format=HAIYU_GDOU_V1`、旧分享码无 moves、旧备份缺字段均保持解码兼容；`.hyenc` KDF/IV/AAD 未动。
- 同步 DTO 字段/错误文案子串（“分页数据”“部分时段”“空页面”“HTTP 500”“二次验证”“登录”“WebVPN”等）保持。
- `SyncWarmEndpointStore` 新增方法均带默认 no-op；旧实现无需改动可编译。
- 应用锁/防截屏/锁屏隐私等设置字段与行为未变。

## 5. 本轮未完成/延期边界（诚实记录）

| 项 | 状态 | 说明 |
|---|---|---|
| IR-02 / 原审计 F1 | **部分修复（P1 延期）** | 自动快照 12 份目录扫描/解码已改为后台懒加载；但 `safetySnapshotStore.readInfo()` 与初始主快照读取/旧 schema 同步写回仍在构造线程同步执行一次。彻底异步化需 UI loading 壳/Application 启动状态改造，本轮未做。验收不得写“F1 已闭环”。 |
| IR-04 / 数据 O1 等级考清空 | 未启用（保留旧行为） | 已提供 `levelExamsAuthoritative` 重载与 `resolveSyncedLevelExams` 纯函数/测试；引擎尚未回传“等级考已完整拉取”的权威标记，因此空列表仍按“未拉取”保留旧值。 |
| SYNC-10 / WebView Cookie | 部分修复 | `SyncPortalScreen` 的票 Cookie 检查已切 IO；`EphemeralGdouWebSheet` 多处 `CookieManager.getCookie` 仍在 WebView 主线程回调中（P2）。 |
| 旧空自动备份文件 | 未清理 | 新版已隐藏/不计数，但历史残留文件不会自动删除（建议级）。 |
| 跨学期分享码 scope | 残留观察 | 同学期导入已按当前 termScope 重建；接收方当前 code 属另一学期时的跨学期导入需后续细化（非阻断 P2）。 |
| 其他审计低置信项 | 未改 | 同步 T-1~T-5（单间教室关键字兜底、教师变更 diff 等）；等级考空清空；历史时钟回拨裁剪等低概率项未动。 |
| 真机覆盖 | 单实例 | 仅 MuMu Android 15（SM-S9110 属性, 1080×2340/440dpi）一台；未覆盖低端机/其它系统版本；未做 TalkBack 实播；未做正式签名覆盖升级演练（本轮不发布）。 |
| 性能数据 | 单次样本 | 首帧/快刷/全同步耗时是单次或少量样本，受宿主其它模拟器负载影响，不能当作统计显著的基准；本轮未做 StrictMode 自动断言。 |
