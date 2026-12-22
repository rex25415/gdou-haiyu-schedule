package io.github.rex25415.haiyu.schedule.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 10 轮触控目标回归护栏（纯 JVM，只读主源码文本，不依赖 Android 运行时）：
 * 锁住「高频主操作 ≥48dp 命中区」的结构——外层显式 ≥48dp 可点盒（或 ≥48dp 的图标按钮）+ 内层紧凑视觉，
 * 并防止「clickable 会自动外扩命中区」「实测 48dp」这类不实注释/写法回潮。
 *
 * 这些只是源码结构断言，不能证明像素级视觉或真实触控边界；真机/模拟器上的 uiautomator bounds
 * 抽测清单见 `D:\deepseek\_round10\reports\touch-targets.md`。
 */
class TouchTargetGuardTest {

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

    private fun assertNotContains(pattern: String, text: String, message: String) {
        assertFalse("$message（不应再出现 /$pattern/）", Regex(pattern).containsMatchIn(text))
    }

    private fun countMatches(pattern: String, text: String): Int =
        Regex(pattern).findAll(text).count()

    // -----------------------------------------------------------------------
    // 1) 首屏状态胶囊 / 范围胶囊：32dp 视觉 + 外层 48dp 命中，单一点击回调
    // -----------------------------------------------------------------------

    @Test
    fun statusChipsWrap32dpVisualCapsulesIn48dpClickableBoxes() {
        val source = readMain("ui/screens/ScheduleStatusChips.kt")
        assertFalse(
            "文件头不应再宣称 clickable 外扩出 42–48dp 命中区",
            source.contains("实测 ≥ 42–48dp")
        )
        val scopeBody = functionBody(source, "internal fun ScheduleScopeChip(")
        val statusBody = functionBody(source, "private fun ScheduleStatusChip(")
        listOf("ScheduleScopeChip" to scopeBody, "ScheduleStatusChip" to statusBody).forEach { (name, body) ->
            assertContains(
                """Box\(\s*modifier\s*=\s*modifier\s*\.heightIn\(min = 48\.dp\)\s*\.clip\(shape\)\s*\.clickable\(""",
                body,
                "$name 外层应为 heightIn(min = 48.dp) 的可点 Box"
            )
            assertContains(
                """Surface\([^)]*modifier = Modifier\.heightIn\(min = 32\.dp\)\s*\)""",
                body,
                "$name 内层视觉胶囊应保持 32dp 且不再自己挂 clickable"
            )
            assertEquals(
                "$name 只能有一处 clickable，避免一次点按触发两次回调",
                1,
                countMatches("""\.clickable\(""", body)
            )
            assertContains("""contentAlignment = Alignment\.Center""", body, "$name 内层视觉胶囊应在外盒中居中")
        }
        assertContains(
            """onClick = onToggle""",
            scopeBody,
            "范围胶囊切换回调应保持为 onToggle"
        )
        assertContains(
            """stateDescription = scopeChipStateDescription\(showNonCurrentWeekCourses\)""",
            scopeBody,
            "范围胶囊读屏状态应保留"
        )
        assertContains(
            """onClickLabel = scopeChipOnClickLabel\(showNonCurrentWeekCourses\)""",
            scopeBody,
            "范围胶囊操作标签应保留"
        )
        assertContains(
            """onClick = onClick""",
            statusBody,
            "状态胶囊回调应保持为传入的 onClick"
        )
        assertContains(
            """this\.contentDescription = contentDescription""",
            statusBody,
            "状态胶囊读屏描述应保留"
        )
    }

    // -----------------------------------------------------------------------
    // 2) 顶部头部：工具键 48dp、校区/作息与「回本周」外盒 48dp、小技巧关闭键 48dp
    // -----------------------------------------------------------------------

