package com.example

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.example.model.ArticleItem
import com.example.model.BranchInfo
import com.example.model.DateRangeFilter
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.ReadFilter
import com.example.model.SavedSortOrder
import com.example.model.UserPreferences
import com.example.ui.navigation.PulseRoute
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SavedScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.PulseTheme
import com.example.ui.viewmodel.DiscoverUiState
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainLayoutInsetsTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private fun sampleArticle(id: String) = ArticleItem(
        id = id,
        subscriptionId = 1L,
        sourceName = "Ars Technica",
        primaryBranchHandle = "//technology",
        branchHandles = listOf("//technology"),
        branchIds = listOf(1L),
        title = "Edge-to-edge inset article $id",
        url = "https://example.org/$id",
        excerpt = "Summary for $id",
        contentHtml = null,
        author = "Staff",
        thumbnailUrl = null,
        publishedAt = 1_000_000L,
        updatedAt = null,
        fetchedAt = 1_000_000L,
        isRead = false,
        isBookmarked = true,
        bookmarkedAt = 1_000_000L,
        lastOpenedAt = 1_000_000L,
        engagementScore = null
    )

    private fun dispatchSystemBarInsets(statusTopDp: Float = 24f, navBottomDp: Float = 48f) {
        composeTestRule.runOnUiThread {
            val density = composeTestRule.density.density
            val statusPx = (statusTopDp * density).toInt()
            val navPx = (navBottomDp * density).toInt()
            val compat = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navPx))
                .build()
            val platformInsets = compat.toWindowInsets()!!
            composeTestRule.activity.window.decorView.dispatchApplyWindowInsets(platformInsets)
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `all five primary screens extend directly to top of NavigationBar without bottom black gap`() {
        val navItems = listOf(
            TopLevelNavItem(PulseRoute.Feed, "Feed", Icons.Filled.RssFeed, Icons.Outlined.RssFeed, "nav_feed"),
            TopLevelNavItem(PulseRoute.Discover, "Discover", Icons.Filled.Explore, Icons.Outlined.Explore, "nav_discover"),
            TopLevelNavItem(PulseRoute.Saved, "Saved", Icons.Filled.Bookmark, Icons.Outlined.BookmarkBorder, "nav_saved"),
            TopLevelNavItem(PulseRoute.History, "History", Icons.Filled.History, Icons.Outlined.History, "nav_history"),
            TopLevelNavItem(PulseRoute.Settings, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
        )
        val articles = (1..15).map { sampleArticle("art-$it") }
        val branches = listOf(BranchInfo(1L, "technology", "Technology", 0, true, 1, 5))
        var activeRoute by mutableStateOf<PulseRoute>(PulseRoute.Feed)

        composeTestRule.setContent {
            PulseTheme {
                Box(modifier = Modifier.fillMaxSize().testTag("test_root")) {
                    PulseRootScaffold(
                        showBottomBar = true,
                        topLevelItems = navItems,
                        isSelected = { it.route == activeRoute },
                        onSelectItem = { activeRoute = it.route }
                    ) {
                        when (activeRoute) {
                            PulseRoute.Feed -> FeedScreen(
                                articles = articles,
                                branches = branches,
                                subscriptions = emptyList(),
                                customFeeds = emptyList(),
                                feedScope = FeedScope.All,
                                sortOrder = FeedSortOrder.HOT,
                                preferences = UserPreferences(),
                                totalCount = articles.size,
                                totalUnreadCount = articles.size,
                                isSyncing = false,
                                lastSyncSummary = null,
                                onSelectScope = {},
                                onSelectSortOrder = {},
                                onSelectDensity = {},
                                onRefresh = {},
                                onMarkAllRead = {},
                                onArticleClick = {},
                                onToggleBookmark = {},
                                onToggleRead = { _, _ -> },
                                onAutoMarkScrolledRead = {},
                                onLoadMore = {},
                                onCreateCustomFeed = { _, _, _, _ -> },
                                onDeleteCustomFeed = {},
                                onOpenSearch = {},
                                onOpenDiscover = {},
                                onOpenSubscriptionDetail = {}
                            )

                            PulseRoute.Discover -> DiscoverScreen(
                                uiState = DiscoverUiState(),
                                directory = emptyList(),
                                branches = branches,
                                branchFilters = listOf("Technology"),
                                subscribedUrls = emptySet(),
                                onUrlInputChanged = {},
                                onDiscoverUrl = {},
                                onDirectorySearchChanged = {},
                                onBranchFilterSelected = {},
                                onPreviewSuggested = { _, _ -> },
                                onOpenDiscoveredPreview = {},
                                onClosePreview = {},
                                onSubscribe = { _, _, _, _, _, _ -> }
                            )

                            PulseRoute.Saved -> SavedScreen(
                                articles = articles,
                                totalCount = articles.size,
                                sortOrder = SavedSortOrder.BOOKMARKED_NEWEST,
                                unreadOnly = false,
                                preferences = UserPreferences(),
                                onSelectSortOrder = {},
                                onToggleUnreadOnly = {},
                                onArticleClick = {},
                                onRemoveBookmark = {},
                                onToggleRead = { _, _ -> },
                                onOpenOriginal = {}
                            )

                            PulseRoute.History -> HistoryScreen(
                                articles = articles,
                                totalCount = articles.size,
                                preferences = UserPreferences(),
                                onArticleClick = {},
                                onToggleBookmark = {},
                                onToggleRead = { _, _ -> },
                                onClearHistory = {}
                            )

                            PulseRoute.Settings -> SettingsScreen(
                                preferences = UserPreferences(),
                                branches = branches,
                                subscriptions = emptyList(),
                                customFeeds = emptyList(),
                                isSyncing = false,
                                onSetFeedDensity = {},
                                onSetDefaultSort = {},
                                onSetShowThumbnails = {},
                                onSetShowDescriptions = {},
                                onSetShowTimestamps = {},
                                onSetAutoMarkReadOnOpen = {},
                                onSetAutoMarkReadOnScroll = {},
                                onSetDefaultLanding = {},
                                onSetThemeMode = {},
                                onSetBackgroundRefreshHours = {},
                                onSyncNow = {},
                                onCreateBranch = {},
                                onRenameBranch = { _, _ -> },
                                onDeleteBranch = {},
                                onCreateCustomFeed = { _, _, _, _ -> },
                                onDeleteCustomFeed = {},
                                onOpenSubscriptionDetail = {}
                            )

                            else -> Unit
                        }
                    }
                }
            }
        }
        dispatchSystemBarInsets(statusTopDp = 24f, navBottomDp = 48f)

        val navBarBounds = composeTestRule.onNodeWithTag("bottom_navigation_bar").getUnclippedBoundsInRoot()
        assertTrue(
            "NavigationBar should include 48dp system navigation bar inset (height=${navBarBounds.height})",
            navBarBounds.height >= 127.dp
        )

        fun assertScreenReachesNavBar(screenName: String, listTag: String?) {
            val listBounds = if (listTag != null) {
                composeTestRule.onNodeWithTag(listTag).getUnclippedBoundsInRoot()
            } else {
                composeTestRule.onNode(
                    SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)
                ).getUnclippedBoundsInRoot()
            }
            val gapAboveNav = navBarBounds.top.value - listBounds.bottom.value
            assertTrue(
                "$screenName should have no bottom black gap above NavigationBar (gap=$gapAboveNav dp, listBottom=${listBounds.bottom}, navTop=${navBarBounds.top})",
                abs(gapAboveNav) <= 1.5f
            )
            assertTrue(
                "$screenName top content should still clear 24dp status bar + TopAppBar (listTop=${listBounds.top})",
                listBounds.top > 24.dp
            )
        }

        // 1. Feed
        assertScreenReachesNavBar("Feed", "unified_feed_list")

        // 2. Discover
        activeRoute = PulseRoute.Discover
        composeTestRule.waitForIdle()
        assertScreenReachesNavBar("Discover", null)

        // 3. Saved
        activeRoute = PulseRoute.Saved
        composeTestRule.waitForIdle()
        assertScreenReachesNavBar("Saved", "saved_articles_list")

        // 4. History
        activeRoute = PulseRoute.History
        composeTestRule.waitForIdle()
        assertScreenReachesNavBar("History", "history_list")

        // 5. Settings
        activeRoute = PulseRoute.Settings
        composeTestRule.waitForIdle()
        assertScreenReachesNavBar("Settings", "settings_list")
    }

    @Test
    fun `secondary screens without bottom navigation bar still preserve system navigation bar insets`() {
        val articles = (1..10).map { sampleArticle("search-$it") }

        composeTestRule.setContent {
            PulseTheme {
                Box(modifier = Modifier.fillMaxSize().testTag("test_root")) {
                    PulseRootScaffold(
                        showBottomBar = false,
                        topLevelItems = emptyList(),
                        isSelected = { false },
                        onSelectItem = {}
                    ) {
                        SearchScreen(
                            query = "article",
                            readFilter = ReadFilter.ALL,
                            dateFilter = DateRangeFilter.ANY_TIME,
                            results = articles,
                            totalCount = articles.size,
                            preferences = UserPreferences(),
                            onQueryChange = {},
                            onReadFilterChange = {},
                            onDateFilterChange = {},
                            onArticleClick = {},
                            onToggleBookmark = {},
                            onToggleRead = { _, _ -> },
                            onLoadMore = {},
                            onBack = {}
                        )
                    }
                }
            }
        }
        dispatchSystemBarInsets(statusTopDp = 24f, navBottomDp = 48f)

        composeTestRule.onNodeWithTag("bottom_navigation_bar").assertDoesNotExist()
        val rootBounds = composeTestRule.onNodeWithTag("test_root").getUnclippedBoundsInRoot()
        val searchListBounds = composeTestRule.onNodeWithTag("search_results_list").getUnclippedBoundsInRoot()
        val bottomInsetApplied = rootBounds.bottom.value - searchListBounds.bottom.value
        assertTrue(
            "Secondary screen without bottom bar should keep >=47dp bottom inset (was $bottomInsetApplied dp)",
            bottomInsetApplied >= 47f
        )
    }
}
