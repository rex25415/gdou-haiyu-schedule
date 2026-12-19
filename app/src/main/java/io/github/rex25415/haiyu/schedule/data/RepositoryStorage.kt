package io.github.rex25415.haiyu.schedule.data

import android.util.Log
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 持久化日志 tag：拆分前后保持一致，外部排查工具按此过滤。 */
internal const val PERSIST_TAG = "HaiyuRepository"

/**
 * 当前本地快照的结构/迁移版本；低于此值会在读取或恢复备份时执行一次性迁移。
 *
 * - 3：v3.9 及以前（含旧的调课作用域 / 成绩备忘迁移、其他周预览默认开启、引导条默认常驻）；
 * - 4：v5 Quiet Week。旧数据一次性迁移为 `showNonCurrentWeekCourses = false`（默认只看本周）与
 *   `dismissedScheduleTips = true`（旧引导条退场）；用户之后的选择（含重新打开「含其他周」）不再被覆盖。
 */
internal const val SNAPSHOT_SETTINGS_VERSION = 4

/** 顶层数据结构版本（与 settingsVersion 分开）；旧快照缺省为 0，当前为 1。 */
internal const val SNAPSHOT_SCHEMA_VERSION = 1

/**
 * 本地数据层共用的 JSON 配置（与拆分前 AppRepository 内的三个 Json 实例逐项一致）：
 * - [storage]：落盘/解码使用，保留默认字段，忽略未知字段；
 * - [pretty]：全量备份导出，缩进可读；
 * - [compact]：同班分享码，紧凑且省略默认值。
 */
internal object RepositoryJson {
    val storage: Json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val pretty: Json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val compact: Json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
}

/** 日志出口：生产走 [AndroidRepositoryLogSink]（tag 恒为 [PERSIST_TAG]），JVM 单测可注入内存实现。 */
internal interface RepositoryLogSink {
    fun warn(message: String, error: Throwable? = null)
    fun error(message: String, error: Throwable)
}

internal object AndroidRepositoryLogSink : RepositoryLogSink {
    override fun warn(message: String, error: Throwable?) {
        if (error != null) Log.w(PERSIST_TAG, message, error) else Log.w(PERSIST_TAG, message)
    }

    override fun error(message: String, error: Throwable) {
        Log.e(PERSIST_TAG, message, error)
    }
}

/**
 * 落盘同步边界（F4）：生产走 [RealStorageFsync]（FileOutputStream + `fd.sync()` 同步暂存文件内容，
 * `FileChannel.force(true)` 尽力同步父目录项），JVM 单测可注入记录/故障实现验证调用顺序与失败路径。
 *
 * 文件同步失败会抛异常（由 [RepositoryStorage.persistSnapshot] 当作本次写盘失败处理并保留旧文件）；
 * 目录同步在部分文件系统（如 Windows JVM）不受支持，可能抛异常，由调用方降级为“只记日志、不影响成功返回值”。
 */
internal interface StorageFsync {
    /** 把 [bytes] 完整写入 [file] 并同步到存储（等价于 FileOutputStream 写完 + `fd.sync()`）。失败抛异常。 */
    fun writeAndSync(file: File, bytes: ByteArray)

    /** 对已存在的 [file] 做一次同步（copy 回退路径写完目标文件后调用）。失败抛异常。 */
    fun syncFile(file: File)

    /** 同步目录项（rename/copy 替换主文件后调用），使新目录项在掉电后仍可见。失败抛异常。 */
    fun syncDirectory(directory: File)
}

internal object RealStorageFsync : StorageFsync {
    override fun writeAndSync(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
    }

    override fun syncFile(file: File) {
        FileOutputStream(file, true).use { out -> out.fd.sync() }
    }

    override fun syncDirectory(directory: File) {
        FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { channel ->
            channel.force(true)
        }
    }
}

/**
 * 本地快照的磁盘边界（不做并发控制、不持有状态）：
 * - 文件固定为 `filesDir/haiyu_schedule_v1.json`，暂存 `*.json.tmp` / `*.json.tmp.new`；
 * - 初始加载优先恢复完整且更新的 `.tmp`，无法解析的文件隔离为 `.corrupt`，旧 schema 读入后幂等迁移写回；
 * - 落盘先完整写并 fsync `.tmp.new` 再替换 `.tmp`，最后原子替换主文件，成功后尽力 fsync 父目录，
 *   失败时保留旧主文件与完整 `.tmp`。
 * 单写者 `stateLock` 与单线程异步落盘队列仍由 AppRepository 持有，本类只负责单次调用内的文件操作。
 */
