package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_DAILY
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_MANUAL
import io.github.rex25415.haiyu.schedule.data.AutoBackupStore
import io.github.rex25415.haiyu.schedule.data.DEMO_MODE_BACKUP_REJECTED_REASON
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.RepositoryBackupCoordinator
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotStore
import io.github.rex25415.haiyu.schedule.data.applyScheduleShareBundle
import io.github.rex25415.haiyu.schedule.data.applySyncedExamsSnapshot
import io.github.rex25415.haiyu.schedule.data.applySyncedGradesSnapshot
import io.github.rex25415.haiyu.schedule.data.buildStableIcsCourseUidBases
import io.github.rex25415.haiyu.schedule.data.isDemoScheduleState
import io.github.rex25415.haiyu.schedule.data.planClearAllAcademicData
import io.github.rex25415.haiyu.schedule.data.planExitDemoData
import io.github.rex25415.haiyu.schedule.data.planReplaceSyncedCourses
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.Executor

/**
 * 第 11 轮数据完整性行为回归（r11-data）：
 * - D1（P1）：示例态只同步成绩/考试后退出示例，真实记录必须保留，示例课程/示例项清空，学期字段复位；
 * - 后续 D2–D6 用例见文件下半部分。
 *
 * 全部为纯 JVM 测试：直接调用生产纯函数/协调器，不依赖 Android Context；AppRepository 的接线另有
 * 源码 tripwire 测试标注（见 `tripwire_` 前缀用例）。
 */
class Round11DataRegressionTest {

    private val syncEpoch = 1_800_000_000_000L
    private val defaultLabel = "2026-2027 第二学期"
    private val defaultStart = "2027-02-22"
    private val defaultWeeks = 18

    // ------------------------------------------------------------ 公共夹具

    private fun demoSnapshot(): AppDataSnapshot {
        val campus = GdouCampus.HUGUANG
        return AppDataSnapshot(
            courses = GdouTimeRules.createDemoCourses(campus),
            grades = GdouTimeRules.createDemoGrades(),
            exams = GdouTimeRules.createDemoExams(campus),
            tasks = listOf(
                TodoTaskItem(
                    id = "demo-task-1",
                    title = "高数第 5 章课后习题",
                    courseName = "高等数学A(上)",
                    dueDate = "2026-12-30",
                    note = "示例：在课表点任意课程即可快捷添加作业 DDL",
                    isDemo = true
                ),
                TodoTaskItem(
                    id = "demo-task-2",
                    title = "数据结构实验报告（链表与栈）",
                    courseName = "数据结构与算法实验",
                    dueDate = "2027-01-02",
                    isDemo = true
                )
            ),
            settings = AppSettings(
                campus = campus,
                semesterStartDate = "2026-08-31",
                totalWeeks = 20,
                academicYearLabel = "湖光校区示例课表",
                demoDataActive = true
            )
        )
    }

    private fun realGrade(id: String, name: String, score: String = "88") = GradeItem(
        id = id,
        academicYear = "2025-2026",
        semester = "第二学期",
        courseName = name,
        score = score,
        gradePoint = 3.7,
        credit = 3.0
    )

    private fun realExam(id: String, name: String, time: String = "2027-01-06(09:00-11:00)") = ExamItem(
        id = id,
        academicYear = "2026-2027",
        semester = "第一学期",
        courseName = name,
        examTimeRaw = time
    )

    private fun realCourse(id: String, name: String) = CourseItem(
        id = id,
        name = name,
        teacher = "真实教师",
        location = "真实楼101",
        dayOfWeek = 2,
        startSection = 3,
        endSection = 4,
        weeks = (1..16).toList()
    )

    // ------------------------------------------------------------ D1（P1）退出示例保留真实同步记录

    @Test
    fun d1_demoPartialGradesSyncThenExitDemoKeepsRealGradesAndLevelExams() {
        val demo = demoSnapshot()
        // 1) 示例态只同步成绩（+ 权威等级考）：真实记录落库，示例态按第 10 轮 F3 保留。
        val afterGrades = applySyncedGradesSnapshot(
            current = demo,
            grades = listOf(realGrade("real-g1", "真实成绩课程")),
            levelExams = listOf(LevelExamItem(id = "lv-real", examName = "真实等级考", score = "540")),
            levelExamsAuthoritative = true,
            nowLabel = "12-24 10:00",
            syncEpochMs = syncEpoch
        )
        assertTrue("前置：部分同步后示例态仍在", afterGrades.settings.demoDataActive)
        assertEquals(listOf("真实成绩课程"), afterGrades.grades.map { it.courseName })

        // 2) 退出示例：真实成绩/等级考必须保留，示例课程/示例成绩/示例考试/示例 DDL 全部清掉。
        val exited = planExitDemoData(afterGrades, defaultLabel, defaultStart, defaultWeeks)

        assertFalse("退出后必须关闭示例标记", exited.settings.demoDataActive)
        assertEquals("学期标签复位为默认值", defaultLabel, exited.settings.academicYearLabel)
        assertEquals("开学日复位为默认值", defaultStart, exited.settings.semesterStartDate)
        assertEquals("总周数复位为默认值", defaultWeeks, exited.settings.totalWeeks)
        assertTrue("示例课程必须清空", exited.courses.isEmpty())
        assertEquals("真实成绩必须保留", listOf("真实成绩课程"), exited.grades.map { it.courseName })
        assertEquals("real-g1", exited.grades.single().id)
        assertTrue("不得残留示例成绩", exited.grades.none { it.isDemo })
        assertEquals("真实等级考必须保留", listOf("lv-real"), exited.levelExams.map { it.id })
        assertTrue("示例考试必须清空", exited.exams.isEmpty())
        assertTrue("示例 DDL 必须清空", exited.tasks.isEmpty())
        assertTrue(exited.syncEvents.isEmpty())
        assertTrue(exited.archivedTimetables.isEmpty())
        assertFalse(exited.settings.importedShareBaseline)
    }

