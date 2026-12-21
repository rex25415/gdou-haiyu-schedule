package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 启动加载产物：主快照（已完成旧 schema 迁移，必要时已写回）+ 安全快照摘要（best-effort，可为 null）
 * + 诊断用的主/`.tmp` 文件字节数（只读 length()，不读内容）。
 */
internal data class AppBootPayload(
    val snapshot: AppDataSnapshot,
    val safetyInfo: SafetySnapshotInfo?,
    val mainFileBytes: Long,
    val tmpFileBytes: Long
)

/**
 * 冷启动的磁盘边界（纯 JVM 可测，无 Android 依赖）。**调用方必须在 IO 线程执行**，不得在首帧主线程调用：
 * 1. [RepositoryStorage.loadInitialSnapshot]：主快照 + 可恢复 `.tmp` 解码、损坏隔离、旧 schema 幂等迁移与写回
 *    （全部沿用 v3.9.2 的原子替换 / fsync 语义，不在本类改写）；
 * 2. [SafetySnapshotStore.readInfo]：安全快照摘要。文件不存在时只做一次存在性检查；损坏/异常一律返回 null，
 *    **绝不影响主快照加载与启动**。
 */
internal object AppBootLoader {

    const val DATA_FILE_NAME = "haiyu_schedule_v1.json"
    const val SAFETY_FILE_NAME = "haiyu_safety_snapshot.json"

    fun load(
        filesDir: File,
        json: Json = RepositoryJson.storage,
        log: RepositoryLogSink = AndroidRepositoryLogSink,
        fsync: StorageFsync = RealStorageFsync
    ): AppBootPayload {
        val storage = RepositoryStorage(filesDir, json, log, fsync)
        val snapshot = storage.loadInitialSnapshot()
        val safetyInfo: SafetySnapshotInfo? = try {
            SafetySnapshotStore(File(filesDir, SAFETY_FILE_NAME), json).readInfo()
        } catch (t: Throwable) {
            // readEnvelope 内部已吞异常；这里再兜一层，保证摘要失败不会拖垮启动。
            log.warn("读取安全快照摘要失败（忽略，不影响启动）", t)
            null
        }
        return AppBootPayload(
            snapshot = snapshot,
            safetyInfo = safetyInfo,
            mainFileBytes = File(filesDir, DATA_FILE_NAME).length().coerceAtLeast(0L),
            tmpFileBytes = File(filesDir, DATA_FILE_NAME + ".tmp").length().coerceAtLeast(0L)
        )
    }
}
