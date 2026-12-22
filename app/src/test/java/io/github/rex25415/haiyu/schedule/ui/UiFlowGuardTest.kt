package io.github.rex25415.haiyu.schedule.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 10 轮 UI 状态流（r10-ui）的源码护栏（纯 JVM，只读主源码文本，不依赖 Android 运行时）：
 * - U3 成绩/考试空态 [EmptyAcademicHint] 根布局可纵向滚动并能居中、标题带 heading 语义；
 * - U5 学业中心三个子 Tab 用 SaveableStateHolder 保留 rememberSaveable 状态，且筛选/搜索/口径改为 rememberSaveable；
 * - 顺手 1 历史学期课表详情态的返回 / 点遮罩先回列表、返回键触控区 ≥48dp；
 * - 顺手 2 查空教室默认日期/周次/校区随 today / 设置变化对齐（ON_RESUME 刷新 today、realign 纯函数接线）；
 * - 顺手 3 议程 DDL 行用 toggleable 暴露 Checkbox 角色与状态/动作语义。
 *
 * 这些是防回归的结构断言；真实渲染 / TalkBack 播报 / 触控 bounds 仍需真机手测（见报告 QA 清单）。
 */
class UiFlowGuardTest {

    private fun mainDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val direct = File(dir, "src/main")
            if (direct.isDirectory) return direct
            val nested = File(dir, "app/src/main")
            if (nested.isDirectory) return nested
            dir = dir.parentFile
        }
        error("无法定位 app/src/main（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun readMain(relative: String): String =
        File(mainDir(), "java/io/github/rex25415/haiyu/schedule/$relative").readText(Charsets.UTF_8)

    /** 截取顶层 `fun name(` 到下一个顶格 `}` 的函数体（Kotlin 嵌套块缩进，不会误截）。 */
    private fun functionBody(source: String, declarationMarker: String): String {
        // Windows 检出的源码可能是 CRLF：统一成 LF 后再按顶格 `}` 截取。
        val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
        val start = normalized.indexOf(declarationMarker)
        assertTrue("未找到函数声明：$declarationMarker", start >= 0)
        val end = normalized.indexOf("\n}\n", start)
        assertTrue("未找到函数结尾：$declarationMarker", end > start)
        return normalized.substring(start, end)
    }

    private fun assertContains(pattern: String, text: String, message: String) {
        assertTrue("$message（缺少 /$pattern/）", Regex(pattern).containsMatchIn(text))
    }

    // -----------------------------------------------------------------------
    // U3：EmptyAcademicHint 可滚动
    // -----------------------------------------------------------------------

    @Test
    fun emptyAcademicHintRootIsScrollableCenteredBoxWithHeadingTitle() {
        val body = functionBody(
            readMain("ui/components/AcademicGradesPane.kt"),
            "internal fun EmptyAcademicHint("
        )
        assertContains("""Box\(\s*modifier\s*=\s*Modifier\s*\.fillMaxSize\(\)\s*\.verticalScroll\(rememberScrollState\(\)\),\s*contentAlignment\s*=\s*Alignment\.Center\s*\)""", body, "空态根应为 fillMaxSize + verticalScroll 的居中 Box")
        assertFalse(
            "空态不应再以 fillMaxSize 的不可滚动 Column 作根",
            Regex("""Column\(\s*modifier\s*=\s*Modifier\s*\.fillMaxSize\(\)\s*\.padding\(horizontal = HaiyuEditorial\.PageHorizontal, vertical = 24\.dp\)""").containsMatchIn(body)
        )
        assertContains("""fillMaxWidth\(\)\s*\.padding\(horizontal = HaiyuEditorial\.PageHorizontal, vertical = 24\.dp\)""", body, "内容列保留原 24dp 上下 / 页边距")
        assertContains("""text = title,[\s\S]*?modifier\s*=\s*Modifier\.semantics\s*\{\s*heading\(\)\s*\}""", body, "标题应带 heading() 语义")
        assertContains("""Text\("前往广海教务同步"\)""", body, "主 CTA 文案保持不变")
    }

    // -----------------------------------------------------------------------
    // U5：学业子 Tab 状态保留
    // -----------------------------------------------------------------------

    @Test
    fun academicScreenWrapsSubTabsInSaveableStateProvider() {
        val source = readMain("ui/screens/AcademicScreen.kt")
        assertContains("""val subTabStateHolder\s*=\s*rememberSaveableStateHolder\(\)""", source, "应创建 rememberSaveableStateHolder")
        assertContains("""subTabStateHolder\.SaveableStateProvider\(\s*key\s*=\s*tabIndex\s*\)""", source, "三个子 Tab 内容应包在 SaveableStateProvider(key = tabIndex) 内")
        assertContains("""var taskQuery by rememberSaveable\s*\{\s*mutableStateOf\(""", source, "作业搜索词应 rememberSaveable")
        assertContains("""var taskFilter by rememberSaveable\s*\{\s*mutableStateOf\(TaskListFilter\.ALL\)\s*\}""", source, "作业筛选 chip 应 rememberSaveable")
    }

    @Test
    fun gradesPaneFiltersAndSearchAreSaveableWithTermFallbackEffect() {
        val source = readMain("ui/components/AcademicGradesPane.kt")
        listOf(
            "selectedTerm" to """var selectedTerm by rememberSaveable\s*\{""",
            "selectedNatureFilter" to """var selectedNatureFilter by rememberSaveable\s*\{""",
            "calcMode" to """var calcMode by rememberSaveable\s*\{""",
            "searchQuery" to """var searchQuery by rememberSaveable\s*\{""",
            "showSearchField" to """var showSearchField by rememberSaveable\s*\{""",
            "collapsedTerms" to """var collapsedTerms by rememberSaveable\("""
        ).forEach { (name, pattern) ->
            assertContains(pattern, source, "$name 应改为 rememberSaveable")
        }
        assertContains("""restore\s*=\s*\{\s*it\.toSet\(\)\s*\}""", source, "collapsedTerms 的 Set 应通过 listSaver 存取")
        assertFalse(
            "selectedTerm 不应再以 termTags 为 remember key（会清掉恢复的选择）",
            Regex("""var selectedTerm by remember\(termTags\)""").containsMatchIn(source)
        )
        assertContains("""LaunchedEffect\(termTags\)\s*\{\s*selectedTerm = alignedSelectedTerm\(selectedTerm, termTags\)\s*\}""", source, "termTags 变化时应只在选中项不存在时回落「全部学期」")
    }

    // -----------------------------------------------------------------------
    // 顺手 1：TimetableArchiveSheet 返回与触控区
    // -----------------------------------------------------------------------

    @Test
    fun timetableArchiveDetailBackOrScrimReturnsToListBeforeClosingSheet() {
        val source = readMain("ui/components/TimetableArchiveSheet.kt")
        val sheetBody = functionBody(source, "fun TimetableArchiveSheet(")
        assertFalse(
            "onDismissRequest 不应直接等于 onDismiss（详情态会连带关掉整个 Sheet）",
            Regex("""onDismissRequest\s*=\s*onDismiss\s*""").containsMatchIn(sheetBody)
        )
        assertContains(
            """onDismissRequest\s*=\s*\{\s*if\s*\(\s*selectedArchiveId\s*!=\s*null\s*\)\s*\{\s*selectedArchiveId\s*=\s*null\s*\}\s*else\s*\{\s*onDismiss\(\)\s*\}\s*\}""",
            sheetBody,
            "详情态返回/点遮罩应只清 selectedArchiveId 回列表，列表态才 onDismiss"
        )
    }

    @Test
    fun timetableArchiveBackButtonTouchBoxIsAtLeast48dp() {
        val detailBody = functionBody(
            readMain("ui/components/TimetableArchiveSheet.kt"),
            "private fun ArchiveDetailContent("
        )
        val match = Regex("""IconButton\(\s*onClick\s*=\s*onBack\s*,\s*modifier\s*=\s*Modifier\.size\((\d+)\.dp\)\s*\)""")
            .find(detailBody)
        assertTrue("返回 IconButton 应显式设置尺寸", match != null)
        val sizeDp = match!!.groupValues[1].toInt()
        assertTrue("返回键触控区应 ≥48dp，实际 ${sizeDp}dp", sizeDp >= 48)
    }

    // -----------------------------------------------------------------------
    // 顺手 2：EmptyClassroomPane 默认筛选随日期 / 设置对齐
    // -----------------------------------------------------------------------

    @Test
    fun emptyClassroomPaneRefreshesTodayOnResumeAndRealignsDefaults() {
        val body = functionBody(
            readMain("ui/components/EmptyClassroomPane.kt"),
            "fun EmptyClassroomPane("
        )
        assertContains("""DisposableEffect\(\s*lifecycleOwner\s*\)""", body, "应注册生命周期观察者刷新 today")
        assertContains("""Lifecycle\.Event\.ON_RESUME""", body, "ON_RESUME 时应刷新 today")
        assertContains("""remember\(\s*settings\.campus\s*,\s*settings\.semesterStartDate\s*,\s*settings\.totalWeeks\s*,\s*today\s*\)""", body, "默认值计算（含 actualWeek）应以 today / 学期起点 / 总周数 / 校区为键")
        assertFalse(
            "actualWeek 不应再只以学期起点与总周数为键（跨天不会重算）",
            Regex("""val actualWeek = remember\(settings\.semesterStartDate, settings\.totalWeeks\)""").containsMatchIn(body)
        )
        assertContains("""emptyRoomDefaultsFor\(""", body, "应调用纯函数计算默认值")
        assertContains("""realignEmptyRoomDefaults\(""", body, "默认值变化时应调用 pure realign 让未手动改过的维度跟随")
        assertContains("""LaunchedEffect\(defaults\)""", body, "应以 defaults 变化驱动对齐")
    }

    // -----------------------------------------------------------------------
    // 顺手 3：AgendaSheet DDL 行读屏语义
    // -----------------------------------------------------------------------

    @Test
    fun agendaTaskRowExposesCheckboxToggleStateAndAction() {
        val body = functionBody(
            readMain("ui/components/AgendaSheet.kt"),
            "private fun AgendaItemCard("
        )
        assertContains("""\.toggleable\(\s*value\s*=\s*false,\s*role\s*=\s*Role\.Checkbox,\s*onValueChange\s*=\s*\{\s*onToggleTaskDone\(item\.id\)\s*\}\s*\)""", body, "DDL 行应改用 toggleable(value=false, role=Checkbox) 并保持点按即标记完成")
        assertContains("""stateDescription\s*=\s*"未完成，点按标记完成""", body, "应提供可读的 stateDescription")
        assertContains("""onClick\(label\s*=\s*"标记完成"\)\s*\{\s*onToggleTaskDone\(item\.id\)\s*true\s*\}""", body, "应提供「标记完成」操作标签且动作仍是标记完成")
        assertContains("""clickable\(role = Role\.Button\) \{ onOpenDate\(item\.date\) \}""", body, "非 DDL 行（课程/考试）仍点按跳转日期，行为不变")
    }
}
