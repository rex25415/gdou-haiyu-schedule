package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import io.github.rex25415.haiyu.schedule.sync.OffCampusAccessGuide
import io.github.rex25415.haiyu.schedule.sync.PortalChannelSelection
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 11 轮登录链路纯函数 + 接线护栏（r11-login-flow）。
 * 行为断言直接调用生产纯函数 [PortalChannelSelection]；源码护栏仅用于确认页面/首页快刷确实接到这些函数，
 * 不替代行为测试。
 */
class Round11LoginFlowTest {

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
            SyncChannel.WFW_LEGACY,
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = SyncChannel.WFW_LEGACY,
                preferOffCampusChannel = true,
                freshProbeState = CampusNetworkState.OFF_CAMPUS_ONLY,
                cellularOnly = false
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
        assertTrue(src.contains("PortalChannelSelection.shouldAutoRestoreToCampus("))
        // 恢复分支内必须清理拒绝状态：定位调用后的分支片段并断言。
        val idx = src.indexOf("PortalChannelSelection.shouldAutoRestoreToCampus(")
        assertTrue(idx >= 0)
        val branch = src.substring(idx, (idx + 1400).coerceAtMost(src.length))
        assertTrue("恢复校园网直连后应清 lastWebVpnDenied", branch.contains("lastWebVpnDenied = false"))
        assertTrue("恢复校园网直连后应写回 off-campus 偏好 false", branch.contains("onUpdateChannelPrefs(false, settings.preferDesktopUa, false)"))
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
        assertTrue("分段标签应说明 WebVPN 需校园网权限", screen.contains("\"校外 WebVPN（需校园网权限）\""))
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
