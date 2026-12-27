package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.PERSIST_FAILURE_MESSAGE
import io.github.rex25415.haiyu.schedule.data.PersistQueue
import io.github.rex25415.haiyu.schedule.data.PreparedFullBackup
import io.github.rex25415.haiyu.schedule.data.applySyncedExamsSnapshot
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.ui.AppShortcut
import io.github.rex25415.haiyu.schedule.ui.PendingBackupRestore
import io.github.rex25415.haiyu.schedule.ui.computeWallpaperSampleSize
import io.github.rex25415.haiyu.schedule.widget.countdownLaunchRequestCode
import io.github.rex25415.haiyu.schedule.widget.resolveCountdownLaunchShortcut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 第 13 轮 Wave 2 `pod-kernel-shell` 回归测试：
 * - 行为测试：通知权限枚举分发（K-03）、PersistQueue `waitForRetry = false`（K-10）、
 *   壁纸降采样率（K-11）、AppShortcut 新旧路由与倒计时深链策略（P-08）、
 *   PendingBackupRestore 持 PreparedFullBackup（B-03/R6）、考试置顶精确继承（B-14.7）。
 * - 源码/资源 tripwire（已逐项标注）：Android API/XML/Compose 布局约束。
 */
class Round13KernelShellTest {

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

    // ---------------- K-03 / P-04: 通知权限可恢复动作分发 ----------------

    @Test
    fun notificationPermissionActionRoundTripsAndRejectsUnknown() {
        NotificationPermissionAction.entries.forEach { action ->
            assertEquals(action, NotificationPermissionAction.fromName(action.name))
        }
        assertNull(NotificationPermissionAction.fromName(null))
        assertNull(NotificationPermissionAction.fromName(""))
        assertNull(NotificationPermissionAction.fromName("UNKNOWN_ACTION"))
    }

    @Test
    fun notificationPermissionDispatchCoversAllActionsGrantedAndDenied() {
        val remOn = resolveNotificationPermissionDispatch(NotificationPermissionAction.ENABLE_REMINDER, true)
        assertEquals(true, remOn.updateReminderEnabled)
        assertNull(remOn.updateDailyBriefingEnabled)
        assertTrue(remOn.rescheduleReminders)
        assertFalse(remOn.sendTestNotification)
        assertTrue(remOn.toastMessage.contains("已开启课前与考前精准提醒"))

        val remOff = resolveNotificationPermissionDispatch(NotificationPermissionAction.ENABLE_REMINDER, false)
        assertEquals(false, remOff.updateReminderEnabled)
        assertTrue(remOff.rescheduleReminders)
        assertTrue(remOff.toastMessage.contains("未授予通知权限"))

        val briefOn = resolveNotificationPermissionDispatch(NotificationPermissionAction.ENABLE_DAILY_BRIEFING, true)
        assertEquals(true, briefOn.updateDailyBriefingEnabled)
        assertNull(briefOn.updateReminderEnabled)
        assertTrue(briefOn.refreshEffects)
        assertTrue(briefOn.toastMessage.contains("已开启每日课程简报"))

        val briefOff = resolveNotificationPermissionDispatch(NotificationPermissionAction.ENABLE_DAILY_BRIEFING, false)
        assertEquals(false, briefOff.updateDailyBriefingEnabled)
        assertTrue(briefOff.refreshEffects)
        assertTrue(briefOff.toastMessage.contains("未授予通知权限"))

        val testOn = resolveNotificationPermissionDispatch(NotificationPermissionAction.SEND_TEST, true)
        assertNull(testOn.updateReminderEnabled)
        assertNull(testOn.updateDailyBriefingEnabled)
        assertTrue(testOn.sendTestNotification)
        assertTrue(testOn.toastMessage.contains("已发送测试通知"))

        val testOff = resolveNotificationPermissionDispatch(NotificationPermissionAction.SEND_TEST, false)
        assertFalse(testOff.sendTestNotification)
        assertTrue(testOff.toastMessage.contains("未授予通知权限"))
    }

