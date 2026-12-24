package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.ui.ChannelIntent
import io.github.rex25415.haiyu.schedule.ui.channelWriteBackPolicy
import io.github.rex25415.haiyu.schedule.ui.components.pendingEmptyRoomRetryNonce
import io.github.rex25415.haiyu.schedule.ui.components.shouldAutoRunEmptyRoomQuery
import io.github.rex25415.haiyu.schedule.ui.screens.WeekJumpTakeover
import io.github.rex25415.haiyu.schedule.ui.screens.planWeekJumpTakeover
import io.github.rex25415.haiyu.schedule.ui.screens.shouldAdoptPagerPageAsSelectedWeek
import io.github.rex25415.haiyu.schedule.ui.screens.shouldRecheckAfterAuthSheetCancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 第 12 轮缺陷修复 B（r12-bugfix-flow）行为/接线测试。
 *
 * - 纯函数行为测试直接调用生产入口（[ChannelIntent] / [channelWriteBackPolicy] 等），在修复前不存在、必然失败；
 * - 带「接线 tripwire」标注的断言只用源码文本证明页面/首页快刷确实接到了这些生产逻辑，
 *   不替代行为测试，也不作为 bug 行为的唯一证明。
 */
class Round12BugfixFlowTest {

    @Before
    fun resetChannelIntentBefore() {
        ChannelIntent.resetForTests()
    }

    @After
    fun resetChannelIntentAfter() {
        ChannelIntent.resetForTests()
    }

    // ---------- 源码定位（与 Round11LoginFlowTest 同款） ----------

