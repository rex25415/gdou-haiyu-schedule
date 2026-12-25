package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.update.ApkDownloadResult
import io.github.rex25415.haiyu.schedule.update.ApkInstallerLaunchResult
import io.github.rex25415.haiyu.schedule.update.AppReleaseInfo
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.UpdateDownloadSession
import io.github.rex25415.haiyu.schedule.update.UpdateDownloadUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun AppUpdateDialog(
    release: AppReleaseInfo,
    onDismiss: () -> Unit,
    onIgnoreVersion: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onShareApp: (() -> Unit)? = null,
    onOpenFeedback: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 下载态统一由纯状态机持有：每次尝试一个 token，只有当前尝试可以改写下下载/错误/安装提示状态。
    val downloadState = remember { mutableStateOf(UpdateDownloadUiState()) }
    val downloadSession = remember {
        UpdateDownloadSession(downloadState.value) { next -> downloadState.value = next }
    }
    val ui = downloadState.value
    val isDownloading = ui.isDownloading
    val progress = ui.progress
    val downloadedFile = ui.downloadedFile
    val shaVerified = ui.shaVerified
    val errorMsg = ui.errorMsg
    val needsInstallPermHint = ui.needsInstallPermHint
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    fun triggerInstall(file: File) {
        if (!AppUpdateManager.canInstallPackages(context)) {
            downloadSession.onInstallPermissionMissing()
            val opened = AppUpdateManager.openInstallPermissionSettings(context)
            onShowMessage(
                if (opened) "请开启「允许来自此来源的应用」后返回，点「立即安装」即可升级"
                else "请在系统设置中允许海屿空间安装未知应用后重试"
            )
            return
        }
        downloadSession.onInstallAttemptStarted()
        val launchResult = try {
            AppUpdateManager.launchApkInstaller(context, file)
        } catch (e: Exception) {
            ApkInstallerLaunchResult.Rejected("调起系统安装器失败：${e.localizedMessage ?: "未知错误"}")
        }
        when (launchResult) {
            ApkInstallerLaunchResult.Started -> Unit
            is ApkInstallerLaunchResult.Rejected -> downloadSession.onInstallRejected(launchResult.message)
        }
    }

    fun startDownload() {
        if (downloadSession.state.isDownloading) return
        val token = downloadSession.begin(release.apkSizeBytes)
        // 本次任务局部引用：所有状态写入都先确认它仍是当前绑定的 job；取消按钮先解绑再 cancel。
        var jobRef: Job? = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                when (val result = AppUpdateManager.downloadApk(context, release) { p ->
                    if (downloadJob === jobRef) downloadSession.onProgress(token, p)
                }) {
                    is ApkDownloadResult.Success -> {
                        // 只有仍是当前绑定任务且会话 token 仍有效时才落状态并拉起安装，
                        // 已被取消/被新任务取代的旧任务即使晚到成功结果也必须丢弃。
                        if (downloadJob === jobRef && downloadSession.onSuccess(token, result)) {
                            triggerInstall(result.file)
                        }
                    }
                    is ApkDownloadResult.Error -> {
                        if (downloadJob === jobRef) downloadSession.onError(token, result.message)
                    }
                }
            } catch (_: CancellationException) {
                // 旧任务晚到的 CancellationException 不得清掉新任务的下载状态；token 已被取代时直接忽略。
                if (downloadJob === jobRef) downloadSession.onCancelled(token)
            } finally {
                // 只解绑自己；旧任务结束时若 downloadJob 已指向新任务，绝不能置空。
                if (downloadJob === jobRef) downloadJob = null
            }
        }
        jobRef = job
        downloadJob = job
        job.start()
    }

    AlertDialog(
        onDismissRequest = {
            if (!isDownloading) onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "发现新版本 v${release.versionName}",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    val sizeText = AppUpdateManager.formatBytes(release.apkSizeBytes)
                    val meta = buildString {
                        append("v${BuildConfig.VERSION_NAME} → v${release.versionName}")
                        if (sizeText.isNotBlank()) append(" · $sizeText")
                    }
                    Text(
                        text = meta,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    )
                }

                // 更新说明较长时，框内可滚动但没有滚动条：明确告诉用户还有多少条、可以上滑看完。
                val noteBulletCount = release.releaseNotes.lines().count { it.trimStart().startsWith("• ") }
                if (noteBulletCount > 0) {
                    Text(
                        text = "共 $noteBulletCount 条更新说明 · 框内上滑查看全部",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = "覆盖安装会自动保留你的全部课表、作业 DDL、成绩与个性化设置。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isDownloading) {
                    val p = progress
                    val pct = if (p != null && p.fraction >= 0f) (p.fraction * 100).toInt() else -1
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (p != null && p.fraction >= 0f) {
                            LinearProgressIndicator(
                                progress = { p.fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        val routePrefix = p?.routeLabel?.takeIf { it.isNotBlank() }?.let { "[$it] " } ?: ""
                        val detail = if (p != null && p.totalBytes > 0L) {
                            "${routePrefix}正在下载：${AppUpdateManager.formatBytes(p.downloadedBytes)} / ${AppUpdateManager.formatBytes(p.totalBytes)}（$pct%）"
                        } else {
                            "${routePrefix}正在连接下载线路..."
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (downloadedFile != null && !isDownloading) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when {
                                    needsInstallPermHint -> "安装包已就绪！开启「安装未知应用」权限后点下方「立即安装」"
                                    shaVerified -> "安装包下载完成并已通过 SHA-256 安全校验"
                                    else -> "安装包已下载完成，点击「立即安装」完成升级"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // Always provide a convenient one-tap browser fallback for campus/mobile networks
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (!AppUpdateManager.openUrlInBrowser(context, AppUpdateManager.DOWNLOAD_PAGE_URL)) {
                                onShowMessage("未检测到可用浏览器，下载主页：${AppUpdateManager.DOWNLOAD_PAGE_URL}")
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("下载主页", fontSize = 12.sp)
                    }
                    if (!isDownloading && downloadedFile == null) {
                        TextButton(
                            onClick = {
                                onIgnoreVersion(release.versionName)
                                onDismiss()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Text("忽略此版本", fontSize = 12.sp)
                        }
                    }
                }

                if (!isDownloading && (onShareApp != null || onOpenFeedback != null)) {
                    EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "觉得好用？",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (onShareApp != null) {
                            TextButton(
                                onClick = {
                                    onDismiss()
                                    onShareApp()
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("分享给同学", fontSize = 12.sp)
                            }
                        }
                        if (onOpenFeedback != null) {
                            TextButton(
                                onClick = {
                                    onDismiss()
                                    onOpenFeedback()
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("反馈建议", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                isDownloading -> {
                    TextButton(
                        onClick = {
                            val jobToCancel = downloadJob
                            // 先解绑并作废当前尝试 token，再取消旧 Job；旧任务晚到的回调无法再写状态。
                            downloadJob = null
                            downloadSession.cancelActive()
                            jobToCancel?.cancel()
                        }
                    ) { Text("取消下载") }
                }
                downloadedFile != null -> {
                    Button(onClick = { triggerInstall(downloadedFile!!) }) {
                        Text("立即安装")
                    }
                }
                else -> {
                    Button(onClick = { startDownload() }) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (errorMsg != null) "重试下载" else "立即下载并安装")
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                TextButton(onClick = onDismiss) { Text("稍后再说") }
            }
        }
    )
}
