package io.github.rex25415.haiyu.schedule.update

import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * 更新包下载尝试的临时文件名规则（纯函数，可在 JVM 单测中直接校验）：
 * 同一版本的多次尝试（尤其「取消后立刻重试」）绝不复用同一个临时文件，
 * 保证旧任务晚到的清理只删除自己的 `.part`，不会 unlink 新任务正在写入的文件。
 */
internal fun buildApkPartFileName(safeApkName: String, attemptToken: String): String {
    val cleanToken = attemptToken.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "0" }
    return "$safeApkName.$cleanToken.part"
}

private val apkPartAttemptSeq = AtomicLong(0L)

/**
 * 生成一次下载线路尝试专属的 `.part` 文件名：
 * - 仍位于应用更新缓存目录，仍以 `.part` 结尾，供 `cleanupCachedApks` 与原有最终重命名语义沿用；
 * - 进程内单调序号 + 单调时钟保证同版本连续/并发尝试的文件名互不相同。
 */
internal fun newApkPartFileName(safeApkName: String): String {
    val token = "${System.nanoTime()}-${apkPartAttemptSeq.incrementAndGet()}"
    return buildApkPartFileName(safeApkName, token)
}

/**
 * 更新下载弹窗的纯 UI 状态（不依赖 Compose/Android，可在 JVM 单测中直接驱动）。
 */
data class UpdateDownloadUiState(
    val isDownloading: Boolean = false,
    val progress: ApkDownloadProgress? = null,
    val downloadedFile: File? = null,
    val shaVerified: Boolean = false,
    val errorMsg: String? = null,
    val needsInstallPermHint: Boolean = false
)

/**
 * 更新下载会话状态机（纯 Kotlin，便于 JVM 单测）：
 * - 每次 [begin] 分配递增的尝试 token；进度/成功/失败/取消回调必须携带当前 token 才被接受；
 * - 「取消下载」通过 [cancelActive] 先作废 token 并复位下载态，旧任务即使因 `input.read` 阻塞而晚到，
 *   其迟到的进度/异常/取消/成功也不能改写新任务的 `isDownloading/progress/downloadedFile/errorMsg`；
 * - 安装提示与安装失败状态只由主线程的安装流程写入，不受下载任务身份影响。
 *
 * 线程安全：进度回调来自 IO 线程，开始/取消/安装来自主线程，所有入口用对象锁串行化。
 */
internal class UpdateDownloadSession(
    initial: UpdateDownloadUiState = UpdateDownloadUiState(),
    private val onStateChanged: (UpdateDownloadUiState) -> Unit = {}
) {
    @Volatile
    var state: UpdateDownloadUiState = initial
        private set

    private var nextToken: Long = 0L
    private var activeToken: Long = 0L

    private fun update(transform: (UpdateDownloadUiState) -> UpdateDownloadUiState) {
        val next = transform(state)
        if (next != state) {
            state = next
            onStateChanged(next)
        }
    }

    /** 开始新的下载尝试：作废旧 token，清空上次错误/安装提示并复位进度；返回本次尝试的 token。 */
    @Synchronized
    fun begin(apkSizeBytes: Long): Long {
        val token = ++nextToken
        activeToken = token
        update {
            it.copy(
                isDownloading = true,
                progress = ApkDownloadProgress(0L, apkSizeBytes),
                downloadedFile = null,
                shaVerified = false,
                errorMsg = null,
                needsInstallPermHint = false
            )
        }
        return token
    }

    @Synchronized
    fun isActiveAttempt(token: Long): Boolean = activeToken != 0L && token == activeToken

    @Synchronized
    fun onProgress(token: Long, progress: ApkDownloadProgress): Boolean {
        if (token != activeToken) return false
        update { it.copy(progress = progress) }
        return true
    }

    @Synchronized
    fun onSuccess(token: Long, result: ApkDownloadResult.Success): Boolean {
        if (token != activeToken) return false
        activeToken = 0L
        update {
            it.copy(
                isDownloading = false,
                downloadedFile = result.file,
                shaVerified = result.sha256Verified
            )
        }
        return true
    }

    @Synchronized
    fun onError(token: Long, message: String): Boolean {
        if (token != activeToken) return false
        activeToken = 0L
        update { it.copy(isDownloading = false, errorMsg = message) }
        return true
    }

    /** 任务自身观察到取消（如弹窗作用域销毁）时收尾；已被取消/被新任务取代的旧 token 直接忽略。 */
    @Synchronized
    fun onCancelled(token: Long): Boolean {
        if (token != activeToken) return false
        activeToken = 0L
        update { it.copy(isDownloading = false, progress = null) }
        return true
    }

    /**
     * 「取消下载」按钮：先解绑/作废当前尝试并复位下载状态，返回是否确有在途尝试；
     * 调用方必须先清掉对 Job 的引用再取消该 Job，避免旧任务的迟到回调影响随后开始的新任务。
     */
    @Synchronized
    fun cancelActive(): Boolean {
        if (activeToken == 0L) return false
        activeToken = 0L
        update { it.copy(isDownloading = false, progress = null) }
        return true
    }

    @Synchronized
    fun onInstallPermissionMissing() {
        update { it.copy(errorMsg = null, needsInstallPermHint = true) }
    }

    @Synchronized
    fun onInstallAttemptStarted() {
        update { it.copy(errorMsg = null, needsInstallPermHint = false) }
    }

    @Synchronized
    fun onInstallRejected(message: String) {
        update { it.copy(errorMsg = message) }
    }
}
