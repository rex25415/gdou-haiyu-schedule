package io.github.rex25415.haiyu.schedule.ui

import android.content.Context
import android.webkit.WebStorage
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.CsvExporter
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.ScheduleImageExporter
import io.github.rex25415.haiyu.schedule.data.detectGradeChanges
import io.github.rex25415.haiyu.schedule.data.inferDefaultSemesterMonday
import io.github.rex25415.haiyu.schedule.data.inferDefaultTermLabel
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.GraduationCreditTargets
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.NotificationPermissionAction
import io.github.rex25415.haiyu.schedule.NotificationPermissionOutcome
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.resolveNotificationPermissionDispatch
import io.github.rex25415.haiyu.schedule.sync.AndroidWebViewCookieStore
import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.LegacyPackageDetector
import io.github.rex25415.haiyu.schedule.widget.WidgetScheduleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 批量学业数据操作（含恢复动作）在途时，恢复/撤销入口被单飞闸门拒绝后的统一提示。 */
internal const val BULK_ACADEMIC_OP_BUSY_TOAST = "正在恢复或处理其它批量操作，请稍候再试"

/**
 * 批量学业数据写操作的单飞调度（IR-01）：加载示例 / 清空 / 导入分享码 / 全量备份恢复 / 撤销安全快照 /
 * 数据时光机恢复共用，保证同一时刻只有一个会整体替换或快照覆盖学业数据的重活在途。
 *
 * 语义：
 * 1. 先在调用线程（主线程）CAS 占用 [HaiyuAppActions.bulkAcademicOpInFlight]；已被占用时返回 false，
 *    不取消在途同步、不启动协程（恢复/撤销入口据此 toast [BULK_ACADEMIC_OP_BUSY_TOAST] 并 return；
 *    分享码导入与加载示例/清空保持原有静默返回）。
 * 2. 占位成功后立即 `cancelHostSync()` 取消确认前已在途的同步；占位期间 `beginHostSync()` 会拒绝任何新同步，
 *    避免同步旧结果在恢复 IO 之后到达并覆盖刚恢复的数据。
 * 3. 以 `CoroutineStart.UNDISPATCHED` 在 [scope] 上启动 [block]：即使调用方作用域已处于取消中，
 *    协程体与 finally 也会立即建立，不会留下永久占住闸门的悬挂状态。
 * 4. 正常结束、抛异常、协程被取消都在 finally 中释放闸门；若 launch 本身同步抛出，catch 兜底释放后重抛。
 *
 * @return true 表示本次已占用闸门并启动 [block]；false 表示已有同类操作在途，本次未做任何事。
 */
internal fun launchBulkAcademicOp(
    scope: CoroutineScope,
    cancelHostSync: () -> Unit,
    block: suspend () -> Unit
): Boolean {
    if (!HaiyuAppActions.bulkAcademicOpInFlight.compareAndSet(false, true)) return false
    try {
        cancelHostSync()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } finally {
                HaiyuAppActions.bulkAcademicOpInFlight.set(false)
            }
        }
    } catch (t: Throwable) {
        HaiyuAppActions.bulkAcademicOpInFlight.set(false)
        throw t
    }
    return true
}

/**
 * root 传给四个子屏的「纯动作」回调实现：只做 repo/系统调用、提示与副作用编排，
 * 不直接持有 Compose 状态；需要读状态的一律通过调用时求值的 lambda（如
 * [snapshotProvider]）或由 root 传进来的闭包完成，因此与原先内联 lambda 的
 * 实时读取语义、toast 文案与执行顺序保持一致。
 *
 * 本类由 root 使用 remember 缓存，所有易变状态与回调均经由最新求值 lambda 读取，
 * 避免逐帧重分配同时保持最新闭包语义；所有协程仍运行在 root 的 [scope] 上。
 */
