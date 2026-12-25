package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.semesterSortRank
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.ui.components.EmptyRoomLaunchAction
import io.github.rex25415.haiyu.schedule.ui.components.EmptyRoomLaunchRequest
import io.github.rex25415.haiyu.schedule.ui.components.jointFreeSlotToEmptyRoomRequest
import io.github.rex25415.haiyu.schedule.ui.components.planEmptyRoomLaunchAction
import io.github.rex25415.haiyu.schedule.ui.components.shouldApplyEmptyRoomLaunchRequest
import io.github.rex25415.haiyu.schedule.ui.components.shouldShowExpandFreeSlotsButton
import io.github.rex25415.haiyu.schedule.ui.components.visibleJointFreeSlotCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 13 轮 Wave 2 `pod-ui-screens-b` 回归测试（纯 JVM）：
 * - 行为测试：P-01 `jointFreeSlotToEmptyRoomRequest` / `shouldApplyEmptyRoomLaunchRequest`、
 *   B-14.3 `semesterSortRank` 中文学期排序；
 * - 源码 tripwire（已明确标注）：K-22/U-13 `BackHandler`、K-17 去重、K-23 `SettingsScreen` 异步 IPC 与缓存、
 *   U-02/F6 先关 Sheet、U-14/V-22 双标题消除、U-07 48dp 步进器+语义、B-10 `networkProbe` 代次保护、
 *   U-19/V-09 单位统一、K-07/P-05/K-16/K-09 WebSheet、U-17/V-13 遮罩隐藏模拟算分、K-02 CSV 异步、
 *   K-12 `collectAsStateWithLifecycle`、P-09 议程复制入口。
 */
class Round13UiScreensBTest {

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

    private fun readSrc(relative: String): String =
        File(mainDir(), "java/io/github/rex25415/haiyu/schedule/$relative")
            .readText(Charsets.UTF_8)
            .replace("\r\n", "\n")

    // ---- 行为测试：P-01 共同空课 -> 空教室请求映射 ----

    @Test
    fun jointFreeSlotToEmptyRoomRequest_mapsAllFiveBlocksAndPreservesBuilding() {
        val expected = listOf(1 to 2, 3 to 4, 5 to 6, 7 to 8, 9 to 10)
        expected.forEachIndexed { blockIdx, (start, end) ->
            val req = jointFreeSlotToEmptyRoomRequest(
                campus = GdouCampus.HUGUANG,
                week = 12,
                dayOfWeek = 3,
                blockIndex = blockIdx,
                totalWeeks = 20,
                requestId = blockIdx + 1,
                buildingKeyword = " 广学楼 "
            )
            assertNotNull("blockIndex=$blockIdx should map", req)
            assertEquals(GdouCampus.HUGUANG, req!!.campus)
            assertEquals(12, req.weekNumber)
            assertEquals(3, req.dayOfWeek)
            assertEquals(start, req.startSection)
            assertEquals(end, req.endSection)
            assertEquals("广学楼", req.buildingKeyword)
            assertEquals(blockIdx + 1, req.requestId)
        }
    }

