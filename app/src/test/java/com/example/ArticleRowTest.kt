package com.example

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArticleEntity
import com.example.data.local.ArticleSubscriptionEntity
import com.example.data.local.PulseDatabase
import com.example.data.local.SubscriptionEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.FeedNetworkClient
import com.example.data.repository.PulseRepository
import com.example.model.ArticleItem
import com.example.model.UserPreferences
import com.example.ui.components.ArticleRow
import com.example.ui.theme.PulseTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ArticleRowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleArticle(
        id: String = "art-1",
        title: String = "Compact Reader Improvements",
        excerpt: String? = "Short summary of the story for dense feed display.",
        thumbnailUrl: String? = null,
        isRead: Boolean = false,
        isBookmarked: Boolean = false
    ) = ArticleItem(
        id = id,
        subscriptionId = 1L,
        sourceName = "Ars Technica",
        primaryBranchHandle = "//technology",
        branchHandles = listOf("//technology"),
        branchIds = listOf(1L),
        title = title,
        url = "https://arstechnica.com/example-story",
        excerpt = excerpt,
        contentHtml = null,
        author = "Staff",
        thumbnailUrl = thumbnailUrl,
        publishedAt = System.currentTimeMillis() - 3_600_000L,
        updatedAt = null,
        fetchedAt = System.currentTimeMillis(),
        isRead = isRead,
        isBookmarked = isBookmarked,
        bookmarkedAt = null,
        lastOpenedAt = null,
        engagementScore = null
    )

    @Test
    fun `left-side arrows sit left of content, toggle read state without opening article, and replace circular toggle`() {
        var article by mutableStateOf(sampleArticle())
        var openClicks = 0

        composeTestRule.setContent {
            PulseTheme {
                ArticleRow(
                    article = article,
                    preferences = UserPreferences(),
                    onArticleClick = { openClicks++ },
                    onToggleBookmark = { article = article.copy(isBookmarked = !article.isBookmarked) },
                    onToggleRead = { article = article.copy(isRead = !article.isRead) }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Old circular toggle does not exist
        composeTestRule.onNodeWithTag("toggle_read_art-1").assertDoesNotExist()

        // Both arrows sit vertically on the far left of the article title
        val upBounds = composeTestRule.onNodeWithTag("read_up_arrow_art-1").getUnclippedBoundsInRoot()
        val downBounds = composeTestRule.onNodeWithTag("read_down_arrow_art-1").getUnclippedBoundsInRoot()
        val titleBounds = composeTestRule.onNodeWithText("Compact Reader Improvements", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(upBounds.top < downBounds.top)
        assertTrue(upBounds.right <= titleBounds.left)
        assertTrue(downBounds.right <= titleBounds.left)

        // Initially unread: neither arrow selected
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").assertIsNotSelected()
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").assertIsNotSelected()
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").assertContentDescriptionEquals("Mark as read")
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").assertContentDescriptionEquals("Mark as read")

        // Tap Up arrow -> marked read, only Up selected, article not opened
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").performClick()
        composeTestRule.waitForIdle()
        assertTrue(article.isRead)
        assertEquals(0, openClicks)
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").assertIsSelected()
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").assertIsNotSelected()
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").assertContentDescriptionEquals("Mark as unread")

        // Tap Up arrow again -> returns to unread, neither selected
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").performClick()
        composeTestRule.waitForIdle()
        assertFalse(article.isRead)
        assertEquals(0, openClicks)
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").assertIsNotSelected()
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").assertIsNotSelected()

        // Tap Down arrow -> marked read, only Down selected, article not opened
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").performClick()
        composeTestRule.waitForIdle()
        assertTrue(article.isRead)
        assertEquals(0, openClicks)
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").assertIsSelected()
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").assertIsNotSelected()
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").assertContentDescriptionEquals("Mark as unread")

        // Tapping either arrow while already acknowledged returns to unread
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").performClick()
        composeTestRule.waitForIdle()
        assertFalse(article.isRead)
        assertEquals(0, openClicks)
        composeTestRule.onNodeWithTag("read_up_arrow_art-1").assertIsNotSelected()
        composeTestRule.onNodeWithTag("read_down_arrow_art-1").assertIsNotSelected()

        // Bookmark remains independent of read state
        composeTestRule.onNodeWithTag("toggle_bookmark_art-1").performClick()
        composeTestRule.waitForIdle()
        assertTrue(article.isBookmarked)
        assertFalse(article.isRead)
        assertEquals(0, openClicks)

        // Tapping the article body/title opens the article
        composeTestRule.onNodeWithText("Compact Reader Improvements").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, openClicks)
    }

    @Test
    fun `arrow read state persists in Room database across screen recreation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "pulse_row_persist_${System.nanoTime()}.db"
        var db = Room.databaseBuilder(context, PulseDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

        try {
            runBlocking {
                val dao = db.pulseDao()
                val subId = dao.insertSubscription(
                    SubscriptionEntity(title = "Test Feed", feedUrl = "https://example.org/rss")
                )
                dao.insertArticleIgnore(
                    ArticleEntity(
                        id = "persist-1",
                        canonicalKey = "canon-persist-1",
                        subscriptionId = subId,
                        sourceNameSnapshot = "Test Feed",
                        title = "Persistent Read Story",
                        url = "https://example.org/story",
                        excerpt = "Summary",
                        contentHtml = null,
                        author = null,
                        thumbnailUrl = null,
                        publishedAt = 100_000L,
                        updatedAt = null,
                        fetchedAt = 100_000L,
                        isRead = false
                    )
                )
                dao.insertArticleSubscriptionIgnore(
                    ArticleSubscriptionEntity(
                        articleId = "persist-1",
                        subscriptionId = subId,
                        urlInFeed = "https://example.org/story",
                        discoveredAt = 100_000L
                    )
                )
            }

            val repo = PulseRepository(
                dao = db.pulseDao(),
                networkClient = FeedNetworkClient(),
                prefsRepo = UserPreferencesRepository(context),
                database = db
            )

            var showFeed by mutableStateOf(true)
            composeTestRule.setContent {
                val scope = rememberCoroutineScope()
                val articleState by repo.observeArticle("persist-1")
                    .collectAsState(initial = null, context = kotlinx.coroutines.Dispatchers.Main)
                PulseTheme {
                    if (showFeed) {
                        articleState?.let { item ->
                            ArticleRow(
                                article = item,
                                preferences = UserPreferences(),
                                onArticleClick = {},
                                onToggleBookmark = { scope.launch { repo.toggleBookmark(item.id) } },
                                onToggleRead = { scope.launch { repo.setArticleRead(item.id, !item.isRead) } }
                            )
                        }
                    }
                }
            }

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag("read_down_arrow_persist-1").fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag("read_down_arrow_persist-1").performClick()
            composeTestRule.onNodeWithTag("toggle_bookmark_persist-1").performClick()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                val persisted = runBlocking { db.pulseDao().getArticleById("persist-1") }
                persisted?.isRead == true && persisted.isBookmarked
            }
            composeTestRule.onNodeWithTag("read_down_arrow_persist-1").assertIsSelected()

            // Simulate navigating away and reopening the database / app
            showFeed = false
            composeTestRule.waitForIdle()
            db.close()

            db = Room.databaseBuilder(context, PulseDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            val reopenedArticle = runBlocking { db.pulseDao().getArticleById("persist-1")!! }
            assertTrue(reopenedArticle.isRead)
            assertTrue(reopenedArticle.isBookmarked)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `row without description keeps bookmark in compact bottom action row on the right`() {
        val noDescArticle = sampleArticle(
            id = "no-desc",
            title = "Short headline",
            excerpt = null
        )

        composeTestRule.setContent {
            PulseTheme {
                Column(modifier = Modifier.width(360.dp)) {
                    ArticleRow(
                        article = noDescArticle,
                        preferences = UserPreferences(),
                        onArticleClick = {},
                        onToggleBookmark = {},
                        onToggleRead = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val rowBounds = composeTestRule.onNodeWithTag("article_row_no-desc").getUnclippedBoundsInRoot()
        val upBounds = composeTestRule.onNodeWithTag("read_up_arrow_no-desc").getUnclippedBoundsInRoot()
        val downBounds = composeTestRule.onNodeWithTag("read_down_arrow_no-desc").getUnclippedBoundsInRoot()
        val titleBounds = composeTestRule.onNodeWithText("Short headline", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val actionRowBounds = composeTestRule.onNodeWithTag("article_action_row_no-desc", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val bookmarkBounds = composeTestRule.onNodeWithTag("toggle_bookmark_no-desc").getUnclippedBoundsInRoot()

        // Bookmark sits underneath the article content inside a compact bottom action row on the right
        assertTrue(actionRowBounds.top >= titleBounds.bottom)
        assertTrue(bookmarkBounds.top >= titleBounds.bottom)
        assertTrue(actionRowBounds.height <= 36.dp)
        assertTrue(
            "Expected minimal space below action row <= 10.dp, was ${rowBounds.bottom - actionRowBounds.bottom}",
            rowBounds.bottom - actionRowBounds.bottom <= 10.dp
        )

        val rowMidX = (rowBounds.left.value + rowBounds.right.value) / 2f
        assertTrue(bookmarkBounds.left.value > rowMidX)
        assertTrue(bookmarkBounds.top >= actionRowBounds.top)
        assertTrue(bookmarkBounds.bottom <= actionRowBounds.bottom)

        // Left arrows remain on the far left of content
        assertTrue(upBounds.right <= titleBounds.left)
        assertTrue(downBounds.right <= titleBounds.left)
    }

    @Test
    fun `long titles and descriptions expand row naturally without clipping and keep bookmark below content`() {
        val shortArticle = sampleArticle(
            id = "short",
            title = "Brief title",
            excerpt = null
        )
        val longTitle = "Distributed consensus deep dive\nAcross multi-region clusters\nUnder network partition stress"
        val longExcerpt = "Detailed walkthrough of leader leases and quorum reads.\nCovers log compaction boundaries and clock skew bounds.\nIncludes recovery latency measurements in production."
        val longArticle = sampleArticle(
            id = "long",
            title = longTitle,
            excerpt = longExcerpt
        )

        composeTestRule.setContent {
            PulseTheme {
                Column(modifier = Modifier.width(360.dp)) {
                    ArticleRow(
                        article = shortArticle,
                        preferences = UserPreferences(),
                        onArticleClick = {},
                        onToggleBookmark = {},
                        onToggleRead = {}
                    )
                    ArticleRow(
                        article = longArticle,
                        preferences = UserPreferences(),
                        onArticleClick = {},
                        onToggleBookmark = {},
                        onToggleRead = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val shortBounds = composeTestRule.onNodeWithTag("article_row_short").getUnclippedBoundsInRoot()
        val longBounds = composeTestRule.onNodeWithTag("article_row_long").getUnclippedBoundsInRoot()
        val longTitleNode = composeTestRule.onNodeWithText(longTitle, useUnmergedTree = true)
        val longExcerptNode = composeTestRule.onNodeWithText(longExcerpt, useUnmergedTree = true)
        val longTitleBounds = longTitleNode.getUnclippedBoundsInRoot()
        val longExcerptBounds = longExcerptNode.getUnclippedBoundsInRoot()
        val longUpBounds = composeTestRule.onNodeWithTag("read_up_arrow_long").getUnclippedBoundsInRoot()
        val longActionRowBounds = composeTestRule.onNodeWithTag("article_action_row_long", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val longBookmarkBounds = composeTestRule.onNodeWithTag("toggle_bookmark_long").getUnclippedBoundsInRoot()

        val titleLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        longTitleNode.fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
            .action?.invoke(titleLayouts)
        val excerptLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        longExcerptNode.fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
            .action?.invoke(excerptLayouts)

        assertTrue("titleLayouts should not be empty", titleLayouts.isNotEmpty())
        assertEquals(Int.MAX_VALUE, titleLayouts.first().layoutInput.maxLines)
        assertFalse(
            "Title should not overflow height (lines=${titleLayouts.first().lineCount}, size=${titleLayouts.first().size})",
            titleLayouts.first().didOverflowHeight
        )
        assertTrue("excerptLayouts should not be empty", excerptLayouts.isNotEmpty())
        assertEquals(Int.MAX_VALUE, excerptLayouts.first().layoutInput.maxLines)
        assertFalse(
            "Excerpt should not overflow height (lines=${excerptLayouts.first().lineCount}, size=${excerptLayouts.first().size})",
            excerptLayouts.first().didOverflowHeight
        )
        assertTrue(
            "Expected row with description to expand beyond short row: short=${shortBounds.height}, long=${longBounds.height}",
            longBounds.height > shortBounds.height + 30.dp
        )
        assertTrue(longUpBounds.right <= longTitleBounds.left)
        assertTrue(longUpBounds.right <= longExcerptBounds.left)
        assertTrue(longTitleBounds.bottom <= longExcerptBounds.top + 1.dp)
        assertTrue(longActionRowBounds.top >= longExcerptBounds.bottom)
        assertTrue(longBookmarkBounds.top >= longExcerptBounds.bottom)
        assertTrue(longBounds.bottom - longActionRowBounds.bottom <= 10.dp)
    }

    @Test
    fun `thumbnail rows keep 48dp thumbnail dimensions and place bookmark in action row beneath content`() {
        val withThumb = sampleArticle(
            id = "with-thumb",
            title = "Story with preview thumbnail",
            excerpt = "Compact description beside thumbnail.",
            thumbnailUrl = "https://example.com/thumb.png"
        )
        val withoutThumb = sampleArticle(
            id = "without-thumb",
            title = "Story without preview thumbnail",
            excerpt = "Compact description without thumbnail.",
            thumbnailUrl = null
        )

        composeTestRule.setContent {
            PulseTheme {
                Column(modifier = Modifier.width(360.dp)) {
                    ArticleRow(
                        article = withThumb,
                        preferences = UserPreferences(),
                        onArticleClick = {},
                        onToggleBookmark = {},
                        onToggleRead = {}
                    )
                    ArticleRow(
                        article = withoutThumb,
                        preferences = UserPreferences(),
                        onArticleClick = {},
                        onToggleBookmark = {},
                        onToggleRead = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val thumbBounds = composeTestRule.onNodeWithContentDescription(
            "Thumbnail for Story with preview thumbnail",
            useUnmergedTree = true
        ).getUnclippedBoundsInRoot()
        val titleWithThumbBounds = composeTestRule.onNodeWithText(
            "Story with preview thumbnail",
            useUnmergedTree = true
        ).getUnclippedBoundsInRoot()
        val bookmarkWithThumb = composeTestRule.onNodeWithTag("toggle_bookmark_with-thumb")
            .getUnclippedBoundsInRoot()
        val bookmarkWithoutThumb = composeTestRule.onNodeWithTag("toggle_bookmark_without-thumb")
            .getUnclippedBoundsInRoot()

        assertEquals(48f, thumbBounds.width.value, 0.5f)
        assertEquals(48f, thumbBounds.height.value, 0.5f)
        assertTrue(titleWithThumbBounds.right <= thumbBounds.left)
        assertTrue(bookmarkWithThumb.top >= thumbBounds.bottom)
        assertTrue(bookmarkWithThumb.top >= titleWithThumbBounds.bottom)
        assertEquals(bookmarkWithoutThumb.right.value, bookmarkWithThumb.right.value, 0.5f)
    }

    @Test
    fun `read and unread rows align controls identically and support smooth scrolling and clicks`() {
        val itemsList = listOf(
            sampleArticle(id = "u1", title = "Unread item one", excerpt = "Summary one", isRead = false),
            sampleArticle(id = "r1", title = "Read item two", excerpt = "Summary two", isRead = true),
            sampleArticle(id = "u2", title = "Unread item three", excerpt = null, isRead = false),
            sampleArticle(id = "r2", title = "Read item four", excerpt = null, isRead = true),
            sampleArticle(id = "u3", title = "Unread item five", excerpt = "Final visible summary after scroll", isRead = false)
        )
        var articles by mutableStateOf(itemsList)
        val openedIds = mutableListOf<String>()

        composeTestRule.setContent {
            PulseTheme {
                LazyColumn(
                    modifier = Modifier
                        .width(360.dp)
                        .height(220.dp)
                        .testTag("compact_feed_list")
                ) {
                    items(articles, key = { it.id }) { item ->
                        ArticleRow(
                            article = item,
                            preferences = UserPreferences(),
                            onArticleClick = { openedIds.add(item.id) },
                            onToggleBookmark = {
                                articles = articles.map {
                                    if (it.id == item.id) it.copy(isBookmarked = !it.isBookmarked) else it
                                }
                            },
                            onToggleRead = {
                                articles = articles.map {
                                    if (it.id == item.id) it.copy(isRead = !it.isRead) else it
                                }
                            }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify unread (u1) and read (r1) have identical control alignment
        val unreadUp = composeTestRule.onNodeWithTag("read_up_arrow_u1").getUnclippedBoundsInRoot()
        val readUp = composeTestRule.onNodeWithTag("read_up_arrow_r1").getUnclippedBoundsInRoot()
        val unreadBookmark = composeTestRule.onNodeWithTag("toggle_bookmark_u1").getUnclippedBoundsInRoot()
        val readBookmark = composeTestRule.onNodeWithTag("toggle_bookmark_r1").getUnclippedBoundsInRoot()

        assertEquals(unreadUp.left.value, readUp.left.value, 0.5f)
        assertEquals(unreadUp.right.value, readUp.right.value, 0.5f)
        assertEquals(unreadBookmark.left.value, readBookmark.left.value, 0.5f)
        assertEquals(unreadBookmark.right.value, readBookmark.right.value, 0.5f)

        // Scroll to the bottom item and interact with bookmark, read arrow, and row click
        composeTestRule.onNodeWithTag("compact_feed_list").performScrollToIndex(4)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("toggle_bookmark_u3").performClick()
        composeTestRule.waitForIdle()
        assertTrue(articles.first { it.id == "u3" }.isBookmarked)
        assertTrue(openedIds.isEmpty())

        composeTestRule.onNodeWithTag("read_up_arrow_u3").performClick()
        composeTestRule.waitForIdle()
        assertTrue(articles.first { it.id == "u3" }.isRead)
        assertTrue(openedIds.isEmpty())

        composeTestRule.onNodeWithText("Unread item five", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf("u3"), openedIds)
    }
}
