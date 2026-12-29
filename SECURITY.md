# 安全架构、隐私承诺与合规声明（Security & Compliance）

**海屿空间**（原名海屿课表，包名 `io.github.rex25415.haiyu.schedule`）是由开源作者 [@rex25415](https://github.com/rex25415) 出于个人学习与技术交流目的开发的**非商业开源工具**（正方教务纯本地学业与课表客户端，内置广东海洋大学三校区公开作息模板），与任何高校官方均无隶属、授权或合作关系。

本项目从第一行代码起即以 **“零中转服务器、零账号采集、零后台爬虫、零商业盈利、100% 本地可审计”** 为最高原则设计，欢迎高校网络信息中心、安全研究者与全体同学随时审计源码与安装包。

---

## 1. 为什么与常见“代登录中转类小程序”本质不同？

| 维度 | 传统中转后端类小程序 | 海屿空间（纯本地开源 App） |
| :--- | :--- | :--- |
| **后端服务器** | 需要自建服务器转发学号/密码/Cookie | **无任何自建后端服务器（Zero Backend）** |
| **账号密码去向** | 经开发者服务器模拟登录 | **完全在系统原生 WebView 内直连学校官方域名，代码不接触、不读取、不存储密码** |
| **数据存储位置** | 存在开发者云数据库 | **100% 仅存储在用户本机应用私有目录，且关闭系统云备份与跨设备迁移** |
| **教务访问行为** | 可能存在高频轮询、自动化抢课/刷课 | **严格只读、仅用户手动触发按需读取本人已登录页面数据，绝无后台定时轮询、抢课、选课或写入操作** |
| **第三方 SDK / 统计** | 常见埋点、广告、推送 SDK | **零广告 SDK、零统计 SDK、零推送 SDK**（仅使用 Google 官方 Jetpack / KotlinX 开源库） |

---

## 2. 技术安全加固与防二次打包篡改清单

1. **全链路严格 HTTPS（零明文、零绕过）**
   - `AndroidManifest.xml` 显式配置 `android:usesCleartextTraffic="false"` 与 `@xml/network_security_config`（全局禁用明文 HTTP，仅信任系统内置权威 CA 证书）；
   - `WebViewClient.onReceivedSslError` 严格执行 `handler.cancel()` 拦截任何证书异常，绝不静默放行中间人连接；
   - WebView 显式禁用 `allowFileAccess`、`allowContentAccess` 及混合内容（`MIXED_CONTENT_NEVER_ALLOW`）。
2. **原生 JS 桥接严格域名白名单**
   - `GdouJsBridge` 对每一次 `@JavascriptInterface` 调用执行严格的 HTTPS 主机名校验（仅放行 `gdou.edu.cn` 及其合法子域名，拒绝 `gdou.edu.cn.evil.com` 等伪造域名与非 HTTPS 来源）。
3. **本地数据隔离与防云端泄露**
   - 配置 `android:allowBackup="false"`、`@xml/data_extraction_rules` 与 `@xml/backup_rules`，阻止 Android 云备份与换机传输导出本地隐私数据；
   - 设置页随时支持「一键退出教务账号并清除 WebView Cookie/存储缓存」。
4. **应用内更新防篡改与运行时签名验真**
   - 更新包仅来源自公开 GitHub Releases（`rex25415/gdou-haiyu-schedule`）；
   - 任何经国内加速镜像下载的安装包**必须通过 SHA-256 完整性校验**（无摘要自动禁用镜像，校验不通过立即丢弃并切换下一源），同时 Android 系统在覆盖安装时强制校验证书签名一致性；
   - `v2.8.0+` 内置运行时签名验真器（`AppSignatureVerifier`）：在「设置 → 隐私安全与来源验真」中实时展示当前安装包的签名证书指纹；如遇第三方二次打包植入广告重签，App 会直接给出显著警示，避免篡改包冒充原作者发布。
5. **应用锁与通知/桌面隐私联动（v3.10.0 起）**
   - 开启应用锁后，四款桌面小组件默认只显示「详情已隐藏」占位，不把课程、教师、教室、考试或 DDL 写入 RemoteViews；可在「设置 → 应用锁与隐私保护 → 桌面小组件跟随应用锁」关闭（关闭后恢复完整详情）。
   - 锁屏通知隐私为 fail-closed：启动未就绪或设置读取异常时按脱敏处理；开启应用锁时，课程 / DDL / 考试 / 每日简报四类本地通知同样只显示通用文案（即使「锁屏通知隐私」开关未开）。
   - 小组件「刷新」按钮只经本应用创建的非导出接收器投递；导出的 AppWidgetProvider 只接管系统 `APPWIDGET_UPDATE`，不再接受任何自定义刷新广播。
   - **以上不改变“教务同步仍仅由用户手动触发、无后台定时轮询”的承诺**：v3.10.0 未引入后台周期同步 / WorkManager，也未新增网络目的地或统计 SDK。

---

## 3. Android 权限透明说明（零多余权限）

本应用仅申请以下 6 项必要权限，**绝不申请**定位、通讯录、短信、电话、相机、麦克风、相册读取或悬浮窗等任何敏感权限：

| 权限 | 用途说明 |
| :--- | :--- |
| `INTERNET` | 直连学校官方教务域名（`*.gdou.edu.cn`）与可选的开源版本检查/下载 |
| `ACCESS_NETWORK_STATE` | 区分 Wi-Fi / 移动网络状态，辅助判断校园网直连与校外通用通道 |
| `POST_NOTIFICATIONS` | 仅当用户主动开启「课前提醒 / 考试与 DDL 提醒 / 每日简报 / 测试通知」时发送本地通知（Android 13+ 需用户明确授权） |
| `RECEIVE_BOOT_COMPLETED` | 手机重启后重新注册用户已开启的本地课前提醒闹钟并刷新桌面组件 |
| `SCHEDULE_EXACT_ALARM` | 保证本地课前提醒按错峰作息准点触发 |
| `REQUEST_INSTALL_PACKAGES` | 仅当用户主动在应用内点击下载新版并确认安装时，调起系统安装器完成覆盖升级 |

> **零权限包可见性声明（`v3.0.0+`）**：`AndroidManifest.xml` 中仅配置了一条面向 Android 11+ 的精确单包 `<queries>` 声明（用于检测用户本机是否仍残留 `v2.7.0` 及以前的旧包名版本，温和引导迁移与前往系统应用页卸载旧图标），**绝不申请 `QUERY_ALL_PACKAGES` 等扫描已装应用列表的敏感权限**。

---

## 4. 全部网络通信目的地清单（按现行源码整理）

本应用所有出站 HTTPS 请求均限定于以下两类公开透明的目的地，**绝不携带任何学号、姓名、设备号（IMEI/OAID/Android ID）或统计标识**：

1. **广东海洋大学官方域名**（**不是只有系统 WebView**：除认证页由系统 WebView 加载外，纯 Kotlin 原生同步引擎、统一认证换票与网络探针也会在应用内直接向下列 `*.gdou.edu.cn` 官方域名发起 HTTPS 请求，不依赖 WebView）：
   - `https://jw.gdou.edu.cn/`（校园网直连教务入口与官方 CAS 登录跳转 `/sso/jziotlogin`；系统 WebView、原生同步引擎与网络探针均会访问；按需只读查询本人课表、成绩与单科平时/期末分项明细、官方培养方案学分进度、考试安排、空教室及站内消息提醒，绝不执行任何写入、选课或代评教操作）
   - `https://webvpn.gdou.edu.cn/`（校外 WebVPN 网关及经其代理的教务页面；统一认证登录、探针与原生引擎换票/同步均会访问；默认校外通道）
   - `https://authserver.gdou.edu.cn/`（学校统一身份认证与多因子认证页面；系统 WebView、探针与原生引擎换票均会访问）
   - `https://wfw.gdou.edu.cn/`（校外兼容通道遗留入口；仅遗留兼容路径使用，自动回退默认关闭；系统 WebView 与原生引擎在显式兼容路径下访问）
   - `https://jwc.gdou.edu.cn/`（教务处公开公告、校历页、教务部/各学院办公联系方式及办事指南/培养方案公开页；仅原生 `HttpURLConnection` 只读抓取，无需登录，不携带任何个人凭据）
   - 校内资讯速达中的其他学校站点链接（如 `www.gdou.edu.cn`、`i.gdou.edu.cn`、`zhhq.gdou.edu.cn`、`lib.gdou.edu.cn`、`gdhydx.fanya.chaoxing.com`）仅交给系统浏览器打开，不在 App 进程内发起请求。
2. **可选的开源版本检查与安装包下载**（可在「设置 → 应用更新」中一键关闭自动检查）：
   - `https://api.github.com/repos/rex25415/gdou-haiyu-schedule/releases/latest`（GitHub Releases 官方公开接口）
   - `https://github.com/rex25415/gdou-haiyu-schedule/...`（GitHub 官方发布源与直链）
   - `https://raw.githubusercontent.com/rex25415/gdou-haiyu-schedule/main/docs/latest.json`（GitHub 托管的公开版本清单）
   - `https://rex25415.github.io/gdou-haiyu-schedule/latest.json`（GitHub Pages 托管的同源静态版本清单，用于国内 5G 免限流检查）
   - `https://gh-proxy.com/`、`https://edgeone.gh-proxy.org/`、`https://gh.ddlc.top/`、`https://ghproxy.net/`（仅用于国内网络加速拉取上述公开静态清单与 Releases APK，**所有镜像下载的 APK 均强制执行 SHA-256 哈希核验**）

---

## 5. 独立审计、开源非商用许可与签名核验方法

1. **开源非商用协议**：本项目采用 [PolyForm Noncommercial License 1.0.0](LICENSE) 并附带 [NOTICE](NOTICE) 声明，允许个人学习、校园公益交流、代码审计与非商业用途免费使用，**严格禁止任何商业使用、付费分发、植入广告或冒充原作者重打包**。
2. **云端 CI 透明度**：任何个人或机构均可查看本仓库的 [GitHub Actions CI 构建记录](https://github.com/rex25415/gdou-haiyu-schedule/actions)，确认源码在纯净开源云环境中自动通过单元测试与 R8 构建。
3. **验证本项目统一发布签名证书指纹**（应完全一致）：
   - 应用包名：`io.github.rex25415.haiyu.schedule`
   - 证书 DN：`CN=HaiyuSchedule, OU=GDOU Community, O=Haiyu, L=Zhanjiang, ST=Guangdong, C=CN`
   - 证书 SHA-256：`9d7c62e6a8b6099970964d7ff8cf6918c82422d2b37985523f40517898ec26ce`
4. 对比每个 GitHub Release 页面及 [latest.json](docs/latest.json) 公布的 APK 文件 SHA-256 哈希值。

---

## 6. 问题反馈与校方友好沟通渠道

如发现任何安全漏洞、合规建议，或学校网络信息中心/相关老师对接口频次、文案表述或任何细节有改进建议，欢迎直接在本仓库提交 [Issue](https://github.com/rex25415/gdou-haiyu-schedule/issues)，维护者将第一时间核实并积极配合调整。
