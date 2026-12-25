package io.github.rex25415.haiyu.schedule.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.rex25415.haiyu.schedule.R
import io.github.rex25415.haiyu.schedule.data.BootPrefsSnapshot
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTheme

/**
 * 冷启动壳（IR-02）：AppStartup 还在 IO 读取主快照时显示。
 *
 * 硬约束：**不包含任何用户数据**（无课表/成绩/学期/快照份数），不放假骨架；只有 Coastal Editorial 主题下的
 * 品牌图形 + 进度 + 一句提示。主题来自 BootPrefs 的 5 标量镜像（默认海屿薄荷青 + 跟随系统），
 * 字号用 sp 随系统 1.3× 缩放、宽度上限 + 居中换行，不设固定高度文本容器，避免 1.3× 裁切。
 */
@Composable
internal fun HaiyuBootShell(
    prefs: BootPrefsSnapshot,
    modifier: Modifier = Modifier
) {
    HaiyuTheme(palette = prefs.themePalette, darkModeOption = prefs.darkMode) { isDark ->
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                BrandMark(isDark = isDark)
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = "正在准备你的课表…",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = "正在载入本地课表，请稍候"
                        }
                )
                Spacer(modifier = Modifier.height(16.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp
                )
            }
        }
    }
}

/**
 * 启动读取失败壳：不显示异常细节/用户数据，不提供「清空数据」之类破坏性选项；
 * 只给「重试」（重跑启动加载，不写任何文件）与「退出应用」。字体/宽度约束同 loading 壳。
 */
@Composable
internal fun HaiyuBootErrorShell(
    prefs: BootPrefsSnapshot,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    HaiyuTheme(palette = prefs.themePalette, darkModeOption = prefs.darkMode) { isDark ->
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                BrandMark(isDark = isDark)
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = "读取本地数据失败",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "本地数据没有被修改。请重试；若仍失败，可退出应用稍后再试。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 300.dp)
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .heightIn(min = 48.dp)
                ) {
                    Text("重试", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onExit,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .heightIn(min = 48.dp)
                ) {
                    Text("退出应用", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun BrandMark(isDark: Boolean) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        shadowElevation = 0.dp,
        border = if (isDark) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        } else {
            null
        },
        modifier = Modifier.size(92.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            // 双层叠加自适应图标的矢量背景与前景（mipmap-anydpi 不能直接 painterResource），
            // 避免浅色纸字撞浅底几乎隐形。
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_background),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                contentDescription = "海屿空间应用图标",
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}
