# 更新日志（Changelog）

本文件记录「海屿空间（原名海屿课表）」各个公开版本的主要功能与维护变更；包名自 `v2.8.0` 起统一为 `io.github.rex25415.haiyu.schedule`。

## [v4.1.0] - 2026-12-29（深海细耕 · 实用小功能与正方 V9 同步全修复；正式发布）

- **修复正方 V9 普通账号登录误判与期末周同步失败（P0）**：扩展 `GdouSyncHtmlParser` 兼容广海正方 V9 移动/响应式主页 DOM（`currentYhm` / `ydsfkqqkgn` / `/xtgl/index_cxHomeList.html`），修复无挂科通知弹窗的普通同学登录态校验误报「暂未连通学校网络（`UnrecognizedHttp200`）」的阻断缺陷；修复期末周教务系统预切下学期导致「刷新课表 · 检查调课」报「该学年学期未查询到课程」的问题（下学期暂未排课时自动回退刷新本学期并提示）；学期选择弹窗新增期末智能定位，优先选中当前在读学期；校内通道入口改为直通官方 CAS `/sso/jziotlogin`；成绩主接口遇 HTTP `910` 时快路径直试 `cjcx_cxXsgrcj.html` 跳过冗余 HTML 预热，并对未开放等级考端点静默处理，彻底消除「等级考未获取（旧记录保留）」误报。
- **单科平时 / 期中 / 实验 / 期末分项与占比按需查询**：点击任意已同步成绩进入详情弹窗，新增开课学院、考核方式与出分时间官方标签及 **「查看平时 / 期末分项与占比」** 按钮（对接正方只读端点 `/cjcx/cjcx_cxCjxqGjh.html`，老成绩自动补查 `jxb_id` 并持久化缓存，后续重同步不覆盖）。
- **官方培养方案毕业学分进度核查**：在「学业分析报告」新增 **「从教务同步官方培养方案」**，直取正方 `/xsxy/xsxyqk_cxXsxyqkIndex.html` 真实培养方案模块学分树（自动折叠同名同分冗余父子节点），一目了然展示各模块要求学分、已修学分、仍差学分与达标状态，并支持与本地估算自由切换。
- **本学期学业负荷与考核盘点 + 课程官方元数据**：课表百宝箱新增 `03 本学期学业负荷与考核盘点`（汇总总学分、专业核心课数、周课时密度柱图及「考试课 / 考查课」分类清单，支持一键跳周）；课程详情补充展示教务原生「专业核心课」「学时组成」「选课班额」标签。
- **广海官方通讯录与办事指南 + 正方站内消息（一键记 DDL）+ 全校班级课表**：升级「广海官方服务与教务公告」为三栏纸轨（教务公告 / 电话与指南 / 站内消息）并新增全校班级课表快捷入口；「电话与指南」直连免登录公开官网 `jwc.gdou.edu.cn` 拉取教务部各科室与全校各学院办公电话/地点及办事指南/培养方案（24h 本地缓存，点击电话仅复制到剪贴板、零拨号权限）；「站内消息」按需拉取正方只读消息并支持一键转为 DDL 任务。
- **四款桌面小组件 Coastal Editorial 2.0 改版与全站细节收口（R15）**：重构 4 款桌面小组件（极简方卡 2×2、下一节课 4×1、今日课表 4×2、考试与 DDL 倒计时 4×2）为海岸编辑纸墨风格并保持深浅自适应与应用锁隐私联动；系统性修复 19 处弹窗/BottomSheet 底部系统导航栏 insets 避让，统一全站 8 处 `AlertDialog` 为 Coastal Editorial 2.0 纸白样式，同步更新 `SECURITY.md` 官方端点清单。
- **致各位同学**：如果觉得海屿空间好用，欢迎通过 App 内「分享给同学」分享给身边的同学和朋友！遇到问题或有好想法，也随时欢迎通过「反馈与诊断」或 GitHub Issues 告诉我们～
- **验证**：`testDebugUnitTest` **1,143 tests / 102 suites / 0 failures / 0 errors / 0 skipped**；`lintDebug` **0 errors / 100 warnings**；本地 R8 Release 混淆构建与 `lintVitalRelease` 通过（约 **2.60 MB**）；`MuMu` Android 15 校园网实登完成全量功能与 R8 Release 冷启冒烟验收，`FATAL EXCEPTION = 0`。本次由 GitHub Actions 完成最终云端单测、Lint、正式签名与 SHA-256 校验。

## [v4.0.0] - 2026-12-25（Coastal Editorial 2.0 · 海岸编辑焕新：7 大轮累计 207 commits 全面升级；正式发布）

- **全新界面与统一动效（Coastal Editorial 2.0 · R14）**：建立统一物理动效语言 `HaiyuMotion`（克制弹簧曲线、仅 `graphicsLayer` 按压缩放、`tnum` 等宽数字翻页、全局感知系统减弱动画）与语义色体系 `HaiyuSemanticColors`；新增无框色调卡、统一弹层页头与全站滑动分段控件 `EditorialSlidingTabRow`（教务/学业/设置一致）；底栏 4 枚图标统一为 `Rounded` 风格并配弹簧潮汐指示线；修复冷启动壳与锁屏「周」印在浅色主题下几乎隐形的视觉 Bug；修复暗色 Snackbar 串色与分享弹窗暗底亮卡层级倒置。
- **课表、日课与百宝箱精修（R14 + R13）**：修复 Hero 空闲文案漏算今日考试与日课考试缺少实时状态（考试中/已结束/未开考）的问题；周网格反转错峰与考试徽标层级、增强今日列识别度；日课新增双点考试日标与「今日安排已全部结束」收尾卡；课程详情升级 Serif 标题、语义红字「删除」并新增 **一键「查同教学楼空教室」（P-10）**；百宝箱修复「实践课」徽标基线错位并改为 `01–15` 连续卷号；周选择弹窗改 3dp 无断缝进度尺与实心当前周图例。
- **教务、空教室、学业图表与登机牌式考试票据（R14 + R13）**：教务中心新增延迟低语与三级按钮权重；查空教室消除双 spinner 竞争改暖纸呼吸骨架屏、两行语义摘要消除折行尾点、筛选 Sheet 底部渐隐提示、教室芯片 3 圆点容量微层次；学业成绩补齐空筛选重置出口、末行不再切圆角、GPA Hero `tnum` + `/ 5.0`；学业分析 Sheet 升级 Coastal Editorial 2.0，修复折线图裸像素问题并改为三次贝塞尔平滑曲线 + 渐变填充 + 1.3× 横滚防裁切；考试倒计时重构为**登机牌杂志票据**（虚线撕口票根、4 档紧迫度、周次眉题、`MM月DD日 周X` 与座位号高亮微签）。
- **设置、微缩色板 Swatch 与数据时光机（R14 + R12）**：外观配色选择器升级为 **`64×44dp` 动态微缩课表预览卡片 Swatch**（实时读取 6 套主题配色）；提醒 `02` 统一深松绿选中态与单行预设时刻；备份工作台修复撤销按钮省略号截断、拆出独立「数据时光机」卡片并改为杂志风垂直时间线。
- **内核、兼容性、登录与数据韧性（R8–R13）**：覆盖 API 26–36 兼容性加固、24dp 纯单色通知图标、日视图 `BackHandler`、非阻塞 `onStop` 持久化、无锁安全快照与自动备份并发闭环、`BackupHeaderProber` 首块探测、`CookieStore` 同步清除、`AppUpdateManager` 逐跳域名白名单 + 1 MiB 上限、单通 HTML 复用与 `.ics` 稳定 UID/零分配；真机实登复验并优化未登录页对称双行通道切换器与单行学年选择胶囊。
- **分享入口与国内下载镜像升级（R13 追加）**：在百宝箱（`04 分享海屿空间给同学`）、教务中心 `⋮` 菜单与更新弹窗新增分享/反馈快捷入口；分享弹窗补内联复制确认横幅与动态包体徽标；实测移除 SSL 握手失败的 `ghfast.top` 默认线路，更新默认国内加速为 `gh-proxy.com` → `edgeone.gh-proxy.org` → `gh.ddlc.top` → `ghproxy.net`，修复官网 JS 覆盖回 `ghfast.top` 的问题，并升级 `mirror-health.yml` Range + ZIP 魔数防伪巡检。
- **致各位同学**：如果觉得海屿空间好用，欢迎通过「分享给同学」推荐给身边的海大同学！遇到问题或有好点子，也随时欢迎通过「反馈与诊断」或 GitHub Issues 告诉我们～
- **验证**：`testDebugUnitTest` **1,132 tests / 101 suites / 0 failures / 0 errors / 0 skipped**；`lintDebug` **0 errors / 125 warnings / 3 hints**；本地 R8 Release 混淆压缩构建通过（**2,671,665 B / 2.55 MB**，相对 `v3.10.0` 仅 `+130.1 KB`）；MuMu Android 15 完成浅色/深色（夜潮薄荷）/时间线/周选择/`1.3×` 大字号实拍与 `FATAL EXCEPTION = 0` 验证。

## [v3.10.0] - 2026-12-21（稳启 · 安心：关闭 IR-02 启动异步化 + 应用锁隐私联动 + 小组件正确性 + 体验可信度；正式发布）

