package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.sync.OffCampusAccessGuide
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape

/**
 * 「校外访问资格自查」说明弹窗：
 * - 全部说明来自 [OffCampusAccessGuide]（可单测），这里只负责排版与回调；
 * - 不自动拨号：电话只能复制；“去 WebVPN 登录”走现有 in-app 认证弹层，不在本弹窗内改任何会话状态；
 * - 已被 WebVPN 拒绝（lastWebVpnDenied）时主按钮改为「导入同班分享码」，WebVPN 登录降为正文底部次按钮；
 * - “系统浏览器打开 WebVPN”只是兜底入口，不改变 App 当前通道与会话。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OffCampusGuideDialog(
    hasLocalData: Boolean,
    networkStatus: String,
    onDismiss: () -> Unit,
    onCopyPhone: () -> Unit,
    onOpenWebVpn: () -> Unit,
    onOpenWebVpnInBrowser: () -> Unit,
    onOpenShareCode: () -> Unit,
    primaryActionLabel: String = "去 WebVPN 登录",
    lastWebVpnDenied: Boolean = false
) {
    val primaryAction = OffCampusAccessGuide.guidePrimaryAction(lastWebVpnDenied)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = OffCampusAccessGuide.TITLE,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = networkStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        lineHeight = 16.sp
                    )
                }
                OffCampusAccessGuide.sections(hasLocalData).forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = section.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = section.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "服务电话：${OffCampusAccessGuide.SERVICE_PHONE}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onCopyPhone,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = "复制电话",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Text(
                    text = OffCampusAccessGuide.DISCLAIMER,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 15.sp
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    if (primaryAction == OffCampusAccessGuide.GuidePrimaryAction.OPEN_SHARE_CODE) {
                        TextButton(
                            onClick = onOpenWebVpn,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("已开通？去 WebVPN 登录", fontSize = 11.5.sp)
                        }
                    }
                    TextButton(
                        onClick = onOpenWebVpnInBrowser,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("浏览器打开 WebVPN", fontSize = 11.5.sp)
                    }
                    if (primaryAction == OffCampusAccessGuide.GuidePrimaryAction.OPEN_WEBVPN) {
                        TextButton(
                            onClick = onOpenShareCode,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("导入同班分享码", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (primaryAction == OffCampusAccessGuide.GuidePrimaryAction.OPEN_SHARE_CODE) {
                Button(
                    onClick = onOpenShareCode,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("导入同班分享码", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onOpenWebVpn,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(primaryActionLabel, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("关闭") }
        }
    )
}
