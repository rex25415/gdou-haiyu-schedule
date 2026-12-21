package io.github.rex25415.haiyu.schedule

import org.junit.Assert.assertFalse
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
            assertTrue("$provider 的自定义刷新广播应走 goAsync", text.contains("WidgetAsyncRunner.launch(goAsync())"))
            assertTrue(
                "$provider 的系统 APPWIDGET_UPDATE（加桌/重启入口）也必须走 goAsync + IO，不能落回主线程 onUpdate",
                text.contains("intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE")
            )
        }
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
        val main = readMain("java/io/github/rex25415/haiyu/schedule/MainActivity.kt")
        assertFalse("MainActivity 不得再直接 getInstance（含 onStart/onStop）", main.contains("AppRepository.getInstance"))
        assertTrue(
            "MainActivity 必须按 bootState 渲染壳/错误壳/Ready 内容",
            main.contains("AppStartup.bootState") && main.contains("is AppBootState.Loading ->") &&
                main.contains("is AppBootState.Failed ->") && main.contains("is AppBootState.Ready ->") &&
                main.contains("HaiyuBootShell(") && main.contains("HaiyuBootErrorShell(")
        )
        assertTrue("onStop 只在 Ready 后 flush", main.contains("AppStartup.readyOrNull()?.flushBlocking(2000L)"))
        assertTrue("onStart 只在 Ready 后 retryPersistNow", main.contains("AppStartup.readyOrNull()?.retryPersistNow()"))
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
    }

    @Test
    fun dailyBackupScanAndContentHashStayOutsideStateLock() {
        val ops = readMain("java/io/github/rex25415/haiyu/schedule/data/RepositoryBackupOps.kt")
        val fnStart = ops.indexOf("fun ensureDailyAutoBackupIfNeeded(")
        assertTrue("找不到 ensureDailyAutoBackupIfNeeded", fnStart >= 0)
        val body = ops.substring(fnStart, minOf(ops.length, fnStart + 3000))
        val scanIdx = body.indexOf("val scan = cachedOrNull ?: withAutoStore { autoBackupStore.scan() }")
        val hashIdx = body.indexOf("val currentHash = autoBackupStore.contentHashOf(current)")
        val hookIdx = body.indexOf("onAfterDailyBackupScan?.invoke()")
        val saveIdx = body.indexOf("autoBackupStore.saveOnScan(")
        assertTrue(
            "scan / 内容哈希必须在加锁提交（saveOnScan）之前，且由测试钩子隔开（$scanIdx,$hashIdx,$hookIdx,$saveIdx）",
            scanIdx in 0 until hashIdx && hashIdx < hookIdx && hookIdx < saveIdx
        )
        assertTrue("锁内必须复核 revision 与当前状态", body.contains("autoBackupRevision != startRevision || currentState() != current"))
        assertTrue("已缓存初始 scan 时不应再扫目录", body.contains("cachedInitialScan?.takeIf { cachedInitialScanRevision == autoBackupRevision }"))
    }
}