    // ---------------- K-10: PersistQueue.flushBlocking(waitForRetry = false) ----------------

    @Test
    fun flushBlockingWithoutWaitForRetryReturnsImmediatelyOnFirstFailureAndKeepsPending() {
        val executor = Executors.newSingleThreadExecutor()
        val sleeperEntered = CountDownLatch(1)
        val releaseSleeper = CountDownLatch(1)
        val attempts = AtomicInteger(0)
        val queue = PersistQueue(
            executor = executor,
            persist = {
                attempts.incrementAndGet()
                false
            },
            retryDelaysMs = listOf(5_000L),
            sleeper = {
                sleeperEntered.countDown()
                releaseSleeper.await(5, TimeUnit.SECONDS)
            }
        )
        try {
            val snap = AppDataSnapshot()
            queue.enqueue(snap)
            assertTrue("后台应已尝试首写并进入退避窗口", sleeperEntered.await(2, TimeUnit.SECONDS))

            val startNs = System.nanoTime()
            val flushed = queue.flushBlocking(timeoutMs = 2_000L, waitForRetry = false)
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)

            assertFalse(flushed)
            assertTrue("waitForRetry=false 不应等待退避睡眠（实际 ${elapsedMs}ms）", elapsedMs < 500L)
            assertTrue(queue.hasPendingSnapshot())
            assertEquals(PERSIST_FAILURE_MESSAGE, queue.currentErrorOrNull())
            assertEquals(1, attempts.get())
        } finally {
            releaseSleeper.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun flushBlockingWithWaitForRetryTrueStillWaitsForBackoffSuccess() {
        val executor = Executors.newSingleThreadExecutor()
        val attempts = AtomicInteger(0)
        val queue = PersistQueue(
            executor = executor,
            persist = { attempts.incrementAndGet() >= 2 },
            retryDelaysMs = listOf(20L),
            sleeper = { ms -> Thread.sleep(ms) }
        )
        try {
            queue.enqueue(AppDataSnapshot())
            assertTrue(queue.flushBlocking(timeoutMs = 2_000L, waitForRetry = true))
            assertFalse(queue.hasPendingSnapshot())
            assertNull(queue.currentErrorOrNull())
            assertEquals(2, attempts.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun flushBlockingClearsErrorBeforeReturningTrueAcrossRepeatedBackoffRecoveries() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            repeat(50) {
                val attempts = AtomicInteger(0)
                val queue = PersistQueue(
                    executor = executor,
                    persist = { attempts.incrementAndGet() >= 2 },
                    retryDelaysMs = listOf(1L),
                    sleeper = { ms -> Thread.sleep(ms) }
                )
                queue.enqueue(AppDataSnapshot())
                assertTrue(queue.flushBlocking(timeoutMs = 2_000L, waitForRetry = true))
                assertFalse(queue.hasPendingSnapshot())
                assertNull("flushBlocking 返回 true 时必须已清空错误状态（第 $it 轮）", queue.currentErrorOrNull())
                assertEquals(2, attempts.get())
            }
        } finally {
            executor.shutdownNow()
        }
    }

    // ---------------- K-11: 壁纸降采样率 ----------------

    @Test
    fun computeWallpaperSampleSizeUsesPowerOfTwoAndGuardsInvalidSizes() {
        assertEquals(1, computeWallpaperSampleSize(1080, 1440, maxDim = 1440))
        assertEquals(2, computeWallpaperSampleSize(2880, 1920, maxDim = 1440))
        assertEquals(4, computeWallpaperSampleSize(4000, 5600, maxDim = 1440))
        assertEquals(8, computeWallpaperSampleSize(4000, 6000, maxDim = 1440))
        assertEquals(1, computeWallpaperSampleSize(0, 0, maxDim = 1440))
        assertEquals(1, computeWallpaperSampleSize(-100, 2000, maxDim = 1440))
    }

    // ---------------- P-08 / P-11: 深链与倒计时目标策略 ----------------

    @Test
    fun appShortcutRoundTripsAllOldAndNewKeys() {
        assertEquals(7, AppShortcut.entries.size)
        AppShortcut.entries.forEach { shortcut ->
            assertEquals(shortcut, AppShortcut.fromIntentKey(shortcut.intentKey))
            assertEquals(shortcut, AppShortcut.fromIntentKey("  ${shortcut.intentKey.uppercase()}  "))
        }
        assertEquals(AppShortcut.OPEN_AGENDA, AppShortcut.fromIntentKey("agenda"))
        assertEquals(AppShortcut.OPEN_DDL_LIST, AppShortcut.fromIntentKey("ddl_list"))
        assertEquals(AppShortcut.OPEN_EXAMS, AppShortcut.fromIntentKey("exams"))
        assertEquals(AppShortcut.OPEN_TODAY_SCHEDULE, AppShortcut.fromIntentKey("schedule_today"))
        assertNull(AppShortcut.fromIntentKey("unknown"))
    }

    @Test
    fun countdownWidgetDeepLinkDistinguishesDdlAndExamsWithoutRequestCodeCollision() {
        assertEquals(AppShortcut.OPEN_DDL_LIST, resolveCountdownLaunchShortcut("DDL｜实验报告"))
        assertEquals(AppShortcut.OPEN_EXAMS, resolveCountdownLaunchShortcut("考试｜高数"))
        assertEquals(AppShortcut.OPEN_EXAMS, resolveCountdownLaunchShortcut("置顶｜英语"))
        assertEquals(AppShortcut.OPEN_EXAMS, resolveCountdownLaunchShortcut("倒数｜寒假"))
        assertEquals(AppShortcut.OPEN_EXAMS, resolveCountdownLaunchShortcut(null))

        val examsCode = countdownLaunchRequestCode(AppShortcut.OPEN_EXAMS)
        val ddlCode = countdownLaunchRequestCode(AppShortcut.OPEN_DDL_LIST)
        assertTrue(examsCode != ddlCode)
        assertTrue(examsCode != 11 && ddlCode != 11) // 避开 refresh requestCode 11
        assertTrue(examsCode != 13 && ddlCode != 13) // 避开 privacy requestCode 13
    }

    // ---------------- B-03 (R6): PendingBackupRestore 持 PreparedFullBackup ----------------

    @Test
    fun pendingBackupRestoreDelegatesSummaryToPreparedFullBackupWithoutRawJson() {
        val snap = AppDataSnapshot(
            exams = listOf(ExamItem(id = "e1", courseName = "高数", examTimeRaw = "2026-12-30(09:00-11:00)"))
        )
        val prepared = PreparedFullBackup(snap, snap.backupContentSummary())
        val pending = PendingBackupRestore(prepared, "backup.json")
        assertEquals(prepared.summary, pending.summary)
        assertEquals("backup.json", pending.displayName)
        assertEquals(1, pending.summary.examCount)
        assertFalse(
            "PendingBackupRestore 不应再持有 rawJson 字段",
            PendingBackupRestore::class.java.declaredFields.any { it.name == "rawJson" }
        )
    }

    // ---------------- B-14.7: applySyncedExamsSnapshot 精确继承置顶 ----------------

    @Test
    fun applySyncedExamsSnapshotDoesNotCascadePinToOtherSameNameExams() {
        val before = AppDataSnapshot(
            exams = listOf(
                ExamItem(id = "old-1", courseName = "大学英语", examTimeRaw = "2026-12-20(09:00-11:00)", isPinned = true),
                ExamItem(id = "old-2", courseName = "大学英语", examTimeRaw = "2026-12-25(14:00-16:00)", isPinned = false),
                ExamItem(id = "manual-1", courseName = "手工考试", examTimeRaw = "2026-12-28(09:00-11:00)", isManual = true, isPinned = true)
            )
        )
        val incoming = listOf(
            ExamItem(id = "new-1", courseName = "大学英语", examTimeRaw = "2026-12-20(09:00-11:00)"),
            ExamItem(id = "new-2", courseName = "大学英语", examTimeRaw = "2026-12-25(14:00-16:00)")
        )
        val after = applySyncedExamsSnapshot(before, incoming, "12-25 09:00", 1_000L)
        val eng1 = after.exams.single { it.id == "new-1" }
        val eng2 = after.exams.single { it.id == "new-2" }
        val manual = after.exams.single { it.id == "manual-1" }
        assertTrue("精确键匹配应继承置顶", eng1.isPinned)
        assertFalse("同名但不同时间的另一场考试不应被连带置顶", eng2.isPinned)
        assertTrue("手工考试应原样保留", manual.isPinned)
    }

    @Test
    fun applySyncedExamsSnapshotPreservesPinWhenSingleCourseNameRescheduled() {
        val before = AppDataSnapshot(
            exams = listOf(
                ExamItem(id = "old-1", courseName = "线性代数", examTimeRaw = "2026-12-20(09:00-11:00)", isPinned = true)
            )
        )
        val incoming = listOf(
            ExamItem(id = "new-1", courseName = "线性代数", examTimeRaw = "2026-12-21(14:30-16:30)")
        )
        val after = applySyncedExamsSnapshot(before, incoming, "12-25 09:00", 1_000L)
        assertTrue("旧/新列表同名均唯一时应继承置顶", after.exams.single().isPinned)

        // 若新列表中出现两场同名考试，则不再按课程名兜底继承置顶
        val incomingAmbiguous = listOf(
            ExamItem(id = "new-1", courseName = "线性代数", examTimeRaw = "2026-12-21(14:30-16:30)"),
            ExamItem(id = "new-2", courseName = "线性代数", examTimeRaw = "2026-12-22(09:00-11:00)")
        )
        val afterAmbiguous = applySyncedExamsSnapshot(before, incomingAmbiguous, "12-25 09:00", 2_000L)
        assertTrue("新列表同名歧义时不应猜测置顶", afterAmbiguous.exams.none { it.isPinned })
    }

    // ---------------- 源码/资源 Tripwires（显式标注：Android API / XML / Compose 约束） ----------------

    @Test
    fun sourceTripwire_mainActivityAndNotificationSchedulerAndResources() {
        val main = readMain("java/io/github/rex25415/haiyu/schedule/MainActivity.kt")
        assertFalse(main.contains("pendingNotificationPermissionResult"))
        assertTrue(main.contains("override fun onSaveInstanceState("))
        assertTrue(main.contains("NotificationPermissionAction.STATE_KEY"))
        assertTrue(main.contains("AppStartup.readyOrNull()?.flushBlocking(700L, waitForRetry = false)"))
        // 核对 CA-05 收口后的权限结果恢复与原 ArchitectureGuardTest 护栏语义
        val permBlock = main.substring(
            main.indexOf("private val notificationPermissionLauncher"),
            main.indexOf("override fun onCreate")
        )
        assertTrue(
            !permBlock.contains("AppRepository.getInstance") &&
                permBlock.contains("pendingNotificationPermissionOutcome =") &&
                main.contains("pending_notif_outcome_action")
        )
        val readyBody = main.substring(main.indexOf("private fun HaiyuReadyContent("))
        assertTrue(readyBody.indexOf("HaiyuTheme(") in 0 until readyBody.indexOf("AppLockGuard("))
        val loadingBranch = main.substring(main.indexOf("is AppBootState.Loading ->"), main.indexOf("is AppBootState.Failed ->"))
        assertFalse(loadingBranch.contains("AppLockGuard") || loadingBranch.contains("HaiyuApp("))

        val scheduler = readMain("java/io/github/rex25415/haiyu/schedule/reminder/ClassReminderScheduler.kt")
        assertFalse(scheduler.contains("R.drawable.ic_launcher_foreground"))
        assertTrue(scheduler.contains("R.drawable.ic_stat_haiyu"))
        assertTrue(scheduler.contains("internal fun canPostNotifications("))
        assertTrue(scheduler.contains("private fun safeNotify("))
        assertEquals(4, Regex("""safeNotify\(""").findAll(scheduler).count() - 1) // 1 定义 + 4 调用
        assertTrue(scheduler.contains("scheduleMidnightWidgetRefreshInternal(context, am, snapshot)"))

        val statIcon = readMain("res/drawable/ic_stat_haiyu.xml")
        assertTrue(statIcon.contains("android:width=\"24dp\"") && statIcon.contains("android:height=\"24dp\""))
        assertFalse(statIcon.contains("gradient"))

        val nightThemes = readMain("res/values-night/themes.xml")
        assertTrue(nightThemes.contains("parent=\"android:Theme.Material.NoActionBar\""))

        val manifest = readMain("AndroidManifest.xml")
        val configChanges = Regex("android:configChanges=\"([^\"]+)\"").find(manifest)?.groupValues?.get(1).orEmpty()
        assertTrue(configChanges.split('|').contains("smallestScreenSize"))

        val shortcuts = readMain("res/xml/shortcuts.xml")
        assertFalse(shortcuts.contains("android.shortcut.conversation"))
        listOf("add_ddl", "empty_classroom", "refresh_schedule", "exams").forEach { id ->
            assertTrue("shortcuts.xml 应包含 $id", shortcuts.contains("android:shortcutId=\"$id\""))
        }

        val strings = readMain("res/values/strings.xml")
        assertTrue(strings.contains("name=\"shortcut_exams_short\""))
        assertTrue(strings.contains("name=\"shortcut_exams_long\""))
    }

    @Test
    fun sourceTripwire_layoutOverflowAndLifecycleAndWallpaperHardening() {
        val chrome = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppChrome.kt")
        assertFalse(chrome.contains(".height(64.dp)"))
        assertTrue(chrome.contains(".heightIn(min = 64.dp)"))
        assertTrue(chrome.contains("displayCutout"))

        val boot = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuBootShell.kt")
        assertFalse(boot.contains(".height(46.dp)"))
        assertTrue(boot.contains("verticalScroll("))
        assertTrue(boot.contains("systemBarsPadding()"))

        val lock = readMain("java/io/github/rex25415/haiyu/schedule/ui/AppLockGuard.kt")
        assertFalse(lock.contains(".height(46.dp)"))
        assertFalse(lock.contains("collectAsState()"))
        assertTrue(lock.contains("collectAsStateWithLifecycle("))
        assertTrue(lock.contains("distinctUntilChanged()"))
        assertTrue(lock.contains("decorFitsSystemWindows = false"))
        assertTrue(lock.contains("verticalScroll("))
        assertTrue(lock.contains("systemBarsPadding()"))

        val app = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        assertFalse("HaiyuApp 不应再嵌套重复的 HaiyuTheme", app.contains("HaiyuTheme("))
        assertTrue(app.contains("WindowInsets.safeDrawing"))
        assertTrue(app.contains("inJustDecodeBounds = true"))
        assertTrue(app.contains("catch (_: Throwable)"))
        assertTrue(app.contains("repo.prepareFullBackupJson(rawJson)"))
        assertTrue(app.contains("repo.importPreparedFullBackup("))
        assertNotNull(Regex("""val ui = remember\(""").find(app))
        assertNotNull(Regex("""val syncController = remember\(""").find(app))
        assertTrue(app.contains("var scheduleOpenAgendaNonce"))
    }
}
