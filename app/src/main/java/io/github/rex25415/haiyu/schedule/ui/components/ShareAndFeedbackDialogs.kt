package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.QrCodeEncoder

internal const val SHARE_DIALOG_STACK_FONT_SCALE = 1.2f

@Composable
private fun AdaptiveDialogButtonPair(
    stackVertically: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    if (stackVertically) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    }
}

/**
 * 分享「海屿空间」给同学的轻量分享弹窗（面对面扫码、直接传安装包、系统分享与网址复制）：
 */
@Composable
fun ShareAppDialog(
    targetVersionName: String,
    directMirrorApkUrl: String,
    apkSizeBadgeText: String = "相机直扫 · 约 2.4 MB",
    onShareApkFile: () -> Unit = {},
    onSystemShare: () -> Unit,
    onCopyShareText: () -> Unit,
    onCopyDownloadPageUrl: () -> Unit,
    onCopyDirectApkUrl: () -> Unit,
    onDismiss: () -> Unit
) {
    val stackButtonPairs = LocalDensity.current.fontScale >= SHARE_DIALOG_STACK_FONT_SCALE
    var inlineCopiedHint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(inlineCopiedHint) {
        if (inlineCopiedHint != null) {
            kotlinx.coroutines.delay(1800L)
            inlineCopiedHint = null
        }
    }
    val qrMatrix = remember {
        QrCodeEncoder.encodeByteModeM(AppUpdateManager.DOWNLOAD_PAGE_URL)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HaiyuTideMark(
                        modifier = Modifier.size(width = 22.dp, height = 8.dp),
                        alpha = 0.65f,
                        strokeWidth = 1.1.dp
                    )
                    EditorialOverline(text = "海屿空间 · 分享")
                }
                Text(
                    text = "分享海屿空间给同学",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (qrMatrix != null) {
                            Box(
                                modifier = Modifier
                                    .size(104.dp)
                                    .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                                    .background(Color.White)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        RoundedCornerShape(HaiyuEditorial.SmallRadius)
                                    )
                                    .padding(8.dp)
                            ) {
                                Canvas(modifier = Modifier.matchParentSize()) {
                                    val cellW = size.width / qrMatrix.size
                                    val cellH = size.height / qrMatrix.size
                                    val dark = Color(0xFF0A2926)
                                    for (y in 0 until qrMatrix.size) {
                                        for (x in 0 until qrMatrix.size) {
                                            if (qrMatrix.get(x, y)) {
                                                drawRect(
                                                    color = dark,
                                                    topLeft = Offset(x * cellW, y * cellH),
                                                    size = Size(cellW + 0.35f, cellH + 0.35f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "面对面扫码下载",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "请用手机相机或浏览器扫码（微信会拦截 GitHub 网页，勿用微信）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = apkSizeBadgeText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onShareApkFile,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) {
                    Icon(Icons.Rounded.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "直接传安装包 (.apk) 给同学",
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

                FilledTonalButton(
                    onClick = onSystemShare,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "发推荐文案与网址（QQ / 微信）",
                        fontSize = 12.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

                AdaptiveDialogButtonPair(
                    stackVertically = stackButtonPairs,
                    first = { mod ->
                        OutlinedButton(
                            onClick = {
                                onCopyShareText()
                                inlineCopiedHint = "已复制推荐文案"
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = mod,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "复制推荐文案",
                                fontSize = 11.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    },
                    second = { mod ->
                        OutlinedButton(
                            onClick = {
                                onCopyDownloadPageUrl()
                                inlineCopiedHint = "已复制下载页网址"
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = mod,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "复制下载网址",
                                fontSize = 11.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                )

                OutlinedButton(
                    onClick = {
                        onCopyDirectApkUrl()
                        inlineCopiedHint = "已复制国内加速 APK 直链"
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "复制 v$targetVersionName 国内加速 APK 直链",
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

                inlineCopiedHint?.let { hint ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                Text(
                    text = "直链默认走 ${directMirrorApkUrl.substringBefore("https://github.com/")}，微信内请复制网址到手机浏览器打开。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 15.sp
                )
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "开源纯净 · 零广告",
                    style = HaiyuEditorial.Meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    )
}

/**
 * 面向不同学生群体的分层反馈与诊断弹窗：
 * - 自动适配已配置的国内免登录问卷 / QQ 交流群 / 项目专用邮箱，并升级 GitHub Issues 为自动预填环境参数的双入口；
 * - 严格仅展示公开 GitHub 账号与纯脱敏环境摘要，绝不暴露个人真实信息或学号密码。
 */
@Composable
fun FeedbackGuideDialog(
    diagnosticInfo: String,
    surveyUrl: String = AppUpdateManager.FEEDBACK_SURVEY_URL,
    qqGroupNumber: String = AppUpdateManager.FEEDBACK_QQ_GROUP_NUMBER,
    feedbackEmail: String = AppUpdateManager.FEEDBACK_EMAIL,
    onOpenSurvey: () -> Unit = {},
    onJoinQqGroup: () -> Unit = {},
    onCopyQqGroup: () -> Unit = {},
    onOpenEmailFeedback: () -> Unit = {},
    onOpenBugReport: () -> Unit,
    onOpenFeatureRequest: () -> Unit = onOpenBugReport,
    onCopyFeedbackTemplate: () -> Unit,
    onCopyIssuesUrl: () -> Unit,
    onOpenGitHubRepo: () -> Unit,
    onDismiss: () -> Unit
) {
    var copiedTemplate by remember { mutableStateOf(false) }
    LaunchedEffect(copiedTemplate) {
        if (copiedTemplate) {
            kotlinx.coroutines.delay(1800L)
            copiedTemplate = false
        }
    }
    var copiedQq by remember { mutableStateOf(false) }
    LaunchedEffect(copiedQq) {
        if (copiedQq) {
            kotlinx.coroutines.delay(1800L)
            copiedQq = false
        }
    }

    val stackButtonPairs = LocalDensity.current.fontScale >= SHARE_DIALOG_STACK_FONT_SCALE
    val hasSurvey = surveyUrl.isNotBlank()
    val hasQqGroup = qqGroupNumber.isNotBlank()
    val hasEmail = feedbackEmail.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HaiyuTideMark(
                        modifier = Modifier.size(width = 22.dp, height = 8.dp),
                        alpha = 0.65f,
                        strokeWidth = 1.1.dp
                    )
                    EditorialOverline(text = "海屿空间 · 反馈")
                }
                Text(
                    text = "问题反馈、诊断与建议",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "开源维护：GitHub @${AppUpdateManager.REPO_OWNER}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "遇到同步报错、错峰作息偏差、界面小瑕疵或有顺手的新想法，欢迎选择最方便你的方式留言，我会逐条认真查看并跟进修复。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 17.sp
                        )
                    }
                }

                // 1. 国内免登录快速反馈表（配置真实问卷链接后自动置顶展示）
                if (hasSurvey) {
                    Button(
                        onClick = onOpenSurvey,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.RateReview, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "30 秒免登录匿名反馈（微信/浏览器直达）",
                            fontSize = 12.5.sp,
                            maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 2. 交流 / 反馈 QQ 群（配置真实群号后自动展示主操作卡片：一键加群 + 复制群号）
                if (hasQqGroup) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Forum,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "海屿空间 QQ 交流群：$qqGroupNumber",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "聊校园日常、吐槽教务、提建议或甩截图反馈问题都欢迎",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                                lineHeight = 15.sp
                            )
                            AdaptiveDialogButtonPair(
                                stackVertically = stackButtonPairs,
                                first = { mod ->
                                    Button(
                                        onClick = onJoinQqGroup,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = mod,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            "打开 QQ 加群",
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                },
                                second = { mod ->
                                    OutlinedButton(
                                        onClick = {
                                            onCopyQqGroup()
                                            copiedQq = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = mod,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        if (copiedQq) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                "已复制群号",
                                                fontSize = 12.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                        } else {
                                            Text(
                                                "复制群号",
                                                fontSize = 12.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                // 3. GitHub Issues 双入口（报告异常自动预填环境与校区，省去来回粘贴！）
                AdaptiveDialogButtonPair(
                    stackVertically = stackButtonPairs,
                    first = { mod ->
                        if (hasSurvey || hasQqGroup) {
                            FilledTonalButton(
                                onClick = onOpenBugReport,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = mod,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    "报异常(自动填)",
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            Button(
                                onClick = onOpenBugReport,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = mod,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    "报告异常(自动填)",
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    },
                    second = { mod ->
                        FilledTonalButton(
                            onClick = onOpenFeatureRequest,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = mod,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Lightbulb, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "提功能建议",
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                )

                // 4. 项目专用公开邮箱（配置后自动展示）
                if (hasEmail) {
                    OutlinedButton(
                        onClick = onOpenEmailFeedback,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "发邮件反馈（自动填好模板）",
                            fontSize = 12.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // 5. 通用一键复制标准化脱敏反馈模板（发 QQ / 微信 / 问卷 / 邮件都适用）
                FilledTonalButton(
                    onClick = {
                        onCopyFeedbackTemplate()
                        copiedTemplate = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = if (copiedTemplate) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (copiedTemplate) "已复制反馈模板，可直接粘贴发送" else "复制脱敏反馈模板（群聊/填表通用）",
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = diagnosticInfo,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 15.5.sp
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "以上仅含版本号、机型、校区与脱敏连接摘要，严禁含学号、姓名、课表或成绩。",
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                AdaptiveDialogButtonPair(
                    stackVertically = stackButtonPairs,
                    first = { mod ->
                        OutlinedButton(
                            onClick = onCopyIssuesUrl,
                            modifier = mod,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                "复制反馈网址",
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    },
                    second = { mod ->
                        OutlinedButton(
                            onClick = onOpenGitHubRepo,
                            modifier = mod,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                "查看开源主页",
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
