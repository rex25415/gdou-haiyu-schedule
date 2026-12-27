# 参与贡献指南（CONTRIBUTING）

感谢你关注并愿意改进 **海屿空间**！本项目是面向广东海洋大学同学维护的纯本地、零广告、非商用开源安卓应用。

## 提交 Issue 之前

1. **严禁提交任何个人隐私数据**：请勿在 Issue、截图或 PR 中包含学号、姓名、教务密码、Cookie、`JSESSIONID` 或未打码的个人课表 / 成绩截图。
2. 遇到异常时，可使用 App 内「设置 → 应用更新、分享与开源合规 → 反馈与诊断 → 复制纯脱敏环境信息」粘贴到 [Bug 反馈模板](.github/ISSUE_TEMPLATE/bug_report.yml)。
3. 提功能建议时，请使用 [功能建议模板](.github/ISSUE_TEMPLATE/feature_request.yml) 描述真实校园场景。

## 项目红线（PR 必读）

- **纯本地、零后端、零广告**：不引入广告、统计、埋点或第三方账号上报 SDK；不新增自建服务器依赖。
- **账号零留存**：教务登录仅在系统原生 WebView 内直连 `*.gdou.edu.cn`，不读取、存储或上传学号与密码。
- **仅用户手动触发**：不加入后台定时轮询爬虫、自动选课或抢课功能（详见 [SECURITY.md](SECURITY.md)）。
- **工具链约定**：当前锁定 `compileSdk 36` / `targetSdk 36` / `minSdk 26` / JDK 17 / AGP 8.x / Kotlin 2.0.x。

## 本地开发与验证

```bash
# 运行全部 JVM 单元测试
./gradlew testDebugUnitTest

# 运行 Android Lint 静态检查
./gradlew lintDebug

# 构建 Debug 安装包
./gradlew assembleDebug
```

## 提交 Pull Request

1. 从最新 `main` 分支切出特性或修复分支（如 `fix/xxx`、`feat/xxx`），保持改动聚焦、最小化。
2. 为核心逻辑修复或新功能补充对应的单元测试；UI 改动请说明是否在手机竖屏（含浅色 / 深色模式或 `1.3×` 大字体）下核对过显示效果。
3. 确认未提交 `keystore.properties`、`*.jks`、抓包文件或本机私有路径。
4. 按仓库 PR 模板勾选自检项，并确保 GitHub Actions `Android CI` 通过。

## 许可协议

向本仓库提交贡献即表示你同意你的贡献遵循项目根目录的 [PolyForm Noncommercial License 1.0.0](LICENSE) 与 [NOTICE](NOTICE)。
