package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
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
import io.github.rex25415.haiyu.schedule.data.CampusNoticeMatcher
import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusOfficialFeed
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.NoticeSeen
import io.github.rex25415.haiyu.schedule.data.OfficialPortalLink

private val NOTICE_CATEGORIES = listOf("全部", "考试/考核", "选课/重修", "成绩/学籍", "教学通知")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CampusServicesBottomSheet(
    currentWeek: Int,
    totalWeeks: Int,
    semesterStartDate: String,
    academicYearLabel: String,
    onOpenUrl: (title: String, url: String) -> Unit,
    onOpenWebSyncPortal: () -> Unit,
    onAddNoticeAsTask: (CampusNoticeItem) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember(context) { AppRepository.getInstance(context) }
    val snapshot by repo.state.collectAsStateWithLifecycle()
    // 组合期只读内存预热结果，绝不同步读盘/解码；磁盘缓存由冷启动 IO 预热或 fetchOfficialFeed 的 IO 路径加载。
    val initialFeed = remember(context) { CampusOfficialService.peekMemoryFeed() }
    var feed by remember { mutableStateOf<CampusOfficialFeed?>(initialFeed) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf("全部") }
    var showOnlyRelated by remember { mutableStateOf(false) }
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
        onDismissRequest = { dismissAfterMarkingSeen() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalance,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "广海官方服务与公告",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "直连广海教务与校园官网 · 免重复登录",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "第 $currentWeek/$totalWeeks 周",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = { if (!isLoading) refreshNonce++ },
                            enabled = !isLoading
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .semantics { contentDescription = "正在刷新教务公告" },
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "刷新教务公告"
                                )
                            }
                        }
                    }
                }
            }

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
                                    text = "本机设为 ${academicYearLabel} · 始于 $semesterStartDate" +
                                        if (cal != null && cal.publishDate.isNotBlank()) " · 校方\u00A0${cal.publishDate}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    lineHeight = 14.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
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
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(9.dp))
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
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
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
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    onClick = { markLoadedNoticesSeen() },
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "全部标为已读",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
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
                    // 公告分类自适应换行：窄屏 / 放大字号时整枚 FilterChip 换行，所有分类始终完整可见。
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        NOTICE_CATEGORIES.forEach { cat ->
                            val sel = selectedCategory == cat
                            FilterChip(
                                selected = sel,
                                onClick = { selectedCategory = cat },
                                modifier = Modifier.heightIn(min = 40.dp),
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
                                        text = cat,
                                        fontSize = 12.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }
                    if (matchProfile.hasAnyData) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = showOnlyRelatedEffective,
                                enabled = relatedTotalCount > 0,
                                onClick = { showOnlyRelated = !showOnlyRelatedEffective },
                                modifier = Modifier.heightIn(min = 40.dp),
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
    val (bg, tint) = when (accentVariant % 3) {
        0 -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f) to MaterialTheme.colorScheme.primary
        1 -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f) to MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f) to MaterialTheme.colorScheme.tertiary
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(13.dp),
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .clickable(role = Role.Button, onClickLabel = "打开${portal.title}", onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = bg,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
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
    val (tagBg, tagFg) = when (notice.categoryLabel) {
        "考试/考核" -> Color(0xFFFFF0DB) to Color(0xFF9A3412)
        "选课/重修" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "成绩/学籍" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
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
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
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