- **启动：关闭唯一未关闭 P1（IR-02）**：新增 `HaiyuApplication` + `data/AppStartup`（`Loading → Ready(repo) / Failed`，`awaitReady` / `awaitReadyBlocking` / `readyOrNull`）+ `AppBootLoader`（IO 内完成 `RepositoryStorage.loadInitialSnapshot()` 含旧 schema 迁移写回、`SafetySnapshotStore.readInfo()` best-effort）+ `BootPrefs`（仅 5 个标量：主题/深浅/防截屏/应用锁/宽限的独立小 SP 镜像）与 `HaiyuBootShell`（无数据品牌壳 / 错误壳：失败不改盘、不建空仓库，可重试/退出）；`AppRepository` 构造改接已加载快照 + 安全摘要，构造期零磁盘读；`MainActivity` 只在 Ready 后组合 `AppLockGuard` + `HaiyuApp`，`onStart/onStop` 改为 `readyOrNull()`；`getInstance` 在 Ready 前主线程 fail-fast（绝不返回空快照）、后台线程有界等待；首帧前主线程只剩 5 标量小 SP 读取（不再同步读主快照/安全摘要）。`HaiyuTheme` 上提到 `AppLockGuard` 外层，锁屏遮罩不再是 M3 默认白底紫；`windowBackground` / `values-night` / API31 闪屏统一海屿纸色（浅 `#F4EFE4` / 夜 `#0B1714`）。通知锁屏隐私改为 fail-closed（未就绪/读异常→脱敏），且 `lockScreenPrivacy || appLockEnabled` 任一成立即对四类通知走 `publicVersion` 通用文案。每日自动备份的目录扫描/整份内容哈希移出 `stateLock`，锁内复核 `autoBackupRevision` + 当前状态后提交，初始懒加载 scan 在已完成时可单次复用。
- **小组件隐私与刷新收口（explore-widgets C1/C2）**：`AppSettings.widgetFollowsAppLock: Boolean = true`（旧快照缺字段按 true）；`appLockEnabled && widgetFollowsAppLock` 时四款小组件用**独立占位布局**（`widget_*_privacy.xml`）整体替换 RemoteViews，仅写「详情已隐藏」等固定文案；**布局/模型无任何详情字段**，课程、教师、教室、考试、DDL 一律不写入桌面；点按仍进 App 由应用锁拦截；设置「应用锁与隐私保护」新增「桌面小组件跟随应用锁」开关（副标题三态说明），折叠摘要应用锁段折入「组件隐藏 / 组件常显」以守 1.3× 28em 预算。刷新按钮改投新 **非导出** `WidgetRefreshReceiver`（只做本地重绘 + 续排），四个 exported provider 的 intent-filter 只留系统 `APPWIDGET_UPDATE`、onReceive 不再接受任何自定义 action；删除四个已不可达的 `onUpdate` 旧同步路径。
- **考试「进行中」修复 + 渲染模型纯化（explore-widgets C3）**：新 `WidgetRenderModels.kt`（纯 Kotlin，注入 `now`）：`examPhase` 按 `start ≤ now ≤ end` 判 `UPCOMING / IN_PROGRESS / ENDED`，进行中角标「进行中」、`isInProgress` 排在置顶之后；考试保留到结束时间才移除（原实现开考即从考试与 DDL 倒计时/今日课表近期考试消失，最长约 2 小时）。Today/Countdown provider 只做 RemoteViews 绑定。新 `WidgetRenderModelsTest` 11 项 + `WidgetPrivacyPolicyTest` 4 项 + 架构护栏。
- **体验与可信度（explore-ux #1–#8）**：更新说明 `cleanReleaseNotes` 截断 900→5000 字、行首 `- `→`• `，弹窗提示「共 N 条更新说明 · 框内上滑查看全部」；「忽略此版本」当次清 `availableUpdate/updateStatusSummary`，后续自动检查也不再点亮红点/大卡/弹窗（`shouldPresentUpdate`），手动「检查新版本」始终展示。空态「先看示例」改非破坏性文案（「加载示例课表体验？」/「加载示例」，不要求先备份），有真实数据保持强警示；新增示例态轻条「退出示例」→ 确认 → 清空并回欢迎页。新增持久化 `AppSettings.demoDataActive`：`loadDemoData` 置 true 并清空 practice/level/archived（示例态自洽），真实课表/成绩/考试同步、分享码导入、清空学业数据置 false——**不再从可编辑的 `academicYearLabel` 推断示例态**（真实数据 + 学期名含「示例课表」不会被误清）；`hasAnyAcademicData` 同步纳入 archivedTimetables/syncEvents。设置摘要接入系统锁屏状态：fail-open 时写「应用锁待恢复（系统锁屏已移除）」、0 宽限写「每次验证」、仅应用锁开启时锁屏 token 写「锁屏已保护」；第五组摘要快照份数前置；过期路径与入口名称统一（关于 sheet 与目录行同名「应用更新、分享与开源合规」）。退出教务账号两入口统一二次确认（只清登录态/Cookie/网页缓存，本地数据不受影响，取消无副作用，去掉「彻底」）。1.3× 大字号周视图提示改为「周视图在大字号下会省略课名/地点」+ CTA「切到日视图」≥48dp；2.0× 教务恢复按钮由固定高度改 `heightIn(min)` + `maxLines=2`、分段开关可换行、设置摘要 ≥1.6× 放宽到 3 行；AutoBackup 卡片去整卡点击/箭头去重、空教室未登录横幅 `onClickLabel`、DDL 行 `onClickLabel`。
- **独立 Critic 三轮复核与修复**：首轮 0 Blocker / 3 P1 / 5 P2；P1 全部修复——①权限结果回调在进程死亡恢复时可能早于 Ready 主线程取仓库 → 先 `AppStartup.readyOrNull() != null` 才重排（否则交 Ready 后 housekeeping）；②`ClassReminderReceiver` 3s 超时直接 return 会丢掉已消费一次性闹钟且不续排 → 新 `BootRetryPolicy`（6s 等待、最多 2 次重投、15s/30s）并在超时后通过 AlarmManager 重投同一 Intent 副本（保留 action/extras+retryCount，高位 requestCode 避免冲突），`finally finish()` 不变；③示例态不能靠可编辑学期名 → 持久化 `demoDataActive`。修复后第二轮 P1 全部闭合（0 Blocker / 0 P1 / 3 非阻断 P2）；第三轮发现「`loadDemoData` 现清 `archivedTimetables` 但 `hasAnyAcademicData` 未统计 → 仅历史档案用户被误当空态」的 P1，修复为纳入 `archivedTimetables` + `syncEvents` 并加反例测试，Critic 最终确认 P1 全部闭合、无剩余 P0/P1。另修：`AppStartup.retry` 先换新 `settledLatch` 再发布 Loading；`shouldPresentUpdate`；dead onUpdate 删除；`RepositoryBackupOps` 注释如实说明无 single-flight。
- **验证**：`testDebugUnitTest` **681 tests / 66 suites / 0 failures / 0 errors / 0 skipped**；`lintDebug --rerun-tasks` **0 errors / 129 warnings / 2 hints**（与 v3.9.2 持平；新增隐私布局的 16 HardcodedText+2 RtlHardcoded 已改字符串资源/RTL padding 清零）；`assembleDebug` 成功；`git diff --check` 干净。真实登录 MuMu（Android 15，`127.0.0.1:16416`）升级安装保留 `40 课 / 5 实践 / 34 成绩 / 7 考试`、`tasks=0` 与全部关键设置，主快照文件 SHA 与升级前一致，auto_backups 6 份不变（同步前）；随后用用户此前提供的凭据完成真实统一身份认证——自动快刷成功（15:42）、「一键全同步」成功（15:45；课表 40 条含实践 5 门、成绩 34 门、考试 8 场，考试 7→8、`syncEvents=1`，数据已离线保存、教务显示已连接）；冷启动（关闭并行 AVD 后、debug 包）6 次：TotalTime 1184–1535ms（中位约 1218ms）、`HaiyuBoot boot_ready` 88–107ms；旧 v3.9.1 QA 包同期 A/B 1284–1362ms（中位约 1351ms），**仅单机样本不作基准**。隔离 Android 12 AVD 走通：空态新文案 →「加载示例」→ 示例轻条 →「退出示例」→ 回到欢迎页；正式链路 `v3.9.2 → 3.10.0` 覆盖升级数据保留；官方 v3.9.2 启动实际弹出「发现新版本 v3.10.0（3.9.2 → 3.10.0 · 2.42 MB）」→ 载入示例 → 覆盖安装最终 Release 资产后第一帧 1546ms、数据保留、crash 0 行。设置摘要/退出确认取消路径在真实实例走通。
- **正式发布与验证（2026-12-21）**：`origin/main` = `0bfb150` → main Android CI run **`50745918583`** success → 云端正式签名 dry-run run **`50746030931`** success（artifact 2,538,413 bytes / SHA-256 `d3bb252b…5eef21`，仅演练不发布）→ 隔离 Android 12 AVD 上官方 v3.9.2（392）覆盖升级 dry-run 3.10.0 通过（`firstInstallTime` 保持、示例数据保留、版本 400 / 3.10.0）→ 正式发布 run **`50747347739`** success（06:59:03Z → 07:06:01Z；全部步骤 success）→ 自动回写 **`e8115b1`** `chore(release): publish v3.10.0` 为 tag `v3.10.0` 与 `origin/main`；`app/build.gradle.kts` versionCode **400** / versionName **3.10.0**。GitHub Release https://github.com/rex25415/gdou-haiyu-schedule/releases/tag/v3.10.0 ，标题「海屿空间 v3.10.0」，draft=false、prerelease=false、latest=true，publishedAt **2026-12-21T07:05:55Z（= 15:05:55 SGT）**；资产 `HaiyuSchedule-GDOU-v3.10.0.apk` **2,538,413 bytes（2.42 MB）**、SHA-256 **`b2ef332d6bb1be6e9a182afe32a096d16398d5b13ec828e0882c640e9f7a665b`**，从 Release 重新下载独立校验：v2 签名、证书 `9d7c62e6…ec26ce`、versionCode 400 / versionName 3.10.0 / minSdk 26 / target 36。官网 https://rex25415.github.io/gdou-haiyu-schedule/ 与 `docs/latest.json` 实测已切 v3.10.0（tagName v3.10.0、size 2538413、新 hash、notes 2273 字符），index 徽章「v3.10.0 正式版 / 包体 2.42 MB」、4 个下载链接指向 v3.10.0 资产、旧 v3.9.2 hash 不在页面中；README badge 更新（Pages run `50748301449` success）。最终 Release 资产在 AVD 上对官方 v3.9.2 实际覆盖安装通过（版本 400 / 3.10.0、`firstInstallTime` 保持 15:08:12、仅 `lastUpdateTime` 变 15:09:46、示例课表/DDL 原样保留、首帧 1546ms、crash 0 行）。
- **探索→取舍（第 7 轮自主优化）**：Lead 用 OpenCode 1214 模型（`opencode-go/deepseek-v4.1-flash`，reasoning=max）调 4 位只读探索员（启动、主动同步、小组件、UX），产出 4 份报告；实施 3 个 pod（复用探索员，独立 worktree：`r7/boot`/`r7/widget`/`r7/ux`）+ 独立 Critic 4 轮复核；Lead 负责定案、合并、冲突解决、真机 QA、发布。**未做**后台周期自动同步：`SECURITY.md:16` 公开承诺「仅用户手动触发…绝无后台定时轮询」，改承诺需用户显式拍板；`explore-proactive.md` 已留 opt-in 每日快刷设计（WorkManager + 租约 + 通用通知）。后台周期自动同步本轮不引入 WorkManager、不改承诺。
- **已知边界（如实保留）**：①**真实登录复验（已补）**——首次快刷时旧会话已过期（2026-12-21 14:27 SGT，距上次成功约 31.5h，跳学校统一身份认证页）；随后使用用户先前提供、仅从本会话历史读取的凭据（不写入文件/报告/日志）完成统一身份认证：自动快刷成功（`lastSyncTime`→12-21 15:42，`lastSyncEpochMs=1797838958550`），再点「一键全同步」成功（15:45；数据已离线保存：课表 40 条含实践 5 门、成绩 34 门、考试 8 场；考试 7→8、新增 1 条调课动态 `syncEvents=1`，`lastSyncEpochMs=1797839135429`），教务显示「已连接」。用户提醒有其它对话共用该安卓模拟器后，15:45 完成验证即停止对 16416 的一切操作（临时 AVD 已关闭）；操作窗口内无法证明无其它对话并发输入，但同步结果与我们的动作连续对应。②**P1-2 超时重投**仅纯策略单测（`BootRetryPolicyTest` 3）+ 源码护栏，无 Receiver/AlarmManager 行为测试、无真机慢启动（>6s）验证。③TalkBack 未实播；四款小组件未在 launcher 实拍（占位布局/刷新按钮/考试进行中由 JVM 测试 + 代码/护栏证明）；应用锁开启后的锁屏通知/小组件实际呈现未在真机截图验证；2.0× 仅源码级调整未逐项实拍；1.3× 新提示/示例轻条/设置 fail-open 长摘要未逐一真机截图（仅长摘要预算单测）。④未做物理掉电、低端机、多机型/多 Android 版本矩阵；冷启样本为单机 debug 包、宿主共享，非基准；**新装/更新后第一次启动 debug 包曾见 8213ms（后稳定 1.2–1.5s），属 ART 校验/JIT 冷态（未在 release 上实测）**，不可写作「启动零 IO/零等待」——首帧前仍读 5 标量小 SP `BootPrefs`，迁移写回仍在 boot IO 内（Ready 等它完成）。⑤旧版本（≤3.9.2）已加载的示例数据没有 `demoDataActive` 标记，升级后不显示「退出示例」轻条（可照旧在设置→清空数据）；升级后重新加载示例才有。⑥Critic 非阻断 P2：仅单独同步成绩/考试会清 `demoDataActive`，示例课程仍在但退出轻条消失（数据不丢；避免退出示例误清刚同步的真实成绩/考试）；权限弹窗进程死亡后原业务闭包仍丢失（存量，已不崩）；初始懒加载与每日备份无 single-flight，竞态时多一次后台解码。⑦`SyncChangeHistory`/`TimetableArchive` 的旧 label 判示例仍保留（非破坏性，历史兼容）。

