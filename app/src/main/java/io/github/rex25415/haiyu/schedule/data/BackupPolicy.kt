package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot

/**
 * 恢复策略（纯函数）：全量备份导入 / 数据时光机恢复 / 撤销上次批量操作三条恢复路径共用同一套合并规则。
 *
 * 统一处理：
 * - 课表颜色按新列表稳定重排（`assignStableCourseColors`）；
 * - 保留“当前设备”的壁纸引用 `scheduleBgFileName`：快照里的旧文件名对应的图片可能已被删除，
 *   直接用会得到悬空引用（恢复自动快照/全量备份原本就保留，撤销路径此前遗漏）；
 * - `settingsVersion` / `schemaVersion` 取「当前代码常量、待恢复快照、当前状态」三者最大值，避免旧备份把版本号降级；
 * - 历史学期档案：旧备份/旧安全快照可能没有 `archivedTimetables` 字段（解码为空列表），此时保留本机已有档案，
 *   快照带档案时以快照时点为准（与 `resolveArchivedTimetablesForRestore` 一致）。
 *
 * 本函数不读写磁盘、不迁移；调用方需先把待恢复快照 `migrateAppSnapshot`，并在 `stateLock` 内读取
 * 当前状态后调用，再把返回值交给 `persist`。
 */
internal object RestorePolicy {

    fun plan(current: AppDataSnapshot, migratedBackup: AppDataSnapshot): AppDataSnapshot {
        return migratedBackup.copy(
            courses = assignStableCourseColors(migratedBackup.courses),
            settings = migratedBackup.settings.copy(
                scheduleBgFileName = current.settings.scheduleBgFileName,
                settingsVersion = maxOf(
                    SNAPSHOT_SETTINGS_VERSION,
                    migratedBackup.settings.settingsVersion,
                    current.settings.settingsVersion
                )
            ),
            archivedTimetables = resolveArchivedTimetablesForRestore(
                currentArchives = current.archivedTimetables,
                backupArchives = migratedBackup.archivedTimetables
            ),
            schemaVersion = maxOf(
                SNAPSHOT_SCHEMA_VERSION,
                migratedBackup.schemaVersion,
                current.schemaVersion
            )
        )
    }
}
