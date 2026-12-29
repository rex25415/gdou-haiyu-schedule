package io.github.rex25415.haiyu.schedule.sync

/**
 * 正方教务已知的固定默认端点（与菜单 clickMenu 暴露的地址同构）。
 *
 * v4 策略：options / 成绩 / 考试 / 等级考都先直连这些默认端点；拿到有效数据即刻返回，
 * 不再先串行等待 initMenu 菜单发现。只有默认端点返回失败、无权限、评教拦截或空数据时，
 * 才回退到菜单发现 + 页面链接解析的旧候选探测逻辑（由 [GdouNativeSyncEngine] 内部处理）。
 */
internal object GdouSyncEndpoints {
    const val MENU = "/xtgl/index_initMenu.html?jsdm=xs"

    /** 学年学期 options 页面（校园网/WebVPN 均固定为此地址）。 */
    const val TERM_OPTIONS = "/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"

    /** 成绩查询默认候选（旧逻辑中默认回退列表的第一项）。 */
    const val GRADE_PRIMARY = "/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305005"

    /** 广海正方 V9 实测直通 200 的学生个人成绩查询端点（当 GRADE_PRIMARY 返回 910 时直接衔接，省去 HTML 预热）。 */
    const val GRADE_SECONDARY = "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005"

    /** 单科成绩平时/实验/期末分项与比例查询端点（按需只读、仅在用户点开单科成绩时触发）。 */
    const val GRADE_BREAKDOWN = "/cjcx/cjcx_cxCjxqGjh.html?gnmkdm=N305005"

    /** 官方培养方案与毕业学分审计端点（按需只读）。 */
    const val ACADEMIC_AUDIT = "/xsxy/xsxyqk_cxXsxyqkIndex.html?gnmkdm=N105515&layout=default"

    /** 正方站内消息提醒只读 JSON 端点。 */
    const val PORTAL_MESSAGES = "/xtgl/index_cxDbsy.html?doType=query"

    /** 正方站内全校班级课表查询网页入口（供官网只读浏览器直达）。 */
    const val CLASS_TIMETABLE_WEB = "/kbdy/bjkbdy_cxBjkbdyIndex.html?gnmkdm=N214505&layout=default"

    /** 成绩页 HTML 预热地址（仅在回退路径中用于提取页面内动态候选）。 */
    const val GRADE_WARMUP_PAGE = "/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005&layout=default"

    /** 考试查询默认候选（旧逻辑中默认回退列表的第一项）。 */
    const val EXAM_PRIMARY = "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"

    /** 考试页 HTML 预热地址（仅在回退路径中使用）。 */
    const val EXAM_WARMUP_PAGE = "/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105&layout=default"

    /** 等级考默认候选：两个已知 gnmkdm 代码，均来自原默认列表。 */
    const val LEVEL_EXAM_PRIMARY = "/cjcx/djkscx_cxXsDjksxxIndex.html?doType=query&gnmkdm=N305010"
    const val LEVEL_EXAM_SECONDARY = "/cjcx/djkscx_cxXsDjksxxIndex.html?doType=query&gnmkdm=N358115"

    /** 成绩查询的完整默认候选（与原实现顺序保持一致）。 */
    val defaultGradeEndpoints: List<String> = listOf(
        GRADE_PRIMARY,
        "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005",
        "/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005",
        "/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305007",
        "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305007",
        "/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305007"
    )

    /** 考试查询的完整默认候选（与原实现顺序保持一致）。 */
    val defaultExamEndpoints: List<String> = listOf(
        EXAM_PRIMARY,
        "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358110"
    )

    val defaultLevelExamEndpoints: List<String> = listOf(
        LEVEL_EXAM_PRIMARY,
        LEVEL_EXAM_SECONDARY
    )
}

/**
 * 从持久存储恢复的成绩/考试端点白名单校验：只允许该模块的相对路径，
 * 不能带 scheme/host/换行/空白，避免被篡改的偏好文件把请求带去非广海域名。
 */
internal fun sanitizeWarmGradeEndpoint(raw: String?): String? {
    val s = raw?.trim().orEmpty()
    if (s.length !in 1..300) return null
    if (!s.startsWith("/cjcx/") || s.contains("djks")) return null
    if (s.contains("://") || s.contains("\\") || s.any { it.isWhitespace() || it.isISOControl() }) return null
    return s
}

internal fun sanitizeWarmExamEndpoint(raw: String?): String? {
    val s = raw?.trim().orEmpty()
    if (s.length !in 1..300) return null
    if (!s.startsWith("/kwgl/") || !s.contains("kscx")) return null
    if (s.contains("://") || s.contains("\\") || s.any { it.isWhitespace() || it.isISOControl() }) return null
    return s
}
