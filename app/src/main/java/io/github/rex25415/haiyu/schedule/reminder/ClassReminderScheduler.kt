package io.github.rex25415.haiyu.schedule.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.rex25415.haiyu.schedule.MainActivity
import io.github.rex25415.haiyu.schedule.R
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AppStartup
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.ui.AppShortcut
import io.github.rex25415.haiyu.schedule.widget.WidgetScheduleHelper
import io.github.rex25415.haiyu.schedule.widget.nextWidgetRefreshAt
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 通知隔离命名空间（D3）：Android 通知唯一键是包内 `(tag, id)`，channel 不参与去重。
 * 四类提醒各用独立 tag，再配合各自的 id 规则：跨类永不互相覆盖（含每日简报固定 ID 7007），
 * 同类仍保留“毫秒哈希派生 id”的原语义（不同毫秒 = 多条并存；同一毫秒 = 合并/更新同一条）。
 */
internal const val REMINDER_NOTIFICATION_TAG_CLASS = "haiyu.course"
internal const val REMINDER_NOTIFICATION_TAG_DDL = "haiyu.ddl"
internal const val REMINDER_NOTIFICATION_TAG_EXAM = "haiyu.exam"
internal const val REMINDER_NOTIFICATION_TAG_DAILY_BRIEFING = "haiyu.briefing"

/** 课程提醒通知 id（原公式保留）：0..99999，由触发毫秒取模派生。 */
internal fun classReminderNotificationId(nowMs: Long): Int = (nowMs % 100000L).toInt()

/** 作业 DDL 提醒通知 id（原公式保留）：10000..99999，由触发毫秒取模派生。 */
internal fun ddlReminderNotificationId(nowMs: Long): Int = ((nowMs % 90000L) + 10000L).toInt()

/** 考试提醒通知 id（原公式保留）：20000..99999，由触发毫秒取模派生。 */
internal fun examReminderNotificationId(nowMs: Long): Int = ((nowMs % 80000L) + 20000L).toInt()

object ClassReminderScheduler {

    const val CHANNEL_ID = "haiyu_class_reminders"
    const val ACTION_CLASS_REMINDER = "io.github.rex25415.haiyu.schedule.ACTION_CLASS_REMINDER"
    const val ACTION_DDL_REMINDER = "io.github.rex25415.haiyu.schedule.ACTION_DDL_REMINDER"
    const val ACTION_EXAM_REMINDER = "io.github.rex25415.haiyu.schedule.ACTION_EXAM_REMINDER"
    const val ACTION_MIDNIGHT_WIDGET_REFRESH = "io.github.rex25415.haiyu.schedule.ACTION_MIDNIGHT_WIDGET_REFRESH"

    const val EXTRA_COURSE_NAME = "course_name"
    const val EXTRA_LOCATION = "location"
    const val EXTRA_TIME_TEXT = "time_text"
    const val EXTRA_TEACHER = "teacher"
    const val EXTRA_STAGGERED = "staggered"

    const val EXTRA_DDL_TITLE = "ddl_title"
    const val EXTRA_DDL_COURSE = "ddl_course"
    const val EXTRA_DDL_DUE_DATE = "ddl_due_date"

    const val EXTRA_EXAM_COURSE = "exam_course"
    const val EXTRA_EXAM_TIME = "exam_time"
    const val EXTRA_EXAM_LOC_SEAT = "exam_loc_seat"

    private const val REQUEST_CODE_NEXT = 202601
    private const val REQUEST_CODE_DDL = 202602
    private const val REQUEST_CODE_EXAM = 202603
    private const val REQUEST_CODE_MIDNIGHT_WIDGET = 202604
    private const val REQUEST_CODE_DAILY_BRIEFING = 202605
    private const val REQUEST_CODE_DAILY_BRIEFING_CONTENT = 3