## [v3.9.2] - 2026-12-20（后端加固 · 稳稳存住：同步/数据/跨层后端攻坚成果首次发布；正式发布）

- **同步引擎正确性与结构**：修复刷新/登出/重登交错时旧会话迟到响应覆盖新登录（`commitIfEpoch` 提交锁：Cookie/CAS Set-Cookie/全部缓存/warm/暖端点）、登出后 in-flight singleFlight 未清导致重新登录复用旧请求、`isFresh` 无负年龄下界导致时钟回拨后缓存长期有效、分页任一后续页失败仍写半套成绩/考试、单间教室任一大节查询失败被当成「已占用」、未知 200（维护页、`{}` 空壳等）被误判「已连接」等问题；真机校准后保留「已知评教确认页 = 会话有效降级 Ready」；hop cookie 按 RFC 语义（Domain/Path/Max-Age/Expires/Secure）处理；校区正则顺序修正。同步引擎 `GdouNativeSyncEngine.kt` **3515 → 2627 行（−25.3%）**，拆出 `SyncHttpTransport`（848）、`SyncSessionGuard`（139）、`SyncCacheRepository`（177）、`SyncContracts`（153）；公开构造器/suspend 方法签名不变，请求次数不增。
- **数据持久化：失败不再丢、掉电有屏障**：`AppRepository` 接入 `PersistQueue`（合并写、单飞 drain、失败保留 pending + 120/400/1000ms 有界退避、耗尽后保留待写与错误、新 enqueue/retry/flush 再触发；`flushBlocking` 防自等）+ `retryPersistNow()`；`MainActivity.onStart/onStop` 持久化屏障与 UI `persistError` 5 秒后补偿重试；`RepositoryStorage` 改为 `.tmp.new`（`fd.sync()`）→ `.tmp` → main 并尽力父目录 fsync。`AutoBackupStore` 全目录扫描由 3 遍降为 1 遍，构造期不再同步扫描 12 份快照，改后台懒加载；`SafetySnapshot` 增加 version token 防撤销 TOCTOU（F9）；`RestorePolicy` 统一撤销/自动快照恢复/全量备份导入三条路径的壁纸、版本号与颜色策略（F6）。
- **信任边界与导出安全**：新 `ImportValidation` 统一全量备份与分享码校验（format 白名单、严格 ISO 开学日、totalWeeks 1..30、星期/节次/start≤end、码点截断、数量与原文大小上限、id 去重/重生成、悬空 move 清理）；修复 IR-03 周次合法域误按 `totalWeeks` 裁剪导致「导出→导入」静默丢第 17–20 周课程/调课；`CsvExporter` 中和 `= + - @` 公式注入；`IcsExporter` 越界周次/非法星期安全跳过；删除单周调课副本归还源周次（F7）；空快照不再被当可恢复备份/不再挤占 12 份名额（F1）；`ExportRetention` 保留 24h 内全部导出与最新 12 份旧文件，`file_paths.xml` 删除无人引用的 `files-path path="."`。
- **跨层与主线程**：加载示例/清空/分享码导入移出主线程并有同步代际门禁（IR-01）；`ClassReminderReceiver` 与四个小组件 provider 的提醒/刷新改 `goAsync() + IO`（含 `ACTION_APPWIDGET_UPDATE`）；`OfficialFeedLoader` 单飞 + 逐跳 HTTPS 白名单 + 2MB 上限 + 时钟回拨安全 TTL，组合期只读内存缓存；`SyncPortalScreen` Cookie 检查切 IO；`AndroidManifest` `configChanges` 增 `uiMode|density|fontScale|locale`（真机深色切换不重建）；`ArchitectureGuardTest` 8 条护栏扫描源码/清单。
- **验证（本地，发布前）**：`testDebugUnitTest` **632 项 / 60 套件 / 0 failures / 0 errors / 0 skipped**（基线 515 / 49；+117 tests、+11 套件，新增 `ArchitectureGuardTest`、`PersistQueueTest`、`ImportTrustBoundaryTest`、`GdouSyncHardeningTest` 等 11 套）；`lintDebug --rerun-tasks` **0 errors / 129 warnings / 2 hints**；`assembleDebug` 成功（Debug QA 19,063,191 bytes，非发布）；`git diff --check` 干净。独立 Critic 两轮复核 0 BLOCKER，仅 **IR-02 保持未关闭 P1**（见下）。Android 15 MuMu（1080×2340/440dpi）升级启动、真实快刷与全同步（最终包 866ms / 850ms）、空教室 106 间、数据时光机 5 份懒加载/立即备份生成第 6 份并删除恢复、DDL 增删+force-stop 重载、修改后 HOME 1.2s 内落盘、深色切换不重建、官方资讯真实抓取全部通过；最终数据聚合 40/5/34/0/7 不变、原 5 份自动快照文件名/大小一致；logcat 无应用 FATAL/ANR。详见 [后端架构攻坚与优化报告](<D:/deepseek/deliverables/海屿空间_后端架构攻坚与优化报告_2026-12-20.md>)、[架构说明](<D:/deepseek/deliverables/海屿空间_后端架构说明_2026-12-20.md>)、[模拟器 QA 报告](<D:/deepseek/deliverables/海屿空间_后端攻坚_模拟器QA报告_2026-12-20.md>)、[独立整合审查](<D:/deepseek/deliverables/海屿空间_后端攻坚_独立整合审查.md>)、[追加复核](<D:/deepseek/deliverables/海屿空间_后端攻坚_独立整合审查_追加复核.md>)。
- **发布链路（2026-12-20）**：`origin/main` 由 `0137587` fast-forward 至后端加固提交 **`cd56bca`**（57 文件 +8489/−1485）→ main Android CI run **50619626264** success → 云端正式签名 dry-run run **50619744020** success（artifact 2,513,381 bytes / SHA-256 `1f0404b4…ad520`；仅作演练，不发布）→ 隔离 Android 12 AVD 上正式签名覆盖升级演练（官方 v3.9.1 → dry-run 3.9.2）通过 → 正式发布 run **50620596067** success（测试/Lint/Release 构建/验签/写 latest.json/回写 main/发布 Release 全部 success）→ 自动回写 **`0060263` `chore(release): publish v3.9.2`** 为 tag `v3.9.2` 与 `origin/main` HEAD；`app/build.gradle.kts` versionCode **392** / versionName **3.9.2**。GitHub Release https://github.com/rex25415/gdou-haiyu-schedule/releases/tag/v3.9.2 ，标题「海屿空间 v3.9.2」，draft=false、prerelease=false、latest=true，publishedAt **2026-12-20T11:50:29Z（= 2026-12-20 19:50:29 SGT）**；资产 `HaiyuSchedule-GDOU-v3.9.2.apk` **2,513,381 bytes（2.40 MB）**、SHA-256 **`bc4789c63bf311f07f609bbb956a14cc4e8a0e3930154b224fe2cedef8f9f033`**，从 Release 重新下载独立校验：v2 签名 true、证书 `9d7c62e6…ec26ce`、versionCode 392 / versionName 3.9.2 / minSdk 26 / target 36。官网 https://rex25415.github.io/gdou-haiyu-schedule/ 与 `docs/latest.json` 实测已切至 v3.9.2（tagName v3.9.2、size 2513381、新 hash、notes 1301 字符），下载页徽章「v3.9.2 正式版 / 包体 2.40 MB」、四个下载链接指向 v3.9.2 资产、旧 v3.9.1 hash 不在页面中；README badge 已更新。
- **正式签名覆盖升级与更新提示实测（隔离 Android 12 / API 31 AVD，1080×2340 / 440dpi，未触碰真实数据）**：安装官方 v3.9.1（391）→ 启动后 App 实际弹出「发现新版本 v3.9.2｜v3.9.1 → v3.9.2 · 2.40 MB」→ 忽略后「先看示例」载入合成示例课表（第 5 周、高等数学A(上)、DDL 数据结构实验报告…）→ `adb install -r` 正式 Release 资产 v3.9.2（392，最终 hash）Success → 再次启动 TotalTime 1,799ms，`firstInstallTime` 保持 19:52:53 仅 `lastUpdateTime` 变为 19:53:13，versionName 3.9.2 / versionCode 392，首页课表与 DDL 原样保留，crash buffer 0 行、FATAL/ANR 0 行。此前 dry-run 包（392）也已在同一 AVD 完成 v3.9.1→3.9.2 覆盖验证（首启 2,690ms、数据保留）。
- **已知边界（如实保留）**：**IR-02（唯一未关闭 P1，部分修复/延期）**——自动快照 12 份扫描已后台懒加载，但冷启动首帧仍同步执行一次 `storage.loadInitialSnapshot()`（主快照 + 可能 `.tmp` 解码；旧 schema 迁移同步写回）与 `safetySnapshotStore.readInfo()`；下一版首要项做启动壳/异步初始化。**本轮未改**：桌面小组件不跟应用锁/锁屏隐私（F8）、小组件自定义刷新 action exported 无来源校验（F9）、`EphemeralGdouWebSheet` 多数 CookieManager 主线程读取（SYNC-10 部分）、跨学期分享码 move scope 残留（IR-09b，非阻断）、等级考成功返回空列表不启用权威清空（O1）、T-1~T-5；**未做**：TalkBack 实播、低端机/多版本真机矩阵、物理掉电证明、全局 AppClock/诊断导出页。本轮正式签名覆盖升级仅验证 Android 12 AVD 的 v3.9.1→v3.9.2，不外推到其他系统版本/机型。

