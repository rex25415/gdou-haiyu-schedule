package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.update.ApkDownloadProgress
import io.github.rex25415.haiyu.schedule.update.ApkDownloadResult
import io.github.rex25415.haiyu.schedule.update.UpdateDownloadSession
import io.github.rex25415.haiyu.schedule.update.UpdateDownloadUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Y5：更新下载会话状态机回归（纯 JVM）。
 * 覆盖「A 开始 → 取消（A 仍 pending）→ B 开始 → A 晚到 Cancellation/进度/错误/成功」的核心竞态。
 */
class UpdateDownloadSessionTest {

    private val fileB = File("updates/HaiyuSchedule-GDOU-v3.10.0.apk")

    @Test
    fun cancelledAttemptLateCancellationAndProgressCannotAffectImmediateRetry() {
        val session = UpdateDownloadSession()

        // A 开始
        val a = session.begin(100L)
        assertTrue(session.isActiveAttempt(a))
        assertTrue(session.state.isDownloading)
        assertEquals(0L, session.state.progress?.downloadedBytes)
        assertTrue(session.onProgress(a, ApkDownloadProgress(30L, 100L, "线路A")))

        // 取消按钮：先解绑/作废当前尝试并复位下载态（真实 Job 的 cancel 由 UI 在解绑后调用，A 可能仍 pending）
        assertTrue(session.cancelActive())
        assertFalse(session.state.isDownloading)
        assertNull(session.state.progress)
        assertFalse(session.isActiveAttempt(a))

        // 用户立刻重试 B 开始
        val b = session.begin(100L)
        assertNotEquals("每次尝试必须分配新的 token", a, b)
        assertTrue(session.isActiveAttempt(b))
        assertFalse(session.isActiveAttempt(a))
        assertTrue(session.state.isDownloading)
        assertEquals(0L, session.state.progress?.downloadedBytes)
        assertTrue(session.onProgress(b, ApkDownloadProgress(64L, 100L, "线路B")))

        // A 晚到的 CancellationException / 进度 / 错误 / 成功全部不得改写 B 的状态
        assertFalse("旧任务晚到的取消回调必须被忽略", session.onCancelled(a))
        assertFalse("旧任务晚到的进度必须被忽略", session.onProgress(a, ApkDownloadProgress(99L, 100L, "线路A")))
        assertFalse("旧任务晚到的错误必须被忽略", session.onError(a, "A 迟到错误"))
        assertFalse("旧任务晚到的成功必须被忽略", session.onSuccess(a, ApkDownloadResult.Success(File("old.apk"), true)))

        assertTrue("A 的晚到回调后 B 仍应处于下载中", session.state.isDownloading)
        assertEquals("进度必须仍属于 B", 64L, session.state.progress?.downloadedBytes)
        assertEquals("线路B", session.state.progress?.routeLabel)
        assertNull("旧任务错误不得冒泡到 B", session.state.errorMsg)
        assertNull(session.state.downloadedFile)

        // B 正常完成：成功后的 SHA 标记与文件归属保持原有语义
        assertTrue(session.onSuccess(b, ApkDownloadResult.Success(fileB, sha256Verified = true)))
        assertFalse(session.state.isDownloading)
        assertEquals(fileB, session.state.downloadedFile)
        assertTrue(session.state.shaVerified)
        assertNull(session.state.errorMsg)
        assertFalse(session.isActiveAttempt(b))
        assertFalse("完成后旧 token 不能再写状态", session.onProgress(b, ApkDownloadProgress(100L, 100L, "线路B")))
    }

    @Test
    fun cancelledAttemptLateCallbacksLeaveIdleStateUntouchedUntilRetry() {
        val session = UpdateDownloadSession()
        val a = session.begin(200L)
        assertTrue(session.onProgress(a, ApkDownloadProgress(10L, 200L, "线路A")))
        assertTrue(session.cancelActive())
        val afterCancel = session.state
        assertFalse(afterCancel.isDownloading)
        assertNull(afterCancel.progress)

        // A 在用户还没点重试时晚到：取消/进度/失败/成功都无效，不得让界面显示错误或已下载。
        assertFalse(session.onCancelled(a))
        assertFalse(session.onProgress(a, ApkDownloadProgress(150L, 200L, "线路A")))
        assertFalse(session.onError(a, "旧任务失败"))
        assertFalse(session.onSuccess(a, ApkDownloadResult.Success(File("old.apk"), false)))

        assertEquals(afterCancel, session.state)
        assertFalse(session.state.isDownloading)
        assertNull(session.state.errorMsg)
        assertNull(session.state.downloadedFile)
        assertFalse(session.state.needsInstallPermHint)
    }

