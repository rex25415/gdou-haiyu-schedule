package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import io.github.rex25415.haiyu.schedule.sync.OffCampusAccessGuide
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OffCampusAccessGuideTest {

    private fun sectionsText(hasLocalData: Boolean = false): String =
        OffCampusAccessGuide.sections(hasLocalData).joinToString("\n") { "${it.title}\n${it.body}" }

    @Test
    fun sectionsCoverAllAccessPathsWithVerifiedPublicInfo() {
        val all = sectionsText()
        // 统一身份认证账号相同，但校外可用性以学校网关收录的账号权限为准
        assertTrue(all.contains("统一身份认证"))
        assertTrue(all.contains("学工号"))
        assertTrue(all.contains("以学校网关是否收录该学号 / 账号权限为准"))
        assertTrue(all.contains("未订阅校园网也可以先直接尝试统一认证"))
        assertTrue(all.contains("不保证一定可用"))
        assertTrue(all.contains("当前未获 WebVPN 校外访问权限"))
        assertTrue(all.contains("不是密码错"))
        // 官方入口、被拒后的诚实说明与校内其他路径
        assertTrue(all.contains("海大校园网"))
        assertTrue(all.contains("GDOU.NET"))
        assertTrue(all.contains("VPN 服务"))
        assertTrue(all.contains("是否收费"))
        assertTrue(all.contains("如何办理以学校为准"))
        assertTrue(all.contains("企业微信"))
        assertTrue(all.contains("webvpn.gdou.edu.cn"))
        assertTrue(all.contains("图书馆电子阅览室"))
        assertTrue(all.contains("教学区域授权"))
        // 无校外权限时的离线兜底
        assertTrue(all.contains("海屿分享码"))
        assertTrue(all.contains("回校连一次校园网"))
        // 不再出现上一版的免费/永久承诺
        assertFalse("不得再写“免费校外网关”之类承诺", all.contains("免费"))
        assertFalse("不得承诺“永久离线保存”", all.contains("永久"))
        assertEquals(6, OffCampusAccessGuide.sections(hasLocalData = false).size)
    }

    @Test
    fun qualificationCopyAllowsTryingBeforeSubscriptionAndNeverMakesPurchaseMandatory() {
        val publicCopy = buildString {
            appendLine(sectionsText(hasLocalData = false))
            appendLine(sectionsText(hasLocalData = true))
            appendLine(OffCampusAccessGuide.deniedNotice(hasLocalData = false))
            appendLine(OffCampusAccessGuide.deniedNotice(hasLocalData = true))
            appendLine(OffCampusAccessGuide.diagnosticAdvice(CampusNetworkState.OFF_CAMPUS_ONLY, false, false).joinToString("\n"))
            appendLine(OffCampusAccessGuide.diagnosticAdvice(CampusNetworkState.OFF_CAMPUS_ONLY, false, true).joinToString("\n"))
            appendLine(OffCampusAccessGuide.diagnosticAdvice(CampusNetworkState.OFFLINE_OR_BLOCKED, false, false).joinToString("\n"))
        }
        assertTrue(publicCopy.contains("未订阅校园网也可以先直接尝试统一认证"))
        assertTrue(publicCopy.contains("以学校网关"))
        listOf(
            "购买开通",
            "需向校园网运维方购买",
            "必须先开通",
            "需有校园网权限",
            "通常仅对已开通校园网的学号放行",
            "免费",
            "永久",
        ).forEach { forbidden ->
            assertFalse("校外 WebVPN 资格说明不得出现：$forbidden", publicCopy.contains(forbidden))
        }
    }

    @Test
    fun localDataChangesTheOfflineSectionButKeepsCoreGuidance() {
        val without = sectionsText(hasLocalData = false)
        val with = sectionsText(hasLocalData = true)
        assertTrue(without.contains("回校连一次校园网"))
        assertTrue(with.contains("不会消失"))
        assertTrue(with.contains("海屿分享码"))
        // 核心资格说明不因本地数据是否存在而变化
        (OffCampusAccessGuide.sections(false).dropLast(2)).forEachIndexed { idx, section ->
            assertEquals(section, OffCampusAccessGuide.sections(true)[idx])
        }
    }

    @Test
    fun contactInfoAndDisclaimerArePresent() {
        assertEquals("0759-8203599", OffCampusAccessGuide.SERVICE_PHONE)
        assertTrue(OffCampusAccessGuide.WEBVPN_LOGIN_URL.startsWith("https://webvpn.gdou.edu.cn/"))
        assertTrue(OffCampusAccessGuide.WEBVPN_CAS_LOGIN_URL.contains("cas_login=true"))
        assertTrue(OffCampusAccessGuide.DISCLAIMER.contains("根据学校公开说明整理"))
        assertTrue(OffCampusAccessGuide.DISCLAIMER.contains("具体以学校"))
        val all = sectionsText()
        assertTrue(all.contains(OffCampusAccessGuide.SERVICE_PHONE))
        assertTrue(all.contains(OffCampusAccessGuide.WEBVPN_LOGIN_URL))
        assertTrue("说明里必须提醒不会自动拨号", all.contains("不会自动拨号"))
    }

    @Test
    fun deniedReasonOnlyReplacesWebVpnDenialAndNeverBlamesPassword() {
        assertEquals(OffCampusAccessGuide.DENIED_SHORT_REASON, OffCampusAccessGuide.deniedReason("旧原因", true))
        assertEquals("旧原因", OffCampusAccessGuide.deniedReason("旧原因", false))
        assertTrue(OffCampusAccessGuide.DENIED_SHORT_REASON.contains("不是密码错误"))
        assertTrue(OffCampusAccessGuide.DENIED_SHORT_REASON.contains("当前未获 WebVPN 校外访问权限"))
        assertTrue(OffCampusAccessGuide.DENIED_SHORT_REASON.contains("校外访问资格"))
        assertTrue(OffCampusAccessGuide.DENIED_REASON.contains("不是学号密码错误"))
        assertTrue(OffCampusAccessGuide.DENIED_REASON.contains("不是网络波动"))
    }

    @Test
    fun deniedResumeUrlRestartsAtUnifiedAuthEntryOnlyWhenDenied() {
        val deniedUrl = "https://webvpn.gdou.edu.cn/wengine-vpn/denied"
        assertEquals(
            SyncChannel.WEBVPN.authStartUrl(),
            OffCampusAccessGuide.resumeUrlFor(true, deniedUrl)
        )
        assertEquals(deniedUrl, OffCampusAccessGuide.resumeUrlFor(false, deniedUrl))
    }

    @Test
    fun deniedNoticeIsActionableIncludesDisclaimerAndNeverPromisesFreeOrPermanent() {
        val notice = OffCampusAccessGuide.deniedNotice(hasLocalData = false)
        assertTrue(notice.contains("海大校园网"))
        assertTrue(notice.contains("VPN 服务"))
        assertTrue(notice.contains("海屿分享码"))
        assertTrue(notice.contains(OffCampusAccessGuide.DISCLAIMER))
        assertTrue(notice.contains("不是学号密码错误"))
        assertTrue(notice.contains("重复登录通常不会改变结果"))
        assertFalse("被拒后的说明不应再劝用户重复尝试同一登录", notice.contains("先直接尝试统一认证"))
        assertTrue(notice.contains("是否收费"))
        assertFalse(notice.contains("购买开通"))
        assertFalse(notice.contains("需向校园网运维方购买"))
        assertFalse(notice.contains("免费"))
        assertFalse(notice.contains("永久"))

        val withData = OffCampusAccessGuide.deniedNotice(hasLocalData = true)
        assertTrue(withData.contains("本地已保存的数据不受影响"))
        assertFalse(withData.contains("免费"))
    }

    @Test
    fun diagnosticAdviceDependsOnProbeStateAndDeniedFlag() {
        val off = OffCampusAccessGuide.diagnosticAdvice(
            CampusNetworkState.OFF_CAMPUS_ONLY, sessionReady = false, lastWebVpnDenied = false
        ).joinToString("\n")
        assertTrue(off.contains("不再支持校外直接访问"))
        assertTrue(off.contains("WebVPN"))
        assertTrue(off.contains("未订阅校园网也可以先直接尝试统一认证"))
        assertTrue(off.contains("以学校网关"))
        assertTrue(off.contains("不必反复重试密码"))

        val campus = OffCampusAccessGuide.diagnosticAdvice(
            CampusNetworkState.ON_CAMPUS_DIRECT_READY, sessionReady = true, lastWebVpnDenied = false
        ).joinToString("\n")
        assertTrue(campus.contains("校园网直连"))
        assertFalse(campus.contains("不必反复重试密码"))

        val denied = OffCampusAccessGuide.diagnosticAdvice(
            CampusNetworkState.ON_CAMPUS_DIRECT_READY, sessionReady = true, lastWebVpnDenied = true
        ).joinToString("\n")
        assertTrue(denied.contains("未在本地用户库注册"))
        assertTrue(denied.contains("不是密码错误"))
        assertTrue(denied.contains("校外访问资格自查"))
        assertTrue(denied.contains("当前未获 WebVPN 校外访问权限"))

        val deniedOffCampus = OffCampusAccessGuide.diagnosticAdvice(
            CampusNetworkState.OFF_CAMPUS_ONLY, sessionReady = false, lastWebVpnDenied = true
        ).joinToString("\n")
        assertTrue(deniedOffCampus.contains("访问被学校网关拒绝"))
        assertFalse("被拒后不应仍劝用户先直接尝试统一认证", deniedOffCampus.contains("先直接尝试统一认证"))

        val offline = OffCampusAccessGuide.diagnosticAdvice(
            CampusNetworkState.OFFLINE_OR_BLOCKED, sessionReady = false, lastWebVpnDenied = false
        ).joinToString("\n")
        assertTrue(offline.contains("校园网认证"))
        assertTrue(offline.contains("WebVPN"))

        val probing = OffCampusAccessGuide.diagnosticAdvice(
            CampusNetworkState.PROBING, sessionReady = false, lastWebVpnDenied = false
        ).joinToString("\n")
        assertTrue(probing.contains("正在探测"))
    }

    @Test
    fun diagnosticTextIsStructuredAndDesensitized() {
        val probe = NetworkProbeResult(
            state = CampusNetworkState.OFF_CAMPUS_ONLY,
            isOnWifi = false,
            jwLatencyMs = null,
            wfwLatencyMs = 120L,
            authLatencyMs = 80L
        )
        val text = OffCampusAccessGuide.buildDiagnosticText(
            channelLabel = "校外 WebVPN",
            sessionStateLabel = "未登录",
            sessionLatencyMs = null,
            probe = probe,
            cellularOnly = true,
            termLabel = "2026-2027 第一学期",
            yearCode = "2026",
            semesterCode = "3",
            freshness = "2 小时前",
            cachedMenuCount = 3,
            lastDiagnosticBrief = "校验连接（校外 WebVPN · 120ms · 正常）",
            lastWebVpnDenied = true,
            sessionReady = false
        )
        assertTrue(text.contains("jw -ms"))
        assertTrue(text.contains("auth 80ms"))
        assertTrue(text.contains("WebVPN 120ms"))
        assertTrue(text.contains("蜂窝移动网络"))
        assertTrue(text.contains("数据新鲜度：2 小时前"))
        assertTrue(text.contains("当前学期：2026-2027 第一学期（2026/3）"))
        assertTrue(text.contains("怎么办"))
        assertTrue(text.contains("未在本地用户库注册"))
        assertTrue(text.contains(OffCampusAccessGuide.DISCLAIMER))
        // 诊断信息只含结构化状态，不要出现任何凭据字段
        assertFalse(text.contains("密码="))
        assertFalse(text.contains("学号="))
        assertFalse(text.contains("Cookie="))
    }

    @Test
    fun networkStatusAndLinkTypeLabelsArePlainLanguage() {
        assertEquals("Wi-Fi / 有线", OffCampusAccessGuide.linkTypeLabel(isOnWifi = true, cellularOnly = false))
        assertTrue(OffCampusAccessGuide.linkTypeLabel(isOnWifi = false, cellularOnly = true).contains("蜂窝"))
        assertEquals("其他 / 未知", OffCampusAccessGuide.linkTypeLabel(isOnWifi = false, cellularOnly = false))

        val campus = OffCampusAccessGuide.networkStatusLabel(CampusNetworkState.ON_CAMPUS_DIRECT_READY, true, false)
        assertTrue(campus.contains("Wi-Fi"))
        assertTrue(campus.contains("校园网直连"))
        val off = OffCampusAccessGuide.networkStatusLabel(CampusNetworkState.OFF_CAMPUS_ONLY, false, true)
        assertTrue(off.contains("蜂窝"))
        assertTrue(off.contains("校外 WebVPN"))
        val blocked = OffCampusAccessGuide.networkStatusLabel(CampusNetworkState.OFFLINE_OR_BLOCKED, false, false)
        assertTrue(blocked.contains("校园网认证"))
    }
}
