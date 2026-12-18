package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusNoticeMatcher
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusNoticeMatcherTest {

    private fun course(
        name: String,
        teacher: String = "",
        classGroup: String = ""
    ) = CourseItem(
        name = name,
        teacher = teacher,
        classGroup = classGroup,
        dayOfWeek = 1,
        startSection = 1,
        endSection = 2,
        weeks = listOf(1)
    )

    private fun exam(name: String) = ExamItem(
        courseName = name,
        examTimeRaw = "2026-12-28(09:00-11:00)"
    )

    private fun practice(name: String, teacher: String = "") = PracticeCourseItem(
        name = name,
        teacher = teacher
    )

    private fun notice(title: String, url: String = "https://jwc.gdou.edu.cn/info/1/${title.hashCode()}.htm") =
        CampusNoticeItem(
            title = title,
            date = "2026-11-20",
            url = url
        )

    @Test
    fun exactCourseNameInTitleIsDirectMatchAndBadgeShowsCourseName() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("海洋遥感导论", teacher = "林知远")),
            exams = emptyList()
        )

        val result = CampusNoticeMatcher.matchTitle(
            "关于开展《海洋遥感导论》课程实践的通知",
            profile
        )

        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, result.relevance)
        assertTrue(result.related)
        assertEquals(listOf("海洋遥感导论"), result.matchedCourseNames)
        assertTrue(result.reason.contains("课程名"))
        assertEquals("与你相关 · 海洋遥感导论", result.badgeText)
    }

    @Test
    fun normalizationHandlesSpacesFullWidthPunctuationAndRomanNumerals() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(
                course("海洋 遥感导论"),
                course("Python程序设计"),
                course("信号与系统II"),
                course("数据结构（C++）"),
                course("C++程序设计"),
                course("C程序设计")
            ),
            exams = emptyList()
        )

        // 课程名/标题里的空格、括号被忽略
        assertEquals(
            CampusNoticeMatcher.Relevance.DIRECT,
            CampusNoticeMatcher.matchTitle("关于海洋遥感导论课程安排的通知", profile).relevance
        )
        // 全角英文/全角数字经 NFKC 归一化
        val fullWidth = CampusNoticeMatcher.matchTitle("关于Ｐｙｔｈｏｎ程序设计课程期中安排的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, fullWidth.relevance)
        assertEquals(listOf("Python程序设计"), fullWidth.matchedCourseNames)
        // 罗马数字 II / Ⅱ / 阿拉伯数字 2 互通
        val roman = CampusNoticeMatcher.matchTitle("关于《信号与系统Ⅱ》期中考试安排的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, roman.relevance)
        assertEquals(listOf("信号与系统II"), roman.matchedCourseNames)
        // 中文括号与英文括号等价；C++ 的加号不会被当成标点吞掉导致误配 C 程序设计
        val cpp = CampusNoticeMatcher.matchTitle("关于数据结构(C++)上机考试的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, cpp.relevance)
        assertEquals(listOf("数据结构（C++）"), cpp.matchedCourseNames)
        val cOnly = CampusNoticeMatcher.matchTitle("关于C++程序设计实验安排的通知", profile)
        assertEquals(listOf("C++程序设计"), cOnly.matchedCourseNames)

        // 反向：课表里用阿拉伯数字，标题用罗马数字 / Ⅱ 也应命中
        val arabicProfile = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("信号与系统2")),
            exams = emptyList()
        )
        assertEquals(
            listOf("信号与系统2"),
            CampusNoticeMatcher.matchTitle("关于信号与系统II课程考试安排的通知", arabicProfile).matchedCourseNames
        )
        assertEquals(
            listOf("信号与系统2"),
            CampusNoticeMatcher.matchTitle("关于信号与系统Ⅱ课程考试安排的通知", arabicProfile).matchedCourseNames
        )
    }

    @Test
    fun teacherNameInTitleIsDirectWithoutLeakingTeacherInBadge() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(
                course("海洋遥感导论", teacher = "林知远、周明"),
                course("海洋调查方法", teacher = "周明（副教授）")
            ),
            exams = emptyList()
        )

        val result = CampusNoticeMatcher.matchTitle(
            "关于表彰林知远老师指导学生获奖的通知",
            profile
        )

        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, result.relevance)
        assertEquals(listOf("海洋遥感导论"), result.matchedCourseNames)
        assertTrue(result.reason.contains("授课教师"))
        assertFalse(result.matchedCourseNames.any { it.contains("林知远") })
        assertFalse(result.badgeText.orEmpty().contains("林知远"))
        assertTrue(result.badgeText.orEmpty().startsWith("与你相关 · 海洋遥感导论"))

        // 教师字段中的职称括号、多教师分隔符均可规范化
        val parenProfile = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("海洋调查方法", teacher = "周明（副教授）")),
            exams = emptyList()
        )
        val parenTeacher = CampusNoticeMatcher.matchTitle("关于周明教授开展学术讲座的通知", parenProfile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, parenTeacher.relevance)
        assertEquals(listOf("海洋调查方法"), parenTeacher.matchedCourseNames)
    }

    @Test
    fun ultraGenericCourseNamesDoNotFloodDirectMatches() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(
                course("大学英语"),
                course("英语"),
                course("体育"),
                course("高等数学"),
                course("大学英语（1）")
            ),
            exams = emptyList()
        )

        // “大学英语/英语/体育/高等数学”不直接命中四六级、英语比赛、运动会等标题
        val cet = CampusNoticeMatcher.matchTitle(
            "关于2026年上半年全国大学英语四、六级考试报名的通知",
            profile
        )
        assertEquals(CampusNoticeMatcher.Relevance.POSSIBLE, cet.relevance)
        assertTrue(cet.matchedCourseNames.isEmpty())
        assertEquals(listOf("考试/考核"), cet.matchedKeywords)
        assertEquals("可能相关 · 考试/考核", cet.badgeText)
        assertFalse(cet.badgeText.orEmpty().contains("与你相关"))

        val speech = CampusNoticeMatcher.matchTitle("关于举办2026年校园英语演讲比赛的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.NONE, speech.relevance)
        assertFalse(speech.related)
        assertNull(speech.badgeText)

        val sports = CampusNoticeMatcher.matchTitle("关于举办2026年校园体育文化节的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.NONE, sports.relevance)

        val math = CampusNoticeMatcher.matchTitle("关于举办2026年大学生数学建模竞赛的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.NONE, math.relevance)

        // 带序号/括号的“大学英语1”不是通用短名：只有标题真的出现“大学英语1”才直接命中
        val numbered = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("大学英语（1）")),
            exams = emptyList()
        )
        val cetForNumbered = CampusNoticeMatcher.matchTitle(
            "关于2026年上半年全国大学英语四、六级考试报名的通知",
            numbered
        )
        assertTrue(cetForNumbered.matchedCourseNames.isEmpty())
        val numberedDirect = CampusNoticeMatcher.matchTitle("关于2026级大学英语1课程期末安排的通知", numbered)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, numberedDirect.relevance)
        assertEquals(listOf("大学英语（1）"), numberedDirect.matchedCourseNames)
    }

    @Test
    fun longTitleWithCourseDeepInsideStillMatches() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("海洋遥感导论（实践）", teacher = "林知远")),
            exams = emptyList()
        )
        val longTitle = "关于做好2026-2027学年第一学期第12周本科教学运行、课堂巡查、实验实训安全检查、" +
            "学风建设专项督导及《海洋遥感导论(实践)》外出实习安全工作的通知"
        assertTrue(longTitle.length > 70)

        val result = CampusNoticeMatcher.matchTitle(longTitle, profile)

        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, result.relevance)
        assertEquals(listOf("海洋遥感导论（实践）"), result.matchedCourseNames)
    }

    @Test
    fun practiceCourseAndExamNamesAreMatchedDirectly() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = emptyList(),
            exams = listOf(exam("海洋调查方法")),
            practiceCourses = listOf(practice("海岛综合实习", teacher = "陈海"))
        )

        val examResult = CampusNoticeMatcher.matchTitle("关于2026年海洋调查方法期末考试安排的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, examResult.relevance)
        assertEquals(listOf("海洋调查方法"), examResult.matchedCourseNames)

        val practiceResult = CampusNoticeMatcher.matchTitle("关于开展2026年海岛综合实习安全教育工作的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, practiceResult.relevance)
        assertEquals(listOf("海岛综合实习"), practiceResult.matchedCourseNames)

        val practiceTeacher = CampusNoticeMatcher.matchTitle("关于陈海老师带队实习安排的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, practiceTeacher.relevance)
        assertEquals(listOf("海岛综合实习"), practiceTeacher.matchedCourseNames)
    }

    @Test
    fun classGroupInTitleMatchesDirectlyButTinyClassGroupIsIgnored() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("海洋遥感导论", classGroup = "2025级遥感科学与技术1班")),
            exams = emptyList()
        )
        val result = CampusNoticeMatcher.matchTitle(
            "关于2025级遥感科学与技术1班开展教学实习的通知",
            profile
        )
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, result.relevance)
        assertEquals(listOf("海洋遥感导论"), result.matchedCourseNames)
        assertTrue(result.reason.contains("教学班"))

        val tinyGroup = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("海洋遥感导论", classGroup = "1班")),
            exams = emptyList()
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于1班班会安排的通知", tinyGroup).relevance
        )
    }

    @Test
    fun genericAdministrativeNoticesAreOnlyPossibleAndBroadNoticesStayNone() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(course("海洋遥感导论")),
            exams = emptyList()
        )

        val examNotice = CampusNoticeMatcher.matchTitle("关于2026-2027学年第一学期期末考试安排的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.POSSIBLE, examNotice.relevance)
        assertEquals(listOf("考试/考核"), examNotice.matchedKeywords)
        assertTrue(examNotice.matchedCourseNames.isEmpty())
        assertTrue(examNotice.reason.contains("通用"))
        assertEquals("可能相关 · 考试/考核", examNotice.badgeText)

        val selection = CampusNoticeMatcher.matchTitle("关于做好2026级新生网上选课工作的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.POSSIBLE, selection.relevance)
        assertEquals(listOf("选课/重修"), selection.matchedKeywords)

        val grade = CampusNoticeMatcher.matchTitle("关于2026-2027-1学期课程成绩录入的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.POSSIBLE, grade.relevance)
        assertEquals(listOf("成绩/学籍"), grade.matchedKeywords)

        val calendar = CampusNoticeMatcher.matchTitle("广东海洋大学2026-2027学年校历表", profile)
        assertEquals(CampusNoticeMatcher.Relevance.POSSIBLE, calendar.relevance)
        assertEquals(listOf("校历/调休"), calendar.matchedKeywords)

        // 广谱的教学检查/工作会议、比赛、教职工通知不能仅凭“教学/课程”等词被标成可能相关
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于做好2026年秋季学期教学检查工作的通知", profile).relevance
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于召开2026年本科教学工作会议的通知", profile).relevance
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于举办2026年校园歌手大赛的通知", profile).relevance
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于做好广东海洋大学2026年教师授课观摩竞赛决赛工作的通知", profile).relevance
        )
    }

    @Test
    fun noUserDataMeansNoRelevanceAtAll() {
        val emptyProfile = CampusNoticeMatcher.buildProfile(emptyList(), emptyList())
        assertFalse(emptyProfile.hasAnyData)

        val titles = listOf(
            "关于2026-2027学年第一学期期末考试安排的通知",
            "关于做好2026级新生网上选课工作的通知",
            "关于2026年劳动节放假安排的通知",
            "关于举办2026年校园英语演讲比赛的通知"
        )
        for (title in titles) {
            val result = CampusNoticeMatcher.matchTitle(title, emptyProfile)
            assertEquals(CampusNoticeMatcher.Relevance.NONE, result.relevance)
            assertFalse(result.related)
            assertNull(result.badgeText)
            assertTrue(result.matchedCourseNames.isEmpty())
            assertTrue(result.matchedKeywords.isEmpty())
        }

        val results = CampusNoticeMatcher.matchAll(titles.map { notice(it) }, emptyProfile)
        assertEquals(titles.size, results.size)
        assertTrue(results.values.all { it.relevance == CampusNoticeMatcher.Relevance.NONE })
    }

    @Test
    fun dataAvailabilityControlsPossibleMatches() {
        val examOnlyProfile = CampusNoticeMatcher.buildProfile(
            courses = emptyList(),
            exams = listOf(exam("海洋调查方法")),
            practiceCourses = emptyList()
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.POSSIBLE,
            CampusNoticeMatcher.matchTitle("关于2026-2027学年第一学期期末考试安排的通知", examOnlyProfile).relevance
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于做好2026级新生网上选课工作的通知", examOnlyProfile).relevance
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于2026-2027-1学期课程成绩录入的通知", examOnlyProfile).relevance
        )

        val practiceOnlyProfile = CampusNoticeMatcher.buildProfile(
            courses = emptyList(),
            exams = emptyList(),
            practiceCourses = listOf(practice("海岛综合实习"))
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.POSSIBLE,
            CampusNoticeMatcher.matchTitle("关于2026年国庆节放假安排的通知", practiceOnlyProfile).relevance
        )
        assertEquals(
            CampusNoticeMatcher.Relevance.NONE,
            CampusNoticeMatcher.matchTitle("关于做好2026级新生网上选课工作的通知", practiceOnlyProfile).relevance
        )
    }

    @Test
    fun multipleMatchedCoursesAreCountedAndMatchAllIsKeyedByUrl() {
        val profile = CampusNoticeMatcher.buildProfile(
            courses = listOf(
                course("海洋遥感导论"),
                course("海洋遥感导论实验"),
                course("海洋调查方法")
            ),
            exams = emptyList(),
            practiceCourses = emptyList()
        )

        val multiple = CampusNoticeMatcher.matchTitle("关于海洋遥感导论实验课程安排的通知", profile)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, multiple.relevance)
        assertEquals(listOf("海洋遥感导论实验", "海洋遥感导论"), multiple.matchedCourseNames)
        assertEquals("与你相关 · 海洋遥感导论实验 等2门", multiple.badgeText)

        val notices = listOf(
            notice("关于2026-2027学年第一学期期末考试安排的通知", "https://jwc.gdou.edu.cn/info/1/a.htm"),
            notice("关于举办2026年校园歌手大赛的通知", "https://jwc.gdou.edu.cn/info/1/b.htm"),
            notice("关于《海洋调查方法》课程实习的通知", "https://jwc.gdou.edu.cn/info/1/c.htm")
        )
        val results = CampusNoticeMatcher.matchAll(notices, profile)
        assertEquals(3, results.size)
        assertEquals(CampusNoticeMatcher.Relevance.POSSIBLE, results[notices[0].url]?.relevance)
        assertEquals(CampusNoticeMatcher.Relevance.NONE, results[notices[1].url]?.relevance)
        assertEquals(CampusNoticeMatcher.Relevance.DIRECT, results[notices[2].url]?.relevance)
        assertEquals(listOf("海洋调查方法"), results[notices[2].url]?.matchedCourseNames)
        assertEquals(2, results.values.count { it.related })
    }
}
