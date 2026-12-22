package io.github.rex25415.haiyu.schedule

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 10 轮独立 Critic 复审后的 6 条收尾回归护栏（纯源码/接线结构检查，不依赖 Android 运行时）：
 * - C1：日视图「上次对齐的今天」用 rememberSaveable 保存 epochDay，切走 Tab / 进程重建后仍能跨天跟随；
 * - C2：全量同步部分成功（课表失败）时结果脚注按实际 coursesResult 决定，不再谎称已应用作息；
 * - C3：示例态下导入分享码 / 恢复全量备份 / 时光机恢复不覆盖单槽撤销快照（仅写多版本自动快照）；
 * - C4：退出当前教务账号时同时取消根层在途同步；
 * - C6：提醒与简报展开后的 30 秒时钟仅在 RESUMED 前台运行（退后台暂停）。
 *
 * 行为测试分别见 HaiyuAppSupportTest（C2）、RepositoryBackupCoordinatorTest（C3）。
 */
class Round10RegressionGuardTest {

    private fun mainFile(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val direct = File(dir, "src/main")
            val nested = File(dir, "app/src/main")
            val root = when {
                direct.isDirectory -> direct
                nested.isDirectory -> nested
                else -> null
            }
            if (root != null) return File(root, relative).readText(Charsets.UTF_8).replace("\r\n", "\n")
            dir = dir.parentFile
        }
        error("无法定位 app/src/main（user.dir=${System.getProperty("user.dir")}）")
    }

    @Test
    fun dayViewAlignmentStateSurvivesTabLeaveAndProcessRecreation() {
        val screen = mainFile("java/io/github/rex25415/haiyu/schedule/ui/screens/ScheduleScreen.kt")
        assertTrue(
            "C1：上次对齐的今天必须 rememberSaveable（epochDay）保存，恢复后才知道原选中日是否停在旧今天",
            screen.contains("lastAlignedTodayEpochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }")
        )
        assertTrue(
            "C1：跨天比较必须用保存的 epochDay 还原旧 today 的星期",
            screen.contains("LocalDate.ofEpochDay(previousEpochDay).dayOfWeek.value")
        )
        assertTrue(
            "C1：仍只在 selectedDay == 旧 today 时跟随（alignedDayAfterDateChange 单测保证语义）",
            screen.contains("alignedDayAfterDateChange(")
        )
    }

    @Test
    fun logoutCancelsRootHostSyncThroughPortalCallback() {
        val portal = mainFile("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue("C4：SyncPortalScreen 必须暴露 onCancelHostSync 回调（默认空实现兼容测试/预览）",
            portal.contains("onCancelHostSync: () -> Unit = {}"))
        val logoutStart = portal.indexOf("showLogoutConfirm = false")
        val cancelAt = portal.indexOf("onCancelHostSync()", logoutStart)
        assertTrue("C4：退出确认路径必须调用 onCancelHostSync()", logoutStart >= 0 && cancelAt > logoutStart)
        val app = mainFile("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        assertTrue("C4：根层必须把 cancelHostSync() 传给教务页",
            app.contains("onCancelHostSync = { cancelHostSync() }"))
    }

    @Test
    fun demoModeBulkOpsPreserveSingleSlotUndoSnapshotAtAllCallSites() {
        val transfers = mainFile("java/io/github/rex25415/haiyu/schedule/data/RepositoryTransferOps.kt")
        assertTrue(
            "C3：恢复全量备份在示例态下应跳过单槽撤销快照覆盖",
            transfers.contains("saveSafetySnapshot(\"恢复全量备份\", shouldSaveUndoSnapshotBeforeBulkOverwrite(current))")
        )
        assertTrue(
            "C3：导入分享码在示例态下应跳过单槽撤销快照覆盖",
            transfers.contains("saveSafetySnapshot(\"导入同班分享码\", shouldSaveUndoSnapshotBeforeBulkOverwrite(current))")
        )
        val app = mainFile("java/io/github/rex25415/haiyu/schedule/data/AppRepository.kt")
        assertTrue(
            "C3：导入/恢复编排器必须把示例态判定透传给备份协调器",
            app.contains("backupCoordinator.saveSafetySnapshot(reason, writeUndoSlot = writeUndoSlot)")
        )
        val backups = mainFile("java/io/github/rex25415/haiyu/schedule/data/RepositoryBackupOps.kt")
        assertTrue("C3：saveSafetySnapshot 支持 writeUndoSlot 参数", backups.contains("writeUndoSlot: Boolean = true"))
        assertTrue("C3：saveSafetySnapshot 仅在 writeUndoSlot 时写单槽",
            backups.contains("if (writeUndoSlot) {\n                    safetySnapshotStore.save(current, reason, nowMs)"))
        assertTrue(
            "C3：时光机恢复前的强制备份同样按示例态保留单槽",
            backups.contains("protectedIds = setOf(envelope.id),\n                    writeUndoSlot = shouldSaveUndoSnapshotBeforeBulkOverwrite(current)")
        )
        val models = mainFile("java/io/github/rex25415/haiyu/schedule/model/Models.kt")
        assertTrue("C3 补充：importedShareBaseline 是运行态标记，不参与备份实质性判断",
            models.contains("importedShareBaseline = baseline.importedShareBaseline"))
    }

    @Test
    fun briefingPreviewClockPausesOutsideForeground() {
        val parts = mainFile("java/io/github/rex25415/haiyu/schedule/ui/screens/SettingsCategoryParts.kt")
        assertTrue(
            "C6：提醒与简报展开时的 30 秒时钟必须只在 RESUMED 前台运行",
            parts.contains("lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED)")
        )
        assertTrue("C6：回到前台必须立即对齐一次当前时间", parts.contains("nowMs = System.currentTimeMillis()"))
    }

    @Test
    fun partialFullSyncFooterUsesActualCoursesResult() {
        val portal = mainFile("java/io/github/rex25415/haiyu/schedule/ui/screens/SyncPortalScreen.kt")
        assertTrue(
            "C2：全量结果必须记录本次课表模块是否成功",
            portal.contains("coursesApplied = outcome.coursesResult is NativeCallResult.Success")
        )
        assertTrue(
            "C2：结果弹窗脚注必须传入实际 coursesApplied",
            portal.contains("syncCompletionFooter(completion.mode, settings.campus.label, completion.coursesApplied)")
        )
        val support = mainFile("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppSupport.kt")
        assertTrue(
            "C2：课表未成功时脚注不得声称已应用作息规则/刷新小组件",
            support.contains("本次同步的数据已保存到本机；课表未更新，作息规则与桌面小组件未改动。")
        )
    }
}