internal class RepositoryStorage(
    filesDir: File,
    private val json: Json = RepositoryJson.storage,
    private val log: RepositoryLogSink = AndroidRepositoryLogSink,
    private val fsync: StorageFsync = RealStorageFsync
) {
    private val dataFile = File(filesDir, "haiyu_schedule_v1.json")
    private val tmpFile = File(filesDir, "haiyu_schedule_v1.json.tmp")
    private val stagedFile = File(filesDir, "haiyu_schedule_v1.json.tmp.new")

    fun loadInitialSnapshot(): AppDataSnapshot {
        val mainAvailable = dataFile.exists() && dataFile.length() > 0L
        val tmpAvailable = tmpFile.exists() && tmpFile.length() > 0L
        val mainSnapshot = if (mainAvailable) readSnapshotFile(dataFile) else null
        val pendingSnapshot = if (tmpAvailable) readSnapshotFile(tmpFile) else null
        // 完整写入且能解析的 .tmp 说明上一次落盘在 rename 之前被中断，它比主文件更新，优先恢复。
        val preferPending = pendingSnapshot != null &&
            (mainSnapshot == null || tmpFile.lastModified() >= dataFile.lastModified())
        val chosen = if (preferPending) pendingSnapshot else mainSnapshot
        if (chosen != null) {
            if (preferPending) {
                if (mainAvailable && mainSnapshot == null) {
                    quarantineBrokenFile(dataFile, "corrupt")
                }
                promotePendingFile(tmpFile)
            } else if (tmpAvailable && pendingSnapshot == null) {
                // 主文件完好而 .tmp 损坏（例如写到一半被杀进程）：隔离坏 tmp，避免以后误用。
                quarantineBrokenFile(tmpFile, "corrupt")
            }
            return migrateLoadedSnapshot(chosen)
        }
        // 主文件与 .tmp 都无法解析：先隔离现场再回到首次安装状态，避免把坏文件当默认数据继续覆盖掉证据。
        if (mainAvailable) quarantineBrokenFile(dataFile, "corrupt")
        if (tmpAvailable) quarantineBrokenFile(tmpFile, "corrupt")
        return createFreshSnapshot()
    }

    private fun readSnapshotFile(file: File): AppDataSnapshot? {
        return try {
            val content = file.readText(Charsets.UTF_8)
            if (content.isBlank()) return null
            json.decodeFromString(AppDataSnapshot.serializer(), content)
        } catch (e: Exception) {
            log.warn("读取本地快照失败: ${file.name}", e)
            null
        }
    }

    private fun promotePendingFile(tmpFile: File) {
        if (tmpFile.renameTo(dataFile)) return
        try {
            tmpFile.copyTo(dataFile, overwrite = true)
            tmpFile.delete()
        } catch (e: Exception) {
            // 保留完整的 .tmp，下次启动还能再尝试恢复
            log.error("把可恢复的 .tmp 提升为主文件失败，保留 .tmp 待下次启动重试", e)
        }
    }

    private fun quarantineBrokenFile(file: File, suffix: String) {
        try {
            val dest = File(file.parentFile, "${file.name}.$suffix")
            if (dest.exists()) dest.delete()
            if (file.renameTo(dest)) {
                log.warn("已将无法解析的 ${file.name} 隔离为 ${dest.name}")
            } else {
                file.copyTo(dest, overwrite = true)
                file.delete()
                log.warn("已将无法解析的 ${file.name} 复制隔离为 ${dest.name}")
            }
        } catch (e: Exception) {
            log.warn("隔离损坏文件失败: ${file.name}", e)
        }
    }

    private fun migrateLoadedSnapshot(decoded: AppDataSnapshot): AppDataSnapshot {
        if (decoded.settings.settingsVersion >= SNAPSHOT_SETTINGS_VERSION &&
            decoded.schemaVersion >= SNAPSHOT_SCHEMA_VERSION
        ) {
            return decoded
        }
        val migrated = migrateAppSnapshot(decoded)
        // 迁移结果写回主文件；失败时仅本次使用内存中的迁移结果，下一次启动会重跑迁移（幂等）。
        if (!persistSnapshot(migrated)) {
            log.warn("迁移后的数据写盘失败，本次仍使用内存中的迁移结果")
        }
        return migrated
    }

    /**
     * 把一份快照完整写入 .tmp 后原子替换主文件。
     * - 先写独立的 .tmp.new 暂存文件并 `fd.sync()`，完整写完后才替换 .tmp：写失败（如磁盘满）只删除半截暂存文件，
     *   既不破坏主文件，也不破坏之前可能留存的完整 .tmp，返回 false；
     * - rename 失败（个别文件系统不能覆盖既有文件）：退化为覆盖复制（复制后补一次文件 fsync）；复制也失败时保留完整 .tmp
     *   供下次启动恢复，绝不先删除主文件；
     * - 主文件替换成功后，尽力对父目录做 fsync 以持久化目录项（Windows JVM 等不支持的环境失败只记日志，不影响成功返回值）。
     */
    fun persistSnapshot(snapshot: AppDataSnapshot): Boolean {
        try {
            val encoded = json.encodeToString(snapshot)
            fsync.writeAndSync(stagedFile, encoded.toByteArray(Charsets.UTF_8))
            if (!stagedFile.renameTo(tmpFile)) {
                // 个别文件系统 rename 不能覆盖既有 tmp：退化为复制后再删除暂存文件
                stagedFile.copyTo(tmpFile, overwrite = true)
                fsync.syncFile(tmpFile)
                stagedFile.delete()
            }
        } catch (e: Exception) {
            log.error("写入本地数据失败", e)
            // 只清理半截的暂存文件；主文件与之前的 .tmp 都不受影响
            runCatching { stagedFile.delete() }
            return false
        }
        val replaced = try {
            if (tmpFile.renameTo(dataFile)) {
                true
            } else {
                // rename 失败：退化为覆盖复制；复制完成后同步主文件内容，再删除完整 .tmp
                tmpFile.copyTo(dataFile, overwrite = true)
                fsync.syncFile(dataFile)
                tmpFile.delete()
                true
            }
        } catch (e: Exception) {
            log.error("落盘 rename/复制失败，保留完整 .tmp 待下次启动恢复", e)
            false
        }
        if (!replaced) return false
        syncParentDirectoryBestEffort()
        return true
    }

    /** 尽力 fsync 主文件所在目录；目录 fsync 在 Windows JVM 等环境不支持，失败只记日志、不改变成功返回值。 */
    private fun syncParentDirectoryBestEffort() {
        val parent = dataFile.parentFile ?: return
        runCatching { fsync.syncDirectory(parent) }
            .onFailure { log.warn("同步数据目录失败（已忽略）: ${parent.name}", it) }
    }
}