    @Test
    fun d1_exitDemoKeepsUserManualCourseAddedDuringDemoWhileClearingDemoCourses() {
        // Critic C1：用户加载示例后自己手动加的课（isManual=true）也是真实数据，
        // 退出示例不得像旧实现那样 courses=emptyList() 静默删掉；只清示例课程。
        val demo = demoSnapshot()
        val manualCourse = CourseItem(
            id = "manual-real",
            name = "我手动添加的课",
            teacher = "自填教师",
            location = "自填地点",
            dayOfWeek = 3,
            startSection = 5,
            endSection = 6,
            weeks = listOf(1, 2, 3),
            isManual = true
        )
        val withManual = demo.copy(courses = demo.courses + manualCourse)

        val exited = planExitDemoData(withManual, defaultLabel, defaultStart, defaultWeeks)

        assertFalse(exited.settings.demoDataActive)
        assertEquals("示例期间手动加的真实课程必须保留", listOf("manual-real"), exited.courses.map { it.id })
        assertEquals("所有示例课程必须清空", "我手动添加的课", exited.courses.single().name)
        assertTrue(exited.grades.isEmpty())
        assertTrue(exited.exams.isEmpty())
        assertTrue(exited.tasks.isEmpty())
    }

    @Test
    fun d1_demoPartialExamsSyncThenExitDemoKeepsRealAndManualExamsAndNonDemoTasks() {
        val demo = demoSnapshot()
        val userRealTask = TodoTaskItem(
            id = "real-task",
            title = "我的真实作业",
            courseName = "真实课程",
            dueDate = "2027-01-03",
            note = "示例：老师给的排版格式要求",
            isDemo = false
        )
        val manualExam = ExamItem(
            id = "manual-exam",
            courseName = "我的手工考试",
            examTimeRaw = "2027-01-08(14:30-16:30)",
            isManual = true
        )
        val withUserItems = demo.copy(
            tasks = demo.tasks + userRealTask,
            exams = demo.exams + manualExam
        )
        // 1) 示例态只同步考试：真实考试替换示例考试，手工考试保留，示例态仍保留。
        val afterExams = applySyncedExamsSnapshot(
            current = withUserItems,
            exams = listOf(realExam("e-real", "真实考试课程")),
            nowLabel = "12-24 10:05",
            syncEpochMs = syncEpoch
        )
        assertTrue("前置：部分同步后示例态仍在", afterExams.settings.demoDataActive)
        assertTrue(afterExams.exams.any { it.id == "e-real" })

        // 2) 退出示例：真实考试 + 手工考试 + 非示例 DDL 保留，示例成绩/示例课程/示例 DDL 清空。
        val exited = planExitDemoData(afterExams, defaultLabel, defaultStart, defaultWeeks)

        assertFalse(exited.settings.demoDataActive)
        assertTrue("示例课程必须清空", exited.courses.isEmpty())
        assertEquals(
            "真实同步考试与手工考试必须保留",
            setOf("e-real", "manual-exam"),
            exited.exams.map { it.id }.toSet()
        )
        assertTrue("不得残留示例考试", exited.exams.none { it.isDemo })
        assertTrue("手工考试标记保持", exited.exams.single { it.id == "manual-exam" }.isManual)
        assertEquals("非示例真实 DDL 必须保留（即便备注以「示例：」开头）", listOf("real-task"), exited.tasks.map { it.id })
        assertTrue("示例成绩必须清空", exited.grades.isEmpty())
        assertEquals(defaultLabel, exited.settings.academicYearLabel)
        assertEquals(defaultStart, exited.settings.semesterStartDate)
        assertEquals(defaultWeeks, exited.settings.totalWeeks)
    }

    @Test
    fun d1_pureDemoExitClearsEverythingAndIsIdempotent() {
        val exited = planExitDemoData(demoSnapshot(), defaultLabel, defaultStart, defaultWeeks)
        assertTrue(exited.courses.isEmpty())
        assertTrue(exited.grades.isEmpty())
        assertTrue(exited.exams.isEmpty())
        assertTrue(exited.tasks.isEmpty())
        assertTrue(exited.levelExams.isEmpty())
        assertTrue(exited.practiceCourses.isEmpty())
        assertTrue(exited.syncEvents.isEmpty())
        assertTrue(exited.archivedTimetables.isEmpty())
        assertFalse(exited.settings.demoDataActive)
        assertFalse(exited.settings.importedShareBaseline)
        assertEquals(defaultLabel, exited.settings.academicYearLabel)
        assertEquals(defaultStart, exited.settings.semesterStartDate)
        assertEquals(defaultWeeks, exited.settings.totalWeeks)

        // 幂等：已退出（非示例态）再调用不改任何字段，也不接受新的默认值覆盖。
        val again = planExitDemoData(exited, "2099-2100 第一学期", "2099-08-31", 20)
        assertEquals("非示例态必须原样返回（幂等）", exited, again)
    }