internal class HaiyuAppActions(
    private val context: Context,
    private val clipboard: ClipboardManager,
    private val repo: AppRepository,
    private val nativeEngine: GdouNativeSyncEngine,
    private val scope: CoroutineScope,
    private val showToast: (String) -> Unit,
    private val refreshEffects: () -> Unit,
    private val requestNotificationPermission: (NotificationPermissionAction) -> Unit,
    private val cancelHostSync: () -> Unit,
    private val snapshotProvider: () -> AppDataSnapshot
) {
    // ---------- 课表 / 作业 / 成绩 / 考试 ----------

    /**
     * 把「加载示例 / 清空 / 导入分享码」这类会写安全快照 + 全量自动快照扫描的重活移出主线程：
     * - 主线程只做防重复占位、取消在途同步与协程派发；
     * - repo 调用在 IO 线程完成，回到主线程后再刷新小组件/提醒并提示；
     * - 无论正常结束、异常还是作用域被取消，占位都会在 finally 释放。
     * 闸门与调度细节统一由 [launchBulkAcademicOp] 承担（与 root 的恢复/撤销/分享码导入动作共用同一实现）。
     */
    private fun runBulkAcademicOperation(toastAfterSuccess: () -> String, block: () -> Unit) {
        launchBulkAcademicOp(scope = scope, cancelHostSync = cancelHostSync) {
            withContext(Dispatchers.IO) { block() }
            refreshEffects()
            showToast(toastAfterSuccess())
        }
    }

    fun selectCampus(campus: GdouCampus) {
        repo.updateSettings { it.copy(campus = campus) }
        refreshEffects()
        showToast("已切换至${campus.label}作息规则")
    }

    fun loadScheduleDemoData() {
        runBulkAcademicOperation(
            toastAfterSuccess = { "已加载${snapshotProvider().settings.campus.label}示例课表、作业、成绩与考场" }
        ) {
            repo.loadDemoData()
        }
    }

    fun loadDemoData() {
        runBulkAcademicOperation(toastAfterSuccess = { "已加载示例数据" }) {
            repo.loadDemoData()
        }
    }

    /**
     * 退出示例课表（原子单次 persist）：仓库一次调用同时完成「清示例项、保留示例态期间真实同步的非示例
     * 成绩/考试/DDL、复位学期标签/开学日/总周数」，不再先 clearAllAcademicData 再 updateSettings 两次落盘。
     */
    fun exitDemoData() {
        runBulkAcademicOperation(toastAfterSuccess = { "已退出示例课表，回到欢迎页" }) {
            val today = LocalDate.now()
            repo.exitDemoData(
                defaultLabel = inferDefaultTermLabel(today),
                defaultStartDate = inferDefaultSemesterMonday(today).format(DateTimeFormatter.ISO_LOCAL_DATE),
                defaultTotalWeeks = 20
            )
        }
    }

    fun toggleShowNonCurrentWeek() {
        val next = !snapshotProvider().settings.showNonCurrentWeekCourses
        repo.updateSettings { it.copy(showNonCurrentWeekCourses = next) }
        showToast(if (next) "已显示非本周课程" else "已隐藏非本周课程（仅看本周）")
    }

    fun toggleCompactBanner() {
        val next = !snapshotProvider().settings.compactScheduleBanner
        repo.updateSettings { it.copy(compactScheduleBanner = next) }
        showToast(if (next) "已收起为极简预告条，课表视野更开阔" else "已展开完整下节看板")
    }

    fun saveCourse(course: CourseItem) {
        repo.upsertCourse(course)
        refreshEffects()
        showToast("已保存课程：${course.name}")
    }

    fun deleteCourse(courseId: String) {
        repo.deleteCourse(courseId)
        refreshEffects()
        showToast("已删除该课程")
    }

    fun rescheduleSingleWeek(
        courseId: String,
        weekNumber: Int,
        newDay: Int,
        newStartSection: Int,
        newEndSection: Int,
        newLocation: String
    ) {
        val ok = repo.rescheduleSingleWeek(courseId, weekNumber, newDay, newStartSection, newEndSection, newLocation)
        if (ok) {
            refreshEffects()
            showToast("已仅调整第 $weekNumber 周上课安排，其他周次不受影响")
        } else {
            showToast("调整失败，请检查该课程周次")
        }
    }

    fun togglePinConflictCourse(target: CourseItem, peers: List<CourseItem>) {
        val pinned = repo.togglePinConflictCourse(target, peers)
        refreshEffects()
        showToast(if (pinned) "已置顶显示「${target.name}」" else "已取消置顶「${target.name}」")
    }

    fun updateCourseNote(courseId: String, note: String) {
        repo.updateCourseNote(courseId, note)
        showToast(if (note.isBlank()) "已清空本课笔记" else "已保存课堂笔记")
    }

    fun updateCourseAttendance(courseId: String, absenceDelta: Int, bonusDelta: Int) {
        repo.updateCourseAttendance(courseId, absenceDelta, bonusDelta)
    }

    fun addScheduleTask(task: TodoTaskItem) {
        repo.upsertTask(task)
        refreshEffects()
        showToast("已记入作业 DDL：${task.title}")
    }

    fun addAcademicTask(task: TodoTaskItem) {
        repo.upsertTask(task)
        refreshEffects()
        showToast("已保存作业 DDL：${task.title}")
    }

    fun toggleTaskDone(taskId: String) {
        repo.toggleTaskDone(taskId)
        refreshEffects()
    }

    fun deleteTask(taskId: String) {
        repo.deleteTask(taskId)
        refreshEffects()
        showToast("已删除该作业任务")
    }

    fun clearCompletedTasks() {
        val removed = repo.clearCompletedTasks()
        refreshEffects()
        if (removed > 0) showToast("已清理 $removed 条已完成作业")
    }

    fun addGrade(g: GradeItem) {
        repo.upsertGrade(g)
        showToast("已加入模拟成绩：${g.courseName}")
    }

    fun updateGrade(g: GradeItem) {
        repo.upsertGrade(g)
        showToast("已保存「${g.courseName}」分项成绩明细")
    }

    fun updateCreditTargets(targets: GraduationCreditTargets) {
        repo.updateSettings { it.copy(creditTargets = targets) }
        showToast("已保存毕业目标学分要求")
    }

    fun deleteGrade(gradeId: String) {
        repo.deleteGrade(gradeId)
        showToast("已移除该记录")
    }

    fun addExam(exam: ExamItem) {
        repo.upsertExam(exam)
        refreshEffects()
        showToast("已保存考试安排：${exam.courseName}")
    }

    fun deleteExam(examId: String) {
        repo.deleteExam(examId)
        refreshEffects()
        showToast("已删除该项")
    }

    fun toggleExamPin(examId: String) {
        val pinned = repo.toggleExamPin(examId)
        refreshEffects()
        showToast(if (pinned) "已置顶，将优先显示在桌面倒计时组件首行" else "已取消置顶")
    }

    fun applyHolidayShift(
        sourceWeek: Int,
        sourceDay: Int,
        targetWeek: Int,
        targetDay: Int,
        moveInsteadOfCopy: Boolean
    ) {
        val count = repo.applyHolidayShift(sourceWeek, sourceDay, targetWeek, targetDay, moveInsteadOfCopy)
        refreshEffects()
        if (count > 0) {
            showToast("调休成功：已同步调整 $count 节课程")
        } else {
            showToast("源日期当天没有排课，未执行调休")
        }
    }

    fun dismissScheduleTips() {
        repo.updateSettings { it.copy(dismissedScheduleTips = true) }
    }

    fun savePartnerProfile(name: String, code: String) {
        repo.updateSettings { it.copy(savedPartnerName = name, savedPartnerCode = code) }
    }

    // ---------- 教务同步回调（SyncPortal / 网页抓取） ----------

    fun updateSyncChannelPrefs(preferOffCampus: Boolean, preferDesktopUa: Boolean, preferLegacyWfw: Boolean) {
        repo.updateSettings {
            it.copy(
                preferOffCampusChannel = preferOffCampus,
                preferDesktopUa = preferDesktopUa,
                preferLegacyWfw = preferLegacyWfw
            )
        }
    }

    fun toggleFavoriteBuilding(campus: GdouCampus, building: String) {
        val added = repo.toggleFavoriteBuilding(campus, building)
        showToast(if (added) "已置顶常去教学楼「$building」" else "已取消置顶「$building」")
    }

    fun toggleFavoriteClassroom(campus: GdouCampus, building: String, room: String, seats: String, type: String) {
        val added = repo.toggleFavoriteClassroom(campus, building, room, seats, type)
        showToast(if (added) "已收藏自习教室「$room」" else "已取消收藏「$room」")
    }

    fun replaceSyncedCourses(
        courses: List<CourseItem>,
        semesterStartDate: String?,
        totalWeeks: Int?,
        academicYearLabel: String?,
        yearCode: String?,
        semesterCode: String?,
        detectedCampusId: String?,
        practiceCourses: List<PracticeCourseItem>
    ): GdouCampus? {
        val detected = repo.replaceSyncedCourses(
            courses = courses,
            semesterStartDate = semesterStartDate,
            totalWeeks = totalWeeks,
            academicYearLabel = academicYearLabel,
            yearCode = yearCode,
            semesterCode = semesterCode,
            detectedCampusId = detectedCampusId,
            practiceCourses = practiceCourses
        )
        refreshEffects()
        return detected
    }

    /**
     * 应用同步回来的成绩，并返回本次同步的「新增 / 更正」摘要行（无变化或首次同步该学期时为 null）。
     * 摘要在写入前基于当前 [AppRepository.state] 的旧成绩计算，写入本身仍走原来的合并逻辑。
     * [levelExamsAuthoritative] 仅在原生引擎确认等级考已完整拉取完成时为 true（O1）：
     * 此时空等级考列表表示「确认无等级考」会清空旧值；默认 false 保留旧等级考。
     */
    fun replaceSyncedGrades(
        grades: List<GradeItem>,
        levelExams: List<LevelExamItem>,
        levelExamsAuthoritative: Boolean = false
    ): String? {
        val previous = repo.state.value.grades
        val digest = detectGradeChanges(previous, grades).summaryLine()
        repo.replaceSyncedGrades(grades, levelExams, levelExamsAuthoritative)
        return digest
    }

    fun replaceSyncedExams(exams: List<ExamItem>) {
        repo.replaceSyncedExams(exams)
        refreshEffects()
    }

    // ---------- 复制 / 分享 / 导出 ----------

    private fun copyToClipboard(text: String) {
        clipboard.setText(AnnotatedString(text))
    }

    fun copyShareCode(code: String) {
        copyToClipboard(code)
        showToast("已复制课表分享码，直接粘贴发给同班同学即可")
    }

    fun copyCourseInfo(summary: String) {
        copyToClipboard(summary)
        showToast("已复制课程上课时间与教室，可直接发给同学")
    }

    fun copyWeekScheduleText(weekNumber: Int) {
        val snap = snapshotProvider()
        val text = GdouTimeRules.formatWeekScheduleAsText(
            courses = snap.courses,
            weekNumber = weekNumber,
            campus = snap.settings.campus,
            termLabel = snap.settings.academicYearLabel,
            pinnedKeys = snap.settings.pinnedConflictKeys.toSet()
        )
        copyToClipboard(text)
        showToast("已复制第 $weekNumber 周课表文本，可直接发微信/QQ")
    }

    fun copyExamsText() {
        val snap = snapshotProvider()
        val text = GdouTimeRules.formatExamsAsText(snap.exams, snap.settings.academicYearLabel)
        copyToClipboard(text)
        showToast("已复制全部考试清单，可直接发微信/QQ")
    }

    fun exportScheduleImage(weekNumber: Int) {
        val snap = snapshotProvider()
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ScheduleImageExporter.exportWeekScheduleImageAndShare(context, snap, weekNumber)
                }
                when {
                    !res.ok -> showToast("当前没有课程可生成图片，请先同步课表")
                    res.savedToGallery -> showToast("高清课表图已保存至手机相册（Pictures/海屿空间）")
                    else -> showToast("已生成第 $weekNumber 周高清课表图")
                }
            } catch (e: Exception) {
                showToast("生成课表图失败：${e.message}")
            }
        }
    }

    fun exportCurrentWeekImage() {
        val snap = snapshotProvider()
        val curWeek = GdouTimeRules.calculateCurrentWeek(
            snap.settings.semesterStartDate,
            snap.settings.totalWeeks
        )
        exportScheduleImage(curWeek)
    }

    fun exportIcsAsync() {
        val snap = snapshotProvider()
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    IcsExporter.exportToIcsAndShare(context, snap)
                }
                if (!ok) showToast("当前没有可导出的课程、考试或 DDL")
            } catch (e: Exception) {
                showToast("导出日历失败：${e.message}")
            }
        }
    }

    /** 异步导出课表 CSV（K-02：避免在主线程同步写盘与调起 FileProvider）。 */
    fun exportTimetableCsvAsync() {
        val snap = snapshotProvider()
        val appCtx = context.applicationContext
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    CsvExporter.exportTimetableCsvAndShare(appCtx, snap)
                }
                showToast(
                    if (ok) "已生成课表 CSV，请选择保存或发送" else "导出课表 CSV 失败，请稍后重试"
                )
            } catch (e: Exception) {
                showToast("导出课表 CSV 失败：${e.message}")
            }
        }
    }

    /** 异步导出成绩 CSV（K-02：避免在主线程同步写盘与调起 FileProvider）。 */
    fun exportGradesCsvAsync() {
        val snap = snapshotProvider()
        val appCtx = context.applicationContext
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    CsvExporter.exportGradesCsvAndShare(appCtx, snap)
                }
                showToast(
                    if (ok) "已生成成绩 CSV，请选择保存或发送（含我的备注）" else "导出成绩 CSV 失败，请稍后重试"
                )
            } catch (e: Exception) {
                showToast("导出成绩 CSV 失败：${e.message}")
            }
        }
    }

    fun exportFullBackupAsync() {
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    repo.exportFullBackupAndShare(context)
                }
                if (ok) showToast("已生成全量备份文件，可保存本地或发给自己换机还原")
            } catch (e: Exception) {
                showToast("导出备份失败：${e.message}")
            }
        }
    }

    fun copyShareAppText() {
        copyToClipboard(AppUpdateManager.buildAppShareText())
        showToast("已复制推荐文案与下载页链接，直接粘贴发给同学即可")
    }

    fun copyDownloadPageLink() {
        copyToClipboard(AppUpdateManager.DOWNLOAD_PAGE_URL)
        showToast("已复制中文多线下载主页链接（免翻 GitHub）")
    }

    fun copyDirectApkLink(url: String) {
        copyToClipboard(url)
        showToast("已复制国内加速安装包直链")
    }

    fun systemShareApp() {
        val shareText = AppUpdateManager.buildAppShareText()
        if (!AppUpdateManager.sharePlainText(context, "分享海屿空间给同学", shareText)) {
            copyToClipboard(shareText)
            showToast("已复制推荐文案与下载链接，可直接粘贴发送")
        }
    }

    fun shareInstalledApkOrToast() {
        val ok = AppUpdateManager.shareInstalledApk(
            context = context,
            versionName = BuildConfig.VERSION_NAME
        )
        if (!ok) {
            showToast("未能调起文件分享，可改用「发下载页链接」或复制直链")
        }
    }

    // ---------- 设置页：提醒 / 通知 / 更新 / 旧版 / 会话 ----------

    fun dispatchNotificationPermissionOutcome(outcome: NotificationPermissionOutcome) {
        val decision = resolveNotificationPermissionDispatch(outcome.action, outcome.granted)
        decision.updateReminderEnabled?.let { enabled ->
            repo.updateSettings { it.copy(reminderEnabled = enabled) }
        }
        decision.updateDailyBriefingEnabled?.let { enabled ->
            repo.updateSettings { it.copy(dailyBriefingEnabled = enabled) }
        }
        if (decision.rescheduleReminders) {
            ClassReminderScheduler.rescheduleNextReminder(context)
        }
        if (decision.refreshEffects) {
            refreshEffects()
        }
        if (decision.sendTestNotification) {
            ClassReminderScheduler.sendTestNotification(context)
        }
        showToast(decision.toastMessage)
    }

    fun setReminderEnabled(enabled: Boolean) {
        if (!enabled) {
            repo.updateSettings { it.copy(reminderEnabled = false) }
            ClassReminderScheduler.rescheduleNextReminder(context)
            showToast("已关闭提醒")
        } else {
            requestNotificationPermission(NotificationPermissionAction.ENABLE_REMINDER)
        }
    }

    fun setDailyBriefingEnabled(enabled: Boolean) {
        if (!enabled) {
            repo.updateSettings { it.copy(dailyBriefingEnabled = false) }
            refreshEffects()
            showToast("已关闭每日课程简报")
        } else {
            requestNotificationPermission(NotificationPermissionAction.ENABLE_DAILY_BRIEFING)
        }
    }

    fun sendTestNotification() {
        // Android 13+ 先在系统弹窗拿到通知权限，再由可恢复动作派发通知；不能先发后授权导致静默丢失
        requestNotificationPermission(NotificationPermissionAction.SEND_TEST)
    }

    fun refreshWidgetsNow() {
        WidgetScheduleHelper.refreshAllWidgets(context)
        ClassReminderScheduler.scheduleMidnightWidgetRefresh(context)
        showToast("已立即刷新全部 4 款海屿桌面小组件")
    }

    fun launchLegacyAppOrToast() {
        if (!LegacyPackageDetector.launchLegacyApp(context)) {
            showToast("无法打开旧版应用，请从桌面手动打开复制分享码")
        }
    }

    fun openLegacyUninstallOrToast() {
        if (!LegacyPackageDetector.openLegacyAppUninstallSettings(context)) {
            showToast("请前往系统设置 → 应用管理卸载旧版「海屿课表」")
        }
    }

    fun openGitHubRepoOrToast() {
        if (!AppUpdateManager.openUrlInBrowser(context, AppUpdateManager.REPO_WEB_URL)) {
            showToast("未检测到可用浏览器，仓库地址：${AppUpdateManager.REPO_WEB_URL}")
        }
    }

    fun ignoreUpdateVersion(version: String) {
        repo.updateSettings { it.copy(ignoredUpdateVersion = version) }
        showToast("已忽略 v$version 的自动更新提醒（随时可在「设置 → 外观、备份与关于 → 应用更新」手动检查升级）")
    }

    fun clearJwBrowserSession() {
        clearJwBrowserSessionAsync()
    }

    /**
     * 清除教务会话并异步等待 Chromium CookieStore 落盘清空（K-06 / N5）。
     * 注：因 sync/ 不在本波白名单，先调引擎同步 clearAllCookiesAndCache() 推进 epoch 与清空缓存，
     * 再通过共享底层 CookieManager 的 AndroidWebViewCookieStore().clearAllAndAwait() 等待清理完成。
     */
    fun clearJwBrowserSessionAsync(onCleared: () -> Unit = {}) {
        nativeEngine.clearAllCookiesAndCache()
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Throwable) {
        }
        repo.updateSettings { it.copy(preferLegacyWfw = false) }
        scope.launch {
            withContext(Dispatchers.IO) {
                AndroidWebViewCookieStore().clearAllAndAwait()
            }
            onCleared()
        }
    }

    /**
     * 清空本地学术数据：示例态（含旧版 `…示例课表` 标签）清空时与退出示例共用同一套学期复位默认值，
     * 避免残留示例 label 让之后首次真实同步被旧标签兜底误判为示例；真实态由仓库保留原有学期设置。
     */
    fun clearAllAcademicData() {
        runBulkAcademicOperation(toastAfterSuccess = { "已清空所有本地课表、作业、成绩与考场" }) {
            val today = LocalDate.now()
            repo.clearAllAcademicData(
                defaultLabel = inferDefaultTermLabel(today),
                defaultStartDate = inferDefaultSemesterMonday(today).format(DateTimeFormatter.ISO_LOCAL_DATE),
                defaultTotalWeeks = 20
            )
        }
    }

    // ---------- 反馈上下文 ----------

    fun feedbackContext(base: String?): String? = feedbackContextWithCrash(context, base)

    fun settingsFeedbackContext(): String? = feedbackContextWithCrash(
        context,
        listOfNotNull(
            nativeEngine.formatLastDiagnosticBrief(),
            nativeEngine.formatLastPerfProfileBrief()
        ).joinToString("\n")
    )

    companion object {
        /**
         * 批量学业数据操作（加载示例 / 清空 / 导入分享码 / 全量备份恢复 / 撤销安全快照 / 时光机恢复）的单飞标记：
         * 这些操作会同步写安全快照并触发全量自动快照扫描、或整体替换本地学业数据，重入/并发执行既卡主线程又互相覆盖，
         * 因此同一时刻只允许一个在途。进程内共享，跨 HaiyuAppActions 重组实例生效；
         * `beginHostSync()` 在标记为 true 期间拒绝启动任何新教务同步（IR-01）。
         */
        internal val bulkAcademicOpInFlight = AtomicBoolean(false)
    }
}
