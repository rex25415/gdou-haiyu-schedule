package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import io.github.rex25415.haiyu.schedule.sync.OffCampusAccessGuide
import io.github.rex25415.haiyu.schedule.sync.PortalChannelSelection
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 第 11 轮登录链路纯函数 + 接线护栏（r11-login-flow）。
 * 行为断言直接调用生产纯函数 [PortalChannelSelection]；源码护栏仅用于确认页面/首页快刷确实接到这些函数，
 * 不替代行为测试。
 */
class Round11LoginFlowTest {

    // C3 的共享手选状态是进程级 @Volatile：每个用例前后都复位，避免测试间互相污染。
    @Before
    fun resetSharedManualSelectionBefore() {
        PortalChannelSelection.resetManualSelectionForTests()
    }

    @After
    fun resetSharedManualSelectionAfter() {
        PortalChannelSelection.resetManualSelectionForTests()
    }

    // ---------- L7：初始通道（校园网优先，默认偏好/空缓存不得先弹 WebVPN） ----------

    @Test
    fun freshCampusProbeWinsOverNewInstallDefaultPreference() {
        // 新装：preferOffCampusChannel 默认 true、无缓存、无 lastReady；探针新鲜结果=校园网可直连。
        val resolved = PortalChannelSelection.resolveInitialChannel(
            lastReadyChannel = null,
            preferOffCampusChannel = true,
            freshProbeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            cellularOnly = false
        )
        assertEquals(SyncChannel.ON_CAMPUS, resolved)
    }

    @Test
    fun freshCampusProbeWinsOverPreviousWebVpnLastReadyChannel() {
        val resolved = PortalChannelSelection.resolveInitialChannel(
            lastReadyChannel = SyncChannel.WEBVPN,
            preferOffCampusChannel = true,
            freshProbeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            cellularOnly = false
        )
        assertEquals(SyncChannel.ON_CAMPUS, resolved)
    }