    @Test
    fun d1_exitDemoNeverTouchesRealStateEvenWithDemoLookingContentOrLegacyLabel() {
        val real = AppDataSnapshot(
            courses = listOf(realCourse("real-c", "高等数学A(上)")),
            grades = listOf(realGrade("real-g", "线性代数", "91").copy(teacher = "王启明")),
            exams = listOf(realExam("real-e", "高等数学A(上) [示例]")),
            tasks = listOf(
                TodoTaskItem(
                    id = "real-t",
                    title = "高数第 5 章课后习题",
                    courseName = "高等数学A(上)",
                    note = "示例：按老师模板交"
                )
            ),
            levelExams = listOf(LevelExamItem(id = "real-lv", examName = "CET-4", score = "520")),
            settings = AppSettings(
                academicYearLabel = "2026-2027 第一学期",
                semesterStartDate = "2026-08-31",
                totalWeeks = 19
            )
        )
        assertEquals(
            "真实态（demoDataActive=false）退出示例必须是无操作",
            real,
            planExitDemoData(real, defaultLabel, defaultStart, defaultWeeks)
        )
        // 旧版仅残留「…示例课表」标签但持久化标记为 false：退出示例入口不会出现，也不得凭标签误清真实数据。
        val legacyLabelOnly = real.copy(settings = real.settings.copy(academicYearLabel = "湖光校区示例课表"))
        assertEquals(
            "仅标签含「示例课表」不得触发清空",
            legacyLabelOnly,
            planExitDemoData(legacyLabelOnly, defaultLabel, defaultStart, defaultWeeks)
        )
    }

    // ------------------------------------------------------------ D2（P2）示例态导入分享码清掉残留示例项

    private fun shareBundle(courseName: String = "同学的真实课程") = ScheduleShareBundle(
        campus = GdouCampus.HAIBIN,
        semesterStartDate = "2027-02-22",
        totalWeeks = 19,
        academicYearLabel = "2026-2027 第二学期",
        courses = listOf(
            CourseItem(
                id = "",
                name = courseName,
                teacher = "同学老师",
                dayOfWeek = 2,
                startSection = 3,
                endSection = 4,
                weeks = listOf(1, 2, 3)
            )
        )
    )

    @Test
    fun d2_shareImportInDemoStateDropsResidualDemoItemsButKeepsRealAndSimulatedRecords() {
        val demo = demoSnapshot()
        // 示例态期间真实同步/手工加入的记录（非示例标记）：分享码导入后必须原样保留。
        val realTask = TodoTaskItem(
            id = "real-task",
            title = "真实作业",
            courseName = "真实课程",
            dueDate = "2027-03-01",
            note = "示例：只是备注恰好以示例开头",
            isDemo = false
        )
        val simulatedGrade = realGrade("sim-g", "我的目标课程", "92").copy(isSimulated = true)
        val realGradeItem = realGrade("real-g", "真实成绩课程")
        val manualExam = ExamItem(
            id = "manual-exam",
            courseName = "手工考试",
            examTimeRaw = "2027-03-05(09:00-11:00)",
            isManual = true
        )
        val realLevelExam = LevelExamItem(id = "lv-real", examName = "真实等级考", score = "560")
        val current = demo.copy(
            tasks = demo.tasks + realTask,
            grades = demo.grades + realGradeItem + simulatedGrade,
            exams = demo.exams + manualExam,
            levelExams = listOf(realLevelExam)
        )

        val imported = applyScheduleShareBundle(current, shareBundle())

        assertFalse("导入真实课表后示例标记必须清除", imported.settings.demoDataActive)
        assertTrue(imported.settings.importedShareBaseline)
        assertEquals(listOf("同学的真实课程"), imported.courses.map { it.name })
        assertEquals("示例 DDL 必须清掉、只留真实 DDL", listOf("real-task"), imported.tasks.map { it.id })
        assertTrue(imported.tasks.none { it.isDemo })
        assertEquals(
            "示例成绩必须清掉；真实成绩与模拟成绩保留",
            setOf("real-g", "sim-g"),
            imported.grades.map { it.id }.toSet()
        )
        assertTrue(imported.grades.none { it.isDemo })
        assertTrue("模拟成绩标记保持", imported.grades.single { it.id == "sim-g" }.isSimulated)
        assertEquals("示例考试必须清掉；手工考试保留", listOf("manual-exam"), imported.exams.map { it.id })
        assertTrue(imported.exams.none { it.isDemo })
        assertEquals("真实等级考保留", listOf("lv-real"), imported.levelExams.map { it.id })
        assertTrue(imported.syncEvents.isEmpty())
    }

    @Test
    fun d2_shareImportInPureDemoStateLeavesNoDemoRecordsBehind() {
        val imported = applyScheduleShareBundle(demoSnapshot(), shareBundle("导入课"))
        assertEquals(listOf("导入课"), imported.courses.map { it.name })
        assertFalse(imported.settings.demoDataActive)
        assertTrue("纯示例态导入后不得残留示例 DDL", imported.tasks.isEmpty())
        assertTrue("纯示例态导入后不得残留示例成绩", imported.grades.isEmpty())
        assertTrue("纯示例态导入后不得残留示例考试", imported.exams.isEmpty())
        assertTrue(imported.levelExams.isEmpty())
        assertTrue(imported.practiceCourses.isEmpty())
    }