## [v3.9.1] - 2026-12-20（宋体周印 · 七日刻度：新应用图标 + 状态胶囊稳定；正式发布）

- **新应用图标「宋体周印 · 七日刻度」**：推翻 v3.9.0 的旧「潮汐印章」主导方案，经 2 位独立概念设计师产出的 6 个匿名方案 + 旧图标 7 图盲测，3 位普通学生角色冷读全部把 B1 宋体周印读成「周历/周计划/周课表/本周」，2 位认为它 48px 最清楚、2 位最可能为课表点开；独立资深图标 Critic 盲评 **8.6/10 第一**（K1 块面周历 8.2、K6 开卷 8.0、K7 周历首页 7.7、K4 折页 7.5、K2 旧印章 6.2、K3 日课块 5.9），赞其「48px 靠周字高反差最先读出、唯一自带时间语义、删尽饰件仍成立」。按 Critic 五条处方由原设计师精修：周字缩到 90%（NotoSerifSC wght 820，416×434）、上移直立；去掉压字肩的 Ø90 日印与浪尾小铜点；黄铜日印缩为 Ø48 今日金珠，放进字脚七枚日珠（第 5 枚黄铜=今天）；三峰浪改两折、加粗至 28px、字脚到浪顶留 11.5% 字高气口；48px 光学版另做 wght 790/横 +10px/竖 −3px；mono 全实白。精修 R1/R2 短名单再由 3 位新冷读者匿名复测：R1 在 48px 最清楚与三秒记忆均 2/3 领先、被读成「周历/周记/国风日历」；R2「周页」被读成校园卡/票券/文创而淘汰。最终主图标 = **R1 七日刻度**，并实现 Android 矢量（`ic_launcher_background/foreground/monochrome` 自适应 + 单色 + 144px legacy PNG）；MuMu 真机深色壁纸桌面实测「周」+七珠+潮汐清晰。完整盲测/评分/冷读原话与局限见 [交付记录](<D:/deepseek/deliverables/海屿空间_v3.9.1_宋体周印_图标盲测与精修记录.md>) 与 [精修展示](<D:/deepseek/deliverables/海屿空间_v3.9.1_宋体周印_精修展示.png>)。**诚实边界**：冷读/Critic 为 LLM 角色代理的盲评（3+3 与 1 位），不是真实人群统计；Critic 8.6 是 K5 原稿初评，R1 未二次打分；R1 的 1 位冷读者仍读成「汉字字典」，A1 周历纸页在短名单 3/3 被选「最可能为看课表点开」但 48px 最不清楚、综合排位较低，保留为更工具感方向的备选。
- **修掉切换「本周/全部周」时「整周实践」跳行（真机用户反馈）**：根因不是状态优先级，而是行尾范围胶囊在两态的可变宽文字（「仅本周」3 字 ↔「含其他周」4 字）改变左侧 FlowRow 可用宽度几 dp，恰好让「时间冲突 + 整周实践」从一行变两行，整周实践从冲突右侧跳到下方、课表下移一行。修复：范围胶囊双态改为等宽三个全角字的「仅本周 / 全部周」，切换时左列宽度恒定；读屏 contentDescription/stateDescription 仍完整说明「含其他周课程预览」，设置目录摘要同步使用「全部周」；测试锁定两态等宽并检查摘要期望。独立 QA 真机三步切换：1.0× 冲突 `[44,513][342,601]`、整周实践 `[359,513][683,601]`、课程范围 `[812,513][1036,601]` 三态像素级一致；1.3× 周表（整周实践本来就换到第二行）冲突 `[44,771][400,859]`、整周实践 `[44,876][433,964]`、课程范围 `[782,771][1036,859]` 也三态完全一致。 
- **正式发布前独立真机 QA（14/14 PASS）**：MuMu Android 15 / 1080×2340 竖屏 / 440dpi / 393dp，新 R1 桌面图标、本周↔全部周、周选择索引、百宝箱、周/日视图、设置展开副标题、成绩遮罩隐藏→本次显示→重新隐藏、考试已结束折叠展开/收起、DDL 真实输入 E2E_v391_QA→tasks=1→删除→tasks=0、教务 READY、空教室 106 间→改 3-4 节→101 间→筛选 Sheet、真实快刷+全同步、1.3× 胶囊三态、暗色首页、最终状态全部通过。真实同步样本：cold quick 1313ms changed=True（冷启 TotalTime 3124ms）、warm quick 1000ms changed=True、pre-full quick 1500ms changed=True、full sync 1313ms changed=True confirm=True（confirmShown=true，单点端到端 4344ms）；随后「数据已离线保存」40 条/实践 5/成绩 34/考试 7。最终 JSON 40/5/34/7、tasks=0、settingsVersion=4、showNonCurrent=false、privacyShield=true；font_scale=1.0、浅色、rotation=0、accelerometer_rotation=0、airplane=0；最近 2000 行 logcat 无 FATAL。QA 报告见 [report.md](<D:/deepseek/_v391_qa/report.md>)、48 张脱敏截图在 `_v391_qa/shots`。
- **正式发布与验证（2026-12-20）**：应用最终代码 `c4a2bff`（其父 `beb5053` 状态胶囊修复）→ GitHub Actions run **`50522511497`** completed success（7m23s；headSha c4a2bff；Build/Sign、Verify、Prepare notes、Commit manifests、Publish Release 全部 success；dry-run 步骤 skipped）→ 自动回写 `a7df03d` `chore(release): publish v3.9.1`（tag `v3.9.1` 与 `origin/main` 当前 HEAD）。GitHub Release https://github.com/rex25415/gdou-haiyu-schedule/releases/tag/v3.9.1 ，标题「海屿空间 v3.9.1」，draft=false、prerelease=false、latest=true，publishedAt **2026-12-19T18:24:41Z（=2026-12-20 02:24:41 SGT）**；资产 `HaiyuSchedule-GDOU-v3.9.1.apk` **2,480,653 bytes（2.37 MB）**、SHA-256 **`36052c63b507c69a1fe9246da78de89d9646115ee9c3af2212dacaa428555561`**，从 Release 重新下载独立校验：v2 签名 true、证书 `9d7c62e6…ec26ce`、versionCode 391 / versionName 3.9.1 / minSdk 26 / target 36。官网 https://rex25415.github.io/gdou-haiyu-schedule/ 与 `docs/latest.json` 实测已切至 v3.9.1（tagName v3.9.1、size 2480653、新 hash、notes 含宋体周印），下载页徽章「v3.9.1 正式版 / 包体 2.37 MB」、下载链接指向 v3.9.1 资产、旧 v3.9.0 hash 不在页面中；Release body 含最终发布说明与下载/校验段。**升级提示**：v3.8.0 与 v3.9.0（含旧 3.9.0 候选）的 versionName 都低于 3.9.1，应用更新检查可发现新版本；同包名同证书覆盖安装保留数据。v3.9.1 仍继承前轮已知边界：未 TalkBack 实播、Ocean/Amber 未逐一真机实拍、2.0× 未专项、1.3× 手动周表文字省略较多并显示「大字号下日视图更清晰」提示、桌面小组件未重设计。

## [v3.9.0] - 2026-12-20（Coastal Editorial · 海岸编辑：设计系统级前端重构）