/** 首次安装时的默认学期周一（与历史行为一致）：8 月后取当年 9 月 1 日所在周一；1 月取上一年 9 月 1 日；其余取当年 2 月 24 日。 */
internal fun inferDefaultSemesterMonday(today: LocalDate): LocalDate {
    val anchor = if (today.monthValue >= 8) {
        LocalDate.of(today.year, 9, 1)
    } else if (today.monthValue == 1) {
        LocalDate.of(today.year - 1, 9, 1)
    } else {
        LocalDate.of(today.year, 2, 24)
    }
    return anchor.with(DayOfWeek.MONDAY)
}

/** 首次安装时的默认学年学期文案（与历史行为一致）。 */
internal fun inferDefaultTermLabel(today: LocalDate): String {
    return when {
        today.monthValue >= 8 -> "${today.year}-${today.year + 1} 第一学期"
        today.monthValue == 1 -> "${today.year - 1}-${today.year} 第一学期"
        else -> "${today.year - 1}-${today.year} 第二学期"
    }
}

/** 首次安装/无可恢复快照时的初始快照；[today] 可注入以便 JVM 单测。 */
internal fun createFreshSnapshot(today: LocalDate = LocalDate.now()): AppDataSnapshot {
    val termStart = inferDefaultSemesterMonday(today)
    val yearLabel = inferDefaultTermLabel(today)
    return AppDataSnapshot(
        courses = emptyList(),
        grades = emptyList(),
        exams = emptyList(),
        tasks = emptyList(),
        settings = AppSettings(
            semesterStartDate = termStart.format(DateTimeFormatter.ISO_LOCAL_DATE),
            academicYearLabel = yearLabel,
            showWeekend = true,
            settingsVersion = SNAPSHOT_SETTINGS_VERSION
        ),
        schemaVersion = SNAPSHOT_SCHEMA_VERSION
    )
}