    @Test
    fun d2_shareImportInRealStateKeepsExistingUserRecordsUntouched() {
        // 非示例态：分享码只替换课表/调课记录，既有真实 DDL/成绩/考试保持原样（不因导入被清）。
        val realGradeItem = realGrade("real-g", "真实成绩课程")
        val manualExam = ExamItem(
            id = "manual-exam",
            courseName = "手工考试",
            examTimeRaw = "2027-03-05(09:00-11:00)",
            isManual = true
        )
        val realTask = TodoTaskItem(id = "real-task", title = "真实作业", courseName = "真实课程", isDemo = false)
        val current = AppDataSnapshot(
            courses = listOf(realCourse("old-c", "旧课")),
            grades = listOf(realGradeItem),
            exams = listOf(manualExam),
            tasks = listOf(realTask),
            levelExams = listOf(LevelExamItem(id = "lv-real", examName = "真实等级考", score = "560")),
            settings = AppSettings(
                semesterStartDate = "2026-08-31",
                totalWeeks = 20,
                academicYearLabel = "2026-2027 第一学期"
            )
        )

        val imported = applyScheduleShareBundle(current, shareBundle())

        assertFalse(imported.settings.demoDataActive)
        assertEquals(listOf("同学的真实课程"), imported.courses.map { it.name })
        assertEquals(listOf(realTask), imported.tasks)
        assertEquals(listOf(realGradeItem), imported.grades)
        assertEquals(listOf(manualExam), imported.exams)
        assertEquals(listOf("lv-real"), imported.levelExams.map { it.id })
    }

    // ------------------------------------------------------------ D3（P2）示例态不写每日/手动自动快照、不裁剪真实历史

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private class ManualExecutor : Executor {
        val tasks = mutableListOf<Runnable>()
        override fun execute(command: Runnable) {
            tasks.add(command)
        }

        fun runAll() {
            val pending = tasks.toList()
            tasks.clear()
            pending.forEach { it.run() }
        }
    }