    @Test
    fun topHeaderActionButtonsAndCapsulesReach48dp() {
        val source = readMain("ui/screens/ScheduleTopHeader.kt")
        assertFalse("不应再写「实测触控 44×48dp」", source.contains("实测触控 44×48dp"))
        assertFalse("不应再写「由 clickable 外扩触控到 48dp」", source.contains("由 clickable 外扩触控到 48dp"))

        val actionBody = functionBody(source, "private fun HeaderActionButton(")
        assertContains(
            """\.size\(48\.dp\)\s*\.clip\(CircleShape\)\s*\.clickable\(""",
            actionBody,
            "HeaderActionButton 外盒应为 48×48dp 且仍直接可点"
        )
        assertContains(
            """\.padding\(bottom = 8\.dp\)""",
            actionBody,
            "选中指示点应随外盒 44→48dp 同步下移，保持与图标相对位置不变"
        )
        assertContains("""enabled = enabled""", actionBody, "刷新键禁用态应保留")
        assertContains("""liveRegion = LiveRegionMode\.Polite""", actionBody, "刷新中读屏播报应保留")

        val headerBody = functionBody(source, "internal fun ScheduleTopHeader(")
        assertNotContains(
            """heightIn\(min = 32\.dp\)\s*\.clip\(""",
            headerBody,
            "页头可点胶囊外层不应再是 32dp"
        )
        assertContains(
            """val campusChipShape = RoundedCornerShape\(HaiyuEditorial\.SmallRadius\)[\s\S]*?\.heightIn\(min = 48\.dp\)\s*\.clip\(campusChipShape\)\s*\.clickable\(\s*role = Role\.Button,\s*onClickLabel = "查看作息时间",\s*onClick = onOpenBellSchedule\s*\)[\s\S]*?Surface\(\s*color = MaterialTheme\.colorScheme\.surfaceContainerLowest,\s*shape = campusChipShape,[\s\S]*?modifier = Modifier\.heightIn\(min = 32\.dp\)""",
            headerBody,
            "校区/作息胶囊应为外层 48dp 可点盒 + 内层 32dp 视觉"
        )
        assertContains(
            """val jumpChipShape = RoundedCornerShape\(HaiyuEditorial\.SmallRadius\)[\s\S]*?\.heightIn\(min = 48\.dp\)\s*\.clip\(jumpChipShape\)\s*\.clickable\(\s*role = Role\.Button,\s*onClickLabel = "回到第 \${'$'}actualCurrentWeek 周",\s*onClick = onJumpToCurrentWeek\s*\)[\s\S]*?Surface\(\s*color = MaterialTheme\.colorScheme\.primary,\s*shape = jumpChipShape\s*\)""",
            headerBody,
            "「回本周」应为外层 48dp 可点盒 + 内层原主色胶囊"
        )
    }

    @Test
    fun tipsStripOpensWholeTextAreaAndClosesWithIndependent48dpButton() {
        val source = readMain("ui/screens/ScheduleTopHeader.kt")
        val tipsBody = functionBody(source, "internal fun ScheduleTipsStrip(")
        assertContains(
            """\.clickable\(\s*role = Role\.Button,\s*onClickLabel = "打开课表百宝箱",\s*onClick = onOpenTools\s*\)[\s\S]*?\.heightIn\(min = 48\.dp\)\s*\.padding\(start = 10\.dp, top = 5\.dp, bottom = 5\.dp, end = 2\.dp\)""",
            tipsBody,
            "小技巧文案区应保持原回调且命中高度 ≥48dp"
        )
        assertContains(
            """\.size\(48\.dp\)\s*\.clip\(CircleShape\)\s*\.clickable\(\s*role = Role\.Button,\s*onClickLabel = "关闭小技巧提示",\s*onClick = onDismiss\s*\)""",
            tipsBody,
            "关闭键应为独立 48×48dp 可点盒，点关闭只触发 onDismiss"
        )
        assertNotContains("""\.size\(36\.dp\)""", tipsBody, "关闭键不应回退到 36dp")
        assertEquals(
            "文案区与关闭键应各有一处 clickable（互不嵌套，点关闭不误触整条）",
            2,
            countMatches("""\.clickable\(""", tipsBody)
        )
    }

