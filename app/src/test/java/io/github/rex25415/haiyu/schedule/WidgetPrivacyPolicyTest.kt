package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.widget.WidgetKind
import io.github.rex25415.haiyu.schedule.widget.WidgetPrivacyModel
import io.github.rex25415.haiyu.schedule.widget.buildCountdownWidgetModel
import io.github.rex25415.haiyu.schedule.widget.buildTodayWidgetModel
import io.github.rex25415.haiyu.schedule.widget.buildWidgetPrivacyModel
import io.github.rex25415.haiyu.schedule.widget.shouldRedactWidgetDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 小组件隐私跟随应用锁（WP-B C1）：
 * - 判定表：只有 appLockEnabled && widgetFollowsAppLock 才隐藏；
 * - 占位文案是通用固定文案，绝不含任何课程/教师/教室/考试/DDL 哨兵字符串；
 * - 对照证明：未隐藏时的详情模型确实包含这些哨兵（哨兵断言不是空转）。
 * 全部为合成哨兵值，不含任何真实数据。
 */
class WidgetPrivacyPolicyTest {

    private val sentinelCourse = "SENTINEL_COURSE"
    private val sentinelTeacher = "SENTINEL_TEACHER"
    private val sentinelRoom = "SENTINEL_ROOM"
    private val sentinelExam = "SENTINEL_EXAM"
    private val sentinelExamRoom = "SENTINEL_EXAMROOM"
    private val sentinelSeat = "SENTINEL_SEAT"
    private val sentinelDdl = "SENTINEL_DDL"
    private val sentinelDdlCourse = "SENTINEL_DDL_COURSE"
    private val sentinels = listOf(
        sentinelCourse, sentinelTeacher, sentinelRoom, sentinelExam,
        sentinelExamRoom, sentinelSeat, sentinelDdl, sentinelDdlCourse
    )

    private val settings = AppSettings(
        campus = GdouCampus.HAIBIN,
        semesterStartDate = "2026-08-31",
        totalWeeks = 20
    )

    // 2026-09-07 周一 第 2 周 09:00
    private val now: LocalDateTime = LocalDateTime.of(2026, 9, 7, 9, 0)

    private val sentinelSnapshot = AppDataSnapshot(
        courses = listOf(
            CourseItem(
                name = sentinelCourse,
                teacher = sentinelTeacher,
                location = sentinelRoom,
                dayOfWeek = 1,
                startSection = 3,
                endSection = 4,
                weeks = (1..16).toList()
            )
        ),
        exams = listOf(
            ExamItem(
                courseName = sentinelExam,
                examTimeRaw = "2026-09-07(14:00-16:00)",
                location = sentinelExamRoom,
                seatNumber = sentinelSeat
            )
        ),
        tasks = listOf(
            TodoTaskItem(title = sentinelDdl, courseName = sentinelDdlCourse, dueDate = "2026-09-08")
        ),
        settings = settings
    )

    private fun WidgetPrivacyModel.flatten(): String = "$badge|$title|$hint"

    private fun detailsText(): String {
        val today = buildTodayWidgetModel(sentinelSnapshot, now)
        val countdown = buildCountdownWidgetModel(sentinelSnapshot, now)
        val todayText = buildString {
            append(today.headerTitle).append('|').append(today.weekBadge)
            today.emptyText?.let { append('|').append(it) }
            today.rows.forEach { append('|').append(it.titleText).append('/').append(it.subText) }
            today.footerText?.let { append('|').append(it) }
        }
        val countdownText = buildString {
            append(countdown.totalLabel)
            countdown.rows.forEach { append('|').append(it.badgeText).append('/').append(it.titleText).append('/').append(it.subText) }
        }
        return todayText + "\n" + countdownText
    }

    @Test
    fun shouldRedact_onlyWhenAppLockEnabledAndFollowsOn() {
        assertFalse(shouldRedactWidgetDetails(appLockEnabled = false, widgetFollowsAppLock = false))
        assertFalse(shouldRedactWidgetDetails(appLockEnabled = false, widgetFollowsAppLock = true))
        assertFalse("用户显式关闭跟随时，即使应用锁开启也应显示详情", shouldRedactWidgetDetails(appLockEnabled = true, widgetFollowsAppLock = false))
        assertTrue(shouldRedactWidgetDetails(appLockEnabled = true, widgetFollowsAppLock = true))
    }

    @Test
    fun defaultSetting_followsAppLock_isOn_andNoChangeForDefaultUsers() {
        val defaults = AppSettings()
        assertTrue("widgetFollowsAppLock 必须默认 true", defaults.widgetFollowsAppLock)
        assertFalse(defaults.appLockEnabled)
        // 默认（未开应用锁）不隐藏 → 默认用户的小组件行为与 v3.9.2 完全一致
        assertFalse(shouldRedactWidgetDetails(defaults.appLockEnabled, defaults.widgetFollowsAppLock))
    }

    @Test
    fun placeholderModels_areGenericAndNeverContainAnyDetailSentinel() {
        WidgetKind.entries.forEach { kind ->
            val model = buildWidgetPrivacyModel(kind)
            assertEquals("${kind} badge 应为「已隐藏」", "已隐藏", model.badge)
            assertTrue("${kind} title 应说明已隐藏: ${model.title}", model.title.contains("已隐藏"))
            assertTrue("${kind} hint 应提示点按验证后查看: ${model.hint}", model.hint.contains("点按") && model.hint.contains("查看"))
            val text = model.flatten()
            sentinels.forEach { sentinel ->
                assertFalse("${kind} 占位模型不应含详情哨兵 $sentinel: $text", text.contains(sentinel))
            }
            assertFalse("${kind} 占位模型不应带出分隔式详情结构", text.contains("｜"))
            assertFalse("${kind} 占位模型不应出现“课程名/教室”等字段式拼接", text.contains(" · "))
        }
    }

    @Test
    fun detailModels_containSentinels_whenNotHidden_andPlaceholderDoesNot() {
        // 对照：未隐藏时 Today + Countdown 的模型确实会带出全部 8 类哨兵（证明哨兵断言不是空转）
        val detailText = detailsText()
        sentinels.forEach { sentinel ->
            assertTrue("未隐藏的详情模型应含哨兵 $sentinel：\n$detailText", detailText.contains(sentinel))
        }

        // 两种“不隐藏”组合：应用锁关+跟随开（默认用户）；应用锁开+跟随关（用户显式选择常显）
        listOf(false to true, true to false).forEach { (appLock, follows) ->
            assertFalse(shouldRedactWidgetDetails(appLock, follows))
            // 这两条路径继续走上面的详情模型 → 哨兵仍在
            assertTrue(detailsText().contains(sentinelCourse))
        }

        // 只有 appLock=true && follows=true 才走占位模型；四款占位文案拼起来也不含任何哨兵
        assertTrue(shouldRedactWidgetDetails(appLockEnabled = true, widgetFollowsAppLock = true))
        val placeholderText = WidgetKind.entries.joinToString("\n") { buildWidgetPrivacyModel(it).flatten() }
        sentinels.forEach { sentinel ->
            assertFalse("四款占位模型合并后不应含哨兵 $sentinel", placeholderText.contains(sentinel))
        }
        assertFalse("占位文案不含「近期考试」等详情入口", placeholderText.contains("近期考试"))
        assertFalse("占位文案不含 DDL 字样", placeholderText.contains("DDL｜"))
    }
}
