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
}