    @Test
    fun cellularOnlyDefaultsToWebVpn() {
        val resolved = PortalChannelSelection.resolveInitialChannel(
            lastReadyChannel = null,
            preferOffCampusChannel = false,
            freshProbeState = null,
            cellularOnly = true
        )
        assertEquals(SyncChannel.WEBVPN, resolved)
        // 纯蜂窝时即使上次成功记录是校园网直连，也应先走校外通道。
        assertEquals(
            SyncChannel.WEBVPN,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.ON_CAMPUS,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                cellularOnly = true
            )
        )
    }

    @Test
    fun offCampusProbeDefaultsToWebVpn() {
        val resolved = PortalChannelSelection.resolveInitialChannel(
            lastReadyChannel = null,
            preferOffCampusChannel = true,
            freshProbeState = CampusNetworkState.OFF_CAMPUS_ONLY,
            cellularOnly = false
        )
        assertEquals(SyncChannel.WEBVPN, resolved)
    }

    @Test
    fun manualWebVpnSelectionIsPreservedEvenWhenCampusProbeReady() {
        val resolved = PortalChannelSelection.resolveInitialChannel(
            lastReadyChannel = null,
            preferOffCampusChannel = true,
            freshProbeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            cellularOnly = false,
            manualOffCampusSelected = true
        )
        assertEquals(SyncChannel.WEBVPN, resolved)
    }

    @Test
    fun unknownProbeOnWifiDoesNotPreselectWebVpnFromDefaultPreference() {
        // 无新鲜探针（空缓存 / 探测中）且非蜂窝：不得因默认 preferOffCampusChannel=true 先弹 WebVPN。
        for (state in listOf(null, CampusNetworkState.PROBING, CampusNetworkState.OFFLINE_OR_BLOCKED)) {
            val resolved = PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = null,
                preferOffCampusChannel = true,
                freshProbeState = state,
                cellularOnly = false
            )
            assertEquals("state=$state", SyncChannel.ON_CAMPUS, resolved)
        }
    }

    @Test
    fun lastReadyChannelStillHonoredWithoutFreshProbe() {
        assertEquals(
            SyncChannel.ON_CAMPUS,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.ON_CAMPUS,
                preferOffCampusChannel = true,
                freshProbeState = null,
                cellularOnly = false
            )
        )
        assertEquals(
            SyncChannel.WEBVPN,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.WEBVPN,
                preferOffCampusChannel = true,
                freshProbeState = null,
                cellularOnly = false
            )
        )
        assertEquals(
            SyncChannel.WEBVPN,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.WFW_LEGACY,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                cellularOnly = false
            )
        )
        // 仅显式实验开关（不接生产）可回到 WFW。
        assertEquals(
            SyncChannel.WFW_LEGACY,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.WFW_LEGACY,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                cellularOnly = false,
                experimentalAllowLegacyWfw = true
            )
        )
    }

    // ---------- L9：探针自动恢复校园网直连，不被拒绝状态阻挡 ----------

    @Test
    fun autoRestoreOnCampusReadyEvenAfterWebVpnDenied() {
        val restore = PortalChannelSelection.shouldAutoRestoreToCampus(
            probeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            currentlyOffCampus = true,
            manualChannelSelected = false,
            sessionReady = false,
            lastWebVpnDenied = true
        )
        assertTrue("被 WebVPN 拒绝后回到校园网 Wi-Fi，应自动恢复校园网直连", restore)
    }

    @Test
    fun autoRestoreRespectsManualSelectionAndReadySession() {
        assertFalse(
            "用户手动选的校外通道不得被探针自动切走",
            PortalChannelSelection.shouldAutoRestoreToCampus(
                probeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                currentlyOffCampus = true,
                manualChannelSelected = true,
                sessionReady = false
            )
        )
        assertFalse(
            "已连接时不自动重验",
            PortalChannelSelection.shouldAutoRestoreToCampus(
                probeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                currentlyOffCampus = true,
                manualChannelSelected = false,
                sessionReady = true
            )
        )
        assertFalse(
            "已在校园网通道无需恢复",
            PortalChannelSelection.shouldAutoRestoreToCampus(
                probeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                currentlyOffCampus = false,
                manualChannelSelected = false,
                sessionReady = false
            )
        )
        for (state in listOf(null, CampusNetworkState.PROBING, CampusNetworkState.OFF_CAMPUS_ONLY, CampusNetworkState.OFFLINE_OR_BLOCKED)) {
            assertFalse(
                "state=$state 不得恢复校园网直连",
                PortalChannelSelection.shouldAutoRestoreToCampus(
                    probeState = state,
                    currentlyOffCampus = true,
                    manualChannelSelected = false,
                    sessionReady = false
                )
            )
        }
    }

    // ---------- 源码接线护栏（tripwire，非行为证明） ----------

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

    private fun readMain(relative: String): String = File(mainDir(), relative).readText(Charsets.UTF_8)

    @Test
    fun syncPortalScreenInitialChannelUsesFreshProbePureFunction() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue(src.contains("PortalChannelSelection.resolveInitialChannel("))
        assertTrue(src.contains("getFreshCachedProbe(context, maxAgeMs = 45_000L)"))
        assertTrue(
            "手动选中的校外 WebVPN 在同一页面重建后应保留（saveable 标记并传入纯函数）",
            src.contains("var manualChannelSelected by rememberSaveable { mutableStateOf(false) }") &&
                src.contains("manualOffCampusSelected = manualChannelSelected && settings.preferOffCampusChannel")
        )
        assertTrue(
            "初始选路不得再直接用 preferOffCampusChannel 二元决定 WEBVPN",
            !src.contains("NetworkChannelProbe.shouldPreferOffCampusImmediately(context) || settings.preferOffCampusChannel")
        )
    }

    @Test
    fun homeQuickRefreshUsesFreshProbePureFunction() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSync.kt")
        assertTrue(src.contains("PortalChannelSelection.resolveInitialChannel("))
        assertTrue(src.contains("NetworkChannelProbe.getFreshCachedProbe(context"))
        assertTrue(
            "快捷刷新不得再按上次通道/偏好二元直接选 WEBVPN",
            !src.contains("else -> if (snap.settings.preferOffCampusChannel) SyncChannel.WEBVPN else SyncChannel.ON_CAMPUS")
        )
    }

    @Test
    fun probeAutoRestoreUsesPureFunctionAndClearsDeniedState() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue(src.contains("PortalChannelSelection.onProbeResult("))
        assertFalse(
            "降级/恢复判定应统一走纯函数，不得再保留内联分支",
            src.contains("NetworkChannelProbe.shouldAutoFallbackToOffCampus(activeChannel.isOffCampus, probe.state)")
        )
        // 自动改道分支内：复位手选（C4）、清理拒绝状态、关闭自动打开的认证层、清 pending。
        val idx = src.indexOf("PortalChannelSelection.onProbeResult(")
        assertTrue(idx >= 0)
        val branch = src.substring(idx, (idx + 2600).coerceAtMost(src.length))
        assertTrue("自动降级/恢复后应复位手选标记", branch.contains("manualChannelSelected = false"))
        assertTrue(
            "复位后的手选状态必须同步到进程内共享对象",
            branch.contains("PortalChannelSelection.updateManualSelection(false, settings.preferOffCampusChannel)")
        )
        assertTrue("恢复校园网直连后应清 lastWebVpnDenied", branch.contains("lastWebVpnDenied = false"))
        assertTrue("自动改道前须关闭已自动打开的认证弹层", branch.contains("onCancelAuthSheet()"))
        assertTrue("自动改道后清理 pending", branch.contains("pendingAutoActionAfterAuth = null"))
        assertTrue(
            "自动改道后按新通道写回偏好",
            branch.contains("onUpdateChannelPrefs(transition.nextChannel.isOffCampus, settings.preferDesktopUa, false)")
        )
    }

    // ---------- L8：被拒后空教室登录入口不再重开 WebVPN 认证层 ----------

    @Test
    fun emptyClassroomLoginAfterDenialDoesNotReopenAuthSheet() {
        assertNull(
            "已被 WebVPN 拒绝后，空教室登录入口不得再给出认证弹层目标",
            OffCampusAccessGuide.emptyClassroomLoginResumeUrl(
                lastWebVpnDenied = true,
                currentResumeUrl = "https://webvpn.gdou.edu.cn/wengine-vpn/denied"
            )
        )
        // 普通未登录仍沿用当前续登地址（不是硬编码的 WebVPN 起始页）。
        val normal = "https://jw.gdou.edu.cn/sso/jziotlogin"
        assertEquals(
            normal,
            OffCampusAccessGuide.emptyClassroomLoginResumeUrl(lastWebVpnDenied = false, currentResumeUrl = normal)
        )
        // 普通未登录若当前是 WebVPN，续登地址同样来自调用方传入的当前地址。
        assertEquals(
            SyncChannel.WEBVPN.authStartUrl(),
            OffCampusAccessGuide.emptyClassroomLoginResumeUrl(
                lastWebVpnDenied = false,
                currentResumeUrl = SyncChannel.WEBVPN.authStartUrl()
            )
        )
    }

    @Test
    fun emptyClassroomPaneCopyMentionsPermissionAndShareCodeWayOut() {
        val pane = readMain("java/io/github/rex25415/haiyu/schedule/ui/components/EmptyClassroomPane.kt")
        val idx = pane.indexOf("尚未登录广海教务会话")
        assertTrue(idx >= 0)
        val block = pane.substring(idx, (idx + 900).coerceAtMost(pane.length))
        assertTrue("未登录文案应说明校外 WebVPN 需校园网 / VPN 权限", block.contains("校园网 / VPN 权限"))
        assertTrue("未登录文案应给出同班分享码出路", block.contains("导入同班分享码"))
        assertTrue("未登录文案应给出回校校园网直连出路", block.contains("校园网直连"))

        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        val idx2 = screen.indexOf("OffCampusAccessGuide.emptyClassroomLoginResumeUrl(")
        assertTrue(idx2 >= 0)
        val goBlock = screen.substring(idx2, (idx2 + 900).coerceAtMost(screen.length))
        assertTrue(goBlock.contains("if (resumeUrl == null)"))
        assertTrue(goBlock.contains("OffCampusAccessGuide.DENIED_SHORT_REASON"))
    }

    // ---------- L10：被拒后资格自查弹窗主按钮改为导入分享码 ----------

    @Test
    fun guideDialogPrimaryActionBecomesShareCodeWhenDenied() {
        assertEquals(
            OffCampusAccessGuide.GuidePrimaryAction.OPEN_WEBVPN,
            OffCampusAccessGuide.guidePrimaryAction(lastWebVpnDenied = false)
        )
        assertEquals(
            OffCampusAccessGuide.GuidePrimaryAction.OPEN_SHARE_CODE,
            OffCampusAccessGuide.guidePrimaryAction(lastWebVpnDenied = true)
        )
    }

    @Test
    fun guideDialogAndCallSiteWireDeniedState() {
        val dialog = readMain("java/io/github/rex25415/haiyu/schedule/ui/components/OffCampusGuideDialog.kt")
        assertTrue(dialog.contains("lastWebVpnDenied: Boolean = false"))
        assertTrue(dialog.contains("OffCampusAccessGuide.guidePrimaryAction(lastWebVpnDenied)"))
        assertTrue("被拒时主按钮应调用分享码导入回调", dialog.contains("onClick = onOpenShareCode"))
        assertTrue("被拒时 WebVPN 登录应保留为次按钮", dialog.contains("已开通？去 WebVPN 登录"))
        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        val call = screen.indexOf("OffCampusGuideDialog(")
        assertTrue(call >= 0)
        val block = screen.substring(call, (call + 3500).coerceAtMost(screen.length))
        assertTrue("调用点必须传入 lastWebVpnDenied = lastWebVpnDenied", block.contains("lastWebVpnDenied = lastWebVpnDenied"))
    }

    // ---------- U1 / U3 / U4：登录页触控、换行与回前台校准（Compose 结构源码护栏） ----------

    @Test
    fun loginCardFreeLinksWrapAndHave48dpTouchTargets() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        val idx = src.indexOf("没开校园网？导入分享码")
        assertTrue(idx >= 0)
        val before = src.substring((idx - 1000).coerceAtLeast(0), idx)
        val after = src.substring(idx, (idx + 1600).coerceAtMost(src.length))
        assertTrue("两条免费出路应放在可换行 FlowRow 内", before.contains("FlowRow("))
        assertTrue("分享码文字链不得再 maxLines=1 裁切", !after.substring(0, after.indexOf("了解校外访问资格").coerceAtLeast(0)).contains("maxLines = 1"))
        val linksBlock = src.substring(
            src.lastIndexOf("FlowRow(", idx),
            (idx + 1500).coerceAtMost(src.length)
        )
        assertTrue("分享码与资格自查两枚 TextButton 均需 >=48dp 命中", Regex("heightIn\\(min = 48\\.dp\\)").findAll(linksBlock).count() >= 2)
    }

    @Test
    fun evalInterceptBannerCloseIs48dpIconButton() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        val start = src.indexOf("if (evalInterceptBanner != null)")
        val end = src.indexOf("// Contextual Campus-Wi-Fi faster-route tip", start)
        assertTrue(start >= 0 && end > start)
        val block = src.substring(start, end)
        assertTrue("评价拦截横幅关闭键改为 IconButton", block.contains("IconButton("))
        assertTrue(block.contains("Modifier.size(48.dp)"))
        assertFalse("不得再让 18dp 图标自身承担点击", block.contains(".clickable { evalInterceptBanner = null }"))
    }

    @Test
    fun freshnessTickerPausesOffResumedAndCalibratesImmediatelyOnReturn() {
        val src = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        val start = src.indexOf("var freshnessNowMs by remember")
        assertTrue(start >= 0)
        val block = src.substring(start, (start + 700).coerceAtMost(src.length))
        val resumeIdx = block.indexOf("repeatOnLifecycle(Lifecycle.State.RESUMED)")
        assertTrue("freshness ticker 必须在 repeatOnLifecycle(RESUMED) 内", resumeIdx > 0)
        val firstRefresh = block.indexOf("freshnessNowMs = System.currentTimeMillis()", resumeIdx)
        val firstDelay = block.indexOf("delay(60_000L)", resumeIdx)
        assertTrue("进入 RESUMED 后应在任何 delay 之前立即校准一次", firstRefresh in (resumeIdx + 1) until firstDelay)
        assertTrue("不得再保留裸 LaunchedEffect(Unit) while(true)+delay 的旧 ticker", !block.contains("LaunchedEffect(Unit)"))
    }

    @Test
    fun guideDialogBottomLinksWrapAndMeet48dp() {
        val dialog = readMain("java/io/github/rex25415/haiyu/schedule/ui/components/OffCampusGuideDialog.kt")
        val idx = dialog.indexOf("Text(\"浏览器打开 WebVPN\"")
        assertTrue(idx >= 0)
        val before = dialog.substring((idx - 2000).coerceAtLeast(0), idx)
        assertTrue("弹窗底部次按钮改为可换行 FlowRow", before.contains("FlowRow("))
        val start = dialog.lastIndexOf("FlowRow(", idx)
        val block = dialog.substring(start, (idx + 1300).coerceAtMost(dialog.length))
        assertTrue("弹窗底部各 TextButton 需 >=48dp 命中", Regex("heightIn\\(min = 48\\.dp\\)").findAll(block).count() >= 3)
    }

    // ---------- L12 / L4 / L14：文案口径与通道/URL 一致性 ----------

    @Test
    fun shortChannelLabelDistinguishesWfwAndMatchesMainCardAndDiagnostics() {
        assertEquals("校园网直连", OffCampusAccessGuide.shortChannelLabel(SyncChannel.ON_CAMPUS))
        assertEquals("校外 WebVPN", OffCampusAccessGuide.shortChannelLabel(SyncChannel.WEBVPN))
        val wfw = OffCampusAccessGuide.shortChannelLabel(SyncChannel.WFW_LEGACY)
        assertTrue("WFW 短标签必须显示兼容通道而不是冒充 WebVPN", wfw.contains("兼容通道"))
        assertFalse(wfw.contains("WebVPN"))
        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue("主卡短标签使用统一 helper", screen.contains("val shortChannelLabel = OffCampusAccessGuide.shortChannelLabel(activeChannel)"))
        assertTrue("诊断通道标签须与主卡同源", screen.contains("channelLabel = OffCampusAccessGuide.shortChannelLabel(activeChannel)"))
    }

    @Test
    fun offlineBannerNoLongerPromisesPermissionFreeOffCampusAccess() {
        val off = OffCampusAccessGuide.offlineBannerText(
            isOffCampusChannel = true,
            channelLabel = OffCampusAccessGuide.shortChannelLabel(SyncChannel.WEBVPN)
        )
        assertFalse("旧句『校外使用无需连接校园网』不得再现", off.contains("校外使用无需连接校园网"))
        assertTrue("应说明 WebVPN 仍需账号已开通权限", off.contains("WebVPN 仍需账号已开通校园网 / VPN 权限"))
        assertTrue("应给出回校直连出路", off.contains("回校直连"))
        assertTrue("应给出同班分享码出路", off.contains("导入同班分享码"))
        val wfw = OffCampusAccessGuide.offlineBannerText(
            isOffCampusChannel = true,
            channelLabel = OffCampusAccessGuide.shortChannelLabel(SyncChannel.WFW_LEGACY)
        )
        assertTrue("WFW 断网横幅也显示兼容通道，而不是冒充 WebVPN", wfw.contains("兼容通道"))
        val campus = OffCampusAccessGuide.offlineBannerText(
            isOffCampusChannel = false,
            channelLabel = OffCampusAccessGuide.shortChannelLabel(SyncChannel.ON_CAMPUS)
        )
        assertTrue(campus.contains("校园网认证"))
    }

    @Test
    fun diagnosticTextDescribesOffCampusProbeAsEntryReachabilityNotPermission() {
        val text = OffCampusAccessGuide.buildDiagnosticText(
            channelLabel = OffCampusAccessGuide.shortChannelLabel(SyncChannel.WEBVPN),
            sessionStateLabel = "未登录",
            sessionLatencyMs = null,
            probe = NetworkProbeResult(state = CampusNetworkState.OFF_CAMPUS_ONLY, isOnWifi = false, wfwLatencyMs = 90L),
            cellularOnly = false,
            termLabel = "2026-2027 第一学期",
            yearCode = "2026",
            semesterCode = "3",
            freshness = "尚未同步",
            cachedMenuCount = 0,
            lastDiagnosticBrief = null,
            lastWebVpnDenied = false,
            sessionReady = false
        )
        assertTrue("只能说明网关入口可达，权限另验", text.contains("校外网关入口可达（账号权限另验）"))
        assertFalse("不得把门户根可达说成通道可用", text.contains("校外通道可用（需 WebVPN）"))
    }

    @Test
    fun primaryAuthTargetAndClearedResumeUrlFollowActiveChannelIncludingWfw() {
        for (channel in SyncChannel.values()) {
            val clearedUrl = PortalChannelSelection.resumeUrlAfterClearingAuthCache(channel)
            assertEquals("清缓存后的续登地址应属于当前通道 $channel", channel.authStartUrl(), clearedUrl)
            val target = PortalChannelSelection.primaryAuthTarget(channel, clearedUrl)
            assertEquals("主 CTA 目标通道不得被二元压成 WEBVPN", channel, target.channel)
            assertEquals("主 CTA 起始 URL 必须与目标通道同源", channel.authStartUrl(), target.resumeUrl)
            assertEquals(
                "续登地址为空时退回当前通道认证起点",
                channel.authStartUrl(),
                PortalChannelSelection.primaryAuthTarget(channel, "").resumeUrl
            )
        }
        // WFW 场景具体断言：不再出现 WEBVPN 频道 + WFW CAS 起始页的错配。
        val wfwCleared = PortalChannelSelection.resumeUrlAfterClearingAuthCache(SyncChannel.WFW_LEGACY)
        val wfwTarget = PortalChannelSelection.primaryAuthTarget(SyncChannel.WFW_LEGACY, wfwCleared)
        assertEquals(SyncChannel.WFW_LEGACY, wfwTarget.channel)
        assertEquals(SyncChannel.WFW_LEGACY.authStartUrl(), wfwTarget.resumeUrl)
        assertTrue(wfwTarget.resumeUrl != SyncChannel.WEBVPN.authStartUrl())
        // 已有自定义续登地址时保持原样。
        val custom = "https://jw.gdou.edu.cn/sso/jziotlogin"
        assertEquals(custom, PortalChannelSelection.primaryAuthTarget(SyncChannel.ON_CAMPUS, custom).resumeUrl)
    }

    @Test
    fun screenAndHomeWireL4L12L14Fixes() {
        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue(screen.contains("PortalChannelSelection.primaryAuthTarget(activeChannel, lastAuthResumeUrl)"))
        assertTrue(screen.contains("PortalChannelSelection.resumeUrlAfterClearingAuthCache(activeChannel)"))
        assertFalse(
            "主 CTA 不得再把除校园网外一律压成 WEBVPN",
            screen.contains("val targetCh = if (activeChannel == SyncChannel.ON_CAMPUS) SyncChannel.ON_CAMPUS else SyncChannel.WEBVPN")
        )
        assertTrue(
            "分段标签应说明 WebVPN 需校园网权限（两行居中排版避免孤字折行）",
            screen.contains("\"校外 WebVPN\"") && screen.contains("\"需校园网权限\"")
        )
        assertTrue("断网横幅使用统一 helper", screen.contains("OffCampusAccessGuide.offlineBannerText("))
        assertTrue(screen.contains("不确定有没有校外权限？点此「校外访问资格自查」›"))
        assertFalse("诊断入口不再只对被拒者说话", screen.contains("被 WebVPN 拒绝 / 看不懂？"))

        val home = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSync.kt")
        assertTrue(
            "首页快刷 denied toast 须用 deniedReason 归一",
            home.contains("showToast(OffCampusAccessGuide.deniedReason(outcome.reason, outcome.isWebVpnDenied))")
        )
        assertFalse("首页快刷不得再直接展示引擎旧 reason", home.contains("showToast(outcome.reason)"))
    }

    // ---------- Critic 收尾：F1 首帧等探针/关弹层、F3 旧 WFW 偏好、C3 共享手选、C4 自动改道复位 ----------

    @Test
    fun firstFrameAutoStartAwaitsRealProbeOnlyWhenNeeded() {
        assertTrue(
            "autoStart + 无新鲜探针 + 非手选 + 非外部触发：必须先等真实探针再 verify/openAuthSheet",
            PortalChannelSelection.shouldAwaitProbeBeforeAutoStart(
                autoStartSyncOnEnter = true,
                hasFreshProbe = false,
                manualChannelSelected = false,
                externalAuthTriggerNonce = 0
            )
        )
        assertFalse(
            "autoStartOnEnter=false 的普通入口不等待、不延迟",
            PortalChannelSelection.shouldAwaitProbeBeforeAutoStart(
                autoStartSyncOnEnter = false,
                hasFreshProbe = false,
                manualChannelSelected = false,
                externalAuthTriggerNonce = 0
            )
        )
        assertFalse(
            "手动选过 WebVPN 不等待、不重复弹层",
            PortalChannelSelection.shouldAwaitProbeBeforeAutoStart(
                autoStartSyncOnEnter = true,
                hasFreshProbe = false,
                manualChannelSelected = true,
                externalAuthTriggerNonce = 0
            )
        )
        assertFalse(
            "已有 45s 新鲜探针不等待",
            PortalChannelSelection.shouldAwaitProbeBeforeAutoStart(
                autoStartSyncOnEnter = true,
                hasFreshProbe = true,
                manualChannelSelected = false,
                externalAuthTriggerNonce = 0
            )
        )
        assertFalse(
            "外部认证触发由既有 externalAuthTrigger 流程处理，不在此等待",
            PortalChannelSelection.shouldAwaitProbeBeforeAutoStart(
                autoStartSyncOnEnter = true,
                hasFreshProbe = false,
                manualChannelSelected = false,
                externalAuthTriggerNonce = 3
            )
        )
        // F1 核心组合：未知探针时先落的 ON_CAMPUS 只是临时默认；真实探针回 OFF_CAMPUS_ONLY 后必须解析为 WEBVPN，
        // 而不是用临时默认去打开校园网认证层。
        assertEquals(
            SyncChannel.ON_CAMPUS,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = null,
                preferOffCampusChannel = true,
                freshProbeState = null,
                cellularOnly = false
            )
        )
        assertEquals(
            SyncChannel.WEBVPN,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = null,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                cellularOnly = false
            )
        )
        assertEquals(
            SyncChannel.ON_CAMPUS,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = null,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                cellularOnly = false
            )
        )
    }

    @Test
    fun firstFrameAwaitAndCancelAuthSheetAreWired() {
        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue(screen.contains("onCancelAuthSheet: () -> Unit = {}"))
        assertTrue(screen.contains("PortalChannelSelection.shouldAwaitProbeBeforeAutoStart("))
        assertTrue(screen.contains("val entryProbeGate = remember { CompletableDeferred<NetworkProbeResult>() }"))

        val initStart = screen.indexOf("LaunchedEffect(Unit)")
        assertTrue(initStart >= 0)
        val initBlock = screen.substring(initStart, (initStart + 2800).coerceAtMost(screen.length))
        val awaitIdx = initBlock.indexOf("val probe = entryProbeGate.await()")
        val resolveIdx = initBlock.indexOf("PortalChannelSelection.resolveInitialChannel(", awaitIdx.coerceAtLeast(0))
        val verifyIdx = initBlock.indexOf("verifySessionNow(activeChannel, false, true, true, \"正在连接广海教务...\")")
        assertTrue("autoStart 首帧必须先 await 真实探针", awaitIdx > 0)
        assertTrue("拿到探针后必须重新 resolveInitialChannel 决定通道/续登地址", resolveIdx > awaitIdx)
        assertTrue("重新选路必须发生在 verifySessionNow 之前", verifyIdx > resolveIdx)

        val probeStart = screen.indexOf("LaunchedEffect(probeTrigger)")
        assertTrue(probeStart >= 0)
        val probeBlock = screen.substring(probeStart, (probeStart + 3200).coerceAtMost(screen.length))
        assertTrue("探针协程必须把同一结果交给首帧等待方", probeBlock.contains("entryProbeGate.complete(probe)"))
        assertTrue(
            "首帧等待方负责统一选路/校验时，探针协程不得再重复改道/弹层",
            probeBlock.contains("if (initialAutoStartAwaitingProbe) {") && probeBlock.contains("return@LaunchedEffect")
        )

        val transIdx = screen.indexOf("val transition = PortalChannelSelection.onProbeResult(")
        assertTrue(transIdx >= 0)
        val transBlock = screen.substring(transIdx, (transIdx + 2500).coerceAtMost(screen.length))
        assertTrue("仅在自动降级/自动恢复分支关闭已开认证弹层", transBlock.contains("onCancelAuthSheet()"))
        assertTrue("自动改道清理 pending", transBlock.contains("pendingAutoActionAfterAuth = null"))
        assertTrue("自动降级/恢复后复位手选并同步共享状态", transBlock.contains("manualChannelSelected = false") &&
            transBlock.contains("PortalChannelSelection.updateManualSelection(false, settings.preferOffCampusChannel)"))

        val app = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        val cancelIdx = app.indexOf("onCancelAuthSheet = {")
        assertTrue("HaiyuApp 必须向 SyncPortalScreen 接上 onCancelAuthSheet", cancelIdx >= 0)
        val cancelBlock = app.substring(cancelIdx, (cancelIdx + 500).coerceAtMost(app.length))
        val closeIdx = cancelBlock.indexOf("},")
        val cancelLambda = cancelBlock.substring(0, if (closeIdx > 0) closeIdx else cancelBlock.length)
        assertTrue(cancelLambda.contains("activeWebSheetSession = null"))
        assertTrue(cancelLambda.contains("activeWebSheetDenied = false"))
        assertFalse("取消自动弹层不得调用 onDismissed（避免误记 WebVPN 被拒）", cancelLambda.contains("onDismissed"))
    }

    @Test
    fun legacyWfwPreferenceNeverSelectsWfwInProduction() {
        // F3：旧持久化 preferOffCampusChannel=true + preferLegacyWfw=true 的升级用户；
        // 生产调用点不再把该设置传给选路（实验参数默认 false），任何默认/手选/蜂窝/校外路径都不得得到 WFW。
        for (state in listOf(null, CampusNetworkState.PROBING, CampusNetworkState.OFF_CAMPUS_ONLY, CampusNetworkState.OFFLINE_OR_BLOCKED)) {
            assertEquals(
                "state=$state 旧设置默认选路应为 WEBVPN",
                SyncChannel.WEBVPN,
                PortalChannelSelection.resolveInitialChannel(
                    lastReadyChannel = null,
                    preferOffCampusChannel = true,
                    freshProbeState = state,
                    cellularOnly = true
                )
            )
            assertEquals(
                "state=$state 旧设置下手选校外也应为 WEBVPN",
                SyncChannel.WEBVPN,
                PortalChannelSelection.resolveInitialChannel(
                    lastReadyChannel = null,
                    preferOffCampusChannel = true,
                    freshProbeState = state,
                    cellularOnly = false,
                    manualOffCampusSelected = true
                )
            )
        }
        assertEquals(
            SyncChannel.WEBVPN,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.WFW_LEGACY,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                cellularOnly = false
            )
        )
        // 只有显式实验开关（不接生产）才可能得到 WFW_LEGACY。
        assertEquals(
            SyncChannel.WFW_LEGACY,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = null,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                cellularOnly = false,
                experimentalAllowLegacyWfw = true
            )
        )
        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        val home = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSync.kt")
        assertFalse("SyncPortalScreen 不得再把持久 preferLegacyWfw 传给 WebSheet/选路", screen.contains("preferLegacyWfw = settings.preferLegacyWfw"))
        assertFalse("HaiyuAppSync 不得再把持久 preferLegacyWfw 传给选路", home.contains("preferLegacyWfw = snap.settings.preferLegacyWfw"))
        assertTrue("openAuthSheet/openFullBrowser/quickRefresh 的 WebSheet 调用均应显式 preferLegacyWfw=false", Regex("preferLegacyWfw = false").findAll(screen).count() >= 3)
        assertFalse("生产选路不得启用实验 WFW 开关", screen.contains("experimentalAllowLegacyWfw = true") || home.contains("experimentalAllowLegacyWfw = true"))
    }

    @Test
    fun homeQuickRefreshHonorsSharedManualOffCampusSelection() {
        // C3：校园网内手选「校外 WebVPN」后（manual=true, pref=true），首页快刷即使探针为校园网可直连，
        // 也必须把 manualOffCampusSelected 传给纯函数并继续走 WEBVPN。
        PortalChannelSelection.updateManualSelection(manualChannelSelected = true, preferOffCampusChannel = true)
        assertTrue(PortalChannelSelection.manualOffCampusSelected)
        val homeChannel = PortalChannelSelection.resolveInitialChannel(
            lastReadyChannel = SyncChannel.WEBVPN,
            preferOffCampusChannel = true,
            freshProbeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            cellularOnly = false,
            manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected
        )
        assertEquals("手选校外 WebVPN 后首页快刷在校园网探针下仍应走 WEBVPN", SyncChannel.WEBVPN, homeChannel)

        // 自动降级/恢复后手选复位（manual=false）：同一校园网探针应回到 ON_CAMPUS。
        PortalChannelSelection.updateManualSelection(manualChannelSelected = false, preferOffCampusChannel = true)
        assertFalse(PortalChannelSelection.manualOffCampusSelected)
        assertEquals(
            SyncChannel.ON_CAMPUS,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.WEBVPN,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                cellularOnly = false,
                manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected
            )
        )
        // manual=true 但 pref=false 是手选校园网（或切换失败残留），不算手选校外。
        PortalChannelSelection.updateManualSelection(manualChannelSelected = true, preferOffCampusChannel = false)
        assertFalse(PortalChannelSelection.manualOffCampusSelected)
        PortalChannelSelection.updateManualSelection(manualChannelSelected = false, preferOffCampusChannel = false)
        assertFalse(PortalChannelSelection.manualOffCampusSelected)

        val home = readMain("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSync.kt")
        assertTrue(
            "HaiyuAppSync 首页快刷必须读取共享手选状态并传给选路纯函数",
            home.contains("manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected")
        )
        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue(screen.contains("LaunchedEffect(manualChannelSelected, settings.preferOffCampusChannel)"))
        assertTrue(
            "SyncPortalScreen 必须把手选状态同步到共享对象",
            screen.contains("PortalChannelSelection.updateManualSelection(manualChannelSelected, settings.preferOffCampusChannel)")
        )
    }

    @Test
    fun autoFallbackClearsManualFlagAndCampusReturnAutoRestores() {
        // C4 回归路径：手动选校园网直连（manual=true）→ 离开校园网，探针 OFF_CAMPUS_ONLY 自动降级到 WEBVPN
        // → 自动改道复位手选（不是用户手选）→ 回到校园网探针 ON_CAMPUS_DIRECT_READY 自动恢复直连。
        val fallback = PortalChannelSelection.onProbeResult(
            probeState = CampusNetworkState.OFF_CAMPUS_ONLY,
            activeChannel = SyncChannel.ON_CAMPUS,
            manualChannelSelected = true,
            sessionReady = false
        )
        assertNotNull("校园网通道遇到校外探针应自动降级", fallback)
        assertEquals(SyncChannel.WEBVPN, fallback!!.nextChannel)
        // 屏幕自动改道分支对任何 transition 都执行 manualChannelSelected=false（见上面的接线 tripwire）。
        var manualAfterFallback = false
        var channelAfterFallback = fallback.nextChannel
        assertEquals(SyncChannel.WEBVPN, channelAfterFallback)
        assertFalse(manualAfterFallback)

        val restore = PortalChannelSelection.onProbeResult(
            probeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            activeChannel = channelAfterFallback,
            manualChannelSelected = manualAfterFallback,
            sessionReady = false,
            lastWebVpnDenied = true
        )
        assertNotNull("自动降级后回到校园网必须能自动恢复直连，不得被陈旧手选标记挡住", restore)
        assertEquals(SyncChannel.ON_CAMPUS, restore!!.nextChannel)
        assertTrue("恢复直连时清拒绝状态", restore.clearWebVpnDenied)
        channelAfterFallback = restore.nextChannel
        manualAfterFallback = false

        // 再次手动选 WebVPN（manual=true）后，探针回校园网不得自动切走（手选保留）。
        assertNull(
            PortalChannelSelection.onProbeResult(
                probeState = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                activeChannel = SyncChannel.WEBVPN,
                manualChannelSelected = true,
                sessionReady = false
            )
        )
        // 已在手选 WebVPN 时探针 OFF_CAMPUS 不触发改道；已连接时不自动改道。
        assertNull(
            PortalChannelSelection.onProbeResult(
                probeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                activeChannel = SyncChannel.WEBVPN,
                manualChannelSelected = true,
                sessionReady = false
            )
        )
        assertNull(
            PortalChannelSelection.onProbeResult(
                probeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                activeChannel = SyncChannel.ON_CAMPUS,
                manualChannelSelected = false,
                sessionReady = true
            )
        )
        // 自动恢复分支同样复位手选/共享状态（源码接线 tripwire 在 probeAutoRestoreUsesPureFunctionAndClearsDeniedState）。
    }

    // ---------- L13：SECURITY §4 按实际目的地更新 ----------

    @Test
    fun securitySection4ListsOfficialHostsForBothWebViewAndNativeEngine() {
        val root = mainDir().parentFile?.parentFile?.parentFile
        assertTrue(root != null)
        val sec = File(root, "SECURITY.md").readText(Charsets.UTF_8)
        val start = sec.indexOf("## 4.")
        assertTrue(start >= 0)
        val end = sec.indexOf("\n---", start)
        assertTrue(end > start)
        val section = sec.substring(start, end)
        val hosts = listOf(
            "https://jw.gdou.edu.cn/",
            "https://webvpn.gdou.edu.cn/",
            "https://authserver.gdou.edu.cn/",
            "https://wfw.gdou.edu.cn/",
            "https://jwc.gdou.edu.cn/"
        )
        hosts.forEach { host ->
            assertTrue("SECURITY §4 必须列出 $host", section.contains(host))
        }
        assertTrue("必须说明原生引擎也直接访问官方域名", section.contains("原生") && section.contains("不依赖 WebView"))
        assertTrue("必须说明 WebView 访问", section.contains("系统 WebView"))
        assertTrue("WFW 应注明为兼容通道遗留入口且自动回退默认关闭", section.contains("兼容通道") && section.contains("默认关闭"))
        assertFalse("不得再称仅由系统 WebView 访问", section.contains("仅在用户打开「教务」页并手动操作时由系统 WebView 访问"))
        assertFalse("不得再把 wfw 称为校外通用官方入口", section.contains("校外通用官方入口"))
        assertFalse("不得再漏列 webvpn", !section.contains("webvpn.gdou.edu.cn"))
    }
}