/**
 * 本地快照迁移（幂等，按 settingsVersion 分段、每段只对未到该版本的数据执行一次）：
 * A. settingsVersion < 3 时的旧数据迁移（只有真正低于 3 才执行；v3→v4 不会重跑这些旧逻辑）：
 *   1. 旧版用户手写成绩备忘：把旧的 breakdown 快照进 legacyBreakdown，明显非教务格式的旧值直接回填 userMemo；
 *   2. 旧 CourseWeekMove 没有学期作用域：按快照当时的 settings（lastSyncYearCode/lastSyncSemesterCode/semesterStartDate）补齐，
 *      这样升级后第一次切到别的学期同步，旧调课不会被误套到新学期，也不会丢；
 *   3. 清理悬空的 rescheduleMoveId（如旧分享码导入后没有对应 move 的副本），降级为普通手工课；
 *   4. 保留 v2.3.0 的 showWeekend 迁移。
 * B. settingsVersion < 4 时的 Quiet Week 一次性迁移（旧版本默认 = 另一套行为，只对未到 v4 的旧数据生效）：
 *    旧版本默认 `showNonCurrentWeekCourses = true`（首屏铺满其他周虚线预览、反客为主），
 *    且 `dismissedScheduleTips = false`（引导条只能手动 × 才退场）。v4 起新装默认只看本周、
 *    引导条首次交互后自动退场；为了让**旧数据**也立即进入 Quiet Week 又不删除「含其他周」功能：
 *      - `showNonCurrentWeekCourses = false`（等价于旧默认开启 → 迁移为新的默认只看本周；用户之后可随时在首页范围胶囊/设置里重新打开）；
 *      - `dismissedScheduleTips = true`（旧引导条直接退场；原本已手动关闭的仍保持 true）；
 *      - `settingsVersion = 4`。
 *    已经是 v4 的快照（含用户重新打开的 `showNonCurrentWeekCourses = true`、用户未关闭的引导条）原样保留，
 *    因此再次读取/恢复不会覆盖用户在新版本里做出的选择。
 * C. 顶层 schemaVersion < SNAPSHOT_SCHEMA_VERSION 时只补 schemaVersion（不改设置内容），
 *    新增设置字段（应用锁/防截屏/锁屏隐私/简报时间/已读公告键）都有默认值，旧 JSON 解码时自动补齐。
 */
internal fun migrateAppSnapshot(snapshot: AppDataSnapshot): AppDataSnapshot {
    val legacySettingsVersion = snapshot.settings.settingsVersion
    val settingsNeedsMigration = legacySettingsVersion < SNAPSHOT_SETTINGS_VERSION
    val schemaNeedsMigration = snapshot.schemaVersion < SNAPSHOT_SCHEMA_VERSION
    if (!settingsNeedsMigration && !schemaNeedsMigration) return snapshot
    val legacySettings = snapshot.settings
    if (!settingsNeedsMigration) {
        // 只需补顶层 schemaVersion：其余数据/设置原样保留（幂等）
        return snapshot.copy(schemaVersion = SNAPSHOT_SCHEMA_VERSION)
    }
    var migrated = snapshot
    if (legacySettingsVersion < 3) {
        // A. v1/v2 旧数据：只对真正低于 3 的快照执行；已是 v3 的数据不会再进入此分支。
        val legacyScope = legacySettings.termScope()
        val scopedMoves = legacySettings.courseWeekMoves.map { move ->
            if (move.hasTermScope()) move
            else move.copy(
                scopeYearCode = legacyScope.yearCode,
                scopeSemesterCode = legacyScope.semesterCode,
                scopeSemesterStartDate = legacyScope.startDate
            )
        }
        val moveIds = scopedMoves.map { it.id }.toSet()
        val sanitizedCourses = snapshot.courses.map { course ->
            if (course.rescheduleMoveId.isNotBlank() && course.rescheduleMoveId !in moveIds) {
                course.copy(rescheduleMoveId = "")
            } else course
        }
        migrated = snapshot.copy(
            courses = sanitizedCourses,
            grades = migrateLegacyGradeMemos(snapshot.grades),
            settings = legacySettings.copy(
                showWeekend = if (legacySettingsVersion < 2) true else legacySettings.showWeekend,
                courseWeekMoves = scopedMoves
            )
        )
    }
    // B. v3→v4 Quiet Week：只对未到 v4 的旧数据套用新的“默认只看本周 + 旧引导条退场”，一次性生效。
    val beforeQuietWeek = migrated.settings
    val quietWeekSettings = if (legacySettingsVersion < 4) {
        beforeQuietWeek.copy(
            showNonCurrentWeekCourses = false,
            dismissedScheduleTips = true
        )
    } else {
        beforeQuietWeek
    }
    return migrated.copy(
        settings = quietWeekSettings.copy(settingsVersion = SNAPSHOT_SETTINGS_VERSION),
        schemaVersion = SNAPSHOT_SCHEMA_VERSION
    )
}
