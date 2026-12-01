package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ArticleItem
import com.example.model.BranchInfo
import com.example.model.CustomFeedInfo
import com.example.model.FeedDensity
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.SubscriptionInfo
import com.example.model.SyncSummary
import com.example.model.UserPreferences
import com.example.ui.components.ArticleRow
import com.example.ui.components.BranchInputDialog
import com.example.ui.components.CreateCustomFeedDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    articles: List<ArticleItem>,
    branches: List<BranchInfo>,
    subscriptions: List<SubscriptionInfo>,
    customFeeds: List<CustomFeedInfo>,
    feedScope: FeedScope,
    sortOrder: FeedSortOrder,
    preferences: UserPreferences,
    totalCount: Int = articles.size,
    totalUnreadCount: Int,
    isSyncing: Boolean,
    lastSyncSummary: SyncSummary?,
    onSelectScope: (FeedScope) -> Unit,
    onSelectSortOrder: (FeedSortOrder) -> Unit,
    onSelectDensity: (FeedDensity) -> Unit,
    onRefresh: () -> Unit,
    onMarkAllRead: () -> Unit,
    onArticleClick: (ArticleItem) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onToggleRead: (String, Boolean) -> Unit,
    onAutoMarkScrolledRead: (List<String>) -> Unit,
    onLoadMore: () -> Unit = {},
    onCreateBranch: (String) -> Unit = {},
    onOpenBranchManager: (Long?) -> Unit = {},
    onCreateCustomFeed: (String, List<Long>, List<Long>, Boolean) -> Unit,
    onDeleteCustomFeed: (Long) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenSubscriptionDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showMoreMenu by remember { mutableStateOf(false) }
    var showBranchSwitcherSheet by remember { mutableStateOf(false) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var showCreateBranchDialog by remember { mutableStateOf(false) }
    var showCreateCustomFeed by remember { mutableStateOf(false) }
    var branchSearchQuery by remember { mutableStateOf("") }
    var dismissErrorBanner by remember(lastSyncSummary) { mutableStateOf(false) }

    val listState = rememberLazyListState()
    var maxPassedIndex by remember(feedScope, sortOrder) { mutableIntStateOf(-1) }

    LaunchedEffect(feedScope, sortOrder) {
        if (listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(listState.firstVisibleItemIndex, preferences.autoMarkReadOnScroll, articles) {
        if (preferences.autoMarkReadOnScroll) {
            val currentFirst = listState.firstVisibleItemIndex
            if (currentFirst > maxPassedIndex + 1 && articles.isNotEmpty()) {
                val start = (maxPassedIndex + 1).coerceAtLeast(0)
                val end = (currentFirst - 1).coerceAtMost(articles.lastIndex)
                if (start <= end) {
                    val toMark = articles.subList(start, end + 1)
                        .filter { !it.isRead }
                        .map { it.id }
                    if (toMark.isNotEmpty()) {
                        onAutoMarkScrolledRead(toMark)
                    }
                }
                maxPassedIndex = currentFirst - 1
            }
        }
    }

    LaunchedEffect(listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index, articles.size, totalCount) {
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (articles.isNotEmpty() && articles.size < totalCount && lastVisible >= articles.size - 10) {
            onLoadMore()
        }
    }

    val scopeTitle = when (feedScope) {
        is FeedScope.All -> "//all"
        is FeedScope.UnreadOnly -> "Unread"
        is FeedScope.Branch -> feedScope.handle
        is FeedScope.Subscription -> feedScope.title
        is FeedScope.CustomFeed -> feedScope.name
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    branchSearchQuery = ""
                                    showBranchSwitcherSheet = true
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("branch_switcher_trigger"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = scopeTitle,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = if (feedScope is FeedScope.All || feedScope is FeedScope.Branch) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "Switch branch",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Text(
                                    text = "$totalCount items · $totalUnreadCount unread",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onOpenSearch,
                            modifier = Modifier.testTag("feed_search_button")
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = "Search collected articles")
                        }

                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier.testTag("feed_more_button")
                            ) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Feed options")
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Refresh all feeds") },
                                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onRefresh()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Mark view as read") },
                                    leadingIcon = { Icon(Icons.Filled.DoneAll, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onMarkAllRead()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Manage branches") },
                                    leadingIcon = { Icon(Icons.Filled.Hub, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenBranchManager((feedScope as? FeedScope.Branch)?.branchId)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Filter by source") },
                                    leadingIcon = { Icon(Icons.Filled.FilterList, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSourcesSheet = true
                                    }
                                )
                                HorizontalDivider()
                                FeedSortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text("Sort: ${order.label}") },
                                        leadingIcon = {
                                            if (order == sortOrder) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onSelectSortOrder(order)
                                        }
                                    )
                                }
                                HorizontalDivider()
                                FeedDensity.entries.forEach { density ->
                                    DropdownMenuItem(
                                        text = { Text("Density: ${density.label}") },
                                        leadingIcon = {
                                            if (preferences.feedDensity == density) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onSelectDensity(density)
                                        }
                                    )
                                }
                            }
                        }
                    }
                )

                // Hot / New segmented toggle bar + quick branch manager trigger
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                width = 0.5.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SortTogglePill(
                            label = "Hot",
                            icon = Icons.Filled.LocalFireDepartment,
                            selected = sortOrder == FeedSortOrder.HOT,
                            onClick = { onSelectSortOrder(FeedSortOrder.HOT) },
                            testTag = "sort_toggle_hot"
                        )
                        SortTogglePill(
                            label = "New",
                            icon = Icons.Filled.Schedule,
                            selected = sortOrder == FeedSortOrder.NEW,
                            onClick = { onSelectSortOrder(FeedSortOrder.NEW) },
                            testTag = "sort_toggle_new"
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (sortOrder != FeedSortOrder.HOT && sortOrder != FeedSortOrder.NEW) {
                            Text(
                                text = sortOrder.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable {
                                    onOpenBranchManager((feedScope as? FeedScope.Branch)?.branchId)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("feed_manage_branches_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Manage branches",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Branches",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Quick branch chips strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScopeTabChip(
                        label = "//all",
                        selected = feedScope is FeedScope.All,
                        onClick = { onSelectScope(FeedScope.All) },
                        testTag = "scope_all"
                    )
                    ScopeTabChip(
                        label = if (totalUnreadCount > 0) "Unread ($totalUnreadCount)" else "Unread",
                        selected = feedScope is FeedScope.UnreadOnly,
                        onClick = { onSelectScope(FeedScope.UnreadOnly) },
                        testTag = "scope_unread"
                    )
                    branches.forEach { branch ->
                        val label = if (branch.unreadCount > 0) {
                            "${branch.handle} (${branch.unreadCount})"
                        } else {
                            branch.handle
                        }
                        ScopeTabChip(
                            label = label,
                            selected = feedScope is FeedScope.Branch && feedScope.branchId == branch.id,
                            onClick = {
                                onSelectScope(FeedScope.Branch(branch.id, branch.slug, branch.name))
                            },
                            testTag = "scope_branch_${branch.slug}"
                        )
                    }
                    customFeeds.forEach { cf ->
                        ScopeTabChip(
                            label = "★ ${cf.name}",
                            selected = feedScope is FeedScope.CustomFeed && feedScope.customFeedId == cf.id,
                            onClick = { onSelectScope(FeedScope.CustomFeed(cf.id, cf.name)) },
                            testTag = "scope_custom_${cf.id}"
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { showCreateBranchDialog = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("feed_create_branch_chip"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = "Create branch",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "//branch",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (isSyncing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                } else {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val failedCount = lastSyncSummary?.failedFeeds?.size ?: 0
            if (failedCount > 0 && !dismissErrorBanner) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$failedCount feed(s) failed to sync. Cached items remain readable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRefresh) {
                        Text("Retry", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                    TextButton(onClick = { dismissErrorBanner = true }) {
                        Text("Hide", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = isSyncing && articles.isNotEmpty(),
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    isSyncing && articles.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Fetching branch feeds…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    articles.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Filled.RssFeed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = if (feedScope is FeedScope.Branch) {
                                        "No stories in ${feedScope.handle} yet"
                                    } else {
                                        "No articles match this view"
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (feedScope is FeedScope.Branch) {
                                        "Assign existing sources to ${feedScope.handle}, refresh feeds, or discover new publications."
                                    } else {
                                        "Refresh your subscriptions, switch branches, or discover new feeds."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (feedScope is FeedScope.Branch) {
                                        OutlinedButton(onClick = { onOpenBranchManager(feedScope.branchId) }) {
                                            Text("Assign Sources")
                                        }
                                    } else {
                                        OutlinedButton(onClick = onRefresh) {
                                            Text("Refresh")
                                        }
                                    }
                                    Button(onClick = onOpenDiscover) {
                                        Text("Discover Feeds")
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("unified_feed_list"),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(
                                items = articles,
                                key = { it.id }
                            ) { article ->
                                ArticleRow(
                                    article = article,
                                    preferences = preferences,
                                    onArticleClick = { onArticleClick(article) },
                                    onToggleBookmark = { onToggleBookmark(article.id) },
                                    onToggleRead = { onToggleRead(article.id, !article.isRead) },
                                    showSourcePrefix = feedScope !is FeedScope.Subscription,
                                    showBranchAttribution = feedScope !is FeedScope.Branch
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBranchSwitcherSheet) {
        val q = branchSearchQuery.trim().lowercase()
        val filteredBranches = remember(branches, q) {
            if (q.isBlank()) {
                branches
            } else {
                branches.filter {
                    it.handle.lowercase().contains(q) || it.name.lowercase().contains(q)
                }
            }
        }

        ModalBottomSheet(
            onDismissRequest = { showBranchSwitcherSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Switch Branch", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                showBranchSwitcherSheet = false
                                showCreateBranchDialog = true
                            },
                            modifier = Modifier.testTag("switcher_create_branch")
                        ) {
                            Text("+ //branch")
                        }
                        TextButton(
                            onClick = {
                                showBranchSwitcherSheet = false
                                onOpenBranchManager((feedScope as? FeedScope.Branch)?.branchId)
                            },
                            modifier = Modifier.testTag("switcher_manage_branches")
                        ) {
                            Text("Manage")
                        }
                    }
                }

                if (branches.size > 5) {
                    OutlinedTextField(
                        value = branchSearchQuery,
                        onValueChange = { branchSearchQuery = it },
                        placeholder = { Text("Filter //branches…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("branch_switcher_search")
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(modifier = Modifier.heightIn(max = 440.dp)) {
                    item {
                        BranchSwitcherRow(
                            title = "//all",
                            subtitle = "Front page across ${branches.size} branches",
                            unreadCount = totalUnreadCount,
                            selected = feedScope is FeedScope.All,
                            onClick = {
                                onSelectScope(FeedScope.All)
                                showBranchSwitcherSheet = false
                            },
                            testTag = "switcher_item_all"
                        )
                        BranchSwitcherRow(
                            title = "Unread",
                            subtitle = "All unread items across active branches",
                            unreadCount = totalUnreadCount,
                            selected = feedScope is FeedScope.UnreadOnly,
                            onClick = {
                                onSelectScope(FeedScope.UnreadOnly)
                                showBranchSwitcherSheet = false
                            },
                            testTag = "switcher_item_unread"
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                    }

                    items(filteredBranches, key = { "sw_branch_${it.id}" }) { branch ->
                        BranchSwitcherRow(
                            title = branch.handle,
                            subtitle = "${branch.subscriptionCount} source(s)" +
                                if (!branch.name.equals(branch.slug, ignoreCase = true)) " · ${branch.name}" else "",
                            unreadCount = branch.unreadCount,
                            selected = feedScope is FeedScope.Branch && feedScope.branchId == branch.id,
                            onClick = {
                                onSelectScope(FeedScope.Branch(branch.id, branch.slug, branch.name))
                                showBranchSwitcherSheet = false
                            },
                            trailingAction = {
                                IconButton(
                                    onClick = {
                                        showBranchSwitcherSheet = false
                                        onOpenBranchManager(branch.id)
                                    }
                                ) {
                                    Icon(
                                        Icons.Filled.Tune,
                                        contentDescription = "Manage ${branch.handle}",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            testTag = "switcher_item_branch_${branch.slug}"
                        )
                    }

                    if (customFeeds.isNotEmpty()) {
                        item {
                            Text(
                                text = "CUSTOM VIEWS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        items(customFeeds, key = { "sw_cf_${it.id}" }) { cf ->
                            BranchSwitcherRow(
                                title = "★ ${cf.name}",
                                subtitle = "${cf.branchIds.size} branches · ${cf.subscriptionIds.size} sources",
                                unreadCount = null,
                                selected = feedScope is FeedScope.CustomFeed && feedScope.customFeedId == cf.id,
                                onClick = {
                                    onSelectScope(FeedScope.CustomFeed(cf.id, cf.name))
                                    showBranchSwitcherSheet = false
                                },
                                testTag = "switcher_item_custom_${cf.id}"
                            )
                        }
                    }

                    item {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showBranchSwitcherSheet = false
                                    showSourcesSheet = true
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .testTag("switcher_item_sources"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Browse by Individual Source", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${subscriptions.size} feeds",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSourcesSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSourcesSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Filter by Source", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = {
                        onSelectScope(FeedScope.All)
                        showSourcesSheet = false
                    }) {
                        Text("Back to //all")
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                LazyColumn {
                    items(subscriptions, key = { it.id }) { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectScope(FeedScope.Subscription(sub.id, sub.displayTitle))
                                    showSourcesSheet = false
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.displayTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (sub.isPaused) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                val subtitle = buildString {
                                    if (sub.branches.isNotEmpty()) {
                                        append(sub.branches.joinToString(" · ") { it.handle })
                                    } else {
                                        append("Unbranched")
                                    }
                                    if (sub.isPaused) {
                                        append(" · Paused")
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${sub.unreadCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            TextButton(onClick = {
                                showSourcesSheet = false
                                onOpenSubscriptionDetail(sub.id)
                            }) {
                                Text("Manage")
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    if (showCreateBranchDialog) {
        BranchInputDialog(
            title = "Create //branch",
            confirmLabel = "Create",
            onDismiss = { showCreateBranchDialog = false },
            onConfirm = { name ->
                onCreateBranch(name)
                showCreateBranchDialog = false
            }
        )
    }

    if (showCreateCustomFeed) {
        CreateCustomFeedDialog(
            branches = branches,
            subscriptions = subscriptions,
            onDismiss = { showCreateCustomFeed = false },
            onCreate = { name, branchIds, subIds, unreadOnly ->
                onCreateCustomFeed(name, branchIds, subIds, unreadOnly)
                showCreateCustomFeed = false
            }
        )
    }
}

@Composable
private fun SortTogglePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg
        )
    }
}

@Composable
private fun BranchSwitcherRow(
    title: String,
    subtitle: String,
    unreadCount: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    trailingAction: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                else MaterialTheme.colorScheme.surface
            )
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (unreadCount != null && unreadCount > 0) {
            Text(
                text = "$unreadCount",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
        if (trailingAction != null) {
            trailingAction()
        } else {
            Spacer(modifier = Modifier.width(8.dp))
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun ScopeTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            maxLines = 1
        )
    }
}
