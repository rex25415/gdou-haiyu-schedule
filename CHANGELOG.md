# 更新日志（Changelog）

本文件记录「海屿空间（原名海屿课表）」各个公开版本的主要功能与维护变更；包名自 `v2.8.0` 起统一为 `io.github.rex25415.haiyu.schedule`。

## [v3.9.0] - 2026-12-19（Quiet Mint 体验焕新 · 同步暖缓存再加速 · 大文件架构清理）
- **更安静的周课表（Quiet Mint）**：其他周次不再铺满低对比灰卡墙，改为透明底 + 轻虚线框 + 单行实色课名（浅色/暗色估算对比度约 8.3:1 / 10.2:1），保留点按加课与读屏语义；本周课程保留彩色与基线字号，实测撤回初版字号放大导致的多折行。首页去掉重复周次、被截断的实践课长名与「重课/重×2/重课×2」混用术语；顶部四键 32→44dp、提示条关闭 24→40dp、预告卡收起 21→36/40dp，并补眼睛/周-日键状态语义。
- **自适应控件，不再半字裁切**：空教室、记 DDL、成绩、考试预设/公告分类、校区选择、首页状态胶囊、冲突弹窗等横向滚动 chips 全部改 FlowRow；触控统一 40–48dp、选中态与 `onClickLabel`/角色语义补齐。
- **空教室首屏直见空教室**：首次查询成功后完整筛选默认折叠为实时摘要（校区/周次/星期/节次/楼栋/类别/座数），点「修改筛选」展开全部；加载有说明/骨架，刷新保留旧结果+细进度条，首次失败原因持久内联展示并可重试。
- **教务中心与设置更聚焦**：教务页只保留唯一权威同步时间「本机数据已保存 · 上次同步 X」，CHECKING 改紧凑卡且不丢本机数据条，通道整行 48dp 可切、三 CTA 统一层级；设置隐私卡瘦身，宽限期仅应用锁开启且设备有安全锁时展示（不再静默写设置），无锁屏只留紧凑提示+「去系统设置」；五种简报时间迁到提醒卡并紧贴开关；「收起」改「重新隐藏」，术语统一「桌面小组件」；精准闹钟说明改中性准确措辞。
- **记 DDL / 成绩 / 考试 / 百宝箱**：记作业默认日期由 today+2 改为**明天**并高亮，课程去重全量可选（默认前 6 门+展开全部+筛选，选中后可见），日期/时间行内校验与实时说明，保留手输日期字段；成绩工具栏 3 行→2 行（更多收纳等级考/实践/导出 CSV），GPA 主卡按「GPA+口径+三列统计」重排；考试操作收为置顶+更多、过去考试仅更多；百宝箱去随机彩底，统一白卡+薄荷图标+真实状态 Badge，历史/实践/导出入口归组，15 个入口保留。
- **后端同步再加速与跨进程暖缓存**：options 默认端点直连优先（失败回退旧发现并复用响应，不增请求），成绩/考试/等级考默认端点先行，热路径正则预编译；新增跨进程持久暖缓存——term options 10 分钟、校历 30 分钟、空教室上下文 10 分钟，版本化白名单/严格校验/TTL 不续期/拒绝未来时间戳/fallback 不落盘/损坏回退网络；退出清全部、课表同步只清空教室上下文。真机 `lastPerfProfile`：冷进程快刷 **1 次请求 / 900ms**（options 17ms、verify 0ms）、温快刷 **1 次请求 / 655ms**、一键全同步 **6 次请求 / 624ms**；全同步端到端样本 703/937ms（v3.8.0 基线 1141ms）。端到端冷启动墙钟受校园网/调度影响大，不宣称固定百分比。
- **桌面长按快捷方式**：新增「记 DDL」「查空教室」「刷新课表」三个静态快捷方式；「记 DDL」直接弹出新建表单；应用锁锁定时只保留待处理请求、不执行刷新写入/会话校验/查询等副作用，解锁后再消费。
- **架构清理（非净增宣称）**：`GdouNativeSyncEngine.kt` 3969→3515 非空行，拆出解析/映射/端点/缓存 codec 5 文件；`ScheduleScreen.kt` 2358→820 行（−65%）拆 8 文件并新增 25 个纯逻辑测试；`HaiyuApp.kt` 1672→1008 行拆 5 文件；`AppRepository.kt` 1582→790 行拆 5 文件；`SyncPortalScreen.kt` 2336→1959 行抽出 9 个无状态 Composable；删除旧 `NextClassHeroBanner` 死代码 407 行。主源码总非空行由 41,020 增至 45,166（新状态/错误处理/可访问性/参数拆分所致）。
- **验证与已知边界**：430 项 JVM 单测全绿（42 套件，v3.8.0 为 359/35）、Android Lint 0 Errors（130 warnings + 2 hints）；Android 15 模拟器完成浅/暗首页、空教室折叠/展开、DDL 冷热快捷方式直开、备份/相同快照恢复、应用锁快捷方式门控等回归。数据层本轮未逐项设备重测加密导入/导出、分享码、壁纸、撤销；解锁后快捷方式延迟消费未完成自动化实机验证；全局 `labelSmall`/字体 1.3×/Ocean、Amber 未逐页实拍；Lint warning 比基线多 9；独立审查 2 条 Low 残余（持久 options 命中短暂显示 READY 但真实同步仍 fail-closed；退出与在途暖缓存写入极窄竞态）。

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