    private object SilentLog : RepositoryLogSink {
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable) = Unit
    }

    private fun tempDir(): File = Files.createTempDirectory("haiyu-r11-data-test").toFile()

    private fun realBackupStore(dir: File): AutoBackupStore = AutoBackupStore(
        directory = File(dir, "auto_backups"),
        json = json,
        legacySafetySnapshotFile = File(dir, "haiyu_safety_snapshot.json")
    )

    private fun safetyStore(dir: File): SafetySnapshotStore =
        SafetySnapshotStore(File(dir, "haiyu_safety_snapshot.json"), json)

    private fun realSnapshot(name: String) = AppDataSnapshot(
        courses = listOf(realCourse("c-$name", name)),
        settings = AppSettings(academicYearLabel = "2026-2027 第一学期")
    )

    private fun backupJsonFiles(dir: File): Set<String> =
        File(dir, "auto_backups").listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".json") }
            .map { it.name }
            .toSet()

    @Test
    fun d3_demoModeSkipsDailyBackupAndRejectsManualBackupWithClearChineseReason() {
        val dir = tempDir()
        try {
            val store = realBackupStore(dir)
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { demoSnapshot() },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = store,
                loadExecutor = ManualExecutor()
            )

            assertNull("示例态不得写「每日自动备份」", coordinator.ensureDailyAutoBackupIfNeeded(10_000_000L))

            val manual = coordinator.createManualAutoBackup()
            assertTrue("示例态「立即备份」必须明确失败", manual.isFailure)
            val reason = manual.exceptionOrNull()?.message.orEmpty()
            assertEquals(DEMO_MODE_BACKUP_REJECTED_REASON, reason)
            assertTrue("失败原因应为明确中文说明（含示例/不会保存）：$reason", reason.contains("示例") && reason.contains("不会保存"))

            assertTrue("示例态不得产生任何自动快照文件", store.listInfo().isEmpty())
            assertTrue(coordinator.autoBackupInfo.value.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun d3_demoStateNeverWritesOrPrunesTwelveRealAutoSnapshotsWhileRealStateStillBacksUp() {
        val dir = tempDir()
        try {
            val seed = realBackupStore(dir)
            val seeded = (1..12).map { i ->
                val info = seed.save(realSnapshot("真实状态$i"), "真实快照$i", 1_000L * i)
                assertNotNull("夹具：第 $i 份真实快照应写入成功", info)
                info!!
            }
            val oldestId = seeded.first().id
            val beforeIds = seed.listInfo().map { it.id }.toSet()
            assertEquals(12, beforeIds.size)
            val filesBefore = backupJsonFiles(dir)
            assertEquals(12, filesBefore.size)

            var current = demoSnapshot()
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = seed,
                loadExecutor = ManualExecutor()
            )

            // 示例态：每日入口返回 null；手动入口明确失败；都不写文件、不裁剪。
            assertNull("示例态不得写每日自动备份", coordinator.ensureDailyAutoBackupIfNeeded(50_000_000L))
            val rejected = coordinator.createManualAutoBackup()
            assertTrue(rejected.isFailure)
            assertEquals(DEMO_MODE_BACKUP_REJECTED_REASON, rejected.exceptionOrNull()?.message)

            val afterDemo = seed.listInfo()
            assertEquals("示例态操作后 12 份真实快照必须一份不少", beforeIds, afterDemo.map { it.id }.toSet())
            assertTrue("最旧的真实快照不得被示例态裁剪", afterDemo.any { it.id == oldestId })
            assertTrue(
                "不得出现示例快照",
                afterDemo.none { it.reason == AUTO_BACKUP_REASON_DAILY || it.reason == AUTO_BACKUP_REASON_MANUAL }
            )
            assertEquals("自动快照目录文件不得变化", filesBefore, backupJsonFiles(dir))

            // 真实态回归：非示例时每日/手动备份照常写入；满 12 份按既有规则淘汰最旧。
            current = realSnapshot("真实新状态")
            val daily = coordinator.ensureDailyAutoBackupIfNeeded(50_000_000L)
            assertNotNull("真实态每日自动备份必须恢复工作", daily)
            assertEquals(AUTO_BACKUP_REASON_DAILY, daily!!.reason)
            val afterDaily = seed.listInfo()
            assertEquals(12, afterDaily.size)
            assertTrue("满 12 份时真实每日备份仍按既有规则淘汰最旧", afterDaily.none { it.id == oldestId })
            assertEquals(AUTO_BACKUP_REASON_DAILY, afterDaily.first().reason)

            current = realSnapshot("真实手动状态")
            val manual = coordinator.createManualAutoBackup()
            assertTrue("真实态手动备份必须成功", manual.isSuccess)
            assertEquals(AUTO_BACKUP_REASON_MANUAL, manual.getOrThrow().reason)
            assertTrue(coordinator.autoBackupInfo.value.any { it.reason == AUTO_BACKUP_REASON_MANUAL })
            assertEquals(12, seed.listInfo().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ D4（P2）课程同步只在示例态清理示例项，真实态不得误删

    private fun syncPlan(
        current: AppDataSnapshot,
        courses: List<CourseItem> = listOf(realCourse("sync-1", "同步课程")),
        label: String = "2026-2027 第一学期"
    ) = planReplaceSyncedCourses(
        current = current,
        courses = courses,
        semesterStartDate = "2026-08-31",
        totalWeeks = 20,
        academicYearLabel = label,
        yearCode = "2026-2027",
        semesterCode = "1",
        detectedCampusId = null,
        practiceCourses = emptyList(),
        syncEpochMs = syncEpoch,
        nowLabel = "12-24 11:00"
    )

    private fun demoLookingRealItems(): Triple<List<TodoTaskItem>, List<GradeItem>, List<ExamItem>> = Triple(
        listOf(
            TodoTaskItem(
                id = "t-note",
                title = "交实验报告",
                courseName = "真实课程",
                dueDate = "2027-01-05",
                note = "示例：按老师模板排版",
                isDemo = false
            ),
            TodoTaskItem(
                id = "t-title1",
                title = "高数第 5 章课后习题",
                courseName = "高等数学A(上)",
                dueDate = "2027-01-06",
                isDemo = false
            ),
            TodoTaskItem(
                id = "t-title2",
                title = "数据结构实验报告（链表与栈）",
                courseName = "数据结构与算法实验",
                dueDate = "2027-01-07",
                isDemo = false
            )
        ),
        listOf(
            GradeItem(
                id = "g-triple1",
                academicYear = "2025-2026",
                semester = "第二学期",
                courseName = "线性代数",
                score = "91",
                gradePoint = 4.1,
                credit = 3.0,
                teacher = "王启明"
            ),
            GradeItem(
                id = "g-triple2",
                academicYear = "2025-2026",
                semester = "第二学期",
                courseName = "C语言程序设计",
                score = "95",
                gradePoint = 4.5,
                credit = 4.0,
                teacher = "林海涛"
            ),
            GradeItem(
                id = "g-triple3",
                academicYear = "2025-2026",
                semester = "第二学期",
                courseName = "大学物理B",
                score = "84",
                gradePoint = 3.4,
                credit = 3.5,
                teacher = "赵志远"
            ),
            realGrade("g-real", "真实课程")
        ),
        listOf(
            ExamItem(
                id = "e-bracket",
                courseName = "高等数学A(上) [示例]",
                examTimeRaw = "2027-01-08(09:00-11:00)"
            ),
            realExam("e-real", "真实课程")
        )
    )

    @Test
    fun d4_realStateCourseSyncNeverDeletesRealTasksGradesOrExamsMatchingDemoHeuristics() {
        val (tasks, grades, exams) = demoLookingRealItems()
        val real = AppDataSnapshot(
            courses = listOf(realCourse("old-c", "旧课")),
            tasks = tasks,
            grades = grades,
            exams = exams,
            settings = AppSettings(
                academicYearLabel = "2025-2026 第二学期",
                semesterStartDate = "2026-02-23",
                totalWeeks = 20,
                lastSyncYearCode = "2025-2026",
                lastSyncSemesterCode = "2"
            )
        )
        assertFalse(real.settings.demoDataActive)
        assertFalse(isDemoScheduleState(real.settings))

        val plan = syncPlan(real)

        assertFalse(plan.snapshot.settings.demoDataActive)
        assertEquals("真实态同步不得按备注/标题删除真实 DDL", tasks, plan.snapshot.tasks)
        assertEquals("真实态同步不得按成绩三元组删除真实成绩", grades, plan.snapshot.grades)
        assertEquals("真实态同步不得按 [示例] 课名删除真实考试", exams, plan.snapshot.exams)
        assertEquals(listOf("同步课程"), plan.snapshot.courses.map { it.name })
    }

    @Test
    fun d4_demoStateCourseSyncStillCleansFlaggedDemoItemsAndKeepsRealOnes() {
        val realTask = TodoTaskItem(
            id = "real-t",
            title = "我的真实作业",
            courseName = "真实课程A",
            dueDate = "2027-01-05",
            note = "",
            isDemo = false
        )
        val legacyFlaggedTask = TodoTaskItem(
            id = "legacy-flagged-t",
            title = "旧版示例作业",
            courseName = "旧示例课程",
            dueDate = "2027-01-06",
            note = "示例：旧版残留",
            isDemo = false
        )
        val realGradeItem = realGrade("real-g", "真实课程A")
        val simulatedFlagged = realGrade("sim-g", "模拟目标成绩", "93").copy(isSimulated = true)
        val legacyFlaggedGrade = GradeItem(
            id = "legacy-flagged-g",
            academicYear = "2025-2026",
            semester = "第二学期",
            courseName = "线性代数",
            score = "91",
            gradePoint = 4.1,
            credit = 3.0,
            teacher = "王启明"
        )
        val realExamItem = realExam("real-e", "真实考试课程")
        val legacyFlaggedExam = ExamItem(
            id = "legacy-flagged-e",
            courseName = "旧版示例课程 [示例]",
            examTimeRaw = "2027-01-09(09:00-11:00)"
        )
        val demo = demoSnapshot().copy(
            tasks = demoSnapshot().tasks + listOf(realTask, legacyFlaggedTask),
            grades = demoSnapshot().grades + listOf(realGradeItem, simulatedFlagged, legacyFlaggedGrade),
            exams = demoSnapshot().exams + listOf(realExamItem, legacyFlaggedExam)
        )
        assertTrue(demo.settings.demoDataActive)

        val plan = syncPlan(demo)

        assertFalse("真实课表同步后必须关闭示例态", plan.snapshot.settings.demoDataActive)
        assertEquals(listOf("同步课程"), plan.snapshot.courses.map { it.name })
        assertEquals("示例态仍应清 flagged 示例 DDL，真实 DDL 保留", listOf("real-t"), plan.snapshot.tasks.map { it.id })
        assertEquals(
            "示例态仍应清 flagged 示例成绩（isDemo/三元组），真实与模拟成绩保留",
            setOf("real-g", "sim-g"),
            plan.snapshot.grades.map { it.id }.toSet()
        )
        assertEquals("示例态仍应清 flagged 示例考试，真实考试保留", listOf("real-e"), plan.snapshot.exams.map { it.id })
    }

    @Test
    fun d4_editableDemoLabelNeverTriggersHeuristicCleanupWhenDemoFlagIsOff() {
        // Critic C2：`academicYearLabel` 是用户在设置里可编辑的字段。仅把学期名改成含「示例课表」
        // （demoDataActive=false）绝不能触发启发式清理，否则会把用户真实 DDL/成绩/考试按名称误删。
        val legacySettings = AppSettings(
            academicYearLabel = "湖光校区示例课表",
            semesterStartDate = "2026-08-31",
            totalWeeks = 20
        )
        assertTrue(isDemoScheduleState(legacySettings))
        assertTrue(isDemoScheduleState(legacySettings.copy(academicYearLabel = "2026-2027 第一学期", demoDataActive = true)))
        assertFalse(isDemoScheduleState(AppSettings(academicYearLabel = "2026-2027 第一学期")))
        assertFalse("兜底判据本身不得代表 demoDataActive", legacySettings.demoDataActive)

        val current = AppDataSnapshot(
            courses = listOf(realCourse("legacy-demo-c", "高等数学A(上)")),
            tasks = listOf(
                TodoTaskItem(id = "legacy-demo-t", title = "旧示例作业", note = "示例：旧版残留", isDemo = false),
                TodoTaskItem(id = "real-t", title = "我的作业", note = "", isDemo = false)
            ),
            grades = listOf(
                GradeItem(
                    id = "legacy-demo-g",
                    academicYear = "2025-2026",
                    semester = "第二学期",
                    courseName = "线性代数",
                    score = "91",
                    gradePoint = 4.1,
                    credit = 3.0,
                    teacher = "王启明"
                ),
                realGrade("real-g", "真实课程")
            ),
            exams = listOf(
                ExamItem(id = "legacy-demo-e", courseName = "旧版示例课程 [示例]", examTimeRaw = "2027-01-09(09:00-11:00)"),
                realExam("real-e", "真实课程")
            ),
            settings = legacySettings
        )

        val plan = syncPlan(current)

        assertFalse(plan.snapshot.settings.demoDataActive)
        assertEquals(
            "真实态（含用户改名为…示例课表）不得按备注/标题/三元组/[示例] 启发式删任何记录",
            listOf("legacy-demo-t", "real-t"),
            plan.snapshot.tasks.map { it.id }
        )
        assertEquals(listOf("legacy-demo-g", "real-g"), plan.snapshot.grades.map { it.id })
        assertEquals(listOf("legacy-demo-e", "real-e"), plan.snapshot.exams.map { it.id })
    }

    // ------------------------------------------------------------ D5（P3）立即备份强制新建，每日去重保持

    @Test
    fun d5_manualBackupAlwaysCreatesFreshSnapshotForSameContentWhileDailyDedupeStillSkips() {
        val dir = tempDir()
        try {
            val store = realBackupStore(dir)
            var current = realSnapshot("我的真实课表")
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = store,
                loadExecutor = ManualExecutor()
            )

            val first = coordinator.createManualAutoBackup()
            assertTrue("首次立即备份应成功", first.isSuccess)
            val firstInfo = first.getOrThrow()
            assertEquals(AUTO_BACKUP_REASON_MANUAL, firstInfo.reason)
            assertEquals(1, store.listInfo().size)

            // 内容一字未改再点一次「立即备份」：必须新建一份（base 会去重复用旧 info，列表数量不变）。
            val second = coordinator.createManualAutoBackup()
            assertTrue("第二次立即备份应成功", second.isSuccess)
            val secondInfo = second.getOrThrow()
            assertEquals(AUTO_BACKUP_REASON_MANUAL, secondInfo.reason)
            assertNotEquals("相同内容再次立即备份必须产生新的快照 id", firstInfo.id, secondInfo.id)
            val infos = store.listInfo()
            assertEquals("相同内容再次立即备份必须真的多一份快照", 2, infos.size)
            assertTrue("两份快照应记录相同的内容哈希（确实是相同内容）", infos[0].contentHash == infos[1].contentHash)
            assertTrue("列表必须包含两份不同的手动快照", infos.map { it.id }.toSet() == setOf(firstInfo.id, secondInfo.id))
            assertTrue(infos.all { it.reason == AUTO_BACKUP_REASON_MANUAL })
            assertEquals("内存发布的列表也必须同步为两份", 2, coordinator.autoBackupInfo.value.size)

            // 每日去重保持不变：最新快照内容与当前完全一致 → 每日入口仍跳过、不写文件。
            val skippedDaily = coordinator.ensureDailyAutoBackupIfNeeded(System.currentTimeMillis() + 1_000L)
            assertNull("内容与最新快照一致时每日自动备份仍应去重跳过", skippedDaily)
            assertEquals(2, store.listInfo().size)

            // 内容变化后每日自动备份照常新建一份。
            current = realSnapshot("改过内容的真实课表")
            val daily = coordinator.ensureDailyAutoBackupIfNeeded(System.currentTimeMillis() + 2_000L)
            assertNotNull("内容变化后每日自动备份应写入", daily)
            assertEquals(AUTO_BACKUP_REASON_DAILY, daily!!.reason)
            assertEquals(3, store.listInfo().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** 源码 tripwire（非行为证明）：HaiyuAppActions.exitDemoData 必须只调用一次原子 repo.exitDemoData。 */
    @Test
    fun tripwire_exitDemoActionUsesSingleAtomicRepositoryCall() {
        val action = readMainFile("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppActions.kt")
        val start = action.indexOf("fun exitDemoData()")
        assertTrue("HaiyuAppActions.exitDemoData 必须存在", start >= 0)
        val body = action.substring(start).substringBefore("\n    fun ", "")
        assertTrue("必须调用原子入口 repo.exitDemoData(", body.contains("repo.exitDemoData("))
        assertFalse("不得再先 clearAllAcademicData 两次落盘", body.contains("clearAllAcademicData"))
        assertFalse("不得再额外 updateSettings 二次落盘", body.contains("updateSettings"))
        assertEquals("repo. 调用必须恰好一次", 1, Regex("""\brepo\.\w+\(""").findAll(body).count())

        val repo = readMainFile("java/io/github/rex25415/haiyu/schedule/data/AppRepository.kt")
        val repoStart = repo.indexOf("fun exitDemoData(")
        assertTrue("AppRepository.exitDemoData 必须存在", repoStart >= 0)
        val repoBody = repo.substring(repoStart).substringBefore("\n    private fun ", "")
        assertTrue(repoBody.contains("planExitDemoData("))
        assertEquals("原子入口只 persist 一次", 1, Regex("""\bpersist\(""").findAll(repoBody).count())
    }

    // ------------------------------------------------------------ D6：改总周数不应让既有 ICS 事件 UID 漂移

    @Test
    fun d6_icsUidStaysStableWhenOnlyTotalWeeksSettingChanges() {
        val course = CourseItem(
            id = "c-uid",
            name = "电路原理",
            teacher = "陈老师",
            dayOfWeek = 1,
            startSection = 1,
            endSection = 2,
            weeks = (1..20).toList()
        )
        val start = LocalDate.of(2026, 8, 31)
        val base20 = buildStableIcsCourseUidBases(listOf(course), start, 20).single()
        val base18 = buildStableIcsCourseUidBases(listOf(course), start, 18).single()
        assertEquals("总周数只影响展开范围，不得改变 UID 语义键", base20, base18)
        // 同一个参数（旧 maxWeek）不同也不得改变语义键。
        assertEquals(buildStableIcsCourseUidBases(listOf(course), start).single(), base20)

        val snapshot20 = AppDataSnapshot(
            courses = listOf(course),
            settings = AppSettings(semesterStartDate = "2026-08-31", totalWeeks = 20)
        )
        val snapshot18 = snapshot20.copy(settings = snapshot20.settings.copy(totalWeeks = 18))
        val ics20 = IcsExporter.buildIcsCalendarContent(snapshot20, now = Instant.EPOCH)
        val ics18 = IcsExporter.buildIcsCalendarContent(snapshot18, now = Instant.EPOCH)
        val uidWeek = Regex("UID:([^\\r\\n]+)-w(\\d+)@haiyu-schedule\\.local")
        val map20 = uidWeek.findAll(ics20).associate { it.groupValues[2].toInt() to it.groupValues[1] }
        val map18 = uidWeek.findAll(ics18).associate { it.groupValues[2].toInt() to it.groupValues[1] }
        assertEquals((1..20).toSet(), map20.keys)
        assertEquals((1..18).toSet(), map18.keys)
        for (week in 1..18) {
            assertEquals("第 $week 周 UID 在总周数 20→18 后必须保持不变", map20[week], map18[week])
        }
    }

    // ------------------------------------------------------------ 可选 P3：清空/退出示例统一学期复位，避免残留示例 label 触发 demo 回退

    @Test
    fun p3_clearAllFromDemoStateResetsDemoTermLabelAndIsIdempotent() {
        val cleared = planClearAllAcademicData(demoSnapshot(), defaultLabel, defaultStart, defaultWeeks)

        assertTrue(cleared.courses.isEmpty())
        assertTrue(cleared.practiceCourses.isEmpty())
        assertTrue(cleared.grades.isEmpty())
        assertTrue(cleared.levelExams.isEmpty())
        assertTrue(cleared.exams.isEmpty())
        assertTrue(cleared.tasks.isEmpty())
        assertTrue(cleared.syncEvents.isEmpty())
        assertTrue(cleared.archivedTimetables.isEmpty())
        assertTrue(cleared.settings.courseWeekMoves.isEmpty())
        assertFalse(cleared.settings.demoDataActive)
        assertFalse(cleared.settings.importedShareBaseline)
        assertEquals("示例态清空后不得残留「…示例课表」标签", defaultLabel, cleared.settings.academicYearLabel)
        assertEquals("示例态清空后开学日复位为默认值", defaultStart, cleared.settings.semesterStartDate)
        assertEquals("示例态清空后总周数复位为默认值", defaultWeeks, cleared.settings.totalWeeks)
        assertFalse(
            "清空后不得再被旧标签兜底判为示例态（否则首次真实同步不记动态/不归档）",
            isDemoScheduleState(cleared.settings)
        )

        // 幂等：清空后已是真实空态，再用不同默认值清空不得改写已复位的学期设置。
        val again = planClearAllAcademicData(cleared, "2099-2100 第一学期", "2099-08-31", 20)
        assertEquals("清空后的真实空态再次清空必须保持原样", cleared, again)
    }

    @Test
    fun p3_clearAllResetsLegacyDemoLabelWithoutFlagWhileRealStateKeepsCustomTermSettings() {
        // 旧版无 demoDataActive 字段的示例快照：靠 `…示例课表` 标签兜底复位，清空后不再触发 demo 回退。
        val legacyDemo = AppDataSnapshot(
            courses = listOf(realCourse("old-demo-c", "高等数学A(上)")),
            tasks = listOf(TodoTaskItem(id = "t-demo", title = "示例作业", isDemo = true)),
            settings = AppSettings(
                academicYearLabel = "湖光校区示例课表",
                semesterStartDate = "2026-08-31",
                totalWeeks = 20,
                demoDataActive = false
            )
        )
        val clearedLegacy = planClearAllAcademicData(legacyDemo, defaultLabel, defaultStart, defaultWeeks)
        assertTrue(clearedLegacy.courses.isEmpty())
        assertTrue(clearedLegacy.tasks.isEmpty())
        assertFalse(clearedLegacy.settings.demoDataActive)
        assertEquals(defaultLabel, clearedLegacy.settings.academicYearLabel)
        assertEquals(defaultStart, clearedLegacy.settings.semesterStartDate)
        assertEquals(defaultWeeks, clearedLegacy.settings.totalWeeks)
        assertFalse(isDemoScheduleState(clearedLegacy.settings))

        // 真实态：只清数据，保留用户自定义的学期标签/开学日/总周数（与旧行为一致，不越界改写设置）。
        val real = AppDataSnapshot(
            courses = listOf(realCourse("real-c", "真实课程")),
            grades = listOf(realGrade("real-g", "真实成绩课程")),
            exams = listOf(realExam("real-e", "真实考试")),
            tasks = listOf(TodoTaskItem(id = "real-t", title = "真实作业")),
            levelExams = listOf(LevelExamItem(id = "lv", examName = "CET-4", score = "520")),
            settings = AppSettings(
                academicYearLabel = "2024-2025 第一学期",
                semesterStartDate = "2024-09-02",
                totalWeeks = 19,
                importedShareBaseline = true
            )
        )
        val clearedReal = planClearAllAcademicData(real, defaultLabel, defaultStart, defaultWeeks)
        assertTrue(clearedReal.courses.isEmpty())
        assertTrue(clearedReal.grades.isEmpty())
        assertTrue(clearedReal.exams.isEmpty())
        assertTrue(clearedReal.tasks.isEmpty())
        assertTrue(clearedReal.levelExams.isEmpty())
        assertFalse(clearedReal.settings.demoDataActive)
        assertFalse(clearedReal.settings.importedShareBaseline)
        assertEquals("真实态清空保留自定义学期标签", "2024-2025 第一学期", clearedReal.settings.academicYearLabel)
        assertEquals("真实态清空保留自定义开学日", "2024-09-02", clearedReal.settings.semesterStartDate)
        assertEquals("真实态清空保留自定义总周数", 19, clearedReal.settings.totalWeeks)
    }

    /** 源码 tripwire（非行为证明）：清空动作与仓库入口同样只调用一次并传入推断默认学期值。 */
    @Test
    fun tripwire_clearAllActionPassesInferredTermDefaultsInSingleRepoCall() {
        val action = readMainFile("java/io/github/rex25415/haiyu/schedule/ui/HaiyuAppActions.kt")
        val start = action.indexOf("fun clearAllAcademicData()")
        assertTrue("HaiyuAppActions.clearAllAcademicData 必须存在", start >= 0)
        val body = action.substring(start).substringBefore("// ---------- 反馈上下文 ----------")
        assertTrue("必须调用 repo.clearAllAcademicData(", body.contains("repo.clearAllAcademicData("))
        assertTrue("必须传入推断默认学期标签", body.contains("defaultLabel = inferDefaultTermLabel(today)"))
        assertTrue("必须传入推断默认开学日", body.contains("defaultStartDate = inferDefaultSemesterMonday(today)"))
        assertTrue("必须传入默认总周数", body.contains("defaultTotalWeeks = 20"))
        assertFalse("不得再额外 updateSettings 二次落盘", body.contains("updateSettings"))
        assertEquals("repo. 调用必须恰好一次", 1, Regex("""\brepo\.\w+\(""").findAll(body).count())

        val repo = readMainFile("java/io/github/rex25415/haiyu/schedule/data/AppRepository.kt")
        val repoStart = repo.indexOf("fun clearAllAcademicData(")
        assertTrue("AppRepository.clearAllAcademicData 必须存在", repoStart >= 0)
        val repoBody = repo.substring(repoStart).substringBefore("\n    /**\n     * 退出示例课表")
        assertTrue(repoBody.contains("planClearAllAcademicData("))
        assertEquals("清空入口只 persist 一次", 1, Regex("""\bpersist\(""").findAll(repoBody).count())
    }

    private fun readMainFile(relative: String): String {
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
}