    private fun mainDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(4) {
            val direct = File(dir, "src/main")
            if (File(direct, "java").isDirectory) return direct
            val nested = File(dir, "app/src/main")
            if (File(nested, "java").isDirectory) return nested
            dir = dir.parentFile ?: return@repeat
        }
        error("无法定位 app/src/main（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun readMain(relative: String): String =
        File(mainDir(), relative).readText(Charsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n')

    private val portalPath = "java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt"
    private val hostSyncPath = "java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSync.kt"

    // ---------- F1：通道意图代次（行为） ----------

    @Test
    fun manualChannelSwitchInvalidatesOlderTaskChannelWriteBack() {
        // 首页快刷/门户同步在途：发起时捕获代次。
        val taskToken = ChannelIntent.current()
        val beforeSwitch = channelWriteBackPolicy(taskToken)
        assertTrue("任务在途时（代次未变）允许写回通道状态", beforeSwitch.applyChannelState)
        assertTrue(beforeSwitch.applyPreferences)
        assertTrue(beforeSwitch.allowAuthSheet)
        assertTrue(beforeSwitch.allowExternalAuthTrigger)

        // 用户在同步在途时改选通道：新意图代次让旧 token 立即失效。
        val switchedToken = ChannelIntent.next()
        assertTrue(ChannelIntent.isCurrent(switchedToken))
        assertFalse("旧任务不得再被当作当前意图", ChannelIntent.isCurrent(taskToken))

        val stale = channelWriteBackPolicy(taskToken)
        assertFalse("旧同步收尾不得回写 activeChannel / sessionState", stale.applyChannelState)
        assertFalse("旧同步收尾不得覆盖 preferOffCampusChannel 等偏好", stale.applyPreferences)
        assertFalse("旧校验不得用旧通道弹 WebSheet", stale.allowAuthSheet)
        assertFalse("旧首页快刷不得用旧通道写 externalAuthTrigger", stale.allowExternalAuthTrigger)
        assertTrue("数据落库与结果提示不受通道意图门控", stale.applyData)
    }

    @Test
    fun freshTaskAfterSwitchMayWriteBackAndLogoutInvalidatesIt() {
        ChannelIntent.next() // 用户切通道
        val taskToken = ChannelIntent.current()
        val fresh = channelWriteBackPolicy(taskToken)
        assertTrue("切换后按新通道发起的任务可正常写回", fresh.applyChannelState)
        assertTrue(fresh.applyPreferences)
        assertTrue(fresh.allowAuthSheet)
        assertTrue(fresh.allowExternalAuthTrigger)

        ChannelIntent.invalidate() // 退出登录 / 清缓存
        val afterLogout = channelWriteBackPolicy(taskToken)
        assertFalse("退出登录后旧任务不得写回通道状态", afterLogout.applyChannelState)
        assertFalse(afterLogout.applyPreferences)
        assertFalse(afterLogout.allowAuthSheet)
        assertFalse(afterLogout.allowExternalAuthTrigger)
        assertTrue(afterLogout.applyData)
    }

    @Test
    fun channelWriteBackPolicyComparesExplicitTokens() {
        // 默认参数读取进程级当前代次；显式传入旧/新代次时结果只取决于两者是否相等。
        ChannelIntent.next()
        val current = ChannelIntent.current()
        assertTrue(channelWriteBackPolicy(current, current).applyChannelState)
        assertFalse(channelWriteBackPolicy(current - 1, current).applyChannelState)
        assertFalse(channelWriteBackPolicy(current, current + 1).allowAuthSheet)
    }

    // ---------- F1：接线 tripwire ----------

    @Test
    fun portalWiringUsesSharedChannelIntentForEveryWriteBack() {
        val src = readMain(portalPath)
        assertFalse(
            "通道意图代次不得再是 remember 的页面局部 UiRequestGate（host scope 任务跨 Tab 存活，重建后必须仍可作废）",
            src.contains("val channelIntentGate = remember")
        )
        assertFalse("不得残留旧局部 gate 引用", src.contains("channelIntentGate"))
        assertTrue("verifySessionNow 必须捕获发起时的通道意图", src.contains("val verifyIntent = ChannelIntent.current()"))
        assertTrue("verify 收尾必须按意图门控通道写回", src.contains("if (!channelWriteBackPolicy(verifyIntent).applyChannelState) return@launch"))
        assertTrue("verify 不得在门控之前写回通道状态", src.indexOf("channelWriteBackPolicy(verifyIntent)") < src.indexOf("isPostAuthConnecting = false"))
        assertTrue("门户快刷必须捕获发起时的通道意图", src.contains("fun runQuickRefreshInWorkbench(channel: SyncChannel = activeChannel) {\n        if (isSyncing) return\n        val intentToken = ChannelIntent.current()"))
        assertTrue(
            "门户快刷 NeedsLogin 旧意图必须直接结束且不得弹认证层",
            src.contains("if (!writeBack.allowAuthSheet) {\n                        returnScheduleAfterQuickRefresh = false\n                        return@launchHostSync\n                    }")
        )
        assertTrue("全量同步入口必须捕获意图与通道", src.contains("val flowChannel = activeChannel"))
        assertTrue(
            "学年学期读取成功仅在意图仍为当前时才置 READY/弹学期选择",
            src.contains("if (!channelWriteBackPolicy(intentToken).applyChannelState) return@syncBlock")
        )
        assertTrue(
            "学期选择确认的同步必须捕获确认时意图，旧意图不得走过期提示/写通道",
            src.contains("val confirmIntent = ChannelIntent.current()") &&
                src.contains("if (!ChannelIntent.isCurrent(confirmIntent)) return@syncBlock") &&
                src.contains("if (!writeBack.allowAuthSheet) return@syncBlock")
        )
        assertTrue("switchChannel 必须推进共享通道意图代次", src.contains("val intentToken = ChannelIntent.next()"))
        assertTrue(
            "切换探测未能切换通道时，若原校验已因新意图作废且处于连接中，必须为保留通道补一次校验",
            src.contains("verifySessionNow(SyncChannel.WEBVPN, false, false, false, \"正在连接校外通道...\")") &&
                src.contains("verifySessionNow(activeChannel, false, false, false, \"正在重新校验连接...\")")
        )
        assertTrue("重新检测连接必须推进通道意图", src.contains("// 手动重新探测即声明新的通道意图：作废此前在途校验/同步的通道写回权。\n                                        ChannelIntent.next()"))
        assertTrue("自动改道必须推进通道意图", src.contains("ChannelIntent.next()\n            // C4：自动降级 / 自动恢复都不是用户手选"))
        assertTrue("外部认证触发必须推进通道意图", src.contains("ChannelIntent.next()\n            activeChannel = trig.channel"))
        assertTrue("认证完成必须推进通道意图", src.contains("ChannelIntent.next()\n                activeChannel = authedChannel"))
        assertTrue("退出登录必须作废全部通道意图", src.contains("ChannelIntent.invalidate()"))
        assertTrue("空教室查询必须捕获通道意图与通道", src.contains("val queryIntent = ChannelIntent.current()") && src.contains("val queryChannel = activeChannel"))
        assertTrue("查房必须捕获通道意图与通道", src.contains("val inspectIntent = ChannelIntent.current()") && src.contains("val inspectChannel = activeChannel"))
    }

    @Test
    fun homeQuickRefreshGatesPreferencesAndExternalAuthTriggerByChannelIntent() {
        val src = readMain(hostSyncPath)
        assertTrue("首页快刷必须捕获发起时的共享通道意图", src.contains("val intentToken = ChannelIntent.current()"))
        assertTrue("首页快刷收尾按意图计算写回策略", src.contains("val writeBack = channelWriteBackPolicy(intentToken)"))
        assertTrue(
            "首页快刷 NeedsLogin 旧意图不得写 externalAuthTrigger / 切 Tab / 覆盖偏好",
            src.contains("if (!writeBack.allowExternalAuthTrigger) return@launch")
        )
        assertTrue(
            "首页快刷 WebVPN 被拒时的偏好写回必须按意图门控",
            src.contains("if (outcome.isWebVpnDenied && writeBack.applyPreferences)")
        )
        val successIdx = src.indexOf("is QuickRefreshNativeOutcome.Success -> {")
        val needsIdx = src.indexOf("is QuickRefreshNativeOutcome.NeedsLogin -> {")
        assertTrue(successIdx in 1 until needsIdx)
        val successBlock = src.substring(successIdx, needsIdx)
        assertTrue("Success 的通道/登录态写回必须在 applyChannelState 门控内", successBlock.contains("if (writeBack.applyChannelState) {"))
        assertTrue("数据落库不因旧意图被丢弃", successBlock.contains("repo.replaceSyncedCourses("))
        val needsBlock = src.substring(needsIdx, (needsIdx + 900).coerceAtMost(src.length))
        assertTrue("NeedsLogin 的 externalAuthTrigger 写回前必须先校验意图", needsBlock.indexOf("if (!writeBack.allowExternalAuthTrigger) return@launch") < needsBlock.indexOf("onExternalAuthTriggerChange("))
    }

    // ---------- F2：周跳转动画中间页不得回写 selectedWeekState ----------

    @Test
    fun pagerPageIsAdoptedOnlyWhenAlignedInWeekGridWithoutPendingProgrammaticJump() {
        assertTrue(
            "普通手势翻周落定（已对齐、周网格、无程序化跳转）应回写 selectedWeekState",
            shouldAdoptPagerPageAsSelectedWeek(
                pagerRestoreAligned = true,
                isDayViewMode = false,
                hasPendingProgrammaticWeekJump = false
            )
        )
        assertFalse(
            "程序化跳周动画在途时不得把中间 currentPage 当成用户选择",
            shouldAdoptPagerPageAsSelectedWeek(
                pagerRestoreAligned = true,
                isDayViewMode = false,
                hasPendingProgrammaticWeekJump = true
            )
        )
        assertFalse(
            "日视图期间不回写",
            shouldAdoptPagerPageAsSelectedWeek(
                pagerRestoreAligned = true,
                isDayViewMode = true,
                hasPendingProgrammaticWeekJump = false
            )
        )
        assertFalse(
            "初始 pager 对齐完成前不回写（避免旧 pager 页覆盖已恢复的周次）",
            shouldAdoptPagerPageAsSelectedWeek(
                pagerRestoreAligned = false,
                isDayViewMode = false,
                hasPendingProgrammaticWeekJump = false
            )
        )
    }

    @Test
    fun scheduleWeekJumpKeepsUserTargetWhenAnimationIsInterrupted() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/ScheduleScreen.kt")
        assertTrue("程序化跳周必须记录在场目标", src.contains("var programmaticWeekTarget by remember { mutableStateOf<Int?>(null) }"))
        assertTrue(
            "同步 effect 必须同时以跳周在场标记为键",
            src.contains("LaunchedEffect(pagerState.currentPage, isDayViewMode, pagerRestoreAligned, programmaticWeekTarget)")
        )
        assertTrue("回写必须经过纯函数门控", src.contains("if (shouldAdoptPagerPageAsSelectedWeek("))
        assertTrue("程序化跳转必须带代次", src.contains("val jumpToken = programmaticWeekJumpToken + 1"))
        val animateIdx = src.indexOf("pagerState.animateScrollToPage(targetPage)")
        assertTrue(animateIdx >= 0)
        val afterAnimate = src.substring(animateIdx, (animateIdx + 400).coerceAtMost(src.length))
        assertTrue(
            "只有正常落定（代次一致）才解除在场标记，取消时保留目标周",
            afterAnimate.contains("if (programmaticWeekJumpToken == jumpToken) programmaticWeekTarget = null")
        )
        assertTrue(
            "用户开始拖拽时放弃程序化目标",
            src.contains("if (isPagerDragged) {\n            programmaticWeekJumpToken += 1\n            programmaticWeekJumpJob?.cancel()\n            programmaticWeekJumpJob = null\n            programmaticWeekTarget = null\n        }")
        )
        assertFalse(
            "不得再保留无条件把 currentPage 写回 selectedWeekState 的旧同步 effect",
            src.contains("LaunchedEffect(pagerState.currentPage, isDayViewMode, pagerRestoreAligned) {\n        if (pagerRestoreAligned && !isDayViewMode) {")
        )
    }

    // ---------- Critic A #3（P3）：旧动画在途 + 新目标=当前页必须接管 ----------

    @Test
    fun weekJumpTakeoverCancelsStaleAnimationWhenNewTargetIsCurrentPage() {
        assertEquals(
            "已在目标页且无旧动画：只清标记",
            WeekJumpTakeover.NONE,
            planWeekJumpTakeover(currentPage = 4, targetPage = 4, hasPendingProgrammaticWeekJump = false, isDayViewMode = false)
        )
        assertEquals(
            "旧动画在途 + 新目标恰为当前已路过的页：必须落位接管，不能只清标记让旧动画继续跑到旧目标",
            WeekJumpTakeover.SCROLL_TO_PAGE,
            planWeekJumpTakeover(currentPage = 4, targetPage = 4, hasPendingProgrammaticWeekJump = true, isDayViewMode = false)
        )
        assertEquals(
            "无旧动画且不在目标页：正常动画跳周",
            WeekJumpTakeover.ANIMATE_TO_PAGE,
            planWeekJumpTakeover(currentPage = 0, targetPage = 15, hasPendingProgrammaticWeekJump = false, isDayViewMode = false)
        )
        assertEquals(
            "旧动画在途且新目标为另一页：取消旧动画后以新目标动画",
            WeekJumpTakeover.ANIMATE_TO_PAGE,
            planWeekJumpTakeover(currentPage = 0, targetPage = 15, hasPendingProgrammaticWeekJump = true, isDayViewMode = false)
        )
        assertEquals(
            "日视图始终直接落位",
            WeekJumpTakeover.SCROLL_TO_PAGE,
            planWeekJumpTakeover(currentPage = 3, targetPage = 7, hasPendingProgrammaticWeekJump = false, isDayViewMode = true)
        )
        assertEquals(
            "日视图 + 旧动画在途 + 当前即目标：同样落位接管",
            WeekJumpTakeover.SCROLL_TO_PAGE,
            planWeekJumpTakeover(currentPage = 7, targetPage = 7, hasPendingProgrammaticWeekJump = true, isDayViewMode = true)
        )
    }

    @Test
    fun weekJumpTakeoverWiringCancelsJobAndScrollsToTarget() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/ScheduleScreen.kt")
        assertTrue("必须持有当前程序化跳周 Job 以便显式取消", src.contains("var programmaticWeekJumpJob by remember { mutableStateOf<Job?>(null) }"))
        assertTrue("jumpToWeek 必须走纯函数接管判定", src.contains("when (planWeekJumpTakeover("))
        val scrollIdx = src.indexOf("WeekJumpTakeover.SCROLL_TO_PAGE -> {")
        val animateIdx = src.indexOf("WeekJumpTakeover.ANIMATE_TO_PAGE -> {")
        assertTrue(scrollIdx >= 0 && animateIdx > scrollIdx)
        val scrollBlock = src.substring(scrollIdx, animateIdx)
        assertTrue("接管分支必须先取消旧动画 Job", scrollBlock.contains("programmaticWeekJumpJob?.cancel()"))
        assertTrue("周网格接管必须立即 scrollToPage 落位新目标", scrollBlock.contains("pagerState.scrollToPage(targetPage)"))
        assertTrue("日视图接管必须 requestScrollToPage 落位", scrollBlock.contains("pagerState.requestScrollToPage(targetPage)"))
        assertTrue("落位完成后按代次清标记", scrollBlock.contains("if (programmaticWeekJumpToken == jumpToken) programmaticWeekTarget = null"))
        val animateBlock = src.substring(animateIdx, (animateIdx + 800).coerceAtMost(src.length))
        assertTrue("正常动画分支也必须先取消旧 Job", animateBlock.contains("programmaticWeekJumpJob?.cancel()"))
        assertFalse(
            "不得保留「已在目标页即只清标记」的旧 else 分支（旧动画会继续跑到旧目标）",
            src.contains("        } else {\n            programmaticWeekTarget = null\n        }\n    }\n    // 用户开始手动拖拽")
        )
    }

