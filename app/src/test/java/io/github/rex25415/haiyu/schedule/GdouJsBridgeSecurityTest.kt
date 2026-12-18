package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.sync.GdouJsBridge
import io.github.rex25415.haiyu.schedule.sync.GdouSyncCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GdouJsBridgeSecurityTest {

    private class RecordingCallback : GdouSyncCallback {
        val grades = mutableListOf<Pair<List<GradeItem>, List<LevelExamItem>>>()
        val exams = mutableListOf<List<ExamItem>>()
        val messages = mutableListOf<String>()
        val errors = mutableListOf<String>()

        override fun onGradesSynced(grades: List<GradeItem>, levelExams: List<LevelExamItem>) {
            this.grades += grades to levelExams
        }

        override fun onExamsSynced(exams: List<ExamItem>) {
            this.exams += exams
        }

        override fun onComplete(summary: String) {
            messages += summary
        }

        override fun onError(errorMessage: String) {
            errors += errorMessage
        }
    }

    private val gradesJson = """
        {"grades":[{"academicYear":"2025-2026","semester":"第一学期","courseName":"高等数学","score":"95","gradePoint":4.5,"credit":4.0,"courseType":"必修","examNature":"正常考试","teacher":"张老师","breakdown":"平时:90 · 期末:98"}],
         "levelExams":[{"examName":"CET-4","score":"550","examDate":"2025-12-14","detail":"听力:200"}]}
    """.trimIndent()

    private val examsJson = """
        {"exams":[{"academicYear":"2025-2026","semester":"第一学期","courseName":"高等数学","examTimeRaw":"2026-12-07(19:10-21:10)","location":"广学楼101","seatNumber":"01","examType":"期末考试","campus":"湖光校区"}]}
    """.trimIndent()

    @Test
    fun bridgeRequiresExactCurrentPageTokenForEverySensitiveCallback() {
        val callback = RecordingCallback()
        val bridge = GdouJsBridge(
            callback = callback,
            currentUrlProvider = { "https://jw.gdou.edu.cn/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005" },
            tokenGenerator = { "page-token-1" }
        )

        // 缺失、空串、错误 token 的调用必须被静默丢弃，且不得解析数据或触发 onError
        bridge.onGradesSynced(null, gradesJson)
        bridge.onGradesSynced("", gradesJson)
        bridge.onGradesSynced("page-token-2", gradesJson)
        bridge.onExamsSynced("wrong", examsJson)
        bridge.onSyncComplete("wrong", "summary")
        bridge.onSyncError("wrong", "error")
        assertTrue(callback.grades.isEmpty())
        assertTrue(callback.exams.isEmpty())
        assertTrue(callback.messages.isEmpty())
        assertTrue(callback.errors.isEmpty())

        // 携带当前 token 的调用才被接受，且 DTO 映射保持原行为
        bridge.onGradesSynced("page-token-1", gradesJson)
        bridge.onExamsSynced("page-token-1", examsJson)
        bridge.onSyncComplete("page-token-1", "done")
        bridge.onSyncError("page-token-1", "boom")

        assertEquals(1, callback.grades.size)
        val (grades, levelExams) = callback.grades.single()
        assertEquals(1, grades.size)
        assertEquals("高等数学", grades.single().courseName)
        assertEquals("95", grades.single().score)
        assertEquals(4.5, grades.single().gradePoint, 0.0001)
        assertEquals(4.0, grades.single().credit, 0.0001)
        assertEquals("张老师", grades.single().teacher)
        assertEquals("平时:90 · 期末:98", grades.single().breakdown)
        assertFalse(grades.single().isSimulated)
        assertEquals(1, levelExams.size)
        assertEquals("CET-4", levelExams.single().examName)

        assertEquals(1, callback.exams.size)
        assertEquals("高等数学", callback.exams.single().single().courseName)
        assertEquals("广学楼101", callback.exams.single().single().location)
        assertEquals("01", callback.exams.single().single().seatNumber)
        assertFalse(callback.exams.single().single().isManual)

        assertEquals(listOf("done"), callback.messages)
        assertEquals(listOf("boom"), callback.errors)
    }

    @Test
    fun bridgeRejectsValidTokenWhenMainFrameIsNotTrustedGdouHttpsOrigin() {
        val callback = RecordingCallback()
        var pageUrl = "https://jw.gdou.edu.cn/cjcx/cjcx_cxDgXscj.html"
        val bridge = GdouJsBridge(
            callback = callback,
            currentUrlProvider = { pageUrl },
            tokenGenerator = { "page-token-1" }
        )

        listOf(
            "http://jw.gdou.edu.cn/cjcx/cjcx_cxDgXscj.html",
            "https://gdou.edu.cn.evil.com/cjcx/cjcx_cxDgXscj.html",
            "https://evil.example/?next=https://jw.gdou.edu.cn/cjcx/",
            "file:///data/local/tmp/cjcx.html",
            "about:blank",
            ""
        ).forEach { untrusted ->
            pageUrl = untrusted
            bridge.onSyncError("page-token-1", "should be dropped")
            bridge.onGradesSynced("page-token-1", gradesJson)
        }
        assertTrue(callback.errors.isEmpty())
        assertTrue(callback.grades.isEmpty())

        pageUrl = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/cjcx/cjcx_cxDgXscj.html"
        bridge.onSyncError("page-token-1", "trusted proxy origin")
        assertEquals(listOf("trusted proxy origin"), callback.errors)
    }

    @Test
    fun rotatingPageTokenInvalidatesPreviousPageTokenImmediately() {
        val callback = RecordingCallback()
        var counter = 0
        val bridge = GdouJsBridge(
            callback = callback,
            currentUrlProvider = { "https://webvpn.gdou.edu.cn/https/77726476706e69737468656265737421fae00f9b233f7d1e7b0c9ce29b5b/cjcx/cjcx_cxDgXscj.html" },
            tokenGenerator = { "token-${++counter}" }
        )
        val firstToken = bridge.currentPageToken()
        assertEquals("token-1", firstToken)

        val secondToken = bridge.rotatePageToken()
        assertEquals("token-2", secondToken)

        bridge.onSyncError(firstToken!!, "stale page token")
        assertTrue(callback.errors.isEmpty())

        bridge.onSyncError(secondToken!!, "current page token")
        assertEquals(listOf("current page token"), callback.errors)

        // 再次轮换后旧 token 同样立即失效
        bridge.rotatePageToken()
        bridge.onSyncError(secondToken, "now stale")
        assertEquals(1, callback.errors.size)
    }

    @Test
    fun revokePermanentlyDisablesBridgeAndTokenRotation() {
        val callback = RecordingCallback()
        val bridge = GdouJsBridge(
            callback = callback,
            currentUrlProvider = { "https://jw.gdou.edu.cn/cjcx/cjcx_cxDgXscj.html" },
            tokenGenerator = { "page-token-1" }
        )
        val token = bridge.currentPageToken()
        assertNotNull(token)

        bridge.revoke()
        assertNull(bridge.currentPageToken())
        assertNull(bridge.rotatePageToken())

        bridge.onSyncError(token!!, "after revoke")
        bridge.onGradesSynced(token, gradesJson)
        bridge.onExamsSynced(token, examsJson)
        bridge.onSyncComplete(token, "after revoke")
        assertTrue(callback.errors.isEmpty())
        assertTrue(callback.grades.isEmpty())
        assertTrue(callback.exams.isEmpty())
        assertTrue(callback.messages.isEmpty())
    }

    @Test
    fun malformedPayloadWithValidTokenStillReportsParseError() {
        val callback = RecordingCallback()
        val bridge = GdouJsBridge(
            callback = callback,
            currentUrlProvider = { "https://jw.gdou.edu.cn/cjcx/cjcx_cxDgXscj.html" },
            tokenGenerator = { "page-token-1" }
        )
        bridge.onGradesSynced("page-token-1", "not-json")
        assertEquals(1, callback.errors.size)
        assertTrue(callback.errors.single().startsWith("解析成绩数据失败"))
        assertTrue(callback.grades.isEmpty())
    }

    @Test
    fun generatedPageTokensAreLongRandomHexAndComparisonRejectsBlankOrDifferentValues() {
        val tokens = (1..128).map { GdouJsBridge.generatePageToken() }
        assertEquals(128, tokens.toSet().size)
        assertTrue(tokens.all { it.length == 64 })
        assertTrue(tokens.all { token -> token.all { c -> c in '0'..'9' || c in 'a'..'f' } })

        assertTrue(GdouJsBridge.isValidPageToken("token-1", "token-1"))
        assertFalse(GdouJsBridge.isValidPageToken("token-1", "token-2"))
        assertFalse(GdouJsBridge.isValidPageToken("token-1", "token-10"))
        assertFalse(GdouJsBridge.isValidPageToken("token-1", ""))
        assertFalse(GdouJsBridge.isValidPageToken("", "token-1"))
        assertFalse(GdouJsBridge.isValidPageToken("token-1", null))
        assertFalse(GdouJsBridge.isValidPageToken(null, "token-1"))
        assertFalse(GdouJsBridge.isValidPageToken("", ""))
    }
}
