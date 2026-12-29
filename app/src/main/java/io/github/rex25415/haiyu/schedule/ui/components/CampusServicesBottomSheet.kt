package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.CampusContactEntry
import io.github.rex25415.haiyu.schedule.data.CampusDirectoryFeed
import io.github.rex25415.haiyu.schedule.data.CampusGuideEntry
import io.github.rex25415.haiyu.schedule.data.CampusNoticeMatcher
import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusOfficialFeed
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.NoticeSeen
import io.github.rex25415.haiyu.schedule.data.OfficialPortalLink
import io.github.rex25415.haiyu.schedule.sync.PortalMessageItem
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSlidingTabRow
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial

private val NOTICE_CATEGORIES = listOf("全部", "考试/考核", "选课/重修", "成绩/学籍", "教学通知")

private fun noticeCategoryShortLabel(category: String): String = when (category) {
    "考试/考核" -> "考试"
    "选课/重修" -> "选课"
    "成绩/学籍" -> "成绩"
    "教学通知" -> "教学"
    else -> category
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusServicesBottomSheet(
    currentWeek: Int,
    totalWeeks: Int,
    semesterStartDate: String,
    academicYearLabel: String,
    onOpenUrl: (title: String, url: String) -> Unit,
    onOpenWebSyncPortal: () -> Unit,
    onAddNoticeAsTask: (CampusNoticeItem) -> Unit,
    onDismiss: () -> Unit,
    onCopyPhone: ((label: String, phone: String) -> Unit)? = null,
    onOpenClassTimetableWeb: (() -> Unit)? = null,
    onFetchPortalMessages: (suspend () -> Result<List<PortalMessageItem>>)? = null
) {
    val context = LocalContext.current
    val repo = remember(context) { AppRepository.getInstance(context) }
    val snapshot by repo.state.collectAsStateWithLifecycle()
    var activeSectionTab by remember { mutableIntStateOf(0) } // 0=教务公告, 1=电话与指南, 2=站内消息
    // 组合期只读内存预热结果，绝不同步读盘/解码；磁盘缓存由冷启动 IO 预热或 fetchOfficialFeed 的 IO 路径加载。
    val initialFeed = remember(context) { CampusOfficialService.peekMemoryFeed() }
    var feed by remember { mutableStateOf<CampusOfficialFeed?>(initialFeed) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf("全部") }
    var showOnlyRelated by remember { mutableStateOf(false) }

    // 通讯录与办事指南状态（jwc.gdou.edu.cn 公开页，免登录，按需切到 Tab 1 时加载）
    var directoryFeed by remember { mutableStateOf<CampusDirectoryFeed?>(CampusOfficialService.peekMemoryDirectory()) }
    var isLoadingDirectory by remember { mutableStateOf(false) }
    var directoryError by remember { mutableStateOf<String?>(null) }
    var directoryRefreshNonce by remember { mutableIntStateOf(0) }
    var directoryQuery by remember { mutableStateOf("") }
    var directoryFilter by remember { mutableIntStateOf(0) } // 0=全部, 1=各学院, 2=教务部, 3=指南/培养方案

    // 正方站内消息状态（按需切到 Tab 2 时只读拉取）
    var portalMessages by remember { mutableStateOf<List<PortalMessageItem>?>(null) }
    var isLoadingMessages by remember { mutableStateOf(false) }
    var portalMessagesError by remember { mutableStateOf<String?>(null) }
    var portalMessagesNonce by remember { mutableIntStateOf(0) }
    // Snapshot the "new" keys for this sheet session. They stay visible until the user marks
    // everything read or closes the sheet, even after the repository's seen keys are updated.
    var sessionNewNoticeKeys by remember {
        mutableStateOf(
            if (NoticeSeen.hasSeenHistory(snapshot.settings.lastSeenNoticeKeys)) {
                NoticeSeen.newNoticeKeys(initialFeed, snapshot.settings.lastSeenNoticeKeys).toSet()
            } else {
                emptySet()
            }
        )
    }
    var baselineNoticeCount by remember { mutableStateOf<Int?>(null) }

    fun markLoadedNoticesSeen() {
        val urls = feed?.notices.orEmpty().map { it.url }
        if (urls.isNotEmpty()) {
            repo.updateSettings { current ->
                current.copy(
                    lastSeenNoticeKeys = NoticeSeen.mergeSeenKeys(
                        existingKeys = current.lastSeenNoticeKeys,
                        newlySeenKeys = urls
                    )
                )
            }
        }
        sessionNewNoticeKeys = emptySet()
    }

    fun dismissAfterMarkingSeen() {
        markLoadedNoticesSeen()
        onDismiss()
    }

    LaunchedEffect(refreshNonce) {
        isLoading = true
        errorMsg = null
        val force = refreshNonce > 0
        val result = CampusOfficialService.fetchOfficialFeed(context, forceRefresh = force)
        result.onSuccess { fetched ->
            feed = fetched
            val seenNow = repo.state.value.settings.lastSeenNoticeKeys
            if (!NoticeSeen.hasSeenHistory(seenNow)) {
                // First successful feed: establish the read baseline so historical notices are
                // not presented as an alarming batch of "new" items on a fresh install.
                val urls = fetched.notices.map { it.url }
                if (urls.isNotEmpty()) {
                    repo.updateSettings { current ->
                        current.copy(
                            lastSeenNoticeKeys = NoticeSeen.mergeSeenKeys(
                                existingKeys = current.lastSeenNoticeKeys,
                                newlySeenKeys = urls
                            )
                        )
                    }
                }
                sessionNewNoticeKeys = emptySet()
                baselineNoticeCount = fetched.notices.size.takeIf { it > 0 }
            } else {
                sessionNewNoticeKeys = NoticeSeen.newNoticeKeys(fetched.notices, seenNow).toSet()
                baselineNoticeCount = null
            }
        }.onFailure { err ->
            if (feed == null || feed?.notices.isNullOrEmpty()) {
                errorMsg = err.message ?: "无法连接教务部官网"
            }
        }
        isLoading = false
    }

    LaunchedEffect(activeSectionTab, directoryRefreshNonce) {
        if (activeSectionTab != 1) return@LaunchedEffect
        val force = directoryRefreshNonce > 0
        if (!force && directoryFeed != null && (directoryFeed!!.contacts.isNotEmpty() || directoryFeed!!.guides.isNotEmpty())) {
            return@LaunchedEffect
        }
        isLoadingDirectory = true
        directoryError = null
        CampusOfficialService.fetchCampusDirectory(context, forceRefresh = force)
            .onSuccess { directoryFeed = it }
            .onFailure { err ->
                if (directoryFeed == null) directoryError = err.message ?: "无法连接教务部公开页"
            }
        isLoadingDirectory = false
    }

    LaunchedEffect(activeSectionTab, portalMessagesNonce) {
        if (activeSectionTab != 2 || onFetchPortalMessages == null) return@LaunchedEffect
        val force = portalMessagesNonce > 0
        if (!force && portalMessages != null) return@LaunchedEffect
        isLoadingMessages = true
        portalMessagesError = null
        onFetchPortalMessages()
            .onSuccess { portalMessages = it }
            .onFailure { err -> portalMessagesError = err.message ?: "暂未拉取到正方站内消息" }
        isLoadingMessages = false
    }

    val notices = feed?.notices.orEmpty()
    // 相关性索引只在本人课表/考试/实践数据变化时重建；公告标题匹配也只在公告列表变化时重算。
    val matchProfile = remember(snapshot.courses, snapshot.exams, snapshot.practiceCourses) {
        CampusNoticeMatcher.buildProfile(
            courses = snapshot.courses,
            exams = snapshot.exams,
            practiceCourses = snapshot.practiceCourses
        )
    }
    val matchResults = remember(notices, matchProfile) {
        CampusNoticeMatcher.matchAll(notices, matchProfile)
    }
    val filteredNotices = remember(notices, selectedCategory) {
        if (selectedCategory == "全部") notices
        else notices.filter { it.categoryLabel == selectedCategory }
    }
    val relatedTotalCount = remember(notices, matchResults) {
        notices.count { matchResults[it.url]?.related == true }
    }
    val relatedInCategoryCount = remember(filteredNotices, matchResults) {
        filteredNotices.count { matchResults[it.url]?.related == true }
    }
    val showOnlyRelatedEffective = showOnlyRelated && relatedTotalCount > 0
    val displayedNotices = remember(filteredNotices, showOnlyRelatedEffective, matchResults) {
        if (showOnlyRelatedEffective) {
            filteredNotices.filter { matchResults[it.url]?.related == true }
        } else {
            filteredNotices
        }
    }
    // 未启用「只看相关」时保持既有的最多 15 条；启用后展示当前分类的全部相关公告，保证与“相关 N 条”一致。
    val visibleNotices = remember(displayedNotices, showOnlyRelatedEffective) {
        if (showOnlyRelatedEffective) displayedNotices else displayedNotices.take(15)
    }
    LaunchedEffect(relatedTotalCount) {
        if (relatedTotalCount == 0) showOnlyRelated = false
    }

    val portals = CampusOfficialService.OFFICIAL_PORTALS
    val portalRows = remember(portals) { portals.chunked(3) }

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = { dismissAfterMarkingSeen() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = HaiyuEditorial.PageHorizontal, end = HaiyuEditorial.PageHorizontal, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    EditorialSheetHeader(
                        overline = "直连官网 · 第 $currentWeek/$totalWeeks 周",
                        title = "广海官方服务与公告",
                        trailing = {
                            val tabBusy = when (activeSectionTab) {
                                1 -> isLoadingDirectory
                                2 -> isLoadingMessages
                                else -> isLoading
                            }
                            IconButton(
                                onClick = {
                                    when (activeSectionTab) {
                                        1 -> if (!isLoadingDirectory) directoryRefreshNonce++
                                        2 -> if (!isLoadingMessages) portalMessagesNonce++
                                        else -> if (!isLoading) refreshNonce++
                                    }
                                },
                                enabled = !tabBusy,
                                modifier = Modifier.size(48.dp)
                            ) {
                                if (tabBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .semantics { contentDescription = "正在刷新" },
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "刷新当前页"
                                    )
                                }
                            }
                        }
                    )
                    Text(
                        text = "直连广海教务与校园官网 · 免重复登录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val sectionTabs = if (onFetchPortalMessages != null) {
                        listOf("教务公告", "电话与指南", "站内消息")
                    } else {
                        listOf("教务公告", "电话与指南")
                    }
                    EditorialSlidingTabRow(
                        tabs = sectionTabs,
                        selectedIndex = activeSectionTab.coerceIn(0, sectionTabs.lastIndex),
                        onSelect = { activeSectionTab = it }
                    )
                }
            }

            if (activeSectionTab == 0) {
            // Official Calendar Cross-Check & Quick Link Card
            item {
                val cal = feed?.latestCalendar
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = cal?.title ?: "广东海洋大学官方校历对照",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "本机：${academicYearLabel}（始于 $semesterStartDate）" +
                                        if (cal != null && cal.publishDate.isNotBlank()) "\n校方 ${cal.publishDate} 发布" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    lineHeight = 14.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button, onClickLabel = "打开官方校历") {
                                        val targetUrl = cal?.sheetImageUrl?.takeIf { it.isNotBlank() }
                                            ?: cal?.articleUrl
                                            ?: CampusOfficialService.URL_JWC_CALENDAR
                                        val label = if (cal?.sheetImageUrl?.isNotBlank() == true) "校历原表图" else "官方校历"
                                        onOpenUrl(label, targetUrl)
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = if (cal?.sheetImageUrl?.isNotBlank() == true) "看校历原表" else "官方校历页",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button, onClickLabel = "打开正方教务") {
                                        dismissAfterMarkingSeen()
                                        onOpenWebSyncPortal()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.School,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "正方教务（评教 / 选课 / 查分）",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (onOpenClassTimetableWeb != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button, onClickLabel = "查询全校班级课表") {
                                            dismissAfterMarkingSeen()
                                            onOpenClassTimetableWeb()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "全校班级课表",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Verified Official GDOU Portals Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "校内官方常用门户",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    portalRows.forEach { rowItems ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowItems.forEachIndexed { idx, portal ->
                                PortalQuickTile(
                                    portal = portal,
                                    accentVariant = idx,
                                    onClick = { onOpenUrl(portal.title, portal.url) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Academic Affairs Notice Stream Header + Category Filter Chips
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sessionNewNoticeKeys.isNotEmpty()) {
                        // SC-12 / SM-16：降噪为 surfaceContainerLow + 左侧 3dp primary 竖条 + 48dp 轻量文字按钮。
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                HaiyuEditorial.Hairline,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 10.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Campaign,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "新公告 ${sessionNewNoticeKeys.size} 条",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = { markLoadedNoticesSeen() },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "全部标为已读",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    } else if (baselineNoticeCount != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "已同步 ${baselineNoticeCount} 条公告，后续新增会标为「新」",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "教务部最新公告",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClickLabel = "打开教务部通知公告官网列表") {
                                    onOpenUrl("教务部通知公告", CampusOfficialService.URL_JWC_NOTICES)
                                }
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "查看官网全列表 ↗",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    // SC-03 / SC-12 / SM-16：单行可横滑 + 精简 2 字标签消除 4+1 孤儿；外盒 >=48dp 命中区。
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        NOTICE_CATEGORIES.forEach { cat ->
                            val sel = selectedCategory == cat
                            Box(
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                FilterChip(
                                    selected = sel,
                                    onClick = { selectedCategory = cat },
                                    shape = RoundedCornerShape(10.dp),
                                    leadingIcon = if (sel) {
                                        {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    label = {
                                        Text(
                                            text = noticeCategoryShortLabel(cat),
                                            fontSize = 12.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                )
                            }
                        }
                    }
                    if (matchProfile.hasAnyData) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                FilterChip(
                                    selected = showOnlyRelatedEffective,
                                    enabled = relatedTotalCount > 0,
                                    onClick = { showOnlyRelated = !showOnlyRelatedEffective },
                                    shape = RoundedCornerShape(10.dp),
                                    leadingIcon = if (showOnlyRelatedEffective) {
                                        {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    ),
                                    label = {
                                        Text(
                                            text = "只看与我相关",
                                            fontSize = 12.sp,
                                            fontWeight = if (showOnlyRelatedEffective) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                )
                            }
                            Text(
                                text = "相关 $relatedInCategoryCount 条",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (relatedInCategoryCount > 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }
                    }
                }
            }

            if (isLoading && notices.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "正在读取广海教务部最新公告...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (errorMsg != null && notices.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = errorMsg!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { refreshNonce++ }) {
                                    Text("重新拉取", fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = {
                                    onOpenUrl("教务部通知", CampusOfficialService.URL_JWC_NOTICES)
                                }) {
                                    Text("浏览器打开官网", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            } else if (displayedNotices.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (showOnlyRelatedEffective) {
                                "该分类暂无与你相关的公告，可切换分类或关闭「只看与我相关」"
                            } else {
                                "该分类近期暂无公告，切换「全部」查看最新通知"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(visibleNotices, key = { it.url }) { notice ->
                    NoticeStreamCard(
                        notice = notice,
                        matchResult = matchResults[notice.url],
                        isNew = notice.url.trim() in sessionNewNoticeKeys,
                        onOpenArticle = { onOpenUrl(notice.title, notice.url) },
                        onAddAsTask = {
                            dismissAfterMarkingSeen()
                            onAddNoticeAsTask(notice)
                        }
                    )
                }
            }
            } else if (activeSectionTab == 1) {
                // ===== TAB 1: Public jwc.gdou.edu.cn Office Contacts & Guides (Zero-Auth!) =====
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = directoryQuery,
                            onValueChange = { directoryQuery = it },
                            placeholder = { Text("搜学院、科室、缓考、成绩复核、培养方案...", fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            listOf("全部", "各学院教务办", "教务部科室", "办事指南/培养方案").forEachIndexed { idx, lbl ->
                                val sel = directoryFilter == idx
                                Box(modifier = Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                    FilterChip(
                                        selected = sel,
                                        onClick = { directoryFilter = idx },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        label = {
                                            Text(
                                                text = lbl,
                                                fontSize = 12.sp,
                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            text = "直连广海教务部公开页（免登录）· 手机拨打校内座机请加湛江区号 0759（点击电话仅复制，不自动拨号）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                val q = directoryQuery.trim()
                val allContacts = directoryFeed?.contacts.orEmpty()
                val allGuides = directoryFeed?.guides.orEmpty()
                val filteredContacts = allContacts.filter { c ->
                    val groupMatch = when (directoryFilter) {
                        1 -> c.group == "学院"
                        2 -> c.group == "教务部"
                        3 -> false
                        else -> true
                    }
                    val qMatch = q.isEmpty() ||
                        c.department.contains(q, ignoreCase = true) ||
                        c.person.contains(q, ignoreCase = true) ||
                        c.location.contains(q, ignoreCase = true) ||
                        c.phone.contains(q, ignoreCase = true)
                    groupMatch && qMatch
                }
                val filteredGuides = allGuides.filter { g ->
                    val groupMatch = directoryFilter == 0 || directoryFilter == 3
                    val qMatch = q.isEmpty() ||
                        g.title.contains(q, ignoreCase = true) ||
                        g.category.contains(q, ignoreCase = true)
                    groupMatch && qMatch
                }
                if (isLoadingDirectory && allContacts.isEmpty() && allGuides.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "正在读取广海教务部通讯录与办事指南...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else if (directoryError != null && allContacts.isEmpty() && allGuides.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(directoryError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                OutlinedButton(onClick = { directoryRefreshNonce++ }) {
                                    Text("重新拉取", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                } else if (filteredContacts.isEmpty() && filteredGuides.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "未找到匹配条目，换个关键词试试（如「缓考」「水产」「考试管理科」）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    if (filteredContacts.isNotEmpty()) {
                        items(filteredContacts, key = { "${it.group}|${it.department}|${it.person}|${it.phone}" }) { contact ->
                            CampusContactCard(
                                contact = contact,
                                onCopyPhone = {
                                    val copyNum = if (contact.phone.startsWith("0759")) contact.phone else "0759-${contact.phone}"
                                    onCopyPhone?.invoke(contact.department, copyNum)
                                }
                            )
                        }
                    }
                    if (filteredGuides.isNotEmpty()) {
                        item {
                            Text(
                                text = "高频办事指南与培养方案（${filteredGuides.size} 项）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        items(filteredGuides, key = { it.url }) { guide ->
                            CampusGuideCard(
                                guide = guide,
                                onOpen = { onOpenUrl(guide.title, guide.url) }
                            )
                        }
                    }
                }
            } else {
                // ===== TAB 2: Zhengfang Internal Portal Messages (Read-Only, User-Triggered) =====
                val msgs = portalMessages
                if (isLoadingMessages && msgs == null) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "正在读取正方站内消息提醒...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else if (portalMessagesError != null && msgs.isNullOrEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = portalMessagesError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { portalMessagesNonce++ }) {
                                        Text("重新拉取", fontSize = 12.sp)
                                    }
                                    OutlinedButton(onClick = {
                                        dismissAfterMarkingSeen()
                                        onOpenWebSyncPortal()
                                    }) {
                                        Text("前往教务页登录", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                } else if (msgs.isNullOrEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "当前正方站内暂无新消息提醒",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "正方教务站内消息提醒（最近 ${msgs.size} 条 · 只读）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(msgs, key = { it.id }) { msg ->
                        PortalMessageCard(
                            msg = msg,
                            onAddAsTask = {
                                dismissAfterMarkingSeen()
                                onAddNoticeAsTask(
                                    CampusNoticeItem(
                                        title = msg.title.ifBlank { msg.content.take(36) },
                                        date = msg.time.take(10),
                                        url = CampusOfficialService.URL_JWC_NOTICES,
                                        categoryLabel = "站内消息"
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CampusContactCard(
    contact: CampusContactEntry,
    onCopyPhone: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = contact.department,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = if (contact.group == "教务部") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = contact.group,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (contact.group == "教务部") MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                val meta = listOfNotNull(
                    contact.person.takeIf { it.isNotBlank() },
                    contact.location.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClickLabel = "复制${contact.department}电话", onClick = onCopyPhone)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = contact.phone,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun CampusGuideCard(
    guide: CampusGuideEntry,
    onOpen: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "在浏览器查看${guide.title}", onClick = onOpen)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = guide.category,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (guide.date.isNotBlank()) {
                        Text(
                            text = guide.date,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = guide.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.OpenInBrowser,
                contentDescription = "打开原文",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun PortalMessageCard(
    msg: PortalMessageItem,
    onAddAsTask: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = if (msg.isUnread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = msg.time.ifBlank { "正方消息" },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (msg.isUnread) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(5.dp)
                        ) {
                            Text(
                                text = "未读",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClickLabel = "记为 DDL", onClick = onAddAsTask)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddTask,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "记 DDL",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            Text(
                text = msg.title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (msg.content.isNotBlank()) {
                Text(
                    text = msg.content,
                    style = MaterialTheme.typography.labelSmall,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PortalQuickTile(
    portal: OfficialPortalLink,
    accentVariant: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val icon: ImageVector = when (portal.id) {
        "calendar" -> Icons.Rounded.CalendarMonth
        "one_stop" -> Icons.Rounded.Public
        "logistics" -> Icons.Rounded.Build
        "chaoxing" -> Icons.Rounded.Computer
        "library" -> Icons.AutoMirrored.Rounded.MenuBook
        else -> Icons.Rounded.LockOpen
    }
    // SC-12 / SM-17：门户格统一为 surfaceContainerLowest + 0.55f 发丝线 + 克制单色图标底框（14dp / 10dp 圆角）。
    val iconBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    val iconTint = MaterialTheme.colorScheme.primary

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            HaiyuEditorial.Hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "打开${portal.title}", onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = iconBg,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = portal.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = portal.subtitle,
                fontSize = 10.5.sp,
                lineHeight = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NoticeStreamCard(
    notice: CampusNoticeItem,
    matchResult: CampusNoticeMatcher.MatchResult? = null,
    isNew: Boolean = false,
    onOpenArticle: () -> Unit,
    onAddAsTask: () -> Unit
) {
    // SM-16：消除硬编码亮琥珀色，改为主题语义 token（暗色模式自动适配）。
    val (tagBg, tagFg) = when (notice.categoryLabel) {
        "考试/考核" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        "选课/重修" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "成绩/学籍" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "在浏览器打开公告原文", onClick = onOpenArticle)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (notice.date.isNotBlank()) {
                        Text(
                            text = notice.date,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(color = tagBg, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = notice.categoryLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = tagFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                    if (isNew) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(10.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = "新",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "把这条公告记为作业或事务 DDL",
                            onClick = onAddAsTask
                        )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddTask,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "记 DDL",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            val matchBadge = matchResult?.badgeText
            if (matchBadge != null) {
                val direct = matchResult?.relevance == CampusNoticeMatcher.Relevance.DIRECT
                Surface(
                    color = if (direct) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(6.dp),
                    border = if (direct) null else BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = if (direct) Icons.Rounded.Check else Icons.Rounded.Info,
                            contentDescription = null,
                            tint = if (direct) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = matchBadge,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (direct) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = notice.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.OpenInBrowser,
                    contentDescription = "打开原文",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(15.dp).padding(top = 2.dp)
                )
            }
        }
    }
}
