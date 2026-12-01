package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.model.FeedScope
import com.example.model.LandingDestination
import com.example.ui.navigation.PulseRoute
import com.example.ui.screens.ArticleReaderScreen
import com.example.ui.screens.BranchManagerScreen
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SavedScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SubscriptionDetailScreen
import com.example.ui.theme.PulseTheme
import com.example.ui.viewmodel.DiscoverViewModel
import com.example.ui.viewmodel.PulseViewModel

internal data class TopLevelNavItem(
    val route: PulseRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PulseApp()
        }
    }
}

@Composable
fun PulseApp(
    pulseViewModel: PulseViewModel = viewModel(),
    discoverViewModel: DiscoverViewModel = viewModel()
) {
    val context = LocalContext.current
    val preferences by pulseViewModel.preferences.collectAsStateWithLifecycle()
    val branches by pulseViewModel.branches.collectAsStateWithLifecycle()
    val subscriptions by pulseViewModel.subscriptions.collectAsStateWithLifecycle()
    val customFeeds by pulseViewModel.customFeeds.collectAsStateWithLifecycle()
    val feedScope by pulseViewModel.feedScope.collectAsStateWithLifecycle()
    val sortOrder by pulseViewModel.activeSortOrder.collectAsStateWithLifecycle()
    val feedArticles by pulseViewModel.feedArticles.collectAsStateWithLifecycle()
    val feedTotalCount by pulseViewModel.feedTotalCount.collectAsStateWithLifecycle()
    val totalUnreadCount by pulseViewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val isSyncing by pulseViewModel.isSyncing.collectAsStateWithLifecycle()
    val lastSyncSummary by pulseViewModel.lastSyncSummary.collectAsStateWithLifecycle()
    val statusMessage by pulseViewModel.statusMessage.collectAsStateWithLifecycle()

    val savedArticles by pulseViewModel.savedArticles.collectAsStateWithLifecycle()
    val savedTotalCount by pulseViewModel.savedTotalCount.collectAsStateWithLifecycle()
    val savedSortOrder by pulseViewModel.savedSortOrder.collectAsStateWithLifecycle()
    val savedUnreadOnly by pulseViewModel.savedUnreadOnly.collectAsStateWithLifecycle()
    val historyArticles by pulseViewModel.historyArticles.collectAsStateWithLifecycle()
    val historyTotalCount by pulseViewModel.historyTotalCount.collectAsStateWithLifecycle()

    val searchQuery by pulseViewModel.searchQuery.collectAsStateWithLifecycle()
    val searchReadFilter by pulseViewModel.searchReadFilter.collectAsStateWithLifecycle()
    val searchDateFilter by pulseViewModel.searchDateFilter.collectAsStateWithLifecycle()
    val searchResults by pulseViewModel.searchResults.collectAsStateWithLifecycle()
    val searchTotalCount by pulseViewModel.searchTotalCount.collectAsStateWithLifecycle()

    val discoverState by discoverViewModel.uiState.collectAsStateWithLifecycle()
    val discoverDirectory by discoverViewModel.filteredDirectory.collectAsStateWithLifecycle()
    val subscribedUrls by discoverViewModel.subscribedFeedUrls.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    // Honor default landing destination once on cold start
    var appliedInitialLanding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(preferences.defaultLandingDestination) {
        if (!appliedInitialLanding) {
            appliedInitialLanding = true
            val targetRoute: PulseRoute? = when (preferences.defaultLandingDestination) {
                LandingDestination.FEED -> null
                LandingDestination.DISCOVER -> PulseRoute.Discover
                LandingDestination.SAVED -> PulseRoute.Saved
                LandingDestination.HISTORY -> PulseRoute.History
            }
            if (targetRoute != null) {
                navController.navigate(targetRoute) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            pulseViewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(discoverState.message) {
        val msg = discoverState.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            discoverViewModel.clearMessage()
        }
    }

    val topLevelItems = remember {
        listOf(
            TopLevelNavItem(PulseRoute.Feed, "Feed", Icons.Filled.RssFeed, Icons.Outlined.RssFeed, "nav_feed"),
            TopLevelNavItem(PulseRoute.Discover, "Discover", Icons.Filled.Explore, Icons.Outlined.Explore, "nav_discover"),
            TopLevelNavItem(PulseRoute.Saved, "Saved", Icons.Filled.Bookmark, Icons.Outlined.BookmarkBorder, "nav_saved"),
            TopLevelNavItem(PulseRoute.History, "History", Icons.Filled.History, Icons.Outlined.History, "nav_history"),
            TopLevelNavItem(PulseRoute.Settings, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val showBottomBar = topLevelItems.any { item ->
        currentDestination?.hasRoute(item.route::class) == true
    }

    PulseTheme(themeMode = preferences.themeMode) {
        PulseRootScaffold(
            showBottomBar = showBottomBar,
            topLevelItems = topLevelItems,
            isSelected = { item -> currentDestination?.hasRoute(item.route::class) == true },
            onSelectItem = { item ->
                navController.navigate(item.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            snackbarHostState = snackbarHostState
        ) {
            NavHost(
                navController = navController,
                startDestination = PulseRoute.Feed
            ) {
                    composable<PulseRoute.Feed> {
                        FeedScreen(
                            articles = feedArticles,
                            branches = branches,
                            subscriptions = subscriptions,
                            customFeeds = customFeeds,
                            feedScope = feedScope,
                            sortOrder = sortOrder,
                            preferences = preferences,
                            totalCount = feedTotalCount,
                            totalUnreadCount = totalUnreadCount,
                            isSyncing = isSyncing,
                            lastSyncSummary = lastSyncSummary,
                            onSelectScope = pulseViewModel::setFeedScope,
                            onSelectSortOrder = pulseViewModel::setSessionSortOrder,
                            onSelectDensity = pulseViewModel::setFeedDensity,
                            onRefresh = { pulseViewModel.refreshAll(silent = false) },
                            onMarkAllRead = pulseViewModel::markCurrentScopeRead,
                            onArticleClick = { article ->
                                pulseViewModel.onArticleOpened(article.id)
                                navController.navigate(PulseRoute.Article(article.id))
                            },
                            onToggleBookmark = pulseViewModel::toggleBookmark,
                            onToggleRead = pulseViewModel::setArticleRead,
                            onAutoMarkScrolledRead = pulseViewModel::markArticlesRead,
                            onLoadMore = pulseViewModel::loadMoreFeedArticles,
                            onCreateBranch = pulseViewModel::createBranch,
                            onOpenBranchManager = { branchId ->
                                navController.navigate(PulseRoute.Branches(branchId))
                            },
                            onCreateCustomFeed = pulseViewModel::createCustomFeed,
                            onDeleteCustomFeed = pulseViewModel::deleteCustomFeed,
                            onOpenSearch = { navController.navigate(PulseRoute.Search) },
                            onOpenDiscover = {
                                navController.navigate(PulseRoute.Discover) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onOpenSubscriptionDetail = { subId ->
                                navController.navigate(PulseRoute.Subscription(subId))
                            }
                        )
                    }

                    composable<PulseRoute.Discover> {
                        DiscoverScreen(
                            uiState = discoverState,
                            directory = discoverDirectory,
                            branches = branches,
                            branchFilters = discoverViewModel.branchFilters,
                            subscribedUrls = subscribedUrls,
                            onUrlInputChanged = discoverViewModel::onUrlInputChanged,
                            onDiscoverUrl = discoverViewModel::discoverUrl,
                            onDirectorySearchChanged = discoverViewModel::onDirectorySearchChanged,
                            onBranchFilterSelected = discoverViewModel::onBranchFilterSelected,
                            onPreviewSuggested = discoverViewModel::previewSuggestedFeed,
                            onOpenDiscoveredPreview = discoverViewModel::openPreview,
                            onClosePreview = discoverViewModel::closePreview,
                            onSubscribe = discoverViewModel::subscribe,
                            onCreateBranch = pulseViewModel::createBranch
                        )
                    }

                    composable<PulseRoute.Saved> {
                        SavedScreen(
                            articles = savedArticles,
                            totalCount = savedTotalCount,
                            sortOrder = savedSortOrder,
                            unreadOnly = savedUnreadOnly,
                            preferences = preferences,
                            onSelectSortOrder = pulseViewModel::setSavedSortOrder,
                            onToggleUnreadOnly = pulseViewModel::toggleSavedUnreadOnly,
                            onArticleClick = { article ->
                                pulseViewModel.onArticleOpened(article.id)
                                navController.navigate(PulseRoute.Article(article.id))
                            },
                            onRemoveBookmark = pulseViewModel::toggleBookmark,
                            onToggleRead = pulseViewModel::setArticleRead,
                            onOpenOriginal = { url -> openExternalUrl(context, url) },
                            onLoadMore = pulseViewModel::loadMoreSavedArticles
                        )
                    }

                    composable<PulseRoute.History> {
                        HistoryScreen(
                            articles = historyArticles,
                            totalCount = historyTotalCount,
                            preferences = preferences,
                            onArticleClick = { article ->
                                pulseViewModel.onArticleOpened(article.id)
                                navController.navigate(PulseRoute.Article(article.id))
                            },
                            onToggleBookmark = pulseViewModel::toggleBookmark,
                            onToggleRead = pulseViewModel::setArticleRead,
                            onClearHistory = pulseViewModel::clearHistory,
                            onLoadMore = pulseViewModel::loadMoreHistoryArticles
                        )
                    }

                    composable<PulseRoute.Settings> {
                        SettingsScreen(
                            preferences = preferences,
                            branches = branches,
                            subscriptions = subscriptions,
                            customFeeds = customFeeds,
                            isSyncing = isSyncing,
                            onSetFeedDensity = pulseViewModel::setFeedDensity,
                            onSetDefaultSort = pulseViewModel::setDefaultSortOrder,
                            onSetShowThumbnails = pulseViewModel::setShowThumbnails,
                            onSetShowDescriptions = pulseViewModel::setShowDescriptions,
                            onSetShowTimestamps = pulseViewModel::setShowTimestamps,
                            onSetAutoMarkReadOnOpen = pulseViewModel::setAutoMarkReadOnOpen,
                            onSetAutoMarkReadOnScroll = pulseViewModel::setAutoMarkReadOnScroll,
                            onSetDefaultLanding = pulseViewModel::setDefaultLandingDestination,
                            onSetThemeMode = pulseViewModel::setThemeMode,
                            onSetBackgroundRefreshHours = pulseViewModel::setBackgroundRefreshHours,
                            onSyncNow = { pulseViewModel.refreshAll(silent = false) },
                            onCreateBranch = pulseViewModel::createBranch,
                            onRenameBranch = pulseViewModel::renameBranch,
                            onDeleteBranch = pulseViewModel::deleteBranch,
                            onCreateCustomFeed = pulseViewModel::createCustomFeed,
                            onDeleteCustomFeed = pulseViewModel::deleteCustomFeed,
                            onOpenSubscriptionDetail = { subId ->
                                navController.navigate(PulseRoute.Subscription(subId))
                            },
                            onOpenBranchManager = { branchId ->
                                navController.navigate(PulseRoute.Branches(branchId))
                            }
                        )
                    }

                    composable<PulseRoute.Branches> { backStackEntry ->
                        val route = backStackEntry.toRoute<PulseRoute.Branches>()
                        BranchManagerScreen(
                            branches = branches,
                            subscriptions = subscriptions,
                            initialBranchId = route.initialBranchId,
                            onBack = { navController.popBackStack() },
                            onCreateBranch = pulseViewModel::createBranch,
                            onRenameBranch = pulseViewModel::renameBranch,
                            onDeleteBranch = pulseViewModel::deleteBranch,
                            onAddSourceToBranch = pulseViewModel::addSourceToBranch,
                            onRemoveSourceFromBranch = pulseViewModel::removeSourceFromBranch,
                            onSetSubscriptionBranches = pulseViewModel::setSubscriptionBranches,
                            onOpenBranchFeed = { branch ->
                                pulseViewModel.setFeedScope(FeedScope.Branch(branch.id, branch.slug, branch.name))
                                navController.popBackStack(PulseRoute.Feed, inclusive = false)
                            },
                            onOpenDiscoverForBranch = { branch ->
                                discoverViewModel.setTargetBranchFilterSlug(branch?.slug)
                                navController.navigate(PulseRoute.Discover) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onOpenSubscriptionDetail = { subId ->
                                navController.navigate(PulseRoute.Subscription(subId))
                            }
                        )
                    }

                    composable<PulseRoute.Search> {
                        SearchScreen(
                            query = searchQuery,
                            readFilter = searchReadFilter,
                            dateFilter = searchDateFilter,
                            results = searchResults,
                            totalCount = searchTotalCount,
                            preferences = preferences,
                            onQueryChange = pulseViewModel::setSearchQuery,
                            onReadFilterChange = pulseViewModel::setSearchReadFilter,
                            onDateFilterChange = pulseViewModel::setSearchDateFilter,
                            onArticleClick = { article ->
                                pulseViewModel.onArticleOpened(article.id)
                                navController.navigate(PulseRoute.Article(article.id))
                            },
                            onToggleBookmark = pulseViewModel::toggleBookmark,
                            onToggleRead = pulseViewModel::setArticleRead,
                            onLoadMore = pulseViewModel::loadMoreSearchResults,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<PulseRoute.Article> { backStackEntry ->
                        val route = backStackEntry.toRoute<PulseRoute.Article>()
                        val article by pulseViewModel.observeArticle(route.articleId)
                            .collectAsStateWithLifecycle(initialValue = null)
                        ArticleReaderScreen(
                            article = article,
                            onBack = { navController.popBackStack() },
                            onToggleBookmark = pulseViewModel::toggleBookmark,
                            onToggleRead = pulseViewModel::setArticleRead,
                            onOpenOriginal = { url -> openExternalUrl(context, url) },
                            onShareLink = { title, url -> shareArticleLink(context, title, url) },
                            onOpenSubscription = { subId ->
                                navController.navigate(PulseRoute.Subscription(subId))
                            },
                            onOpenBranch = { handle ->
                                pulseViewModel.openBranchByHandleOrId(handle)
                                navController.popBackStack(PulseRoute.Feed, inclusive = false)
                            }
                        )
                    }

                    composable<PulseRoute.Subscription> { backStackEntry ->
                        val route = backStackEntry.toRoute<PulseRoute.Subscription>()
                        LaunchedEffect(route.subscriptionId) {
                            pulseViewModel.resetSubscriptionPagination()
                        }
                        val subscription by pulseViewModel.observeSubscription(route.subscriptionId)
                            .collectAsStateWithLifecycle(initialValue = null)
                        val subArticles by pulseViewModel.articlesForSubscription(route.subscriptionId)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        val subArticleTotalCount by pulseViewModel.subscriptionArticleCount(route.subscriptionId)
                            .collectAsStateWithLifecycle(initialValue = 0)
                        SubscriptionDetailScreen(
                            subscription = subscription,
                            articles = subArticles,
                            totalArticleCount = subArticleTotalCount,
                            allBranches = branches,
                            preferences = preferences,
                            onBack = { navController.popBackStack() },
                            onRefreshFeed = pulseViewModel::refreshSubscription,
                            onMarkAllRead = pulseViewModel::markSubscriptionRead,
                            onTogglePaused = pulseViewModel::setSubscriptionPaused,
                            onRename = pulseViewModel::renameSubscription,
                            onAssignBranches = pulseViewModel::setSubscriptionBranches,
                            onCreateBranch = pulseViewModel::createBranch,
                            onDelete = pulseViewModel::deleteSubscription,
                            onArticleClick = { article ->
                                pulseViewModel.onArticleOpened(article.id)
                                navController.navigate(PulseRoute.Article(article.id))
                            },
                            onToggleBookmark = pulseViewModel::toggleBookmark,
                            onToggleRead = pulseViewModel::setArticleRead,
                            onLoadMore = {
                                pulseViewModel.loadMoreSubscriptionArticles(
                                    loadedCount = subArticles.size,
                                    totalCount = subArticleTotalCount
                                )
                            }
                        )
                    }
                }
            }
        }
    }

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val parsed = Uri.parse(url.trim())
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return
        val intent = Intent(Intent.ACTION_VIEW, parsed)
        context.startActivity(intent)
    }
}

private fun shareArticleLink(context: Context, title: String, url: String) {
    runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, "$title\n$url")
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share article"))
    }
}

@Composable
internal fun PulseRootScaffold(
    showBottomBar: Boolean,
    topLevelItems: List<TopLevelNavItem>,
    isSelected: (TopLevelNavItem) -> Boolean,
    onSelectItem: (TopLevelNavItem) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    content: @Composable () -> Unit
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    modifier = Modifier.testTag("bottom_navigation_bar")
                ) {
                    topLevelItems.forEach { item ->
                        val selected = isSelected(item)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { onSelectItem(item) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            content()
        }
    }
}