- **Coastal Editorial 设计系统（本轮 v6 主改；独立视觉评审初评 8.3/10，随后完成其多项精修）**：整套前端从「薄荷色效率工具」重塑为有排版品味与记忆点的校园周历/学业手册——暖燕麦纸、松墨绿、海玻璃青、黄铜、陶土；六套 ColorScheme（3 组主题 × 浅/暗）全部重写为纸感中性底 + 墨色文字 + 克制重点色；宋体只负责大标题、关键数字与 01–05 目录编号，正文/标签保持无衬线。新增 `HaiyuEditorial`（边距/圆角/发丝线/Wordmark/Overline/DisplayNumber/SectionTitle/CardTitle/Meta）、`HaiyuTideMark` 潮汐线品牌签名（Canvas 纯装饰）、`EditorialCard`/`EditorialHairline`/`EditorialPageTitleBlock`；`HaiyuShapes` 接入 MaterialTheme；关闭态开关/选中分段改主题中性色与墨绿；12 套课程色重调为低饱和海玻璃/雾蓝/陶土/鼠尾草/灰紫家族，浅/暗各自 onContainer/accent 对比全部 ≥4.5。
- **首页 · 周历与日课**：刊头「海屿空间 · 周历」+ 眉题潮汐线、宋体大周号、纸面工具条（3 个 44dp 图标键、细线分隔）与纸感校区/范围标签；安静预告条改暖纸+1dp 发丝线+宋体课名；状态胶囊改 10dp 语义纸签；周网格日期头/节次/时间轴/书签式课程块整体重排（今天深松绿圆印、细网格、serif 课名/倒计时数字），非本周虚线更安静；周选择弹窗改「教学周 · 索引」纸面弹层（serif 周号、墨绿选中、黄铜考试周细边、进度细线）；1.3× 默认日视图重做为「日课 · DAILY」日签+时间线，空日用居中 TideMark，明日预告纸面；空课表欢迎页改整页 editorial cover；百宝箱改「海屿空间 · 索引」contents 面板（深松绿议程卡、serif 卷号、无薄荷图标块、4 列/大字 2 列不变）；底栏换暖纸底+发丝线+主色短下划线与**线性轮廓图标**（不再实心圆角观感）。保留 v5 Quiet Week 全部行为：默认仅本周、范围胶囊、导入旧 v3 一次性迁移 v4、长 DDL 胶囊两行+Ellipsis、大字号默认日视图与提示。
- **设置 · 目录（contents index）**：页头眉题「海屿空间 · 偏好」+ serif「设置」+ TideMark；版本/上次同步收为细线 Meta；「目录 —— 05 组偏好」+ 暖纸 `EditorialCard`，5 行改 serif 大号序号 01–05（展开染墨绿）、serif 20sp 标题、细线圆环 chevron，约 60dp 行、一屏全见；展开项去嵌套重卡，改发丝线小分节 + 纸面控件；`SecuritySettingsCard` 内层大卡拆除改同纸面分节；外观 sheet 的配色方案由分段改 3 张双色色票单选行、小组件/关于 sheet 改 serif 刊头+纸面分节；所有 20+ 回调/弹窗/launcher/更新与旧版告警、`stateDescription`/`onClickLabel`/手风琴/`rememberSaveable`、48dp 与 1.3× 堆叠分支全部保留（单测 13 项仍绿）。
- **学业中心 · 成绩册 / 考试册 / DDL 手账**：页头改「海屿空间 · 学业 / 学业中心」+ 保留「记 DDL / 模拟算分 / 加倒计时 / 同步」入口；三段 tab 改墨绿实心纸轨（与教务统一）；GPA 主卡去掉旧 teal→橙渐变，改深松绿 editorial 封面（serif 大数字、淡 TideMark、发丝线/竖线三列），报告改描边纸签；隐私显示条改 2dp 主色引线纸条、遮罩卡用 `EditorialCard` + serif 标题；筛选/学期/口径改纸签/下拉，**学期与口径下拉同一行并排**（省约 40dp，触控升为 48dp），每学期成绩收为一张暖纸账页（serif 课名/分数、发丝行线），分数用主题角色；考试汇总改 paper ledger + 2dp 进度线，待考卡 serif 课名/25sp 倒计时、间距收紧后 1.0× 五场完整可见并带出「已结束 2 场」折叠行；DDL 空态改 TideMark+serif 标题+墨绿 CTA，列表改连续纸页、倒计时移入内容列（标题可用宽度约 +90dp）、筛选纸签；快记/编辑弹窗变「海屿空间 · 学业手账」纸面表单（22sp serif 标题、10dp 纸底输入框、墨绿实心/纸面纸标签、发丝线小分节与「更多选项」行、底部 12dp 墨绿 solid 保存 + 安静取消）；保留全部字段/校验/IME/自动展开/48dp/日期默认明天/1.0× 一屏。
- **教务 / 空教室**：教务页改眉题+serif「教务中心」+纸标签连接状态（圆点）+「教务同步/查空教室」墨绿实心选中段（与学业一致）；本机数据条改发丝线 serif 题注；主卡 CHECKING/READY 同骨架 `EditorialCard` + 发丝线分区；数据概览改三栏 serif 账本（40/34/7）与竖线；主/次按钮统一 10dp 与 48dp；官网卡与隐私脚注纸面；空教室新增独立「空教室查询」masthead+「此刻」纸签，筛选工具栏发丝线上下分栏，结果区 serif 38sp 大计数/栋数与房号 serif，房号去薄荷底；底部 Sheet 标题与 overline 合并一行、两段说明压成一条 2 行动态短说明、间距收紧（让教室类别/座数选项进入首屏）、全部分组与墨绿印章式选中保留；刷新按钮在已有结果时降为 tonal、仅首次空态保留 solid（暗色不再抢结果数字）。**真机在 `教务` 进入时成功抓到真实 CHECKING 画面**：纸面「正在连接广海教务…」、上次保存的数据 · 只读、40/34/7 三栏置灰不可点、CTA 禁用；旧版 v5 未抓到的独立截图至此补齐（READY 复用 skeleton）。
- **暗色 · 1.3× · 可访问性**：六套主题均按纸感中性家族推演，暗色松墨底 + 暖纸字 + 微抬纸卡 + 海玻璃重点色（不是浅色反转）；1.3× 日视图默认（仅初值）、手动周视图保留「大字号下日视图更清晰」提示、密集周网格内文字局部密度封顶 1.15×、短屏/横屏单行 Hero + Pager `weight(1f)`；实测 1.3× GPA 卡第二列 `27.5/41.5` 被折成 `27.5/41.` / `5` 的**硬缺陷已修**（三列权重 1:1.4:0.6、数值 single-token 不换行、按字号降档），1.3× 下拉同排后仍可操作；设置/成绩/考试/DDL/同步/空教室 1.3× 与 3 套暗色实拍检查；所有原 48dp 触控、RadioButton/Tab/Switch/selected/`stateDescription`/`onClickLabel`/liveRegion/`rememberSaveable` 语义保留，新增 `V6EditorialThemeTest` 7 项（六套锚点、对比、type ramp、shapes、课程色唯一性）与更新 `V5ThemeA11yTest`。
- **流程（如何把团队用得更科学）**：lead 任设计导演 → 先写共享 Coastal Editorial 简报/令牌方向并锁定主题+golden 首页真实截图，再开 6 个互不重叠写域（theme/kit、home、academic、ddl、settings、sync+empty、dayview 中由 design-system owner 与 5 pods 接手）+ 1 位独立视觉 Critic；每个 pod 用同一串行 Gradle mutex wrapper 自行测试/提交，lead 集中合并/真机 QA/视觉回看；Critic 8.3/10 后按高杠杆建议迭代（uniform tabs、tonal refresh、compact sheet、outlined bottom nav）再验收。相比上一轮减少了长报告写作，增加了真实渲染后的针对性修复：视觉 QA 发现 3 项问题（1.3× GPA 数字拆行、考试卡片过疏、筛选下拉独占行）当轮修复并复拍。
- **正式发布前收口（v6.1 final，2026-12-20）**：采纳自查 + Critic 残留的 4 个小而可见的 polish 并由原 owner 各自提交、lead 集成：①GPA 封面：摘要独占左列并压进单个 ≥48dp 顶行（「学业分析报告 ↗」改轻量无底文字链），1.0× 卡高由候选后 215dp 压回约 166dp，首屏恢复 2 个完整成绩行 + 第 3 行起头，1.3× 摘要/三列数字单行完整；②DDL 空态去重：删掉圆底剪贴板图标只留 110×37 TideMark，说明压成 2 行（原文 59→44 字，保留实验报告/课后作业/PPT/课表点课/临近提醒含义）；③1.3× 设置摘要分隔符在渲染层用 NBSP 粘住前词、第二行不再以「·」起行；「安静虚线卡片」改为「其他周的课程以虚线条目预览，仅显示课名」；④空教室筛选 Sheet 说明去掉等号公式，改「切换校区/周次/星期/节次会重新查询；楼栋、类别、座数、楼层即时生效。楼栋旁数字为当前空房数。」；⑤**全新 Coastal Editorial 启动图标**：深松绿封面渐变 + 纸色细线圆环 + 黄铜日印 + 三道潮汐线（`ic_launcher_background/foreground/monochrome` 自适应矢量 + 144px 方形/圆形 legacy 回退 PNG），单色主题图标只保留潮汐签名；小米/桌面实测 `_v7_launcher_final.png` 已显示新图标。真机复拍 `_v8_l_grades_final.png`（2.5 行回归）、`_v8_f13_grades_final.png`、`_v7_l_ddl_empty_final.png`、`_v7_f13_settings_final.png`、`_v7_l_empty_sheet_final.png`；最终代码 `2fff147`，全量 **515 tests / 49 suites / 0 fail**、Lint **0 errors / 129 warnings + 2 hints**，Debug 19,892,853 bytes / SHA-256 `fcb88e1e…64d3`；发布云构建 `assembleRelease` 全绿（5m30s）。
- **保留的底层能力与架构**：v5/v4 的默认仅本周与范围胶囊、迁移 v3→v4、同步暖缓存（options 10 分钟/校历 30 分钟/空教室 10 分钟，真机 profile 冷快刷 1 请求 900ms、温快刷 1 请求 655ms、全同步 6 请求 624ms）、长按「记 DDL/查空教室/刷新课表」、应用锁/防截屏/锁屏通知隐私/成绩遮罩/加密备份/数据时光机/DDL 2.0/议程/公告/CSV 导出全保留；结构拆分后的 `ScheduleScreen`/`HaiyuApp`/`AppRepository`/`GdouNativeSyncEngine`/`SyncPortalScreen` 等继续沿用。v6 代码改动：26 个主源码文件 +5,649/−3,401、2 个测试文件 +312/−13（新增 `Editorial.kt`、`V6EditorialThemeTest.kt`）；主源码非空行 48,081→50,282；未改任何数据模型/同步引擎/设置字段。
- **最终验证与已知边界**：**515 项 JVM 单测 / 49 套件全绿（0 failures/0 errors/0 skipped）、Lint 0 Errors（129 warnings + 2 hints）**；Android 15 MuMu（1080×2340 竖屏、440dpi/393dp）完成浅色/暗色/1.3× 的首页（默认周/日）、设置（目录+展开+开关摘要实时变化并恢复）、成绩隐藏/本次显示/重新隐藏、考试折叠展开、DDL 真机输入保存合成任务并删除（最终 tasks=0）、教务真实 CHECKING 截图与 READY、空教室实时结果/筛选 Sheet 开合、百宝箱/周选择弹窗；最终恢复 font_scale=1.0、浅色、rotation=0、airplane=0，数据 40/5/34/7、tasks=0、settingsVersion=4、showNonCurrent=false、appSettings 未污染，最近 1500 行 logcat 无 FATAL。真实快刷+全同步仍工作（cold quick 1812ms / warm quick 750ms / full 1406ms，一次样本）。**已于 2026-12-20 正式发布**：GitHub Release https://github.com/rex25415/gdou-haiyu-schedule/releases/tag/v3.9.0 （run `50512147003` success；tag `v3.9.0` 与 `origin/main` 指向发布提交 `fb87106`，其前一提交 `2fff147` 为最终代码）；正式签名资产 `HaiyuSchedule-GDOU-v3.9.0.apk` **2,476,337 bytes** / SHA-256 `fa3cf18336d80b094767a66f8207f35808b6b18b286990ac065776975f3e01e0`，证书指纹 `9d7c62e6…ec26ce` 与本机校验一致；官网 https://rex25415.github.io/gdou-haiyu-schedule/ 与 `docs/latest.json` 已切换为 v3.9.0 并实测返回新大小/新 hash/最终说明，`origin/main` 已同步。此前候选阶段 dry-run 与 `未发布` 记录仅为历史。边界：未做 TalkBack 实播（仅语义树/旧测试+新主题测试）；2.0× 周选择弹窗未专项；只对默认 Mint 主题做真机浅/暗实拍，Ocean/Amber 仅单测对比/主题角色推演；1.3× 手动周视图窄列下长课名仍会换行、仅提供提示引导日视图；旧主题名称仍为「海屿薄荷青」；部分二级弹窗（日期选择器、设置后 3 组逐控件、成绩更多/搜索/去重弹窗逐项）未做最终视觉实拍，继承新 Theme/Shapes/M3 样式与原有单测；早期 Critic 留下的 GPA 口径摘要、DDL 空态、1.3× 设置摘要等 polish 机会均已在正式发布前收口（见下）。

