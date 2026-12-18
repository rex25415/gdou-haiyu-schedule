package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * 加密备份导入/导出共用密码对话框：
 * - 密码只存在于本次组合的输入框状态，关闭即丢弃，绝不写入日志/偏好/快照；
 * - 导出要求二次输入确认，导入只输入一次；
 * - 错误提示由调用方给出（错误密码/损坏统一文案），输错不关闭、不清空。
 */
@Composable
fun BackupPasswordDialog(
    title: String,
    description: String,
    confirmLabel: String,
    requireConfirm: Boolean,
    errorMessage: String? = null,
    isWorking: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val message = localError ?: errorMessage

    AlertDialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; localError = null },
                    label = { Text(if (requireConfirm) "设置备份密码（至少 6 位）" else "输入备份密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !isWorking,
                    modifier = Modifier.fillMaxWidth()
                )
                if (requireConfirm) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it; localError = null },
                        label = { Text("再次输入密码确认") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        enabled = !isWorking,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (message != null) {
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        password.isEmpty() -> localError = "密码不能为空"
                        requireConfirm && password.length < 6 -> localError = "密码至少需要 6 个字符"
                        requireConfirm && password != confirm -> localError = "两次输入的密码不一致"
                        else -> onConfirm(password)
                    }
                },
                enabled = !isWorking
            ) { Text(if (isWorking) "处理中…" else confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isWorking) { Text("取消") }
        }
    )
}
