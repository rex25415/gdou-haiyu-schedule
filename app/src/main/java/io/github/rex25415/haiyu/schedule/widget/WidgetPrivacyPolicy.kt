package io.github.rex25415.haiyu.schedule.widget

/**
 * 桌面小组件隐私判定与占位文案（纯 Kotlin，无 Android 依赖，可 JVM 单测）。
 *
 * 产品语义：`widgetFollowsAppLock`（默认 true）为 true 时，只要应用锁开启，四款桌面小组件
 * 就只渲染独立的“详情已隐藏”占位布局——课程名、教师、教室、考试名/时间/地点/座位号、
 * DDL 标题/课程/截止日期一律不写入 RemoteViews。关闭跟随开关（或关闭应用锁）即恢复完整详情。
 *
 * 占位文案只由 [WidgetKind] 决定，**不接受任何 snapshot/课程/考试/DDL 入参**，从结构上
 * 保证占位模型不可能夹带私密内容。
 */
internal fun shouldRedactWidgetDetails(appLockEnabled: Boolean, widgetFollowsAppLock: Boolean): Boolean =
    appLockEnabled && widgetFollowsAppLock

internal enum class WidgetKind {
    TODAY,
    COUNTDOWN,
    NEXT_CLASS,
    COMPACT_SQUARE
}

internal data class WidgetPrivacyModel(
    val badge: String,
    val title: String,
    val hint: String
)

internal fun buildWidgetPrivacyModel(kind: WidgetKind): WidgetPrivacyModel = when (kind) {
    WidgetKind.TODAY -> WidgetPrivacyModel(
        badge = "已隐藏",
        title = "课程详情已隐藏",
        hint = "点按验证后查看今日课程"
    )
    WidgetKind.COUNTDOWN -> WidgetPrivacyModel(
        badge = "已隐藏",
        title = "考试与 DDL 详情已隐藏",
        hint = "点按验证后查看考场与截止"
    )
    WidgetKind.NEXT_CLASS -> WidgetPrivacyModel(
        badge = "已隐藏",
        title = "下一节课已隐藏",
        hint = "点按验证后查看课程与教室"
    )
    WidgetKind.COMPACT_SQUARE -> WidgetPrivacyModel(
        badge = "已隐藏",
        title = "课程详情已隐藏",
        hint = "点按验证后查看"
    )
}