## [v3.8.0] - 2026-12-18（隐私安全、数据韧性与日常效率全面升级 · 乐观快刷）
- **真正的隐私与安全**：新增应用锁（系统锁屏/生物识别/设备凭据，不保存独立密码；冷启动与后台 0/1/5 分钟宽限重锁）、防截屏与最近任务预览保护、锁屏通知隐私（课程/DDL/考试/简报只显示通用文案）、成绩隐私遮罩；每日课程简报时间可在 06:30–08:30 五档中调整并立即重排提醒。
- **加密全量备份**：新增 `.hyenc` 密码加密备份（PBKDF2-HMAC-SHA256 120,000 次 + AES-256-GCM 128-bit tag，密码不落盘），备份工作台支持密码二次确认导出；从备份恢复会自动识别加密文件并询问密码，错误密码/篡改统一提示，原有明文备份与恢复流程保留。
- **数据时光机**：`auto_backups/` 自动留存最近 12 份快照（每日首次打开、恢复备份/导入分享码/加载示例/清空等批量覆盖前、手动立即备份）；同内容去重、损坏跳过、旧单槽自动快照迁移；恢复前先展示 7 类数量与课程/考试明细差异，并自动另存当前状态作为「从数据时光机恢复前」；旧单槽「撤销上一次批量覆盖」继续保留。
- **课表与日常更顺手**：新增「调课动态」持久变更记录（地点/时间/周次/教师/考试/学期切换，最新高亮）、历史学期课表只读档案、今日/本周统一议程（课程+考试+DDL 时间轴，DDL 可勾选、课程/考试可跳日）、>7 天未同步的首页数据过期提醒、公告与本人课程/教师/教学班匹配及「只看与我相关」、公告未读「新」标记与入口红点、成绩/课表 CSV 导出（UTF-8 BOM、RFC4180）、校外访问资格自查与离线新鲜度。
- **DDL 2.0**：任务支持可选截止时间（HH:mm）、优先级（普通/重要/紧急）、自定义提前提醒（默认/不提醒/提前1小时/提前1天）、搜索与筛选 chips、逾期徽标与「延后1天」；旧任务与旧备份完整兼容。每日简报同步显示有效 DDL 截止时间。
- **后端与架构**：AppRepository 全部写操作改为单写者临界区，修复主线程与 IO 线程读改写互相覆盖风险；顶层 `schemaVersion` 0→1 幂等迁移；根状态改用生命周期感知收集，小组件刷新与闹钟重排加入 250ms 去抖；同步引擎新增 warm endpoint 跨进程缓存、options/menu/verify 单飞、全同步菜单发现并行、saved-term 与学期探测并行；**乐观 cookie 快刷**在本地会话 cookie 存在时跳过前置 verify，initMenu 与课表请求重叠，过期自动 CAS 续期/回退原流程；新增 `SyncPerfProfile` 分阶段耗时与请求计数。
- **修复与诊断**：本地崩溃日志 `last_crash.log` 只存本机，并在下次打开问题反馈时自动附带；清理了版本/备份文件名显示、图标资源等细节；修复应用锁遮罩使用 adaptive-icon 资源导致的启动崩溃。
- **验证**：359 项 JVM 单测全绿（35 个套件）、Android Lint 0 Errors；Android 15 模拟器完成应用锁、防截屏、加密备份、数据时光机差异预览、DDL、议程、CSV 与性能回归；冷启动首页快刷实测 2,342ms → 1,449ms（单次样本约 -38%，校园网波动较大，结构性收益另由 mock 时序/请求计数测试证明）。

## [v3.7.1] - 2026-12-18（数据可信与同步可靠性专项 · 单周调课/成绩备注不再丢，分页与空教室 fail-closed）
- **单周调课 / 调休改为持久化覆盖层，重新同步不再复活原周次**：新增 `CourseWeekMove`（`Models.kt`）与 `applyCourseWeekMoves`（`CourseWeekMoves.kt`），按 课程名|星期|起止节次 匹配教务基线；同步后扣除被移走周次并重建带 `rescheduleMoveId` 的单周副本。用户手加课、再次调整覆盖副本、删除课程时同步维护记录；`loadDemoData` / 分享码导入 / 清空数据时重置对应覆盖，彻底消除「同步/刷新后同一周出现两份课」。
- **成绩分项与手写备注彻底分离**：`GradeItem.userMemo` 独立本地保存；`mergeSyncedGrades`（`GradeSyncMerge.kt`）以 学年|学期|课名|考试性质|分数|教师 精确匹配并安全回退，重同步只更新教务 `breakdown`、绝不覆盖用户备注，同名初修/补考也不再串备注；成绩详情新增「教务分项」只读展示与「我的备注」编辑区。
- **同步与空教室查询 fail-closed 补全**：成绩/考试分页任一后续页失败不再以成功返回半套数据；单间教室任一大节查询失败不再被当成「已占用」；课表成功后校历却拿不到开学日期时取消本次课表更新（不再沿用旧学期起点），失败结果不写 30 分钟负缓存。
- **会话与登录态加固**：退出登录递增「会话代次」并失效在途响应，防止 `Set-Cookie` 在退出后被写回；静默 CAS 续期遇 MFA / WebVPN 拒绝时原样传递标记与最终 URL；`NetworkChannelProbe` 缓存改为不可变快照原子发布并检测探测期间网络切换；登录成功判定改用 URL host 精确匹配，不再被 `?next=jw.gdou.edu.cn` 之类的查询串欺骗。
- **提醒更准**：同一触发时刻的多条待办 DDL / 多场考试合并为一条提醒（不再只提醒首项）；放假倒数日/纪念日不再套用「即将开考」考试通知；Android 13+ 测试通知改为在系统授权成功后才真正发送、拒绝授权明确提示；冷启动幂等补排提醒闹钟；新增与手动刷新小组件时补排跨零点/上下课闹钟。
- **学期边界与入口修正**：首页快刷先确认教务当前默认学年学期（10 分钟缓存），发现新学期自动切换而非继续刷新旧学期；「加载示例课表」增加不可撤销确认弹窗；普通成绩为空但已有等级考/实践记录时不再被空态提前 return 挡住入口；自适应图标补 `<monochrome>` 图层支持 Android 13+ 主题图标。
- **验证**：108 项 JVM 单测全绿、Android Lint 0 Errors、Debug APK 构建成功；MuMu Android 15 用真实账号（校园网直连与 WebVPN 两通道）完成全量同步、单周调课→全量同步不重复、成绩备注→全量同步不丢、Android 13+ 通知授权→测试通知送达、旧学期标记→首页快刷自动纠正、示例覆盖确认等实测。

## [v3.7.0] - 2026-12-14（全站审美焕新 · 同步缓存提速与 QQ 交流反馈闭环）
- **课表、学业与查空教室全站视觉精修**：
  - **非本周「轻虚线幽灵卡」与本周彩色色条**：周课表网格改用单次 `Canvas` 绘制减少约 250+ 节点，本周课程增加柔和左侧主题色条与今日实时进度线，「非本周」改用极轻透明底与细虚线描边，深浅双色下本周课程一眼跳出（[ScheduleWeekGrid.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/ScheduleWeekGrid.kt)）；
  - **课表顶栏轻胶囊 & 日视图去重留白**：课表右上角四枚快捷图标整合进柔和圆角胶囊并带激活底圆；日视图自动隐藏重复顶部横幅，新增「上课中 / 下一节 / 已结课」状态标签与晚间/空课日「明日预告」卡片，并修复日视图跨周切换与周日跨周冲突跳转（[ScheduleScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/ScheduleScreen.kt)、[ScheduleViewComponents.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/ScheduleViewComponents.kt)）；
  - **全站统一无框柔底分段器 & 查空教室瘦身**：教务中心、学业中心统一升级为无框柔底胶囊分段器（`HaiyuSoftSegmentedTabRow`）；查空教室将低频校区/周次/星期筛选收进顶部一键折叠胶囊并去除重复加载提示，打开一屏直见推荐楼栋与空闲教室（[EmptyClassroomPane.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/EmptyClassroomPane.kt)、[SettingsWorkbenches.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/SettingsWorkbenches.kt)）；
  - **课程详情、成绩与考试精修**：课程详情弹层去重整合为双列信息卡并支持标签自动换行与一键复制；成绩卡左侧新增 3dp 语义状态色条；考试页新增进度卡、已考弱化与一键跳至对应教学周；底部四大主 Tab 切换加入 150ms 轻柔过渡（[AcademicGradesPane.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/AcademicGradesPane.kt)、[AcademicExamsPane.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/AcademicExamsPane.kt)、[HaiyuApp.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt)）。
- **后端同步缓存提速 & 切页零闪烁**：
  - **四层同步缓存 + 0ms 温热会话直出**：新增学期校历 30 分钟缓存、成绩/考场工作接口免 HTML 预热缓存、空教室 3 分钟全楼栋缓存及 `isSessionWarm` / `getFreshCachedProbe` 同步直读，校内复刷同步大幅提速、90 秒内切回教务页首帧零白屏闪烁（[GdouNativeSyncEngine.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouNativeSyncEngine.kt)、[NetworkChannelProbe.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/NetworkChannelProbe.kt)）；
  - **错峰时间解析缓存与后台线程治理**：`GdouTimeRules.resolveCourseTime` 引入 256 槽有界缓存消除重复正则计算；`GdouCookieStore` 改用单一守护线程池有序落盘，旧包检测移至 `Dispatchers.IO`（[GdouTimeRules.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/data/GdouTimeRules.kt)、[GdouCookieStore.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouCookieStore.kt)）。
- **全新交流反馈工作台（内置 QQ 交流群 `1137896636`）**：
  - 设置页一级入口与教务报错/诊断页均支持直达全新反馈工作台，内置 **海屿空间 QQ 交流群 `1137896636`**（一键拉起加群 + 一键复制群号）、**一键复制纯脱敏反馈模板**（附带无隐私同步耗时与状态摘要）及 GitHub 自动预填环境报异常/提建议双入口，下载主页同步接入群号一键复制（[ShareAndFeedbackDialogs.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/ShareAndFeedbackDialogs.kt)、[AppUpdateManager.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/update/AppUpdateManager.kt)、[docs/index.html](docs/index.html)）。