    // -----------------------------------------------------------------------
    // 3) 课程详情：复制胶囊 / 笔记按钮 / 关联 DDL 行
    // -----------------------------------------------------------------------

    @Test
    fun courseDetailCopyChipAndNoteButtonReach48dp() {
        val source = readMain("ui/screens/ScheduleCourseDetailSheet.kt")
        val body = functionBody(source, "internal fun ScheduleCourseDetailSheet(")
        assertContains(
            """\.heightIn\(min = 48\.dp\)\s*\.clip\(copyShape\)\s*\.clickable\(role = Role\.Button\) \{""",
            body,
            "复制胶囊外层应为 ≥48dp 且保留原点击逻辑"
        )
        assertContains(
            """onCopyCourseInfo\(summary\)\s*copiedInline = true""",
            body,
            "复制成功回调与「已复制」1.6s 状态不应改变"
        )
        assertContains(
            """Surface\(\s*color = if \(copiedInline\) detailPalette\.accent else detailPalette\.onContainer\.copy\(alpha = 0\.08f\),\s*shape = copyShape\s*\)""",
            body,
            "复制胶囊内层视觉应保留原配色与形状"
        )
        assertContains(
            """TextButton\(\s*onClick = \{ editingInlineNote = !editingInlineNote \},\s*contentPadding = PaddingValues\(horizontal = 6\.dp, vertical = 0\.dp\),[\s\S]*?modifier = Modifier\.heightIn\(min = 48\.dp\)\s*\)""",
            body,
            "课堂笔记「+ 记一条 / 编辑」按钮应为 ≥48dp 命中"
        )
        assertNotContains(
            """modifier = Modifier\.height\(26\.dp\)""",
            body,
            "笔记按钮不应再被 height(26.dp) 钳死"
        )
        assertContains(
            """onUpdateCourseNote\(currentDetail\.id, noteDraft\)\s*editingInlineNote = false""",
            body,
            "保存笔记回调与收起编辑态的行为不应改变"
        )
    }

    @Test
    fun linkedDdlRowTogglesExactlyOnceAcrossWhole48dpRow() {
        val source = readMain("ui/screens/ScheduleCourseDetailSheet.kt")
        val body = functionBody(source, "internal fun ScheduleCourseDetailSheet(")
        val start = body.indexOf("linkedTasks.forEach")
        assertTrue("未找到关联待办 DDL 行", start >= 0)
        val end = body.indexOf("// Inline Quick Course Note", start)
        assertTrue("未找到关联待办 DDL 区块结尾", end > start)
        val block = body.substring(start, end)
        assertContains(
            """Row\(\s*verticalAlignment = Alignment\.CenterVertically,\s*modifier = Modifier\s*\.fillMaxWidth\(\)\s*\.heightIn\(min = 48\.dp\)\s*\.toggleable\(\s*value = t\.isDone,\s*role = Role\.Checkbox,\s*onValueChange = \{ onToggleTaskDone\(t\.id\) \}\s*\)\s*\.padding\(vertical = 2\.dp\)\s*\)""",
            block,
            "关联 DDL 行应整行 ≥48dp 并由 toggleable(role=Checkbox) 统一处理点按"
        )
        assertContains(
            """Checkbox\(\s*checked = t\.isDone,\s*onCheckedChange = null,\s*modifier = Modifier\.size\(26\.dp\)\s*\)""",
            block,
            "Checkbox 只保留原 26dp 视觉，不再自行处理点击"
        )
        assertEquals(
            "DDL 行只能有一处 onToggleTaskDone 回调点，保证点 Checkbox / 点行都只切换一次",
            1,
            countMatches("""onToggleTaskDone\(t\.id\)""", block)
        )
    }

    // -----------------------------------------------------------------------
    // 4) 考勤加减按钮 48×48dp 命中 + 40dp 视觉圆；同文件引导校区 FilterChip 48dp
    // -----------------------------------------------------------------------