    fun canScheduleExactAlarms(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun openExactAlarmPermissionSettings(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "上课、考试与作业 DDL 提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "海屿空间按广海三校区精准错峰作息发送上课提醒、考前 1 小时提醒与临近作业 DDL 通知"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
        ensureDailyBriefingChannel(context)
    }

    /**
     * 每日简报独立频道：默认优先级，避免与高优先级的上课提醒混在一起造成打扰。
     */
    fun ensureDailyBriefingChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            DAILY_BRIEFING_CHANNEL_ID,
            "每日课程简报",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "每天按设定时间推送今日课程、考试与作业 DDL 摘要（需手动开启，默认关闭，可在设置中调整时间）"
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    fun rescheduleNextReminder(context: Context) {
        ensureChannel(context)
        val repo = AppRepository.getInstance(context)
        val snapshot = repo.state.value
        val settings = snapshot.settings
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        cancelExisting(context, am)
        cancelExistingDdl(context, am)
        cancelExistingExam(context, am)
        // 已关闭（或示例态）的内容提醒/简报：已入队的冷启动超时重投一并取消，避免关开关后旧重投仍弹；
        // 仍开启项的对应重投保留，保证冷启动重试在开启时有效。
        cancelStaleBootRetries(context, am, settings)
        // 示例态不排任何真实提醒/简报：仅取消已入队的旧闹钟（不修改用户的开关原值），
        // 退出示例、同步/导入真实数据或恢复非示例快照后 demoDataActive=false 时自动恢复。
        if (shouldScheduleDailyBriefing(settings.demoDataActive, settings.dailyBriefingEnabled)) {
            scheduleDailyBriefingInternal(context, am, settings)
        } else {
            cancelDailyBriefing(context, am)
        }
        scheduleMidnightWidgetRefreshInternal(context, am, snapshot)
        if (!shouldScheduleRealWorldReminders(settings.demoDataActive, settings.reminderEnabled)) return

        scheduleNextClassInternal(context, am, snapshot)
        scheduleNextDdlInternal(context, am, snapshot)
        scheduleNextExamInternal(context, am, snapshot)
    }

    /**
     * 只要桌面添加了任意海屿小组件，安排一次零耗电的「下一次课程状态切换（上课/下课）或次日 00:05」刷新，
     * 确保每节课下课瞬间自动切下一节、当天最后一节下课即刻切「明日早课预告」、跨零点自动更新倒计时！
     */
    fun scheduleMidnightWidgetRefresh(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val snapshot = try {
            AppRepository.getInstance(context).state.value
        } catch (_: Exception) {
            // 仓库快照读取异常时退回纯函数的空快照（即次日 00:05），不漏掉兜底刷新。
            AppDataSnapshot()
        }
        scheduleMidnightWidgetRefreshInternal(context, am, snapshot)
    }

    private fun scheduleMidnightWidgetRefreshInternal(
        context: Context,
        am: AlarmManager,
        snapshot: AppDataSnapshot
    ) {
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_MIDNIGHT_WIDGET_REFRESH
        }
        val hasWidget = WidgetScheduleHelper.hasAnyWidget(context)
        if (!hasWidget) {
            val existing = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE_MIDNIGHT_WIDGET,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (existing != null) am.cancel(existing)
            return
        }
        val now = LocalDateTime.now()
        // 下一次刷新时刻（今日课程上下课 + 今日真实考试开考/结束 + 次日 00:05 兜底）全部由纯函数计算。
        val nextTransition = try {
            nextWidgetRefreshAt(snapshot, now)
        } catch (_: Exception) {
            nextWidgetRefreshAt(AppDataSnapshot(), now)
        }

        val triggerMillis = nextTransition.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_MIDNIGHT_WIDGET,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC, triggerMillis, pi)
        } catch (_: Exception) {
        }
    }

    private fun scheduleNextClassInternal(
        context: Context,
        am: AlarmManager,
        snapshot: AppDataSnapshot
    ) {
        val settings = snapshot.settings
        if (snapshot.courses.isEmpty()) return

        // 扫完整个学期（含长于旧 14 天窗口的无课区间），避免“下一节超出窗口就停排”的断链。
        val batch = planNextClassReminder(
            courses = snapshot.courses,
            semesterStartDate = settings.semesterStartDate,
            totalWeeks = settings.totalWeeks,
            campus = settings.campus,
            reminderMinutesBefore = settings.reminderMinutesBefore,
            now = LocalDateTime.now(),
            pinnedKeys = settings.pinnedConflictKeys.toSet()
        ) ?: return

        val first = batch.courses.firstOrNull() ?: return
        val multiple = batch.courses.size > 1
        val bestTitle = if (multiple) {
            "${first.course.name}（另有${batch.courses.size - 1}门重课）"
        } else {
            first.course.name
        }
        val bestLoc = if (multiple) {
            batch.courses.joinToString(" / ") { "${it.course.name}@${it.course.location.ifBlank { "地点待定" }}" }
        } else {
            first.course.location.ifBlank { "地点待定" }
        }
        val bestTimeText = "${first.time.startTime}-${first.time.endTime}"
        val bestTeacher = first.course.teacher
        val bestStaggered = batch.courses.any { it.time.isSpecialStaggered }
        val triggerMillis = batch.triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_CLASS_REMINDER
            putExtra(EXTRA_COURSE_NAME, bestTitle)
            putExtra(EXTRA_LOCATION, bestLoc)
            putExtra(EXTRA_TIME_TEXT, bestTimeText)
            putExtra(EXTRA_TEACHER, bestTeacher)
            putExtra(EXTRA_STAGGERED, bestStaggered)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_NEXT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarmCompat(am, triggerMillis, pi)
    }

    private fun scheduleNextDdlInternal(
        context: Context,
        am: AlarmManager,
        snapshot: AppDataSnapshot
    ) {
        if (snapshot.tasks.isEmpty()) return
        // 同一触发时刻的所有 DDL 一起提醒，避免同天截止的多份作业只提第一条
        val batch = planNextDdlReminder(snapshot.tasks, LocalDateTime.now()) ?: return
        val first = batch.tasks.first()
        val displayTitle = if (batch.tasks.size == 1) {
            first.title
        } else {
            "${first.title} 等 ${batch.tasks.size} 项"
        }
        val triggerMillis = batch.triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_DDL_REMINDER
            putExtra(EXTRA_DDL_TITLE, displayTitle)
            putExtra(EXTRA_DDL_COURSE, first.courseName)
            putExtra(EXTRA_DDL_DUE_DATE, first.dueDate)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_DDL,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarmCompat(am, triggerMillis, pi)
    }

    private fun scheduleNextExamInternal(
        context: Context,
        am: AlarmManager,
        snapshot: AppDataSnapshot
    ) {
        if (snapshot.exams.isEmpty()) return
        // 同一开考时刻的多场考试合并为一条；倒数日（放假/纪念日）不套用考试提醒
        val batch = planNextExamReminder(snapshot.exams, LocalDateTime.now()) ?: return
        val first = batch.exams.first()
        val displayCourse = if (batch.exams.size == 1) {
            first.courseName
        } else {
            "${first.courseName} 等 ${batch.exams.size} 场"
        }
        val bestLocSeat = buildString {
            append(first.location.ifBlank { "考场待定" })
            if (first.seatNumber.isNotBlank()) append(" · ${first.seatNumber}号座")
        }
        val triggerMillis = batch.triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_EXAM_REMINDER
            putExtra(EXTRA_EXAM_COURSE, displayCourse)
            putExtra(EXTRA_EXAM_TIME, first.examTimeRaw)
            putExtra(EXTRA_EXAM_LOC_SEAT, bestLocSeat)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_EXAM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarmCompat(am, triggerMillis, pi)
    }

    private fun scheduleDailyBriefingInternal(
        context: Context,
        am: AlarmManager,
        settings: AppSettings
    ) {
        val triggerMillis = nextDailyBriefingTriggerMsForMinuteOfDay(
            nowMs = System.currentTimeMillis(),
            zoneId = ZoneId.systemDefault(),
            minuteOfDay = settings.dailyBriefingMinuteOfDay
        )
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_DAILY_BRIEFING
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_DAILY_BRIEFING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarmCompat(am, triggerMillis, pi)
    }

    private fun cancelDailyBriefing(context: Context, am: AlarmManager) {
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_DAILY_BRIEFING
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_DAILY_BRIEFING,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
    }

    private fun scheduleAlarmCompat(am: AlarmManager, triggerMillis: Long, pi: PendingIntent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
        }
    }

    private fun cancelExisting(context: Context, am: AlarmManager) {
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_CLASS_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_NEXT,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
    }

    private fun cancelExistingDdl(context: Context, am: AlarmManager) {
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_DDL_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_DDL,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
    }

    private fun cancelExistingExam(context: Context, am: AlarmManager) {
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_EXAM_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_EXAM,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
    }

    /**
     * 取消已入队但当前门控不允许投递的冷启动超时重投 PendingIntent（与接收器重投时同形：同 action、同
     * component、同 requestCode，extras 不参与 PendingIntent 匹配）；仍开启项的重投保留。
     */
    private fun cancelStaleBootRetries(context: Context, am: AlarmManager, settings: AppSettings) {
        val stale = BootRetryPolicy.bootRetriesToCancel(
            demoDataActive = settings.demoDataActive,
            reminderEnabled = settings.reminderEnabled,
            dailyBriefingEnabled = settings.dailyBriefingEnabled
        )
        for ((action, requestCode) in stale) {
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, ClassReminderReceiver::class.java).apply { this.action = action },
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) am.cancel(pi)
        }
    }

    fun sendTestNotification(context: Context) {
        ensureChannel(context)
        val campus = AppRepository.getInstance(context).state.value.settings.campus
        val sampleLoc = when (campus) {
            io.github.rex25415.haiyu.schedule.model.GdouCampus.HUGUANG -> "广学楼 302（湖光错峰）"
            io.github.rex25415.haiyu.schedule.model.GdouCampus.HAIBIN -> "实验楼 301（海滨错峰）"
            io.github.rex25415.haiyu.schedule.model.GdouCampus.YANGJIANG -> "厚德楼 201（阳江错峰）"
        }
        val sampleTime = if (campus == io.github.rex25415.haiyu.schedule.model.GdouCampus.YANGJIANG) "10:10-11:40" else "10:05-11:35"
        showClassNotification(
            context = context,
            courseName = "海屿空间 · 提醒测试成功",
            location = sampleLoc,
            timeText = sampleTime,
            teacher = "广海全校区学业与课表空间",
            isStaggered = true
        )
    }

    internal fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun safeNotify(
        context: Context,
        tag: String,
        id: Int,
        notification: Notification
    ) {
        if (!canPostNotifications(context)) return
        try {
            NotificationManagerCompat.from(context).notify(tag, id, notification)
        } catch (_: SecurityException) {
            // 权限在检查与发送之间被撤回时保持安全，不中断调用方或广播接收器的续排逻辑。
        }
    }

    internal fun buildNotificationOpenIntent(context: Context, shortcut: AppShortcut): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AppShortcut.EXTRA_KEY, shortcut.intentKey)
        }

    fun showClassNotification(
        context: Context,
        courseName: String,
        location: String,
        timeText: String,
        teacher: String,
        isStaggered: Boolean
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return
        val openIntent = buildNotificationOpenIntent(context, AppShortcut.OPEN_TODAY_SCHEDULE)
        val contentPi = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val badge = if (isStaggered) "【错峰】" else ""
        val teacherPart = if (teacher.isNotBlank()) " · $teacher" else ""
        val body = "$badge$timeText · $location$teacherPart"
        val lockScreenPrivacy = isLockScreenPrivacyEnabled(context)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_haiyu)
            .setContentTitle("即将上课：$courseName")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .apply {
                if (lockScreenPrivacy) {
                    setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    setPublicVersion(
                        buildLockScreenPublicNotification(
                            context = context,
                            channelId = CHANNEL_ID,
                            kind = ReminderNotificationKind.CLASS,
                            contentIntent = contentPi,
                            priority = NotificationCompat.PRIORITY_HIGH
                        )
                    )
                }
            }
            .build()

        safeNotify(
            context,
            REMINDER_NOTIFICATION_TAG_CLASS,
            classReminderNotificationId(System.currentTimeMillis()),
            notification
        )
    }

    fun showDdlNotification(
        context: Context,
        title: String,
        courseName: String,
        dueDate: String
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return
        val openIntent = buildNotificationOpenIntent(context, AppShortcut.OPEN_DDL_LIST)
        val contentPi = PendingIntent.getActivity(
            context,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val body = buildString {
            if (courseName.isNotBlank()) append("[$courseName] ")
            append("截止日期：$dueDate，记得按时提交！")
        }
        val lockScreenPrivacy = isLockScreenPrivacyEnabled(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_haiyu)
            .setContentTitle("作业 DDL 临近：$title")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .apply {
                if (lockScreenPrivacy) {
                    setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    setPublicVersion(
                        buildLockScreenPublicNotification(
                            context = context,
                            channelId = CHANNEL_ID,
                            kind = ReminderNotificationKind.DDL,
                            contentIntent = contentPi,
                            priority = NotificationCompat.PRIORITY_HIGH
                        )
                    )
                }
            }
            .build()

        safeNotify(
            context,
            REMINDER_NOTIFICATION_TAG_DDL,
            ddlReminderNotificationId(System.currentTimeMillis()),
            notification
        )
    }

    fun showExamNotification(
        context: Context,
        courseName: String,
        examTime: String,
        locSeat: String
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return
        val openIntent = buildNotificationOpenIntent(context, AppShortcut.OPEN_EXAMS)
        val contentPi = PendingIntent.getActivity(
            context,
            2,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val body = "$examTime · $locSeat（请提前带好校园卡/身份证与文具）"
        val lockScreenPrivacy = isLockScreenPrivacyEnabled(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_haiyu)
            .setContentTitle("即将开考：$courseName")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .apply {
                if (lockScreenPrivacy) {
                    setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    setPublicVersion(
                        buildLockScreenPublicNotification(
                            context = context,
                            channelId = CHANNEL_ID,
                            kind = ReminderNotificationKind.EXAM,
                            contentIntent = contentPi,
                            priority = NotificationCompat.PRIORITY_HIGH
                        )
                    )
                }
            }
            .build()

        safeNotify(
            context,
            REMINDER_NOTIFICATION_TAG_EXAM,
            examReminderNotificationId(System.currentTimeMillis()),
            notification
        )
    }

    /**
     * 展示每日简报（发送时间由设置里的 dailyBriefingMinuteOfDay 决定）；
     * 权限被撤回时静默跳过而不是让广播接收器崩溃。
     */
    fun showDailyBriefingNotification(context: Context, briefing: DailyBriefing) {
        ensureDailyBriefingChannel(context)
        if (!canPostNotifications(context)) return
        val openIntent = buildNotificationOpenIntent(context, AppShortcut.OPEN_AGENDA)
        val contentPi = PendingIntent.getActivity(
            context,
            REQUEST_CODE_DAILY_BRIEFING_CONTENT,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val lockScreenPrivacy = isLockScreenPrivacyEnabled(context)
        val notification = NotificationCompat.Builder(context, DAILY_BRIEFING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_haiyu)
            .setContentTitle(briefing.title)
            .setContentText(briefing.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(briefing.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .apply {
                if (lockScreenPrivacy) {
                    setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    setPublicVersion(
                        buildLockScreenPublicNotification(
                            context = context,
                            channelId = DAILY_BRIEFING_CHANNEL_ID,
                            kind = ReminderNotificationKind.DAILY_BRIEFING,
                            contentIntent = contentPi,
                            priority = NotificationCompat.PRIORITY_DEFAULT
                        )
                    )
                }
            }
            .build()
        safeNotify(
            context,
            REMINDER_NOTIFICATION_TAG_DAILY_BRIEFING,
            DAILY_BRIEFING_NOTIFICATION_ID,
            notification
        )
    }

    private fun isLockScreenPrivacyEnabled(context: Context): Boolean {
        // 启动未就绪 / 读取异常 → 未知，一律按「需要脱敏」处理（fail-closed），绝不因此 fail-open。
        val repo = AppStartup.readyOrNull() ?: return true
        return try {
            val settings = repo.state.value.settings
            shouldRedactLockScreenNotification(
                lockScreenPrivacy = settings.lockScreenPrivacy,
                appLockEnabled = settings.appLockEnabled
            )
        } catch (_: Throwable) {
            true
        }
    }

    /**
     * 构造锁屏 publicVersion：复用原通知的 channel、importance(priority)、small icon、content intent 与 autoCancel，
     * 但标题/正文只使用固定通用文案，绝不携带课程名、教师、教室、座位号、DDL 标题或简报正文。
     */
    private fun buildLockScreenPublicNotification(
        context: Context,
        channelId: String,
        kind: ReminderNotificationKind,
        contentIntent: PendingIntent,
        priority: Int
    ): Notification {
        val publicContent = lockScreenPublicContent(kind)
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_haiyu)
            .setContentTitle(publicContent.title)
            .setContentText(publicContent.body)
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }
}