## [v3.6.0] - 2026-12-08（查课表视觉精修 · 渲染重组隔离与底层读写提速）
- **围绕「查课表」高频体验与真实教务数据实测打磨**：
  - **周课表今日整列轻底纹高亮**：默认清新背景下为 7 天周课表中的「今天」整列增加轻柔主题色底纹，打开课表第一眼瞬间锁住今日课程（[ScheduleWeekGrid.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/ScheduleWeekGrid.kt)）；
  - **修复日视图时间轴「晚间考试倒挂早八」排序问题**：将当天课程与考试合并按真实开课时间严格排序，呈现自然时间顺序（[ScheduleViewComponents.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/ScheduleViewComponents.kt)）；
  - **顶部多状态胶囊防裁切 & 选学年去远期干扰**：实践课、考试与重课冲突三颗胶囊同屏完整展示不再右边缘截断（[ScheduleScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/ScheduleScreen.kt)）；同步学年选择弹窗自动过滤远期未来空学年，当前学年一眼居首（[SyncPortalScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt)）；
  - **方形桌面小组件字号清晰度提升**：修复小组件 `11` 处 `10.5sp` 过小字号告警（统一升级为 `11sp`），小屏扫视更清晰。
- **前端渲染性能、存储防抖与网络探活加固**：
  - **30 秒实时时钟重组隔离**：将分钟级倒计时从 1,900 行主课表页剥离至独立 `LiveNextClassBannerHost` 局部作用域，彻底消除每 30 秒触发 7 天网格与 `HorizontalPager` 重绘；
  - **本地持久化突发写盘合并防抖**：[AppRepository.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/data/AppRepository.kt) 引入原子合并队列，全量同步连续更新课表/成绩/考场时自动合并为单次原子落盘；
  - **网络探活去 `wfw` 假阳性 & 过时 SDK 清理**：[NetworkChannelProbe.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/NetworkChannelProbe.kt) 移除对已失效旧 `wfw` 网关的探测回退，补齐多网络切换/坏节点单测（84/84 通过），清理 5 处过时 SDK 告警并将 `mipmap-anydpi-v26` 合并至 `mipmap-anydpi`。

## [v3.5.3] - 2026-11-28（WebVPN 权限说明澄清 · 校园网直连与免登录分享码直达兜底）
- **针对未订阅校园网的同学走校外 WebVPN 提示「未在本地用户库注册」的专项体验优化**：
  - **更透明的前置引导**：将登录页与欢迎卡的校外通道文案统一明确为 **「校外 WebVPN（需有校园网权限）」**，直接说明学校官方 WebVPN 通常仅收录已开通校园网套餐的学号，避免未开校园网的同学输完两遍验证码后撞红屏误以为软件故障（[SyncPortalScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt)、[ScheduleViewComponents.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/ScheduleViewComponents.kt)）；
  - **两条无需开通校园网的即用出路直达第一现场**：在 WebVPN 拒绝弹窗（[EphemeralGdouWebSheet.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/EphemeralGdouWebSheet.kt)）、教务报错横幅与零课表欢迎卡直接提供 **「免登录 · 导入同班分享码」** 入口（导入成功后自动切回课表展示，[HaiyuApp.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt)），并明确引导同学“在校内临时连一下校园网点「校园网直连」刷新一次，整学期课表即可永久离线保存”；
  - **清理历史过时提示**：统一清理原生引擎中残留的旧 `wfw` 兼容文案，补上企业微信扫码尝试与广海校园网客服热线 `0759-8203599` 核实指引（[GdouNativeSyncEngine.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouNativeSyncEngine.kt)）。

## [v3.5.2] - 2026-11-27（双入口精简重构 · 极简交互与校外全场景闭环）
- **致各位海大同学**：海屿空间坚持完全免费、零广告、不上传学号密码，只是想把顺手好用的工具真诚分享给有需要的海大同学，覆盖安装自动保留全部本地课表、成绩与设置。
- **登录入口重塑为清晰的「双模式 + 白话引导」**：
  - [SyncPortalScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt) 将未登录卡片收口为 **「校外免校园网」｜「校园网直连」二选一分段开关** + 动态白话引导说明 + 单一主登录按钮，一眼看懂校外无需自己开梯子/代理；首页迎新卡同步实时提示当前网络模式（[ScheduleViewComponents.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/ScheduleViewComponents.kt)）；
  - 下线长期实测受限于服务端重定向的 `wfw` 误导入口与日常常驻扫码按钮，仅在极少数账号被学校 WebVPN 提示「未在本地用户库注册」时才按需展示「企业微信扫码打通 WebVPN 网关」作为应急入口。
- **修复多轮纯 5G 真机实测抓出的 4 项关键体验问题**：
  - **探活缓存绑定网络指纹 & 外网 Wi-Fi 未登录防踩坑**：[NetworkChannelProbe.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/NetworkChannelProbe.kt) 绑定网络指纹（切换 Wi-Fi / 蜂窝 / VPN 即时重探），[GdouNativeSyncEngine.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouNativeSyncEngine.kt) 在非纯蜂窝准备弹窗前先探活确认可达性，杜绝外网 Wi-Fi 下误弹死链校园网认证；
  - **纯 5G 防误切保护**：无论未登录或已连接状态下尝试切换「校园网直连」，都会先即时探活；校外网络直接弹窗保留「校外 WebVPN」，不再意外掉回「未登录」；
  - **首页 `↻` 刷新闭环回跳**：从课表首页右上角 `↻` 触发统一认证并同步课表后，自动切回课表页展示最新课程（不再停留在教务中心）；
  - **WebVPN 网关扫码同弹窗二段续跳**：[EphemeralGdouWebSheet.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/EphemeralGdouWebSheet.kt) 与 [GdouSyncScript.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouSyncScript.kt) 识别仅过网关未带 `CASTGC` 的落地场景，保持弹窗不关闭直接续跳反代统一认证页，打通一步衔接闭环。

## [v3.5.1] - 2026-11-27（校外兼容通道协议打通 · 根治 WebVPN 拒登与老会话失效）
- **从底层彻底解决「校外 WebVPN 提示『未在本地用户库注册』」与「备用通道重启失忆」**：
  - 校外认证升级为直连广海公网第一方统一身份认证（`authserver.gdou.edu.cn`），免下 WebVPN 374KB 代理脚本、彻底告别“您正在使用VPN”浮窗，且一次登录即可持有全通道通用的第一方 `CASTGC`（支持校园网 ↔ 5G 切网静默续期）；
  - 重构原生引擎（[GdouNativeSyncEngine.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouNativeSyncEngine.kt) + [EphemeralGdouWebSheet.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/EphemeralGdouWebSheet.kt)）实现直连 `authserver` 静默签票并透传 `wfw` 正方网关（完整保留 `Path=/sso` 会话并自动重写校内重定向），彻底打通以前浏览器下无法登录的 `wfw` 兼容通道；
  - 账号如遇新版 WebVPN 拒登（`/wengine-vpn/denied`），自动利用已有第一方 `CASTGC` **零密码无缝切至「校外兼容通道 (wfw)」**，并通过持久化配置（`preferLegacyWfw`）永久记忆网关偏好，重启手机或次日再点「刷新课表」绝不再弹回 WebVPN 撞红屏。
- **加固老会话过期与边缘场景稳定性**：
  - WebVPN 会话过期重登前自动清理脏/半过期 `wengine_vpn_ticket`，补齐认证页 `service` 丢失落入个人中心及官网全屏浏览跳过 WebVPN 门户列表的自动接管；
  - 教务中心右上角菜单新增「校外改用兼容通道(wfw) / WebVPN」手动切换，且未登录态常驻「清除登录缓存」，并在网络探活中补齐 `wfw` 回退探测。

## [v3.5.0] - 2026-11-25（纯原生教务同步引擎重构 · 根治登录卡顿与过期误报）
- **耗时多轮深挖根治「校外登录后误报过期、WebView 加载卡顿、切页掉帧」顽疾**：
  - 彻底告别常驻内嵌 WebView 同步方案，重写纯 Kotlin 原生 HTTPS 并发同步引擎（[GdouNativeSyncEngine.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouNativeSyncEngine.kt) + [GdouCookieStore.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouCookieStore.kt)），平时零常驻 `WebView`（`WebViews: 0`），彻底绕开广海 WebVPN 374KB 代理重写脚本、3.7MB 无用登录装饰背景图与旧式正方网页渲染阻塞，切页丝滑、校外 5G 全量同步缩短至约 2 秒、刷课表 1 秒内完成；
  - 针对 WebVPN 服务端托管票据、`/login?cas_login=true` 浮窗复现、纯 4G/5G 流量撞内网超时及跨网切线做了全链路优化：新增纯蜂窝 0ms 秒判校外（[NetworkChannelProbe.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/NetworkChannelProbe.kt)）、空 Cookie `0-RTT` 瞬时判别、`CASTGC → WebVPN` 跨通道无头静默换票、HTTP Keep-Alive 连接池复用、学年学期/空教室上下文 10 分钟内存缓存与后台预热、成绩与等级考试并行拉取；
  - 一次性全屏官方认证与官网浮层（[EphemeralGdouWebSheet.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/components/EphemeralGdouWebSheet.kt)）提升至应用根级覆盖底栏，彻底修复软键盘弹出穿透背后页面问题，认证通过拿到票据的瞬间立即销毁 `WebView` 释放内存。
- **重塑第 2 个大界面「教务中心」& 新增「刷新课表 · 检查调课」**：
  - [SyncPortalScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt) 全面对齐「课表 / 学业中心 / 设置与工作台」视觉规范（统一顶栏大标题、标准分段控件、`20dp` 无框洁白/深色卡片与宽屏适配），未登录态为专注纯净的连接引导页，认证后原子切换 2 步建连过渡态（0 帧按钮闪现、零弹窗与 Toast 叠层）；
  - 去除与其他页面重复的入口，下半区精简为唯一不重复的「访问广海正方教务官网」直连卡片（用于教学评价、自主选课、培养方案等官网事务）；新增纯本地调课变动比对，刷完课表直接提示「暂无调课变动」或精准播报变动课程并保留手动调课；打通「查空教室」未登录认证后的自动回跳闭环。