    @Test
    fun attendanceCounterButtonsUse48dpHitBoxesWith40dpVisualCircles() {
        val source = readMain("ui/components/ScheduleViewComponents.kt")
        val body = functionBody(source, "fun AttendanceCounterPill(")
        assertNotContains(
            """\.size\(40\.dp\)\s*\.clip\(CircleShape\)\s*\.clickable\(""",
            body,
            "40dp 视觉圆不应再直接承担 clickable"
        )
        assertEquals(
            "加减两枚按钮都应有 48×48dp 可点外盒",
            2,
            countMatches("""\.size\(48\.dp\)\s*\.clip\(CircleShape\)\s*\.clickable\(""", body)
        )
        assertEquals(
            "两枚内层视觉圆仍应为 40dp",
            2,
            countMatches(
                """Surface\(\s*color = [^\n]*,\s*shape = CircleShape,\s*modifier = Modifier\.size\(40\.dp\)\s*\)""",
                body
            )
        )
        assertContains("""onClick = onDecrement""", body, "减一回调保持不变")
        assertContains("""onClick = onIncrement""", body, "加一回调保持不变")
        assertContains(
            """contentDescription = "\${'$'}label 减一"\s*stateDescription = "当前 \${'$'}count 次""",
            body,
            "减一按钮读屏描述应保留"
        )
        assertContains(
            """contentDescription = "\${'$'}label 加一"\s*stateDescription = "当前 \${'$'}count 次""",
            body,
            "加一按钮读屏描述应保留"
        )
        assertContains(
            """\.clickable\(enabled = count > 0, role = Role\.Button, onClick = onDecrement\)""",
            body,
            "计数为 0 时减一仍应禁用"
        )
        assertNotContains(
            """heightIn\(min = 40\.dp\)""",
            source,
            "引导页校区选择 FilterChip 不应回退到 40dp"
        )
    }

    // -----------------------------------------------------------------------
    // 5) 双人空课交集弹窗：周切换箭头（及清除对比）48dp
    // -----------------------------------------------------------------------

    @Test
    fun freeSlotMatcherWeekArrowsAndClearActionAre48dp() {
        val source = readMain("ui/components/FreeSlotMatcherDialog.kt")
        assertNotContains("""Modifier\.size\(34\.dp\)""", source, "周切换箭头不应再被钳到 34dp")
        assertNotContains("""Modifier\.size\(32\.dp\)""", source, "清除对比键不应再被钳到 32dp")
        assertEquals(
            "清除对比 + 上一周 + 下一周三枚 IconButton 均应为显式 48dp",
            3,
            countMatches("""IconButton\([\s\S]*?modifier = Modifier\.size\(48\.dp\)""", source)
        )
        assertContains("""onClick = \{ if \(activeWeek > 1\) activeWeek-- \}""", source, "上一周回调与边界判断保持不变")
        assertContains("""onClick = \{ if \(activeWeek < totalWeeks\) activeWeek\+\+ \}""", source, "下一周回调与边界判断保持不变")
    }

    // -----------------------------------------------------------------------
    // 6) 次要同型：Web 弹层顶部键 / 议程过期条「去刷新」/ 空教室收藏星 / 成绩搜索与更多
    // -----------------------------------------------------------------------

    @Test
    fun ephemeralWebSheetTopControlsReach48dp() {
        val source = readMain("ui/components/EphemeralGdouWebSheet.kt")
        assertNotContains("""Modifier\.size\(36\.dp\)""", source, "顶部关闭键不应回退到 36dp")
        assertNotContains("""Modifier\.size\(34\.dp\)""", source, "顶部返回/刷新键不应回退到 34dp")
        assertEquals(
            "关闭 / 返回 / 刷新三枚 IconButton 均应为显式 48dp",
            3,
            countMatches("""IconButton\([\s\S]*?modifier = Modifier\.size\(48\.dp\)""", source)
        )
        assertContains(
            """val modeToggleShape = RoundedCornerShape\(8\.dp\)[\s\S]*?\.heightIn\(min = 48\.dp\)\s*\.clip\(modeToggleShape\)\s*\.clickable \{[\s\S]*?Surface\(\s*color = MaterialTheme\.colorScheme\.surfaceContainerLow,\s*shape = modeToggleShape,\s*modifier = Modifier\.height\(30\.dp\)\s*\)""",
            source,
            "电脑版/手机版切换外层应 ≥48dp 命中，内层视觉胶囊仍 30dp"
        )
        assertContains("""onClick = \{ onDismiss\(\) \}""", source, "关闭回调保持不变")
        assertContains("""webViewRef\?\.reload\(\)""", source, "刷新仍走 WebView reload")
    }