    @Test
    fun jointFreeSlotToEmptyRoomRequest_rejectsOutOfBoundsInputs() {
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 1, 1, -1, 18, 1))
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 1, 1, 5, 18, 1))
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 0, 1, 0, 18, 1))
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 19, 1, 0, 18, 1))
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 1, 0, 0, 18, 1))
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 1, 8, 0, 18, 1))
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 1, 1, 0, 0, 1))
        assertNull(jointFreeSlotToEmptyRoomRequest(GdouCampus.HAIBIN, 1, 1, 0, 18, 0))
    }

    @Test
    fun shouldApplyEmptyRoomLaunchRequest_consumesOncePerRequestId() {
        val req = EmptyRoomLaunchRequest(GdouCampus.YANGJIANG, 5, 2, 3, 4, "", requestId = 7)
        assertFalse(shouldApplyEmptyRoomLaunchRequest(null, 0))
        assertFalse(shouldApplyEmptyRoomLaunchRequest(req.copy(requestId = 0), 0))
        assertTrue(shouldApplyEmptyRoomLaunchRequest(req, 0))
        assertTrue(shouldApplyEmptyRoomLaunchRequest(req, 6))
        assertFalse(shouldApplyEmptyRoomLaunchRequest(req, 7))
    }

    // ---- 行为测试：B-14.3 中文学期排序 ----

    @Test
    fun chineseSemesterRanking_ordersFirstSecondThirdCorrectly() {
        val terms = listOf("2025-2026 第一学期", "2025-2026 第三学期", "2025-2026 第二学期")
            .map { it.substringBefore(' ') to it.substringAfter(' ') }
        val sortedDesc = terms.sortedWith(
            compareByDescending<Pair<String, String>> { it.first }
                .thenByDescending { semesterSortRank(it.second) }
                .thenByDescending { it.second }
        ).map { "${it.first} ${it.second}" }
        assertEquals(
            listOf("2025-2026 第三学期", "2025-2026 第二学期", "2025-2026 第一学期"),
            sortedDesc
        )
    }

    // ---- Tripwire：ScheduleScreen（K-22/U-13、K-17、P-12、P-01、P-09） ----

    @Test
    fun scheduleScreen_handlesDayViewBackAndCleansRedundancies_tripwire() {
        val src = readSrc("ui/screens/ScheduleScreen.kt")
        assertTrue("K-22/U-13 BackHandler required", src.contains("BackHandler(enabled = isDayViewMode)"))
        assertFalse("K-17 duplicate ON_RESUME observer should be removed", src.contains("LifecycleEventObserver"))
        assertTrue("K-17 reuse parseTaskDueDate", src.contains("parseTaskDueDate(task.dueDate)"))
        assertTrue("K-17 reuse selectedWeekExams for current pager page", src.contains("if (pageWeek == selectedWeek)"))
        assertTrue("P-12 pass selectedWeek to CourseSearchBottomSheet", src.contains("selectedWeek = selectedWeek"))
        assertTrue("P-01 optional onOpenEmptyRoom param", src.contains("onOpenEmptyRoom: ((week: Int, day: Int, blockIndex: Int) -> Unit)? = null"))
        assertTrue("P-09 optional openAgendaNonce param", src.contains("openAgendaNonce: Int = 0"))
    }

    // ---- Tripwire：SettingsScreen（K-23 异步 IPC + 缓存、U-02/F6 先关 Sheet、V-16 顶距对齐） ----

    @Test
    fun settingsScreen_movesIpcOffMainAndClosesSheetBeforeActions_tripwire() {
        val src = readSrc("ui/screens/SettingsScreen.kt")
        assertTrue("K-23 process cache", src.contains("cachedAppSignatureResult"))
        assertTrue("K-23 Dispatchers.IO", src.contains("withContext(Dispatchers.IO)"))
        assertFalse("K-23 no sync verifyCurrentApp in remember", src.contains("remember { AppSignatureVerifier.verifyCurrentApp(context) }"))
        assertFalse("K-23 no sync isDeviceSecureNow in remember", src.contains("remember { mutableStateOf(isDeviceSecureNow(context)) }"))
        val sheetStart = src.indexOf("WidgetsBackupWorkbenchSheet(")
        val sheetEnd = src.indexOf("if (showAboutUpdateSheet)", sheetStart)
        val sheetBlock = src.substring(sheetStart, sheetEnd)
        val closeCount = Regex("""showWidgetsBackupSheet = false""").findAll(sheetBlock).count()
        assertTrue("U-02/F6 all backup/export/refresh/restore/clear entries close sheet first (got $closeCount)", closeCount >= 9)
        assertTrue("V-16 Settings top padding aligned to 8+4=12dp", src.contains("top = 8.dp"))
    }

    // ---- Tripwire：SyncPortal + EmptyClassroom（U-14/V-22、U-07、B-10、U-19/V-09、V-10、P-01） ----

    @Test
    fun syncPortalAndEmptyClassroom_fixesDoubleHeaderStepperAndProbeRace_tripwire() {
        val portal = readSrc("ui/screens/SyncPortalScreen.kt")
        val parts = readSrc("ui/screens/SyncPortalParts.kt")
        val pane = readSrc("ui/components/EmptyClassroomPane.kt")

        assertTrue("U-14 pass showHeader = false", portal.contains("showHeader = false"))
        val probeBlockStart = portal.indexOf("LaunchedEffect(probeTrigger)")
        val probeBlockEnd = portal.indexOf("fun switchChannel(", probeBlockStart)
        val probeBlock = portal.substring(probeBlockStart, probeBlockEnd)
        val guardIdx = probeBlock.indexOf("if (!ChannelIntent.isCurrent(probeIntent)) return@LaunchedEffect")
        val assignIdx = probeBlock.indexOf("networkProbe = probe", guardIdx)
        assertTrue("B-10 networkProbe assignment must occur after isCurrent check", guardIdx >= 0 && assignIdx > guardIdx)

        assertTrue("U-19/V-09 grades unit must be 门", parts.contains("value = \"\$gradesCount 门\""))
        assertFalse("U-19/V-09 grades unit must not be 条", parts.contains("value = \"\$gradesCount 条\""))
        assertFalse("V-10 redundant SwapHoriz removed from channel pill", parts.contains("Icons.Rounded.SwapHoriz"))

        assertTrue("U-14 optional showHeader param", pane.contains("showHeader: Boolean = true"))
        assertTrue("U-07 48dp stepper width", pane.contains(".widthIn(min = 48.dp)"))
        assertTrue("U-07 prev week semantic", pane.contains("contentDescription = \"上一周\""))
        assertTrue("U-07 next week semantic", pane.contains("contentDescription = \"下一周\""))
        assertTrue("P-01 consumes launchRequest before auto-query", pane.indexOf("LaunchedEffect(launchRequest?.requestId") < pane.indexOf("LaunchedEffect(isLoggedIntoJw, retryNonce, isQuerying)"))
        assertTrue("CB-03 uses planEmptyRoomLaunchAction to defer consume until logged in", pane.contains("planEmptyRoomLaunchAction("))
    }

    // ---- Tripwire：WebSheet（P-05、K-07、K-16、K-09） ----

    @Test
    fun webSheet_hardensLifecycleGuardsRetryCutoutAndCookies_tripwire() {
        val src = readSrc("ui/components/EphemeralGdouWebSheet.kt")
        assertTrue("P-05 resets pageTitle on navigation start", src.contains("pageTitle = request.titleHint"))
        val aliveGuardCount = Regex("""if \(!sheetAlive\.get\(\)\) return@evaluateJavascript""").findAll(src).count()
        assertEquals("K-07 all 3 evaluateJavascript callbacks must guard sheetAlive", 3, aliveGuardCount)
        assertFalse("K-16 no raw CookieManager flush Thread", src.contains("Thread {"))
        assertTrue("K-16 reuses shared flushWebViewCookiesAsync", src.contains("flushWebViewCookiesAsync()"))
        assertTrue("K-16 resets hasAutoRetriedReset on manual retry", src.contains("hasAutoRetriedReset = false"))
        assertTrue("K-16 cancels pending JsResult on dispose", src.contains("pendingJsAlertResultRef.getAndSet(null)") && src.contains("pendingJsConfirmResultRef.getAndSet(null)"))
        assertTrue("K-09 horizontal displayCutout padding", src.contains("WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)"))
    }

    // ---- Tripwire：Academic / Toolbox / CampusServices / Agenda（U-17、K-02、K-12、U-06、U-22、V-12、V-34、P-09） ----

    @Test
    fun academicToolboxCampusAndAgenda_fixesA11yAsyncAndCopy_tripwire() {
        val academic = readSrc("ui/screens/AcademicScreen.kt")
        val shield = readSrc("ui/components/GradesPrivacyShield.kt")
        val exams = readSrc("ui/components/AcademicExamsPane.kt")
        val analytics = readSrc("ui/components/AcademicAnalyticsSheet.kt")
        val campus = readSrc("ui/components/CampusServicesBottomSheet.kt")
        val toolbox = readSrc("ui/components/ScheduleToolboxSheet.kt")
        val grades = readSrc("ui/components/AcademicGradesPane.kt")
        val agenda = readSrc("ui/components/AgendaSheet.kt")

        assertTrue("U-17 hides simulate grade button while shielded", academic.contains("val hideGradesAddButton = tabIndex == 1 && privacyShieldEnabled && !gradesRevealedForVisit"))
        assertTrue("V-12 shield card anchored near top", shield.contains("verticalArrangement = Arrangement.Top"))
        assertTrue("U-22 removes default stop indicator dot", exams.contains("drawStopIndicator = {}"))
        assertFalse("U-06 no 40dp touch target left in AcademicExamsPane", exams.contains("heightIn(min = 40.dp)"))
        assertTrue("U-10 analytics health card has stateDescription", analytics.contains("stateDescription = if (showLowScoreList)"))
        assertTrue("K-12 CampusServices uses collectAsStateWithLifecycle", campus.contains("collectAsStateWithLifecycle()"))
        assertFalse(
            "U-06 no 40dp clickable Surface/Box left in CampusServicesBottomSheet",
            Regex("""\.heightIn\(min = 40\.dp\)\s*\.clip\(RoundedCornerShape\([^)]+\)\)\s*\.clickable\(""").containsMatchIn(campus)
        )
        assertTrue(
            "U-06 4 clickable targets raised to 48dp in CampusServicesBottomSheet",
            Regex("""\.heightIn\(min = 48\.dp\)\s*\.clip\(RoundedCornerShape\([^)]+\)\)\s*\.clickable\(""").findAll(campus).count() >= 4
        )
        assertTrue("K-12 Toolbox uses collectAsStateWithLifecycle", toolbox.contains("collectAsStateWithLifecycle()"))
        assertTrue("K-02 Toolbox CSV export off main", toolbox.contains("withContext(Dispatchers.IO)"))
        assertTrue("K-02 Grades CSV export off main", grades.contains("withContext(Dispatchers.IO)"))
        assertTrue("V-34 removes duplicate 分享 in adjacent toolbox headers", toolbox.contains("ToolboxSectionTitle(\"04 课表打理与互传\")") && !toolbox.contains("课表打理与分享"))
        assertTrue("P-09 AgendaSheet calls AgendaBuilder.formatAgendaAsText", agenda.contains("AgendaBuilder.formatAgendaAsText("))
        assertTrue(
            "P-09 AgendaSheet provides copy today & 7 days",
            (agenda.contains("\"复制今日\"") && agenda.contains("\"复制 7 天\"")) ||
                (agenda.contains("contentDesc = \"复制今日议程\"") && agenda.contains("contentDesc = \"复制未来 7 天议程\""))
        )
    }

    // ---- Wave 3 Critic 返修回归（CB-01 ~ CB-07 / CB-12） ----

    @Test
    fun planEmptyRoomLaunchAction_defersConsumeUntilLoggedIn() {
        val req = EmptyRoomLaunchRequest(GdouCampus.HUGUANG, 5, 3, 5, 6, "", requestId = 9)
        assertEquals(EmptyRoomLaunchAction.NONE, planEmptyRoomLaunchAction(null, 0, 0, true))
        assertEquals(EmptyRoomLaunchAction.NONE, planEmptyRoomLaunchAction(req.copy(requestId = 0), 0, 0, true))
        // Logged out: prefill only, never consume.
        assertEquals(EmptyRoomLaunchAction.PREFILL_ONLY, planEmptyRoomLaunchAction(req, 0, 0, false))
        assertEquals(EmptyRoomLaunchAction.NONE, planEmptyRoomLaunchAction(req, 9, 0, false))
        // Login in-place after prefill: query & consume without overwriting prefill.
        assertEquals(EmptyRoomLaunchAction.QUERY_AND_CONSUME_ONLY, planEmptyRoomLaunchAction(req, 9, 0, true))
        // Rebuild after login (pane recreated with unconsumed request): prefill, query, and consume.
        assertEquals(EmptyRoomLaunchAction.PREFILL_AND_QUERY_CONSUME, planEmptyRoomLaunchAction(req, 0, 0, true))
        // Already consumed: never re-run.
        assertEquals(EmptyRoomLaunchAction.NONE, planEmptyRoomLaunchAction(req, 9, 9, true))
    }

    @Test
    fun freeSlotExpandHelpers_handleLimitsCorrectly() {
        assertEquals(0, visibleJointFreeSlotCount(0, false))
        assertEquals(12, visibleJointFreeSlotCount(12, false))
        assertEquals(12, visibleJointFreeSlotCount(20, false))
        assertEquals(20, visibleJointFreeSlotCount(20, true))
        assertFalse(shouldShowExpandFreeSlotsButton(12))
        assertTrue(shouldShowExpandFreeSlotsButton(13))
    }

    @Test
    fun wave3CriticFixes_wiringAndSafety_tripwire() {
        val schedule = readSrc("ui/screens/ScheduleScreen.kt")
        val academic = readSrc("ui/screens/AcademicScreen.kt")
        val toolbox = readSrc("ui/components/ScheduleToolboxSheet.kt")
        val agenda = readSrc("ui/components/AgendaSheet.kt")
        val settings = readSrc("ui/screens/SettingsScreen.kt")
        val workbenches = readSrc("ui/components/SettingsWorkbenches.kt")
        val web = readSrc("ui/components/EphemeralGdouWebSheet.kt")

        // CB-01
        assertTrue(schedule.contains("onExportTimetableCsv: (() -> Unit)? = null"))
        assertTrue(academic.contains("onExportGradesCsv: (() -> Unit)? = null"))
        assertFalse("CB-01 must not dismiss sheet before local CSV coroutine finishes", toolbox.contains("onClick = { onDismiss(); exportTimetableCsv() }"))
        // CB-02
        assertTrue(schedule.contains("onConsumeOpenAgendaNonce: () -> Unit = {}"))
        assertTrue(schedule.contains("onConsumeOpenAgendaNonce()"))
        // CB-04
        assertTrue("CB-04 copy feedback uses Toast so sheet never hides it", agenda.contains("Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()"))
        // CB-05 & CB-12
        assertTrue(workbenches.contains("signatureInfo: SignatureVerificationResult?"))
        assertTrue(workbenches.contains("正在校验签名…"))
        assertTrue(settings.contains("cachedSettingsSystemState"))
        assertFalse(settings.contains("val resolvedSig = signatureInfo"))
        // CB-06: top bar + WebView Box + bottom bar all clear horizontal displayCutout
        assertTrue(Regex("""WindowInsets\.displayCutout\.only\(WindowInsetsSides\.Horizontal\)""").findAll(web).count() >= 3)
    }
}