## [v3.4.3] - 2026-11-25（校外免校园网全链路深修与跨网自动恢复）
- **根治「校外免校园网（WebVPN）」同步误报与跨网刷课表卡顿**：
  - 修复 [GdouSyncScript.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouSyncScript.kt) 中 WebVPN 分支回退裸根路径触发 `302 /login` 导致成绩/考试同步误判 `登录态已过期` 的故障；补全 WebVPN 登录页 HTML 拦截识别（`WEB VPN` / `wengine-vpn` / `cas_login` / `统一认证`），同步修复 `expectJson=false` 误放行门户页面，并将网络异常 `redirect: "manual"` 探测超时收敛为 `3.5s`；
  - 新增课表页后台刷新与网络故障前的快速双通道探测（[SyncPortalScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt) `pendingQuickProbeNonce`），校外或离校断直连后 ≤ 2.8s 自动切换「校外免校园网」，不再在不可达的 `jw.gdou.edu.cn` 上干等 18 秒，且清零残留报错以保证重刷生效；
- **修复切页/回退体验细节与旧版教务 JS 兼容**：
  - 从「查空教室」切回课表再触发需要登录时，自动切回 `教务登录与同步` 面板不再卡在空教室子页；历史后退造成当前网址与通道芯片不一致时支持再次点击当前通道纠偏重进；
  - 消除 `EMPTY_ROOM_CONTEXT_HELPER` 与 `findSemesterStartDate` 中残留的 `Array.prototype.find()` 调用，彻底兼容正方旧版 Prototype.js 注入页面。

## [v3.4.2] - 2026-11-25（切页竞态与学校节点抖动热修复）
- **修复「课表切教务 / 点刷新后白屏重刷、误报已过期又自动进入」竞态**：
  - 修复 [SyncPortalScreen.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt) 中已在教务已登录域时因 `!isPageSettled` 仍强行 `stopLoading + loadUrl` 重刷的逻辑，并在确实需要重置入口时先同步重置完成态并等待新导航真实 `onPageStarted -> onPageFinished`，杜绝提前 150ms 向空白帧注入脚本导致 `教务尚未登录或登录态已过期` 的误报；
  - 紧缩 [GdouSyncScript.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouSyncScript.kt) 根入口 URL 过渡帧的登录态识别（`isBareJwEntryUrl`），修复 WebVPN `/login` 隐藏密码框引发的过门误判，放宽无感续期超时至 `18s` 并自动复位二次进门引导标志；
- **适配 `jw.gdou.edu.cn` 负载均衡故障节点与正方 `HTTP 901`**：
  - 在 [NetworkChannelProbe.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/NetworkChannelProbe.kt) 中区分 TCP 建连超时（真校外）与建连后读超时/断连（校内撞中故障节点），携带 `Connection: close` 自动换连接复测并保护加载中的 SSO 跳转流不被打断；
  - 补充识别正方接口返回自定义状态码 **`HTTP 901`** 为会话过期状态。

## [v3.4.1] - 2026-11-25（🚨 紧急热修复）
- **紧急修复校外无法登录教务问题（切至海大官方新版 WebVPN）**：
  - 针对近期学校旧校外入口 `wfw.gdou.edu.cn` 在移动端流量下统一认证参数与会话校验异常导致反复弹回密码页无法进入的紧急故障，全面将校外通用通道升级为官方新版 **WebVPN（`webvpn.gdou.edu.cn`）**，支持 `/login → CAS 认证 → 教务` 全链路自动直达与 `/https/<hex>` 路径解析，校外流量即可顺畅登录与同步；
- **修复直连校园网 / 切换网络误报「登录态已过期」与冷启动刷新卡死**：
  - 在 [GdouSyncScript.kt](app/src/main/java/io/github/rex25415/haiyu/schedule/sync/GdouSyncScript.kt) 中重构请求容错与过期判定：去除把断连 `status = 0` 转为假 `HTTP 500` 的逻辑，引入 `redirect: "manual"` 探测区分真实 `302` 认证失效与网络波动，并加入 `12s` 单次请求 `AbortController` 超时；
  - 首页冷启动点击一键刷新新增 **后台静默 SSO 校验与无感续期**，严格等待 `onPageFinished`（`isPageSettled`）后注入同步脚本、保持后台刷新期间 WebView 活跃并增设 `35s` 同步看门狗，根治冷启动转圈卡死问题；
  - 临时自动降级不再永久覆写「校园网直连」偏好，重新连回校园网且未登录时自动恢复直连，并为 `shouldOverrideUrlLoading` 增加 `isForMainFrame` 主框架拦截校验。

## [v3.4.0] - 2026-11-24
- **广海官方服务枢纽、校内官网直达与深色/竖屏全量精修**：
  - 新增「广海官方服务与教务公告」（`CampusOfficialService` + `CampusServicesBottomSheet`）：直连 `jwc.gdou.edu.cn` 拉取教务公告分类流与最新官方校历原表，支持公告一键转入作业/考试 DDL 并联动「课表百宝箱」与「设置 → 官网校历与公告」；
  - 教务直达新增动态发现正方菜单（教学评价、自主选课、学业情况/培养方案）及评教待办拦截引导横幅；重构校内外双通道智能探测（并发轻量 `GET` 探测 `jw` / `authserver` / `wfw` 并过滤未认证 Wi-Fi 劫持；校外丢包超时约 `1.8s` 快切、校内冷连接抖动单次容错复测、`wfw` 登录跳转等待缩至 `300ms`、`/sso/jziotlogin` 状态纠偏与慢加载一键切线条）；
  - 按 `1080×2400` 真实手机态与深浅双色模式逐页微调十余处细节：修复长课名挤裁教室定位、消除官方服务/成绩主卡/设置工作台副标题截断、考试座号与学期去重孤字折行、空教室占位符/邻近卡片省略号与深色 Snackbar 过亮反差，统一全部菜单图标风格。
- **面对面零摩擦分享与下载闭环（零商业推销 · 纯开源免费）**：
  - 在「分享海屿空间给同学」弹窗新增**纯离线 QR 码编码器（`QrCodeEncoder`）**，支持手机相机/浏览器扫码直达下载页，并上线**「直接传安装包（.apk）给同学」**（读取本机已装只读安装包生成标准命名文件，避开 Android 11+ 包可见性拦阻直拉系统 Sharesheet，适配 QQ/互传/微信转发文件）；
  - 同班课表分享码新增默认勾选的「附带下载页提示」开关，导出课表长图页脚安静保留开源主页来源，优化分享文案并全线修正微信拦截 `github.io` 时的真实引导（提醒勿用微信扫码、复制网址进手机浏览器或直接发 `.apk`）；
  - 升级 GitHub Pages 落地页：调整最快国内主线 `ghfast.top` 为首选、加入桌面端纯离线 `<svg>` 扫码框与下载点击引导浮层。
- **同步完整性、模块化架构与云端运维基建**：
  - 全链路补齐正方教务多页分页拉取（空教室、成绩、考试、等级考试），拆分 `levelExamEps` 与 `gradeEps` 菜单发现并修复 HTTP 200 非 JSON 诊断；修复短学期 `16` / `xqmmc="3"`、重修辅修判定、五年制学年跨度与实践课识别；
  - 拆分 `ScheduleWeekGrid`、`AcademicGradesPane`、`AcademicExamsPane`、`EmptyClassroomSheet` 与 `PracticeCoursesBottomSheet`，隔离 30 秒倒计时重绘范围，加入 `.ics` 日历导出、挂科/实践快捷入口、Beta 预览通道与 1.3× 大字适配；
  - 上线云端签名发版流水线（`.github/workflows/release.yml`）、镜像巡检与 65 项核心单元测试覆盖（AGP `8.13.2`）。

## [v3.3.0] - 2026-11-24
- **查空教室 2.0**：支持搜索教室号查看今日全天 5 大节逐节空课时间轴、湖光/海滨/阳江三校区全楼栋与楼层识别、附近自习楼推理，以及常去楼栋/教室收藏置顶。
- **成绩与 GPA 科学去重**：合并正方「初修 + 补考/重修」同课重复记录，支持「有效去重 / 仅已通过 / 原始全计」三档切换并增强实验/实践课识别。
- **桌面小组件扩展（#2）**：新增第 4 款「海屿极简方卡（`2×2`）」微件，设置工作台支持一键固定到桌面。
- **壁纸导入兼容性重构（#3）**：落地零权限双引擎解码（适配 Android 8–17 照片选择器、HEIC/EXIF 旋转与透明图，支持系统文件选择器兜底）。
- **教务通道切回与登录态探测**：隔离切通道残留错误回调并加强重定向门户 DOM 已登录探测。

## [v3.2.0] - 2026-11-24
- **全站交互架构重构**：首页新增「课表百宝箱」2×4 视觉工具抽屉与「微缩单行预告条」；学业中心支持智能默认落页与「学业深度分析」统一抽屉；设置页重构为「三大工作台」。
- **实时查空教室上线**：教务页升级双模式，可复用登录态直连查询实时空闲教室。
- **深海蔚蓝深色视觉精修**：全面优化深色模式成绩卡片与分段徽章对比度。

## [v3.1.0] - 2026-11-23
- 正式更名为「海屿空间」（保持包名与发布签名不变，覆盖安装零数据丢失）。
- 新增目标 GPA 反推规划器、课程详情考核标签与考勤/加分计次、万能校园倒计时置顶、「迷你下节课程（4×1）」小组件及应用分享/排障中心。

## [v3.0.0] - 2026-11-23
- 清爽移动课表视觉打磨、期末考试周投影至课表与考前提醒、双人离线空课交集对比、GPA 趋势折线图与桌面倒计时微件。

## [v2.9.0] - 2026-11-23
- 修复校外免校园网一键全同步成绩/考试问题，新增重课冲突置顶、自定义壁纸与全量换机备份。

## [v2.8.0] - 2026-11-23
- 启用独立开源包名 `io.github.rex25415.haiyu.schedule` 与 PolyForm Noncommercial 1.0.0 协议，新增运行时签名指纹验真与深色微件优化。

## [v2.7.0] - 2026-11-23
- 修复周视图顶栏重叠、重构通道开关、接入国内免 VPN `docs/latest.json` 更新容灾与自动清理示例数据。

## [v2.6.0] - 2026-11-23
- 强化 TLS / WebView / 禁止云备份合规配置，新增双通道自动探测与多线路自更新下载站（`docs/`）。

## [v2.5.0] - 2026-11-23
- 上线内置 GitHub Releases 自动检查更新、SHA-256 强制校验与课表时间线精修。

## [v2.4.0] - 2026-11-23
- 广东海洋大学三校区（湖光 · 海滨 · 阳江）首个纯本地开源正式版本发布。
