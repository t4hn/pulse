package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ArticleItem
import com.example.model.CategoryInfo
import com.example.model.CustomFeedInfo
import com.example.model.FeedDensity
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.SubscriptionInfo
import com.example.model.SyncSummary
import com.example.model.UserPreferences
import com.example.ui.components.ArticleRow
import com.example.ui.components.CreateCustomFeedDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    articles: List<ArticleItem>,
    categories: List<CategoryInfo>,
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
    onCreateCustomFeed: (String, List<Long>, List<Long>, Boolean) -> Unit,
    onDeleteCustomFeed: (Long) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenSubscriptionDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var showCreateCustomFeed by remember { mutableStateOf(false) }
    var dismissErrorBanner by remember(lastSyncSummary) { mutableStateOf(false) }

    val listState = rememberLazyListState()
    var maxPassedIndex by remember(feedScope, sortOrder) { mutableIntStateOf(-1) }

    // Scroll-past auto-mark-read when enabled in Settings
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
        is FeedScope.All -> "PULSE"
        is FeedScope.UnreadOnly -> "Unread"
        is FeedScope.Category -> feedScope.categoryName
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
                        Column {
                            Text(
                                text = scopeTitle,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$totalCount items · $totalUnreadCount unread · ${sortOrder.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                                onClick = { showSortMenu = true },
                                modifier = Modifier.testTag("feed_sort_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort feed")
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false }
                            ) {
                                FeedSortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(order.label) },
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
                                            onSelectSortOrder(order)
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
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
                                    text = { Text("Filter by source") },
                                    leadingIcon = { Icon(Icons.Filled.FilterList, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSourcesSheet = true
                                    }
                                )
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

                // Compact scope strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScopeTabChip(
                        label = "All",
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
                    ScopeTabChip(
                        label = "Sources",
                        selected = feedScope is FeedScope.Subscription,
                        onClick = { showSourcesSheet = true },
                        testTag = "scope_sources"
                    )
                    categories.forEach { category ->
                        val label = if (category.unreadCount > 0) {
                            "${category.name} (${category.unreadCount})"
                        } else {
                            category.name
                        }
                        ScopeTabChip(
                            label = label,
                            selected = feedScope is FeedScope.Category && feedScope.categoryId == category.id,
                            onClick = { onSelectScope(FeedScope.Category(category.id, category.name)) },
                            testTag = "scope_cat_${category.id}"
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
                            .clickable { showCreateCustomFeed = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("create_custom_feed_chip"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = "Create custom feed",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Custom",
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
                                    text = "Fetching subscribed feeds…",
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
                                    text = "No articles match this view",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Refresh your subscriptions, switch filters, or discover new feeds.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(onClick = onRefresh) {
                                        Text("Refresh")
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
                                    showSourcePrefix = feedScope !is FeedScope.Subscription
                                )
                            }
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
                        Text("Show All")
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
                                    if (sub.categories.isNotEmpty()) {
                                        append(sub.categories.joinToString(", ") { it.name })
                                    }
                                    if (sub.isPaused) {
                                        if (isNotEmpty()) append(" · ")
                                        append("Paused")
                                    }
                                }
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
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

    if (showCreateCustomFeed) {
        CreateCustomFeedDialog(
            categories = categories,
            subscriptions = subscriptions,
            onDismiss = { showCreateCustomFeed = false },
            onCreate = { name, catIds, subIds, unreadOnly ->
                onCreateCustomFeed(name, catIds, subIds, unreadOnly)
                showCreateCustomFeed = false
            }
        )
    }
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
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag)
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
