package io.github.rex25415.haiyu.schedule.util

import android.content.Context
import io.github.rex25415.haiyu.schedule.BuildConfig
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 极简本机崩溃日志：只写 filesDir/last_crash.log，不上传、不写日志目录以外路径。
 * - 保留最近一次未捕获异常，下一次用户主动打开「问题反馈」时可作为脱敏上下文附加；
 * - 仅记录版本、时间和异常堆栈（不含学号、密码、Cookie、请求参数等业务状态）；
 * - 任何写入失败都吞掉，绝不能因为日志处理再影响崩溃处理链。
 */
object CrashLog {
    private const val FILE_NAME = "last_crash.log"
    private const val MAX_CHARS = MAX_CRASH_FEEDBACK_CHARS
    private const val PREFS_NAME = "haiyu_crash_log_meta"
    private const val PREF_TIME = "savedAtMs"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val record = formatCrashRecord(
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    timestampMs = System.currentTimeMillis(),
                    throwable = throwable
                )
                // K-14：不再在崩溃瞬间异步调用 SharedPreferences.apply()，读取端直接使用 file.lastModified()。
                File(appContext.filesDir, FILE_NAME).writeText(record, Charsets.UTF_8)
            }
            previous?.uncaughtException(thread, throwable)
        }
        installed = true
    }

    /** 供「问题反馈」附加的文本；没有崩溃记录时返回 null。 */
    fun readForFeedback(context: Context): String? {
        return try {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (!file.exists() || file.length() <= 0L) return null
            val raw = file.readText(Charsets.UTF_8).trim()
            if (raw.isEmpty()) return null
            formatCrashFeedbackText(raw = raw, savedAtMs = file.lastModified())
        } catch (_: Throwable) {
            null
        }
    }

    fun clear(context: Context) {
        runCatching {
            File(context.applicationContext.filesDir, FILE_NAME).delete()
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().remove(PREF_TIME).apply()
        }
    }
}

/** 纯格式化（便于 JVM 测试）；不访问 Android/系统时钟。 */
internal fun formatCrashRecord(
    versionName: String,
    versionCode: Int,
    timestampMs: Long,
    throwable: Throwable
): String {
    val time = java.time.Instant.ofEpochMilli(timestampMs)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
    val stack = throwable.stackTraceToString().take(MAX_CRASH_STACK_CHARS)
    return "海屿空间 v$versionName ($versionCode)\n时间：$time\n$stack"
}

internal const val MAX_CRASH_FEEDBACK_CHARS = 8_000

internal fun formatCrashFeedbackText(
    raw: String,
    savedAtMs: Long,
    maxChars: Int = MAX_CRASH_FEEDBACK_CHARS,
    zoneId: ZoneId = ZoneId.systemDefault()
): String {
    val whenText = if (savedAtMs > 0L) {
        Instant.ofEpochMilli(savedAtMs)
            .atZone(zoneId)
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    } else ""
    return "上次崩溃日志${if (whenText.isNotEmpty()) "（$whenText）" else ""}（仅本机保存，可自行删改后提交）：\n" +
        raw.take(maxChars)
}

internal const val MAX_CRASH_STACK_CHARS = 7_500
