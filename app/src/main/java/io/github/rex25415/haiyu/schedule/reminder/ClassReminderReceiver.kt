package io.github.rex25415.haiyu.schedule.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AppStartup
import io.github.rex25415.haiyu.schedule.widget.CountdownWidgetProvider
import io.github.rex25415.haiyu.schedule.widget.WidgetScheduleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime

/**
 * 课程 / 考试 / DDL 提醒与小组件刷新广播接收器。
 *
 * 系统在进程被杀后会于 `onReceive` 主线程直接拉起本接收器；原实现会在主线程同步做
 * `AppRepository` 冷初始化（读盘 + 解码自动快照）、重排 4 组闹钟、刷新 4 个小组件。
 * 现在统一 `goAsync()` 后把动作交给 IO 协程执行，主线程只读出 action 与展示载荷，
 * 并在 `finally` 中保证 `PendingResult.finish()`，异常也不会让接收器崩溃。
 * 冷进程被广播拉起时，先在这里（IO 协程）等待 Application 级启动加载落定（有界 3s）再读仓库；
 * 超时/失败=跳过本次动作并保留旧闹钟/旧小组件，绝不按空或默认快照取消闹钟、发无脱敏通知。
 * 多个广播按到达顺序用 [workMutex] 串行处理，避免并发排闹钟互相覆盖。
 */
class ClassReminderReceiver : BroadcastReceiver() {

    /** 广播携带的展示载荷：在主线程 onReceive 里一次性读出，IO 协程里不再触碰 Intent。 */
    private data class ReminderPayload(
        val courseName: String = "课程提醒",
        val location: String = "",
        val timeText: String = "",
        val teacher: String = "",
        val staggered: Boolean = false,
        val ddlTitle: String = "待办作业",
        val ddlCourse: String = "",
        val ddlDueDate: String = "",
        val examCourse: String = "考试提醒",
        val examTime: String = "",
        val examLocSeat: String = ""
    )

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext
        val payload = extractPayload(intent)
        // goAsync 必须在 onReceive 返回前调用；之后主线程立刻归还给系统。
        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                if (AppStartup.awaitReady(appContext, AppStartup.SYSTEM_ENTRY_WAIT_TIMEOUT_MS) == null) {
                    return@launch
                }
                workMutex.withLock { handleAction(appContext, action, payload) }
            } catch (_: Throwable) {
                // 广播接收器不能因为单个动作失败而崩溃；无论成功/异常都在 finally 里 finish。
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun extractPayload(intent: Intent?): ReminderPayload {
        if (intent == null) return ReminderPayload()
        return ReminderPayload(
            courseName = intent.getStringExtra(ClassReminderScheduler.EXTRA_COURSE_NAME) ?: "课程提醒",
            location = intent.getStringExtra(ClassReminderScheduler.EXTRA_LOCATION) ?: "",
            timeText = intent.getStringExtra(ClassReminderScheduler.EXTRA_TIME_TEXT) ?: "",
            teacher = intent.getStringExtra(ClassReminderScheduler.EXTRA_TEACHER) ?: "",
            staggered = intent.getBooleanExtra(ClassReminderScheduler.EXTRA_STAGGERED, false),
            ddlTitle = intent.getStringExtra(ClassReminderScheduler.EXTRA_DDL_TITLE) ?: "待办作业",
            ddlCourse = intent.getStringExtra(ClassReminderScheduler.EXTRA_DDL_COURSE) ?: "",
            ddlDueDate = intent.getStringExtra(ClassReminderScheduler.EXTRA_DDL_DUE_DATE) ?: "",
            examCourse = intent.getStringExtra(ClassReminderScheduler.EXTRA_EXAM_COURSE) ?: "考试提醒",
            examTime = intent.getStringExtra(ClassReminderScheduler.EXTRA_EXAM_TIME) ?: "",
            examLocSeat = intent.getStringExtra(ClassReminderScheduler.EXTRA_EXAM_LOC_SEAT) ?: ""
        )
    }

    private fun refreshAllDesktopWidgets(context: Context) {
        WidgetScheduleHelper.refreshAllWidgets(context)
    }

    private fun handleAction(context: Context, action: String, payload: ReminderPayload) {
        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_DATE_CHANGED ||
            action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        ) {
            ClassReminderScheduler.rescheduleNextReminder(context)
            refreshAllDesktopWidgets(context)
            return
        }
        if (action == ClassReminderScheduler.ACTION_MIDNIGHT_WIDGET_REFRESH) {
            refreshAllDesktopWidgets(context)
            ClassReminderScheduler.scheduleMidnightWidgetRefresh(context)
            return
        }
        if (action == ACTION_DAILY_BRIEFING) {
            try {
                val snapshot = AppRepository.getInstance(context).state.value
                if (snapshot.settings.dailyBriefingEnabled) {
                    val briefing = buildDailyBriefing(snapshot, LocalDateTime.now())
                    ClassReminderScheduler.showDailyBriefingNotification(context, briefing)
                }
            } catch (_: Exception) {
                // 简报数据异常或通知权限被撤回不应导致广播接收器崩溃。
            } finally {
                // 无论本次是否展示成功都续排下一天，避免单次失败让 07:00 简报永久停摆。
                try {
                    ClassReminderScheduler.rescheduleNextReminder(context)
                } catch (_: Exception) {
                }
            }
            return
        }
        if (action == ClassReminderScheduler.ACTION_CLASS_REMINDER) {
            ClassReminderScheduler.showClassNotification(
                context = context,
                courseName = payload.courseName,
                location = payload.location,
                timeText = payload.timeText,
                teacher = payload.teacher,
                isStaggered = payload.staggered
            )
            ClassReminderScheduler.rescheduleNextReminder(context)
            refreshAllDesktopWidgets(context)
            return
        }
        if (action == ClassReminderScheduler.ACTION_DDL_REMINDER) {
            ClassReminderScheduler.showDdlNotification(
                context = context,
                title = payload.ddlTitle,
                courseName = payload.ddlCourse,
                dueDate = payload.ddlDueDate
            )
            ClassReminderScheduler.rescheduleNextReminder(context)
            CountdownWidgetProvider.refreshAllWidgets(context)
            return
        }
        if (action == ClassReminderScheduler.ACTION_EXAM_REMINDER) {
            ClassReminderScheduler.showExamNotification(
                context = context,
                courseName = payload.examCourse,
                examTime = payload.examTime,
                locSeat = payload.examLocSeat
            )
            ClassReminderScheduler.rescheduleNextReminder(context)
            CountdownWidgetProvider.refreshAllWidgets(context)
        }
    }

    companion object {
        /** 接收器进程级作用域：SupervisorJob 保证单次失败不会取消后续广播处理。 */
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 串行处理重排/刷新，避免短时间内多个广播并发改 AlarmManager 造成互相覆盖。 */
        private val workMutex = Mutex()
    }
}