    @Test
    fun agendaStaleBannerRefreshButtonReaches48dpAndWave1ToggleSemanticsKept() {
        val source = readMain("ui/components/AgendaSheet.kt")
        assertNotContains("""modifier = Modifier\.height\(32\.dp\)""", source, "过期条「去刷新」不应再被 height(32.dp) 钳死")
        assertContains(
            """TextButton\(\s*onClick = onRefresh,\s*contentPadding = PaddingValues\(horizontal = 8\.dp, vertical = 0\.dp\),[\s\S]*?modifier = Modifier\.heightIn\(min = 48\.dp\)\s*\)""",
            source,
            "「去刷新」应为 ≥48dp 命中且保留 onRefresh"
        )
        assertContains("""\.toggleable\(\s*value = false,\s*role = Role\.Checkbox,\s*onValueChange = \{ onToggleTaskDone\(item\.id\) \}\s*\)""", source, "wave-1 的 DDL 行 toggleable 语义应保留")
    }

    @Test
    fun emptyClassroomFavouriteStarIs48dpAndWave1DefaultsKept() {
        val source = readMain("ui/components/EmptyClassroomPane.kt")
        assertNotContains(
            """\.size\(44\.dp\)\s*\.clip\(CircleShape\)\s*\.clickable\(""",
            source,
            "楼栋收藏星不应再是 44dp 命中盒"
        )
        assertContains(
            """\.size\(48\.dp\)\s*\.clip\(CircleShape\)\s*\.clickable\(role = Role\.Button\) \{\s*onToggleFavoriteBuilding\(queryCampus, buildingName\)""",
            source,
            "楼栋收藏星应为 48dp 命中且仍调用 onToggleFavoriteBuilding(queryCampus, buildingName)"
        )
        assertContains("""realignEmptyRoomDefaults\(""", source, "wave-1 的默认校区/周次/日期对齐逻辑应保留")
        assertContains("""Lifecycle\.Event\.ON_RESUME""", source, "wave-1 的 ON_RESUME 刷新 today 应保留")
    }

    @Test
    fun academicGradesSearchAndMoreTriggersReach48dp() {
        val source = readMain("ui/components/AcademicGradesPane.kt")
        assertNotContains(
            """\.size\(40\.dp\)\s*\.clip\(RoundedCornerShape\(HaiyuEditorial\.SmallRadius\)\)\s*\.clickable\(""",
            source,
            "成绩页搜索键不应再是 40dp"
        )
        assertContains(
            """\.size\(48\.dp\)\s*\.clip\(RoundedCornerShape\(HaiyuEditorial\.SmallRadius\)\)\s*\.clickable\(\s*role = Role\.Button,\s*onClickLabel = if \(searchActive\) "收起搜索框" else "打开搜索框"\s*\)""",
            source,
            "搜索键应为 48dp 且保留展开/收起逻辑"
        )
        assertContains(
            """heightIn\(min = 48\.dp\)\s*\.clip\(RoundedCornerShape\(10\.dp\)\)\s*\.clickable\(role = Role\.Button, onClickLabel = moreActionsLabel\)""",
            source,
            "「更多」入口应为 48dp 高"
        )
        assertContains("""showMoreMenu = true""", source, "「更多」回调保持不变")

        val archive = readMain("ui/components/TimetableArchiveSheet.kt")
        assertContains(
            """IconButton\(onClick = onBack, modifier = Modifier\.size\(48\.dp\)\)""",
            archive,
            "wave-1 的历史学期返回键 48dp 不应回退"
        )
    }
}
