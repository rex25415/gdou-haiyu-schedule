package io.github.rex25415.haiyu.schedule

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 纯 JVM 架构护栏（只读源码/清单文本，不依赖 Android 运行时）：
 * 锁住本轮已确认并落地的跨层线程/安全/隐私边界，防止后续重构悄悄回退。
 *
 * 只断言确定成立的项：
 * - 主源码当前不存在 runBlocking / GlobalScope / Thread.sleep / SharedPreferences.commit()；
 * - Manifest 的 allowBackup / cleartext / configChanges / 关键组件 exported；
 * - FileProvider 不再暴露整个 filesDir；
 * - 系统入口（提醒接收器、小组件自定义刷新）通过 goAsync 把重活移出主线程；
 * - 官方资讯抓取保持逐跳校验与字节上限。
 */
class ArchitectureGuardTest {

    private fun mainDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val direct = File(dir, "src/main")
            if (direct.isDirectory) return direct
            val nested = File(dir, "app/src/main")
            if (nested.isDirectory) return nested
            dir = dir.parentFile
        }
        error("无法定位 app/src/main（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun readMain(relative: String): String = File(mainDir(), relative).readText(Charsets.UTF_8)

    /** 截取一个 Kotlin 函数体（按顶格/缩进 `}` 收尾），用于源码结构断言。 */
    private fun functionBody(source: String, declaration: String, indent: String = "    "): String {
        val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
        val start = normalized.indexOf(declaration)
        assertTrue("未找到函数声明：$declaration", start >= 0)
        val end = normalized.indexOf("\n$indent}\n", start)
        assertTrue("未找到函数结束：$declaration", end > start)
        return normalized.substring(start, end + indent.length + 2)
    }

    private fun kotlinSources(): List<File> =
        File(mainDir(), "java").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun assertAbsentFromMain(pattern: String, message: String) {
        val regex = Regex(pattern)
        val hits = kotlinSources()
            .filter { regex.containsMatchIn(it.readText(Charsets.UTF_8)) }
            .map { it.relativeTo(mainDir()).invariantSeparatorsPath }
        assertTrue("$message（命中：$hits）", hits.isEmpty())
    }

    @Test
    fun mainSourcesAvoidRunBlockingGlobalScopeThreadSleepAndSyncCommit() {
        assertAbsentFromMain("""\brunBlocking\s*[({]""", "主源码不允许 runBlocking")
        assertAbsentFromMain("""\bGlobalScope\b""", "主源码不允许 GlobalScope")
        assertAbsentFromMain("""Thread\.sleep\s*\(""", "主源码不允许 Thread.sleep")
        assertAbsentFromMain("""\.commit\s*\(\s*\)""", "主源码不允许同步 SharedPreferences.commit()")
    }

    @Test
    fun manifestKeepsBackupCleartextAndConfigChangeHardening() {
        val manifest = readMain("AndroidManifest.xml")
        assertTrue("allowBackup 必须保持 false", manifest.contains("android:allowBackup=\"false\""))
        assertTrue("usesCleartextTraffic 必须保持 false", manifest.contains("android:usesCleartextTraffic=\"false\""))
        val configChanges = Regex("android:configChanges=\"([^\"]+)\"").find(manifest)?.groupValues?.get(1).orEmpty()
        listOf("uiMode", "density", "fontScale", "locale").forEach { flag ->
            assertTrue(
                "configChanges 应包含 $flag（避免系统深色/字号/语言变化重建 Activity 打断长任务），实际：$configChanges",
                configChanges.split('|').contains(flag)
            )
        }
        assertTrue(
            "ClassReminderReceiver 必须保持 exported=false",
            Regex("<receiver[^>]*ClassReminderReceiver[^>]*android:exported=\"false\"", RegexOption.DOT_MATCHES_ALL)
                .containsMatchIn(manifest)
        )
        assertTrue(
            "FileProvider 必须保持 exported=false",
            Regex("<provider[^>]*FileProvider[^>]*android:exported=\"false\"", RegexOption.DOT_MATCHES_ALL)
                .containsMatchIn(manifest)
        )
    }

    @Test
    fun fileProviderPathsStayNarrowAndExcludeWholeFilesDir() {
        val paths = readMain("res/xml/file_paths.xml")
        assertFalse("file_paths 不应再暴露整个 filesDir（path=\".\"）", paths.contains("path=\".\""))
        assertFalse("file_paths 不应包含 files-path", paths.contains("files-path"))
        assertTrue("导出目录仍应通过 cache-path 暴露", paths.contains("cache-path") && paths.contains("exports/"))
    }

    @Test
    fun networkSecurityConfigStaysHttpsOnly() {
        val xml = readMain("res/xml/network_security_config.xml")
        assertTrue("必须禁止明文流量", xml.contains("cleartextTrafficPermitted=\"false\""))
        assertFalse("不应信任用户 CA", xml.contains("src=\"user\""))
    }

    @Test
    fun systemEntryPointsUseGoAsyncForHeavyWork() {
        val receiver = readMain("java/io/github/rex25415/haiyu/schedule/reminder/ClassReminderReceiver.kt")
        assertTrue("ClassReminderReceiver 应在 onReceive 中 goAsync 后把重活移到 IO", receiver.contains("goAsync()"))
        assertTrue("ClassReminderReceiver 必须在 finally 中 finish PendingResult", receiver.contains("pendingResult.finish()"))
        listOf(
            "TodayScheduleWidgetProvider",
            "CountdownWidgetProvider",
            "NextClassWidgetProvider",
            "CompactSquareWidgetProvider"
        ).forEach { provider ->
            val text = readMain("java/io/github/rex25415/haiyu/schedule/widget/$provider.kt")
            assertTrue("$provider 的系统 APPWIDGET_UPDATE 刷新应走 goAsync", text.contains("WidgetAsyncRunner.launch(goAsync())"))
            assertTrue(
                "$provider 的系统 APPWIDGET_UPDATE（加桌/重启入口）也必须走 goAsync + IO，不能落回主线程 onUpdate",
                text.contains("intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE")
            )
            assertFalse(
                "$provider 的 onReceive 不应再接受自定义 ACTION_REFRESH（任意应用可显式广播触发）",
                text.contains("intent.action == ACTION_REFRESH")
            )
            assertFalse(
                "$provider 不应保留未等待 AppStartup 的 onUpdate 死路径（统一走 onReceive 的 await + goAsync）",
                text.contains("override fun onUpdate")
            )
            assertTrue(
                "$provider 只应有一个 action 判断（只接管受保护的 APPWIDGET_UPDATE）",
                Regex("""intent\.action\s*==""").findAll(text).count() == 1
            )
            listOf(
                "ACTION_WIDGET_REFRESH\"",
                "ACTION_COUNTDOWN_WIDGET_REFRESH",
                "ACTION_NEXT_CLASS_WIDGET_REFRESH",
                "ACTION_COMPACT_SQUARE_WIDGET_REFRESH"
            ).forEach { oldAction ->
                assertFalse("$provider 不应保留旧刷新 action：$oldAction", text.contains(oldAction))
            }
            assertTrue(
                "$provider 的刷新按钮 PendingIntent 应指向非导出 WidgetRefreshReceiver",
                text.contains("WidgetRefreshReceiver::class.java") &&
                    text.contains("WidgetRefreshReceiver.ACTION_REFRESH_ALL_WIDGETS")
            )
        }
        val refresh = readMain("java/io/github/rex25415/haiyu/schedule/widget/WidgetRefreshReceiver.kt")
        assertTrue("WidgetRefreshReceiver 必须走 goAsync + IO", refresh.contains("WidgetAsyncRunner.launch(goAsync())"))
        assertTrue(
            "WidgetRefreshReceiver 只做本地刷新 + 续排下一次上下课/零点刷新",
            refresh.contains("refreshAllWidgets") && refresh.contains("scheduleMidnightWidgetRefresh")
        )
    }

    @Test
    fun widgetProvidersStayExportedForSystemUpdatesOnlyAndRefreshReceiverIsNotExported() {
        val manifest = readMain("AndroidManifest.xml")
        listOf(
            "TodayScheduleWidgetProvider",
            "CountdownWidgetProvider",
            "NextClassWidgetProvider",
            "CompactSquareWidgetProvider"
        ).forEach { name ->
            val block = Regex("""<receiver\s+android:name="\.widget\.$name"[\s\S]*?</receiver>""")
                .find(manifest)?.value.orEmpty()
            assertTrue("$name 的 manifest receiver 块必须存在", block.isNotEmpty())
            assertTrue(
                "$name 必须保持 exported=true 才能收到系统 APPWIDGET_UPDATE（launcher/加桌/重启路径）",
                block.contains("android:exported=\"true\"")
            )
            assertTrue(
                "$name 的 filter 必须保留 APPWIDGET_UPDATE",
                block.contains("android.appwidget.action.APPWIDGET_UPDATE")
            )
            assertTrue(
                "$name 的 filter 只应有 APPWIDGET_UPDATE 一个 action",
                Regex("""<action\s""").findAll(block).count() == 1
            )
            assertFalse(
                "$name 的 filter 不应再声明自定义 action",
                block.contains("io.github.rex25415.haiyu.schedule.ACTION_")
            )
            assertTrue("$name 必须保留 appwidget.provider meta-data", block.contains("android.appwidget.provider"))
        }
        val refreshBlock = Regex("""<receiver\s+android:name="\.widget\.WidgetRefreshReceiver"[\s\S]*?/>""")
            .find(manifest)?.value.orEmpty()
        assertTrue("manifest 必须声明 WidgetRefreshReceiver", refreshBlock.isNotEmpty())
        assertTrue("WidgetRefreshReceiver 必须 exported=false", refreshBlock.contains("android:exported=\"false\""))
        assertFalse("WidgetRefreshReceiver 不应声明 intent-filter", refreshBlock.contains("intent-filter"))
    }

    @Test
    fun widgetsRenderPrivacyPlaceholderWithoutDetailFieldsWhenAppLockFollowed() {
        mapOf(
            "TodayScheduleWidgetProvider" to "widget_today_privacy",
            "CountdownWidgetProvider" to "widget_countdown_privacy",
            "NextClassWidgetProvider" to "widget_next_class_privacy",
            "CompactSquareWidgetProvider" to "widget_compact_square_privacy"
        ).forEach { (provider, privacyLayout) ->
            val text = readMain("java/io/github/rex25415/haiyu/schedule/widget/$provider.kt")
            assertTrue(
                "$provider 必须按 shouldRedactWidgetDetails(settings.appLockEnabled, settings.widgetFollowsAppLock) 分支",
                text.contains("shouldRedactWidgetDetails(settings.appLockEnabled, settings.widgetFollowsAppLock)")
            )
            assertTrue("$provider 必须使用独立占位布局 $privacyLayout", text.contains("R.layout.$privacyLayout"))
            assertTrue(
                "$provider 必须用 buildWidgetPrivacyModel 填充占位文案",
                text.contains("buildWidgetPrivacyModel(WidgetKind.")
            )
            assertTrue(
                "$provider 的占位态点按仍进入 App（由应用锁拦截）",
                text.contains("R.id.privacy_root, launchPi")
            )
            val privacyXml = readMain("res/layout/$privacyLayout.xml")
            listOf("privacy_root", "privacy_title", "privacy_hint", "privacy_badge").forEach { id ->
                assertTrue("$privacyLayout 必须包含 @+id/$id", privacyXml.contains("@+id/$id"))
            }
            // 占位布局里不得存在任何详情字段 id（从结构上杜绝课程/考试/DDL 文本写入）
            listOf(
                "widget_name_", "widget_loc_", "widget_time_",
                "cd_title_", "cd_sub_", "cd_badge_",
                "nc_title", "nc_subtitle",
                "cs_course_name", "cs_location", "cs_time_text"
            ).forEach { detailId ->
                assertFalse("$privacyLayout 不应包含详情字段 id：$detailId", privacyXml.contains(detailId))
            }
        }
    }

    @Test
    fun widgetExamInProgressUsesEndTimeFromPureRenderModels() {
        val models = readMain("java/io/github/rex25415/haiyu/schedule/widget/WidgetRenderModels.kt")
        assertTrue("WidgetRenderModels 必须用结束时间判定考试阶段", models.contains("parseExamEndDateTime"))
        assertTrue("WidgetRenderModels 必须暴露 examPhase", models.contains("internal fun examPhase("))
        val today = readMain("java/io/github/rex25415/haiyu/schedule/widget/TodayScheduleWidgetProvider.kt")
        val countdown = readMain("java/io/github/rex25415/haiyu/schedule/widget/CountdownWidgetProvider.kt")
        assertTrue(
            "Today provider 只做绑定，必须调用 buildTodayWidgetModel(snapshot, now)",
            today.contains("buildTodayWidgetModel(snapshot, now)")
        )
        assertTrue(
            "Countdown provider 只做绑定，必须调用 buildCountdownWidgetModel(snapshot, now)",
            countdown.contains("buildCountdownWidgetModel(snapshot, now)")
        )
        assertFalse("Today provider 不应再内联考试时间解析", today.contains("parseExamStartDateTime"))
        assertFalse("Countdown provider 不应再内联考试时间解析", countdown.contains("parseExamStartDateTime"))
        assertTrue("Today provider 的 now 只应取一次", today.contains("val now = LocalDateTime.now()"))
        assertTrue("Countdown provider 的 now 只应取一次", countdown.contains("val now = LocalDateTime.now()"))
    }

    @Test
    fun campusOfficialFetchValidatesEachRedirectHopAndCapsBody() {
        val text = readMain("java/io/github/rex25415/haiyu/schedule/data/CampusOfficialService.kt")
        assertTrue("抓取必须关闭隐式重定向", text.contains("instanceFollowRedirects = false"))
        assertTrue("重定向目标必须逐跳校验 gdou 域名", text.contains("isTrustedFeedUrl"))
        assertTrue("响应体必须有字节上限", text.contains("MAX_FEED_BYTES") && text.contains("readBodyCapped"))
        assertTrue("并发抓取必须单飞", text.contains("OfficialFeedLoader"))
    }

    @Test
    fun bulkAcademicMutationsAndCookieChecksAreRoutedOffMainThread() {
        val actions = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppActions.kt")
        assertTrue(
            "加载示例/清空应通过 runBulkAcademicOperation 在 IO 执行",
            actions.contains("runBulkAcademicOperation") && actions.contains("withContext(Dispatchers.IO) { block() }")
        )
        val portal = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue("SyncPortalScreen 的票 Cookie 检查必须切到 IO", portal.contains("withContext(Dispatchers.IO)"))
        val runner = readMain("java/io/github/rex25415/haiyu/schedule/widget/WidgetAsyncRunner.kt")
        assertTrue("WidgetAsyncRunner 必须在 finally 中 finish", runner.contains("finally") && runner.contains("pendingResult.finish()"))
    }

    @Test
    fun shareCodeImportCancelsSyncBeforeIoAndBlocksNewSyncUntilItFinishes() {
        val app = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        val start = app.indexOf("fun importShareCode(")
        assertTrue("找不到 importShareCode", start >= 0)
        val body = app.substring(start, minOf(app.length, start + 1800))
        val cancelIdx = body.indexOf("cancelHostSync()")
        val ioIdx = body.indexOf("withContext(Dispatchers.IO) { repo.importScheduleShareCode(raw) }")
        assertTrue("importShareCode 必须在进入 IO 之前调用 cancelHostSync()（IR-01）", cancelIdx in 0 until ioIdx)
        val sync = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSync.kt")
        assertTrue(
            "beginHostSync 必须遵守批量操作占位标记，导入期间不允许启动新同步",
            sync.contains("HaiyuAppActions.bulkAcademicOpInFlight.get()")
        )
    }

    @Test
    fun bootIsAsynchronousOnIoAndNeverExposesEmptySnapshotToMainThread() {
        val manifest = readMain("AndroidManifest.xml")
        assertTrue("manifest 必须注册 HaiyuApplication", manifest.contains("android:name=\".HaiyuApplication\""))
        val application = readMain("java/io/github/rex25415/haiyu/schedule/HaiyuApplication.kt")
        assertTrue("Application.onCreate 只调度 AppStartup.start", application.contains("AppStartup.start("))
        assertFalse(
            "Application.onCreate 不得同步 loadInitialSnapshot/readInfo",
            application.contains("loadInitialSnapshot") || application.contains("readInfo(")
        )
        val repo = readMain("java/io/github/rex25415/haiyu/schedule/data/AppRepository.kt")
        assertFalse("AppRepository 不得再同步调用 loadInitialSnapshot()", repo.contains("loadInitialSnapshot"))
        assertTrue("AppRepository 构造必须接收已加载快照", repo.contains("initialSnapshot: AppDataSnapshot"))
        assertTrue(
            "Ready 前主线程 getInstance 必须抛错（不返回空/默认快照），后台线程等待启动落定",
            repo.contains("Looper.getMainLooper()") && repo.contains("IllegalStateException") && repo.contains("awaitReadyBlocking()")
        )
        val backupOps = readMain("java/io/github/rex25415/haiyu/schedule/data/RepositoryBackupOps.kt")
        assertFalse(
            "安全快照摘要不得在构造期同步 readInfo()",
            backupOps.contains("MutableStateFlow(safetySnapshotStore.readInfo())")
        )
        assertTrue("安全快照摘要经 initialSafetyInfo 传入", backupOps.contains("initialSafetyInfo: SafetySnapshotInfo? = null"))
        val bootLoader = readMain("java/io/github/rex25415/haiyu/schedule/data/AppBootLoader.kt")
        assertTrue(
            "主快照读取/迁移写回与安全摘要读取集中在 AppBootLoader（在 IO 调用）",
            bootLoader.contains("loadInitialSnapshot()") && bootLoader.contains("readInfo()")
        )
        val startup = readMain("java/io/github/rex25415/haiyu/schedule/data/AppStartup.kt")
        assertTrue(startup.contains("Dispatchers.IO"))
        assertTrue(startup.contains("awaitReadyBlocking") && startup.contains("awaitReady("))
        assertTrue("启动失败状态必须存在", startup.contains("AppBootState.Failed"))
        assertTrue(
            "retry 必须换新 settledLatch（P2-1：避免重试窗口内阻塞等待者立即误判失败）",
            startup.contains("val latch = CountDownLatch(1)") && startup.contains("settledLatch = latch")
        )
        val main = readMain("java/io/github/rex25415/haiyu/schedule/MainActivity.kt")
        assertFalse("MainActivity 不得再直接 getInstance（含 onStart/onStop）", main.contains("AppRepository.getInstance"))
        assertTrue(
            "MainActivity 必须按 bootState 渲染壳/错误壳/Ready 内容",
            main.contains("AppStartup.bootState") && main.contains("is AppBootState.Loading ->") &&
                main.contains("is AppBootState.Failed ->") && main.contains("is AppBootState.Ready ->") &&
                main.contains("HaiyuBootShell(") && main.contains("HaiyuBootErrorShell(")
        )
        // R13 K-10 / CA-04：onStop 仍只在 Ready 后 flush；waitForRetry=false 首次失败立即返回，
        // 700ms 上限覆盖繁忙闪存正常单次 fsync 且远低于 ANR 阈值。
        assertTrue(
            "onStop 只在 Ready 后 flush（且不阻塞主线程等待退避重试）",
            main.contains("AppStartup.readyOrNull()?.flushBlocking(700L, waitForRetry = false)")
        )
        assertTrue("onStart 只在 Ready 后 retryPersistNow", main.contains("AppStartup.readyOrNull()?.retryPersistNow()"))
        val permStart = main.indexOf("private val notificationPermissionLauncher")
        val permEnd = main.indexOf("override fun onCreate", permStart)
        assertTrue("找不到 notificationPermissionLauncher", permStart >= 0 && permEnd > permStart)
        val permBlock = main.substring(permStart, permEnd)
        assertTrue(
            "P1-1 / D12-3 / CA-05：权限结果回调不直接读仓库，而是挂起并持久化至 savedInstanceState，等 Ready 且解锁后由 HaiyuApp 消费重排",
            !permBlock.contains("AppRepository.getInstance") &&
                permBlock.contains("pendingNotificationPermissionOutcome =") &&
                main.contains("pending_notif_outcome_action")
        )
        // 锁屏遮罩主题：HaiyuTheme 必须在 MainActivity gate 里包住 AppLockGuard（此前遮罩用 M3 默认浅底/紫）。
        val readyStart = main.indexOf("private fun HaiyuReadyContent(")
        assertTrue("找不到 HaiyuReadyContent", readyStart >= 0)
        val readyBody = main.substring(readyStart)
        val themeIdx = readyBody.indexOf("HaiyuTheme(")
        val guardIdx = readyBody.indexOf("AppLockGuard(")
        assertTrue("HaiyuTheme 必须是 AppLockGuard 的外层（theme=$themeIdx guard=$guardIdx）", themeIdx in 0 until guardIdx)
        // 壳阶段不得出现任何数据读取/AppLockGuard/HaiyuApp 组合。
        val loadingBranch = main.substring(main.indexOf("is AppBootState.Loading ->"), main.indexOf("is AppBootState.Failed ->"))
        assertFalse("Loading 分支只能画壳", loadingBranch.contains("AppLockGuard") || loadingBranch.contains("HaiyuApp("))
    }

    @Test
    fun coldStartWindowUsesEditorialPaperColorsAndSplashBackground() {
        val themes = readMain("res/values/themes.xml")
        val themesV28 = readMain("res/values-v28/themes.xml")
        val themesV31 = readMain("res/values-v31/themes.xml")
        assertTrue(themes.contains("android:windowBackground\">@color/haiyu_window_bg"))
        assertTrue("v28 样式覆盖同一主题，也必须带 windowBackground", themesV28.contains("android:windowBackground\">@color/haiyu_window_bg"))
        assertTrue(themesV31.contains("android:windowBackground\">@color/haiyu_window_bg"))
        assertTrue(themesV31.contains("android:windowSplashScreenBackground\">@color/haiyu_window_bg"))
        assertTrue(readMain("res/values/colors.xml").contains("name=\"haiyu_window_bg\">#F4EFE4"))
        assertTrue(readMain("res/values-night/colors.xml").contains("name=\"haiyu_window_bg\">#0B1714"))
    }

    @Test
    fun notificationPrivacyIsFailClosedCoversAppLockAndReceiverAwaitsBoot() {
        val scheduler = readMain("java/io/github/rex25415/haiyu/schedule/reminder/ClassReminderScheduler.kt")
        val privacyStart = scheduler.indexOf("private fun isLockScreenPrivacyEnabled(")
        assertTrue("找不到 isLockScreenPrivacyEnabled", privacyStart >= 0)
        val body = scheduler.substring(privacyStart, minOf(scheduler.length, privacyStart + 900))
        assertTrue("启动未就绪必须先脱敏", body.contains("AppStartup.readyOrNull() ?: return true"))
        assertTrue("应用锁开启时同样脱敏", body.contains("appLockEnabled = settings.appLockEnabled"))
        assertTrue(
            "读取异常必须 fail-closed 返回 true",
            Regex("""catch \(_: Throwable\) \{\s+true\s+\}""").containsMatchIn(body)
        )
        assertFalse("隐私函数不得再有任何 return false", body.contains("return false"))
        val helpers = readMain("java/io/github/rex25415/haiyu/schedule/reminder/ReminderPrivacyHelpers.kt")
        assertTrue(
            "纯函数策略：未知/锁屏隐私/应用锁任一成立即脱敏",
            helpers.contains("shouldRedactLockScreenNotification") &&
                helpers.contains("!settingsKnown || lockScreenPrivacy || appLockEnabled")
        )
        val receiver = readMain("java/io/github/rex25415/haiyu/schedule/reminder/ClassReminderReceiver.kt")
        assertTrue("接收器读仓库前必须在 IO 协程 awaitReady", receiver.contains("AppStartup.awaitReady(appContext"))
        assertTrue(
            "P1-2：提醒接收器超时必须延迟重投而不是直接 return 丢已消费闹钟",
            receiver.contains("BootRetryPolicy.RECEIVER_WAIT_MS") &&
                receiver.contains("BootRetryPolicy.shouldRetry(retryCount)") &&
                receiver.contains("scheduleBootRetry(appContext, retryTemplate")
        )
    }

    @Test
    fun dailyBackupScanAndContentHashStayOutsideStateLock() {
        val ops = readMain("java/io/github/rex25415/haiyu/schedule/data/RepositoryBackupOps.kt")
        val fnStart = ops.indexOf("fun ensureDailyAutoBackupIfNeeded(")
        assertTrue("找不到 ensureDailyAutoBackupIfNeeded", fnStart >= 0)
        val body = ops.substring(fnStart, minOf(ops.length, fnStart + 3000))
        val scanIdx = body.indexOf("val scan = cachedOrNull ?: withAutoStore {")
        val callScanIdx = body.indexOf("autoBackupStore.scan()")
        val hashIdx = body.indexOf("val currentHash = autoBackupStore.contentHashOf(current)")
        val hookIdx = body.indexOf("onAfterDailyBackupScan?.invoke()")
        val saveIdx = body.indexOf("autoBackupStore.saveOnScan(")
        assertTrue(
            "scan / 内容哈希必须在加锁提交（saveOnScan）之前，且由测试钩子隔开（$scanIdx,$callScanIdx,$hashIdx,$hookIdx,$saveIdx）",
            scanIdx in 0 until callScanIdx && callScanIdx < hashIdx && hashIdx < hookIdx && hookIdx < saveIdx
        )
        assertTrue("每日自动备份应具备 single-flight 保护", body.contains("dailyBackupInFlight.compareAndSet(false, true)"))
        assertTrue("锁内必须复核 revision 与当前状态", body.contains("autoBackupRevision != startRevision || currentState() != current"))
        assertTrue("已缓存初始 scan 时不应再扫目录", body.contains("cachedInitialScan?.takeIf { cachedInitialScanRevision == autoBackupRevision }"))
    }

    @Test
    fun levelExamAuthorityFlagFlowsFromEngineThroughActionsAndDomScrapeStaysConservative() {
        // 1) 引擎 4 处成绩成功返回都必须带出 lv.authoritative（不再丢弃标志）。
        val engine = readMain("java/io/github/rex25415/haiyu/schedule/sync/GdouNativeSyncEngine.kt")
        val resultCtors = Regex("""SyncedGradesNativeResult\([^)]*\)""").findAll(engine).toList()
        assertTrue(
            "引擎 4 处 SyncedGradesNativeResult 成功返回都应透传 levelExamsAuthoritative，实际 ${resultCtors.size} 处：${resultCtors.map { it.value }}",
            resultCtors.size == 4 && resultCtors.all { it.value.contains(".authoritative") }
        )

        // 2) HaiyuAppActions.replaceSyncedGrades 必须接受并转发权威标志到仓库三参重载。
        val actions = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppActions.kt")
        val fnStart = actions.indexOf("fun replaceSyncedGrades(")
        assertTrue("找不到 HaiyuAppActions.replaceSyncedGrades", fnStart >= 0)
        val body = actions.substring(fnStart, minOf(actions.length, fnStart + 900))
        assertTrue(
            "HaiyuAppActions.replaceSyncedGrades 必须接收 levelExamsAuthoritative: Boolean = false",
            body.contains("levelExamsAuthoritative: Boolean = false")
        )
        assertTrue(
            "HaiyuAppActions 必须调用仓库三参重载 repo.replaceSyncedGrades(grades, levelExams, levelExamsAuthoritative)",
            body.contains("repo.replaceSyncedGrades(grades, levelExams, levelExamsAuthoritative)")
        )
        assertFalse(
            "HaiyuAppActions 不得再以两参重载写成绩（会固定 false 丢标志）",
            Regex("""repo\.replaceSyncedGrades\(\s*grades\s*,\s*levelExams\s*\)""").containsMatchIn(body)
        )

        // 3) SyncPortalScreen 两处成绩回调（单模块成绩 / 全量学期选择）都透传引擎标志。
        val portal = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue(
            "SyncPortalScreen.onGradesSynced 参数类型必须扩为三参（含 Boolean 权威标志）",
            portal.contains("onGradesSynced: (List<GradeItem>, List<LevelExamItem>, Boolean) -> String?,")
        )
        assertTrue(
            "单模块成绩同步回调必须透传 gOk.data.levelExamsAuthoritative",
            portal.contains("gOk.data.levelExamsAuthoritative")
        )
        assertTrue(
            "全量同步成绩回调必须透传 g.levelExamsAuthoritative",
            portal.contains("g.levelExamsAuthoritative")
        )
        assertFalse(
            "SyncPortalScreen 不得再以两参调用 onGradesSynced",
            Regex("""onGradesSynced\(\s*g(?:Ok\.data)?\.grades\s*,\s*g(?:Ok\.data)?\.levelExams\s*\)""").containsMatchIn(portal)
        )

        // 4) HaiyuApp 根接线：三参 lambda 透传；DOM 网页抓取固定 false（只抓到成绩表不代表等级考为空）。
        val app = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        assertTrue(
            "HaiyuApp.onGradesSynced lambda 必须接三参并透传引擎标志",
            app.contains("onGradesSynced = { grades, levelExams, levelExamsAuthoritative ->") &&
                app.contains("ui.replaceSyncedGrades(grades, levelExams, levelExamsAuthoritative)")
        )
        assertTrue(
            "DOM onGradesScraped 必须固定传 levelExamsAuthoritative = false",
            app.contains("ui.replaceSyncedGrades(grades, levels, levelExamsAuthoritative = false)")
        )
        assertFalse(
            "HaiyuApp 不得再以两参调用 ui.replaceSyncedGrades",
            Regex("""ui\.replaceSyncedGrades\(\s*grades\s*,\s*(?:levels|levelExams)\s*\)""").containsMatchIn(app)
        )
    }

    @Test
    fun dailyAutoBackupRunsOnColdStartAndOnFirstResumeAfterLocalMidnight() {
        val app = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        // D4：冷启首次组合仍由 LaunchedEffect(Unit) 负责一次检查，并先把节流日键置为当天。
        assertTrue(
            "冷启 LaunchedEffect(Unit) 必须先登记本地日键并执行每日备份检查",
            Regex(
                """LaunchedEffect\(Unit\)\s*\{\s*dailyBackupCheckedDay = autoBackupLocalDayKey\(\)\s*runDailyAutoBackupCheck\(\)\s*\}"""
            ).containsMatchIn(app)
        )
        assertEquals(
            "repo.ensureDailyAutoBackupIfNeeded() 只应有一个调用点（经 IO 助手统一 try/catch）",
            1,
            Regex("""repo\.ensureDailyAutoBackupIfNeeded\(\)""").findAll(app).count()
        )
        val helper = functionBody(app, "suspend fun runDailyAutoBackupCheck()")
        assertTrue("每日备份检查必须在 IO 线程执行", helper.contains("withContext(Dispatchers.IO)"))
        assertTrue(
            "每日备份检查失败必须静默（repo 内记录日志，不打断前台）",
            Regex("""try\s*\{\s*repo\.ensureDailyAutoBackupIfNeeded\(\)\s*\}\s*catch\s*\(_: Exception\)""").containsMatchIn(helper)
        )
        // D4：ON_RESUME 观察者按「本地日」节流；同日多次 resume 不重复扫描，跨午夜后的首次 resume 补查一次。
        val resumeStart = app.indexOf("Lifecycle.Event.ON_RESUME")
        assertTrue("找不到 ON_RESUME 观察者", resumeStart >= 0)
        val resumeBlock = app.substring(resumeStart, minOf(app.length, resumeStart + 1400))
        assertTrue("ON_RESUME 必须读取当前本地日键", resumeBlock.contains("val todayKey = autoBackupLocalDayKey()"))
        assertTrue(
            "ON_RESUME 必须用纯函数 shouldCheckDailyBackupOnResume 按本地日节流",
            resumeBlock.contains("if (shouldCheckDailyBackupOnResume(dailyBackupCheckedDay, todayKey))")
        )
        assertTrue("触发前必须登记今日已检查，同日重复 resume 不再触发", resumeBlock.contains("dailyBackupCheckedDay = todayKey"))
        assertTrue("跨日首次 resume 必须触发一次每日备份检查", resumeBlock.contains("scope.launch { runDailyAutoBackupCheck() }"))
        assertFalse(
            "ON_RESUME 观察者不得绕过本地日节流直接调用 ensureDailyAutoBackupIfNeeded",
            resumeBlock.contains("repo.ensureDailyAutoBackupIfNeeded()")
        )
        // 不引入后台轮询/新调度器：仍只有前台生命周期回调与首次组合触发。
        assertFalse("不得新增 WorkManager/后台轮询触发每日备份", app.contains("WorkManager") || app.contains("PeriodicWorkRequest"))
    }

    @Test
    fun backupRestoreUndoAndTimetableRestoreShareSingleFlightGate() {
        val app = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        val actions = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppActions.kt")
        val restoreFunctions = listOf(
            "applyFullBackupRestore",
            "applyUndoSafetySnapshot",
            "applyRestoreAutoBackup"
        )
        restoreFunctions.forEach { name ->
            val body = functionBody(app, "fun $name(")
            val gateIdx = body.indexOf("launchBulkAcademicOp(")
            val cancelIdx = body.indexOf("cancelHostSync = { cancelHostSync() }")
            val ioIdx = body.indexOf("withContext(Dispatchers.IO)")
            assertTrue("$name 必须通过 launchBulkAcademicOp 占用单飞闸门（D5）", gateIdx >= 0)
            assertTrue("$name 必须在闸门 helper 调用中传入 cancelHostSync()", cancelIdx > gateIdx)
            assertTrue("$name 的 IO 重活必须位于占闸后的协程块内", ioIdx > gateIdx)
            assertFalse("$name 不得绕过闸门直接 scope.launch", body.contains("scope.launch"))
            assertTrue(
                "$name 占闸失败（已有批量操作/恢复在途）时必须 toast 提示稍候并 return",
                Regex(
                    """if \(!started\) \{\s*showToast\(BULK_ACADEMIC_OP_BUSY_TOAST\)\s*return\s*\}"""
                ).containsMatchIn(body)
            )
        }

        // 公共 helper：CAS 占闸 → cancelHostSync → UNDISPATCHED 启动 → finally 释放（含同步抛出兜底）。
        val helper = functionBody(actions, "internal fun launchBulkAcademicOp(", indent = "")
        val casIdx = helper.indexOf("HaiyuAppActions.bulkAcademicOpInFlight.compareAndSet(false, true)")
        val cancelIdx = helper.indexOf("cancelHostSync()")
        val launchIdx = helper.indexOf("scope.launch(start = CoroutineStart.UNDISPATCHED)")
        assertTrue(
            "helper 必须先 CAS 占闸，失败直接返回 false（不取消同步、不启动协程）",
            helper.contains("if (!HaiyuAppActions.bulkAcademicOpInFlight.compareAndSet(false, true)) return false")
        )
        assertTrue("helper 必须先占闸、再 cancelHostSync()、最后启动协程", casIdx in 0 until cancelIdx && cancelIdx < launchIdx)
        assertTrue("helper 必须用 CoroutineStart.UNDISPATCHED 启动，作用域已取消也能建立 finally", launchIdx >= 0)
        assertTrue(
            "helper 必须在 finally 中释放 bulkAcademicOpInFlight（覆盖正常/异常/取消）",
            Regex("""finally\s*\{\s*HaiyuAppActions\.bulkAcademicOpInFlight\.set\(false\)\s*\}""").containsMatchIn(helper)
        )
        assertTrue(
            "helper 必须在 launch 同步抛出时兜底释放闸门后重抛",
            Regex("""catch \(t: Throwable\) \{\s*HaiyuAppActions\.bulkAcademicOpInFlight\.set\(false\)\s*throw t\s*\}""")
                .containsMatchIn(helper)
        )
        // 既有批量动作（加载示例/清空）与分享码导入复用同一 helper，行为保持：失败静默返回。
        val bulkBody = functionBody(actions, "private fun runBulkAcademicOperation(")
        assertTrue(
            "runBulkAcademicOperation 必须复用 launchBulkAcademicOp",
            bulkBody.contains("launchBulkAcademicOp(scope = scope, cancelHostSync = cancelHostSync)")
        )
        val importBody = functionBody(app, "fun importShareCode(")
        assertTrue(
            "importShareCode 必须复用同一单飞闸门 helper",
            importBody.contains("launchBulkAcademicOp(scope = scope, cancelHostSync = { cancelHostSync() })")
        )
        assertTrue(
            "importShareCode 保持占用失败静默返回（不弹 busy toast）",
            !importBody.contains("BULK_ACADEMIC_OP_BUSY_TOAST")
        )
        assertFalse("importShareCode 不再手写 scope.launch", importBody.contains("scope.launch"))
        assertTrue(
            "importShareCode 必须先 cancelHostSync 再进入导入 IO",
            importBody.indexOf("cancelHostSync") in 1 until importBody.indexOf("withContext(Dispatchers.IO) { repo.importScheduleShareCode(raw) }")
        )
        // beginHostSync 的拒绝条件必须仍是同一进程级标记。
        val sync = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSync.kt")
        assertTrue(
            "beginHostSync 必须在 bulkAcademicOpInFlight 占用时拒绝新同步",
            sync.contains("if (HaiyuAppActions.bulkAcademicOpInFlight.get()) return null")
        )
    }

    @Test
    fun backupImportReadAndValidationShareOneUtf8ByteLimitAndMessage() {
        val app = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        val validation = readMain("java/io/github/rex25415/haiyu/schedule/data/ImportValidation.kt")
        // S2：读取端统一走 data 层 helper，不再自行硬编码 5MB。
        assertTrue(
            "importFullBackupUri 必须通过 readBackupText(stream) 读取备份",
            app.contains("input.use { stream ->") && app.contains("readBackupText(stream)")
        )
        assertFalse(
            "读取端不得再硬编码 5MB 上限/文案",
            app.contains("5 * 1024 * 1024") || app.contains("超过 5MB")
        )
        // 单一上限常量（UTF-8 字节），读取端与校验层共用。
        assertTrue(
            "必须存在统一的 UTF-8 字节上限常量",
            validation.contains("internal const val IMPORT_MAX_BACKUP_JSON_BYTES = 8L * 1024 * 1024")
        )
        val readBody = functionBody(validation, "internal fun readBackupText(", indent = "")
        assertTrue("readBackupText 默认明文上限必须引用统一常量", readBody.contains("plainBytesLimit: Long = IMPORT_MAX_BACKUP_JSON_BYTES"))
        assertTrue("readBackupText 超限必须使用统一错误文案 helper", readBody.contains("backupImportTooLargeMessage(plainBytesLimit)"))
        assertTrue("readBackupText 必须按最坏加密信封推导读取硬上限", readBody.contains("backupImportReadLimitBytes(plainBytesLimit)"))
        val decodeBody = functionBody(validation, "internal fun decodeAndNormalizeFullBackupJson(", indent = "")
        assertTrue(
            "校验层必须按 UTF-8 字节数与同一上限判定",
            decodeBody.contains("utf8ByteLength(rawJson) > IMPORT_MAX_BACKUP_JSON_BYTES")
        )
        assertTrue("校验层超限必须使用同一错误文案 helper", decodeBody.contains("importFailure(backupImportTooLargeMessage())"))
        assertFalse(
            "校验层不得再按 UTF-16 字符数截断或保留旧 CHARS 常量",
            validation.contains("IMPORT_MAX_BACKUP_JSON_CHARS") || decodeBody.contains("rawJson.length >")
        )
        // 加密信封上限由明文上限 + GCM tag + Base64 4/3 膨胀 + 固定信封开销推导。
        val envelopeBody = functionBody(validation, "internal fun maxEncryptedBackupEnvelopeBytes(", indent = "")
        assertTrue(
            "加密信封上限必须计入 GCM tag 余量与固定开销",
            envelopeBody.contains("ENCRYPTED_BACKUP_TAG_BITS / 8") && envelopeBody.contains("ENCRYPTED_BACKUP_ENVELOPE_OVERHEAD_BYTES")
        )
        assertTrue("必须存在统一的超限文案 helper", validation.contains("internal fun backupImportTooLargeMessage("))
    }
}