    @Test
    fun failedAttemptThenRetryClearsErrorAndCompletesNormally() {
        val session = UpdateDownloadSession()
        val a = session.begin(300L)
        assertTrue(session.onError(a, "全部下载线路均未成功"))
        assertFalse(session.state.isDownloading)
        assertEquals("全部下载线路均未成功", session.state.errorMsg)
        assertNull(session.state.downloadedFile)

        // 点「重试下载」：开始新尝试时清掉旧错误并重置进度。
        val b = session.begin(300L)
        assertTrue(session.state.isDownloading)
        assertNull("重试开始必须清掉旧错误", session.state.errorMsg)
        assertFalse(session.state.needsInstallPermHint)
        assertEquals(0L, session.state.progress?.downloadedBytes)
        assertTrue(session.onProgress(b, ApkDownloadProgress(120L, 300L, "线路B")))

        assertTrue(session.onSuccess(b, ApkDownloadResult.Success(fileB, sha256Verified = true)))
        assertNull(session.state.errorMsg)
        assertEquals(fileB, session.state.downloadedFile)
        assertTrue(session.state.shaVerified)

        // A 的旧 token 永远不能覆盖 B 的结果。
        assertFalse(session.onSuccess(a, ApkDownloadResult.Success(File("old.apk"), true)))
        assertFalse(session.onError(a, "late error"))
        assertEquals(fileB, session.state.downloadedFile)
        assertNull(session.state.errorMsg)
    }

    @Test
    fun staleAttemptCompletionAfterNewAttemptFinishedCannotOverwriteDownloadedFile() {
        val session = UpdateDownloadSession()
        val a = session.begin(100L)
        session.cancelActive()
        val b = session.begin(100L)
        assertTrue(session.onSuccess(b, ApkDownloadResult.Success(fileB, sha256Verified = false)))

        assertFalse(session.onSuccess(a, ApkDownloadResult.Success(File("A.apk"), true)))
        assertEquals(fileB, session.state.downloadedFile)
        assertFalse("sha 标记只能来自被接受的 B 结果", session.state.shaVerified)
        assertFalse(session.onError(a, "late error"))
        assertNull(session.state.errorMsg)
    }

    @Test
    fun cancelActiveWithoutActiveAttemptIsNoOp() {
        val session = UpdateDownloadSession()
        val initial = session.state
        assertFalse(session.cancelActive())
        assertEquals(initial, session.state)

        session.begin(50L)
        assertTrue(session.cancelActive())
        assertFalse("重复取消不得再次改变状态", session.cancelActive())
        assertFalse(session.state.isDownloading)
        assertNull(session.state.progress)
    }

    @Test
    fun stateListenerOnlyObservesAcceptedTransitions() {
        val observed = mutableListOf<UpdateDownloadUiState>()
        val session = UpdateDownloadSession(onStateChanged = { observed += it })

        val a = session.begin(100L)
        assertTrue(session.onProgress(a, ApkDownloadProgress(20L, 100L, "线路A")))
        assertTrue(session.cancelActive())
        val countAfterCancel = observed.size

        // 旧尝试晚到的回调不得触发 Compose 状态刷新。
        assertFalse(session.onCancelled(a))
        assertFalse(session.onProgress(a, ApkDownloadProgress(80L, 100L, "线路A")))
        assertFalse(session.onError(a, "late"))
        assertFalse(session.onSuccess(a, ApkDownloadResult.Success(File("A.apk"), true)))
        assertEquals("被忽略的旧尝试事件不得发布状态", countAfterCancel, observed.size)
        assertEquals(session.state, observed.last())

        val b = session.begin(100L)
        assertTrue(session.onSuccess(b, ApkDownloadResult.Success(fileB, sha256Verified = true)))
        assertEquals(session.state, observed.last())
        assertEquals(fileB, observed.last().downloadedFile)
        assertTrue(observed.last().shaVerified)
    }

    @Test
    fun installHintAndRejectionFlowUpdateStateForUi() {
        val session = UpdateDownloadSession()
        val a = session.begin(100L)
        assertTrue(session.onSuccess(a, ApkDownloadResult.Success(fileB, sha256Verified = true)))

        // 未开启「安装未知应用」权限：清错误并显示权限提示。
        session.onInstallPermissionMissing()
        assertTrue(session.state.needsInstallPermHint)
        assertNull(session.state.errorMsg)

        // 有权限：尝试拉起安装器时清掉提示；被拒绝时展示明确原因，已下载文件仍在。
        session.onInstallAttemptStarted()
        assertFalse(session.state.needsInstallPermHint)
        assertNull(session.state.errorMsg)
        session.onInstallRejected("未允许安装未知应用")
        assertEquals("未允许安装未知应用", session.state.errorMsg)
        assertFalse(session.state.isDownloading)
        assertEquals(fileB, session.state.downloadedFile)
        assertTrue(session.state.shaVerified)
    }
}