    // ---------- F3：星期胶囊 48dp 命中盒 + 单选语义 ----------

    @Test
    fun daySelectorRowUses48dpHitBoxAndRadioSemantics() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/components/ScheduleEditorsAndDialogs.kt")
        val start = src.indexOf("fun DaySelectorRow(")
        assertTrue("找不到 DaySelectorRow", start >= 0)
        val block = src.substring(start, (start + 2400).coerceAtMost(src.length))
        assertTrue("星期行应组成 selectableGroup（单选组）", block.contains(".selectableGroup()"))
        assertTrue(
            "星期胶囊应使用 selectable(selected = …, role = Role.RadioButton)",
            block.contains(".selectable(") && block.contains("selected = selected") && block.contains("role = Role.RadioButton")
        )
        assertTrue("外层命中盒高度应 ≥48dp", block.contains(".heightIn(min = 48.dp)"))
        assertTrue("内层视觉胶囊仍保持 34dp 高", block.contains(".height(34.dp)"))
        assertFalse("不得再用裸 clickable 承担星期点击", block.contains(".clickable { onSelect(d) }"))
        assertTrue(
            "星期文字单行不换行，1.0/1.3× 不折行溢出",
            block.contains("maxLines = 1") && block.contains("softWrap = false")
        )
        assertTrue("点击回调保持 onSelect(d)", block.contains("onClick = { onSelect(d) }"))
        val calls = Regex("DaySelectorRow\\(selectedDay = [^)]*\\)").findAll(src).count()
        assertTrue("4 处调用行为不变（添加/编辑课程、仅调本周、调休源/目标），实际 $calls", calls == 4)
    }

    // ---------- F4：空教室重登后续作同条件查询 ----------

    @Test
    fun emptyRoomQueryResumesOnceAfterReauthWithoutDuplicatingFirstRun() {
        // 普通首次进入：已登录、无结果、尚未自动查过、无续查代次 → 首查照旧。
        assertTrue(
            shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = true,
                isQuerying = false,
                autoQueriedOnEntry = false,
                hasResults = false,
                retryNonce = 0,
                lastHandledRetryNonce = 0
            )
        )
        // 认证过期：结果已被清空，但自动首查标记仍是 true（旧实现因此不再重查）。
        // 重登成功 → 父级 retryNonce 递增 → 必须续查一次。
        assertTrue(
            "重登后即使 autoQueriedOnEntry 已消费，也必须续作一次同条件查询",
            shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = true,
                isQuerying = false,
                autoQueriedOnEntry = true,
                hasResults = false,
                retryNonce = 1,
                lastHandledRetryNonce = 0
            )
        )
        // 同一 retryNonce 已处理过：不得重复触发（避免每次重组/查询结束都再查一次）。
        assertFalse(
            "同一个 retryNonce 只能触发一次续查",
            shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = true,
                isQuerying = false,
                autoQueriedOnEntry = true,
                hasResults = false,
                retryNonce = 1,
                lastHandledRetryNonce = 1
            )
        )
        // 在途互斥：已有查询在跑时不触发（首查或续查都不得并发两次）。
        assertFalse(
            "查询在途时不得再触发首查",
            shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = true,
                isQuerying = true,
                autoQueriedOnEntry = false,
                hasResults = false,
                retryNonce = 0,
                lastHandledRetryNonce = 0
            )
        )
        assertFalse(
            "查询在途时不得再触发续查",
            shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = true,
                isQuerying = true,
                autoQueriedOnEntry = true,
                hasResults = false,
                retryNonce = 1,
                lastHandledRetryNonce = 0
            )
        )
        // 未登录：不查询（等待用户完成认证）。
        assertFalse(
            shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = false,
                isQuerying = false,
                autoQueriedOnEntry = false,
                hasResults = false,
                retryNonce = 1,
                lastHandledRetryNonce = 0
            )
        )
        // 已有结果且无续查代次：保持原有行为，不自动重查。
        assertFalse(
            shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = true,
                isQuerying = false,
                autoQueriedOnEntry = true,
                hasResults = true,
                retryNonce = 0,
                lastHandledRetryNonce = 0
            )
        )
    }

    @Test
    fun portalWiringClearsStaleEmptyRoomResultsAndPassesRetryNonce() {
        // 续查请求只交付一次：未承接（requested > consumed）才非 0；被查询承接后归零，重进面板不会重复查询。
        assertEquals2("尚未承接的续查请求应传给面板", 2, pendingEmptyRoomRetryNonce(requestedNonce = 2, consumedNonce = 1))
        assertEquals2("已被查询承接的续查请求不得再次下发", 0, pendingEmptyRoomRetryNonce(requestedNonce = 2, consumedNonce = 2))
        assertEquals2("无续查请求时传 0", 0, pendingEmptyRoomRetryNonce(requestedNonce = 0, consumedNonce = 0))

        val pane = readMain("java/io/github/rex25415/haiyu/schedule/ui/components/EmptyClassroomPane.kt")
        assertTrue("EmptyClassroomPane 必须新增默认参数 retryNonce = 0（保持其它调用兼容）", pane.contains("retryNonce: Int = 0"))
        assertTrue("EmptyClassroomPane 必须记录已处理的续查代次", pane.contains("var lastHandledRetryNonce by remember { mutableIntStateOf(0) }"))
        assertTrue(
            "自动查询 effect 必须同时以 isLoggedIntoJw / retryNonce / isQuerying 为键",
            pane.contains("LaunchedEffect(isLoggedIntoJw, retryNonce, isQuerying)")
        )
        assertTrue("自动首查/续查判定必须走纯函数", pane.contains("if (!shouldAutoRunEmptyRoomQuery("))

        val portal = readMain(portalPath)
        assertTrue("父级必须持有重登续查代次", portal.contains("var emptyRoomRetryNonce by remember { mutableIntStateOf(0) }"))
        assertTrue("父级必须记录已被查询承接的续查代次", portal.contains("var emptyRoomRetryConsumedNonce by remember { mutableIntStateOf(0) }"))
        val retryIdx = portal.indexOf("\"empty_room\" -> {")
        assertTrue(retryIdx >= 0)
        val retryBlock = portal.substring(retryIdx, (retryIdx + 500).coerceAtMost(portal.length))
        assertTrue("重登成功分支必须递增续查代次（真正续作，不只清错误）", retryBlock.contains("emptyRoomRetryNonce++"))
        assertTrue(
            "EmptyClassroomPane 调用点必须传入尚未承接的 retryNonce",
            portal.contains("retryNonce = pendingEmptyRoomRetryNonce(emptyRoomRetryNonce, emptyRoomRetryConsumedNonce),")
        )
        val executeIdx = portal.indexOf("onExecuteQuery = { campusKeyword")
        assertTrue(executeIdx >= 0)
        val executeBlock = portal.substring(executeIdx, (executeIdx + 900).coerceAtMost(portal.length))
        assertTrue("发起任何查询都必须承接当前续查请求（只交付一次）", executeBlock.contains("emptyRoomRetryConsumedNonce = emptyRoomRetryNonce"))
        val expiredIdx = portal.indexOf("emptyClassroomAuthExpired = true")
        assertTrue(expiredIdx >= 0)
        val expiredBlock = portal.substring((expiredIdx - 300).coerceAtLeast(0), (expiredIdx + 400).coerceAtMost(portal.length))
        assertTrue("查询 AuthExpired 必须清空旧结果列表", expiredBlock.contains("emptyClassroomResults = null"))
        assertTrue("查询 AuthExpired 必须清空旧摘要", expiredBlock.contains("emptyClassroomSummary = \"\""))
        assertTrue("AuthExpired 必须保留持久错误文案", expiredBlock.contains("emptyClassroomQueryError = res.message"))
    }

    // ---------- Critic A #1（P2）：取消跨通道认证后不得永久停在 CHECKING ----------

    @Test
    fun authSheetCancelRechecksOnlyWhenIntentAdvancedAndStillChecking() {
        // 复现路径：CHECKING 中从自查页切到另一通道开认证层（意图推进、旧 verify 作废），用户直接关闭弹层。
        assertTrue(
            "换通道打开认证后用户直接取消（未拒绝、仍停在 CHECKING）必须补一次校验",
            shouldRecheckAfterAuthSheetCancel(
                webVpnDenied = false,
                channelIntentAdvanced = true,
                wasChecking = true,
                sessionStateStillChecking = true
            )
        )
        assertFalse(
            "webVpnDenied=true 保留拒绝态语义，不得改走补校验（拒绝态已被 recordWebVpnDenied 置为 NEEDS_AUTH 时也无需再查）",
            shouldRecheckAfterAuthSheetCancel(
                webVpnDenied = true,
                channelIntentAdvanced = true,
                wasChecking = true,
                sessionStateStillChecking = true
            )
        )
        assertFalse(
            "同一通道打开认证层不会推进意图/作废旧 verify，取消时不应额外重查（原 verify 仍在途）",
            shouldRecheckAfterAuthSheetCancel(
                webVpnDenied = false,
                channelIntentAdvanced = false,
                wasChecking = true,
                sessionStateStillChecking = true
            )
        )
        assertFalse(
            "打开认证层时并非 CHECKING（如 NEEDS_AUTH/NETWORK_ERROR）取消后不应自动重查",
            shouldRecheckAfterAuthSheetCancel(
                webVpnDenied = false,
                channelIntentAdvanced = true,
                wasChecking = false,
                sessionStateStillChecking = true
            )
        )
        assertFalse(
            "关闭时状态已不是 CHECKING（已被新结果/新意图收敛）不再补校验，避免重复 verify",
            shouldRecheckAfterAuthSheetCancel(
                webVpnDenied = false,
                channelIntentAdvanced = true,
                wasChecking = true,
                sessionStateStillChecking = false
            )
        )
    }

    @Test
    fun portalAuthSheetCancelWiringRechecksWithoutTouchingSuccessOrDeniedPaths() {
        val src = readMain(portalPath)
        val openIdx = src.indexOf("fun openAuthSheet(")
        assertTrue(openIdx >= 0)
        val block = src.substring(openIdx, (openIdx + 4200).coerceAtMost(src.length))
        assertTrue("必须先记录通道变更前是否 CHECKING", block.contains("val wasChecking = sessionState == PortalSessionUiState.CHECKING"))
        assertTrue("必须记录本次是否因换通道推进意图", block.contains("val intentAdvanced = channel != activeChannel"))
        assertTrue("仅当 intentAdvanced 时推进 ChannelIntent", block.contains("if (intentAdvanced) {\n            // 目标通道与当前通道不同：这是一次新的通道意图，作废此前在途任务的通道写回权。\n            ChannelIntent.next()\n        }"))
        val dismissIdx = block.indexOf("pendingAutoActionAfterAuth = null")
        val recheckIdx = block.indexOf("if (shouldRecheckAfterAuthSheetCancel(")
        assertTrue("取消回调（onDismissed）中必须做补校验判定", dismissIdx >= 0 && recheckIdx > dismissIdx)
        val recheckBlock = block.substring(recheckIdx, (recheckIdx + 620).coerceAtMost(block.length))
        assertTrue("判定入参须固定为 webVpnDenied/intentAdvanced/wasChecking/实时 sessionState==CHECKING",
            recheckBlock.contains("webVpnDenied = webVpnDenied") &&
                recheckBlock.contains("channelIntentAdvanced = intentAdvanced") &&
                recheckBlock.contains("wasChecking = wasChecking") &&
                recheckBlock.contains("sessionStateStillChecking = sessionState == PortalSessionUiState.CHECKING"))
        assertTrue("补校验必须走 verifySessionNow 的非强制/不自动续作/不弹新认证层参数",
            recheckBlock.contains("verifySessionNow(activeChannel, false, false, false, \"正在重新校验连接...\")"))
        assertTrue("认证成功回调仍必须先 next() 再 verify 新代次（不得被补校验影响）",
            block.contains("ChannelIntent.next()\n                activeChannel = authedChannel"))
        assertFalse("拒绝态语义（webVpnDenied）不得被补校验绕过或覆盖",
            block.contains("if (shouldRecheckAfterAuthSheetCancel(\n                        webVpnDenied = false"))
        // 成功回调（onAuthCompleted）与取消回调（onDismissed）是两个独立 lambda；补校验只允许出现在取消回调里。
        val successIdx = block.indexOf("{ authedChannel ->")
        assertTrue(successIdx in 0 until dismissIdx)
        assertTrue("补校验判定不得出现在认证成功回调里", recheckIdx > dismissIdx && dismissIdx > successIdx)
        assertTrue("拒绝提示文案/状态写入仍保留在取消回调", block.contains("sessionStatusHint = OffCampusAccessGuide.DENIED_SHORT_REASON"))
    }

    // ---------- Critic A #2（P3）：startSyncFlow 旧意图的页面 UI/副作用门控 ----------

    @Test
    fun startSyncFlowGatesEvalBannerAndProbeTriggerByChannelIntent() {
        val src = readMain(portalPath)
        val start = src.indexOf("fun startSyncFlow(mode: String) {")
        val end = src.indexOf("verifySessionNow = { channel, forceReverify", start)
        assertTrue("找不到 startSyncFlow 区块", start >= 0 && end > start)
        val block = src.substring(start, end)
        assertTrue(
            "成绩同步的评教拦截横幅必须按 writeBack.applyChannelState 门控",
            block.contains("if (writeBack.applyChannelState && res.evalInterceptMessage != null) {\n                    evalInterceptBanner = res.evalInterceptMessage\n                }")
        )
        assertFalse(
            "不得保留未门控的 evalInterceptMessage 横幅写入",
            block.contains("if (res.evalInterceptMessage != null) evalInterceptBanner = res.evalInterceptMessage")
        )
        assertTrue(
            "读取学年学期的 EvalIntercept 横幅同样必须门控",
            block.contains("if (channelWriteBackPolicy(intentToken).applyChannelState) {\n                        evalInterceptBanner = opts.message\n                    }")
        )
        assertTrue(
            "旧意图的网络失败不得再触发探测/自动改道",
            block.contains("if (opts.isNetworkError && flowChannel == SyncChannel.ON_CAMPUS &&\n                        channelWriteBackPolicy(intentToken).applyChannelState\n                    ) {\n                        probeTrigger++\n                    }")
        )
        assertTrue(
            "数据落库/结果提示不受门控（成绩仍落库）",
            block.contains("onGradesSynced(") && block.contains("onPendingSyncCompletionChanged(")
        )
        assertTrue("失败/拦截提示仍照常给出", block.contains("onShowMessage("))

        // 行为侧：旧代次策略确实禁用页面 UI 写回（复用生产纯函数验证）。
        val taskToken = ChannelIntent.current()
        assertTrue("切通道前任务可写页面 UI", channelWriteBackPolicy(taskToken).applyChannelState)
        ChannelIntent.next()
        val afterSwitch = channelWriteBackPolicy(taskToken)
        assertFalse("切通道后旧成绩同步不得再写页面横幅/触发副作用", afterSwitch.applyChannelState)
        assertTrue("但数据落库仍允许", afterSwitch.applyData)
    }

    private fun assertEquals2(message: String, expected: Int, actual: Int) {
        org.junit.Assert.assertEquals(message, expected, actual)
    }
}
