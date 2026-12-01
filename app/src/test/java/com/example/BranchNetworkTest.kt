package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArticleEntity
import com.example.data.local.ArticleSubscriptionEntity
import com.example.data.local.PulseDao
import com.example.data.local.PulseDatabase
import com.example.data.local.SubscriptionEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.FeedNetworkClient
import com.example.data.network.FeedParser
import com.example.data.repository.PulseRepository
import com.example.model.BranchInfo
import com.example.model.BranchNameUtils
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.ParsedArticle
import com.example.model.ParsedFeed
import com.example.model.SubscriptionInfo
import com.example.model.UserPreferences
import com.example.ui.screens.BranchManagerScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.theme.PulseTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BranchNetworkTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: PulseDatabase
    private lateinit var dao: PulseDao
    private lateinit var repo: PulseRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PulseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.pulseDao()
        repo = PulseRepository(
            dao = dao,
            networkClient = FeedNetworkClient(),
            prefsRepo = UserPreferencesRepository(context),
            database = db
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `creating renaming and deleting branches validates handles and preserves subscribed sources`() = runTest {
        // Reserved //all handle rejected
        val reservedResult = repo.createBranch("//all")
        assertTrue(reservedResult.isFailure)

        // Valid creation normalizes handle while preserving display name
        val created = createBranchInfo("Australian News")
        assertEquals("australia", created.slug)
        assertEquals("//australia", created.handle)

        val funny = createBranchInfo("//funny")
        assertEquals("funny", funny.slug)

        // Duplicate slug rejected
        assertTrue(repo.createBranch("Australia").isFailure)

        // Attach a subscription to //australia
        val subId = dao.insertSubscription(
            SubscriptionEntity(title = "ABC Australia", feedUrl = "https://abc.au.example/rss")
        )
        repo.addSourceToBranch(subId, created.id)
        assertEquals(listOf("australia"), repo.observeSubscription(subId).first()!!.branches.map { it.slug })

        // Rename branch updates slug and handle cleanly
        val renamed = repo.renameBranch(created.id, "Oceania Desk").getOrThrow()
        assertEquals("oceaniadesk", renamed.slug)
        assertEquals("Oceania Desk", renamed.name)
        assertEquals(listOf("oceaniadesk"), repo.observeSubscription(subId).first()!!.branches.map { it.slug })

        // Duplicate rename rejected
        assertTrue(repo.renameBranch(created.id, "//funny").isFailure)

        // Deleting branch removes membership & branch without deleting subscription
        repo.deleteBranch(created.id)
        assertFalse(repo.branchesFlow.first().any { it.id == created.id })
        val survivingSub = repo.observeSubscription(subId).first()
        assertNotNull(survivingSub)
        assertTrue(survivingSub!!.branches.isEmpty())
    }

    @Test
    fun `assigning multiple sources to one branch and one source to multiple branches works without duplicating subscriptions`() = runTest {
        val tech = createBranchInfo("Technology")
        val science = createBranchInfo("Science")

        val arsId = dao.insertSubscription(SubscriptionEntity(title = "Ars Technica", feedUrl = "https://ars.example/rss"))
        val lobId = dao.insertSubscription(SubscriptionEntity(title = "Lobsters", feedUrl = "https://lob.example/rss"))

        // Multiple sources -> one branch
        repo.addSourceToBranch(arsId, tech.id)
        repo.addSourceToBranch(lobId, tech.id)
        assertEquals(2, repo.branchesFlow.first().first { it.id == tech.id }.subscriptionCount)

        // One source -> multiple branches without duplicating SubscriptionEntity
        repo.addSourceToBranch(arsId, science.id)
        assertEquals(2, dao.getSubscriptionsOnce().size)
        val arsBranches = repo.observeSubscription(arsId).first()!!.branches.map { it.slug }.toSet()
        assertEquals(setOf("technology", "science"), arsBranches)

        // Ars article appears in both //technology and //science
        insertArticleForSubscription(arsId, "Ars Technica", "Quantum Chip", "https://ars.example/quantum", publishedAt = 5_000L)
        insertArticleForSubscription(lobId, "Lobsters", "Rust Compiler Update", "https://lob.example/rust", publishedAt = 4_000L)

        val techArticles = repo.observeFeedArticles(FeedScope.Branch(tech.id, tech.slug, tech.name), null, FeedSortOrder.NEW, 50).first()
        val scienceArticles = repo.observeFeedArticles(FeedScope.Branch(science.id, science.slug, science.name), null, FeedSortOrder.NEW, 50).first()
        assertEquals(setOf("Quantum Chip", "Rust Compiler Update"), techArticles.map { it.title }.toSet())
        assertEquals(listOf("Quantum Chip"), scienceArticles.map { it.title })
    }

    @Test
    fun `removing a source from one branch keeps global subscription and other branch memberships intact`() = runTest {
        val tech = createBranchInfo("Technology")
        val gaming = createBranchInfo("Gaming")

        val euroId = dao.insertSubscription(SubscriptionEntity(title = "Eurogamer Tech", feedUrl = "https://euro.example/rss"))
        repo.setSubscriptionBranches(euroId, listOf(tech.id, gaming.id))
        insertArticleForSubscription(euroId, "Eurogamer Tech", "GPU Frame Generation", "https://euro.example/gpu", publishedAt = 9_000L)

        // Remove from //technology only
        repo.removeSourceFromBranch(euroId, tech.id)

        val updatedSub = repo.observeSubscription(euroId).first()
        assertNotNull(updatedSub)
        assertEquals(listOf("gaming"), updatedSub!!.branches.map { it.slug })
        assertTrue(repo.observeFeedArticles(FeedScope.Branch(tech.id, tech.slug, tech.name), null, FeedSortOrder.NEW, 50).first().isEmpty())
        assertEquals(1, repo.observeFeedArticles(FeedScope.Branch(gaming.id, gaming.slug, gaming.name), null, FeedSortOrder.NEW, 50).first().size)
        assertEquals(1, repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.NEW, 50).first().size)

        // Global unsubscribe removes source and its unbookmarked articles everywhere
        repo.deleteSubscription(euroId)
        assertTrue(dao.getSubscriptionsOnce().isEmpty())
        assertTrue(repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.NEW, 50).first().isEmpty())
    }

    @Test
    fun `all aggregates multiple branches without duplicating articles across multi-branch sources or syndication`() = runTest {
        val tech = createBranchInfo("Technology")
        val science = createBranchInfo("Science")
        val world = createBranchInfo("World News")

        // Source 1 belongs to both //technology and //science
        val multiBranchSubId = dao.insertSubscription(SubscriptionEntity(title = "Quanta", feedUrl = "https://quanta.example/rss"))
        repo.setSubscriptionBranches(multiBranchSubId, listOf(tech.id, science.id))
        insertArticleForSubscription(multiBranchSubId, "Quanta", "Topology Proof", "https://quanta.example/topo", publishedAt = 10_000L)

        // Source 2 in //worldnews syndicates an article with canonical URL also in //technology
        val worldSub = dao.insertSubscription(SubscriptionEntity(title = "World Wire", feedUrl = "https://world.example/rss")).let { id ->
            repo.setSubscriptionBranches(id, listOf(world.id))
            dao.getSubscriptionById(id)!!
        }
        val techSub = dao.insertSubscription(SubscriptionEntity(title = "Tech Wire", feedUrl = "https://techwire.example/rss")).let { id ->
            repo.setSubscriptionBranches(id, listOf(tech.id))
            dao.getSubscriptionById(id)!!
        }

        repo.persistParsedFeed(
            sub = worldSub,
            parsed = ParsedFeed(
                title = worldSub.title,
                siteUrl = null,
                description = null,
                feedUrl = worldSub.feedUrl,
                articles = listOf(
                    ParsedArticle(
                        guid = "w-1",
                        title = "Global Grid Summit",
                        url = "https://shared.example.org/grid-summit?utm_source=world",
                        excerpt = "Summary",
                        contentHtml = null,
                        author = null,
                        thumbnailUrl = null,
                        publishedAt = 20_000L,
                        updatedAt = null
                    )
                )
            ),
            fetchedAt = 25_000L
        )
        repo.persistParsedFeed(
            sub = techSub,
            parsed = ParsedFeed(
                title = techSub.title,
                siteUrl = null,
                description = null,
                feedUrl = techSub.feedUrl,
                articles = listOf(
                    ParsedArticle(
                        guid = "t-1",
                        title = "Global Grid Summit",
                        url = "https://shared.example.org/grid-summit#top",
                        excerpt = "Summary",
                        contentHtml = null,
                        author = null,
                        thumbnailUrl = null,
                        publishedAt = 20_000L,
                        updatedAt = null
                    )
                )
            ),
            fetchedAt = 26_000L
        )

        val allFeed = repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.NEW, 60).first()
        assertEquals(2, allFeed.size)
        assertEquals(2, allFeed.map { it.id }.distinct().size)

        val topoItem = allFeed.first { it.title == "Topology Proof" }
        assertEquals(setOf("//technology", "//science"), topoItem.branchHandles.toSet())

        val gridItem = allFeed.first { it.title == "Global Grid Summit" }
        assertEquals(setOf("//worldnews", "//technology"), gridItem.branchHandles.toSet())

        // Shared read & bookmark states propagate across branches
        repo.setArticleRead(topoItem.id, true)
        repo.toggleBookmark(topoItem.id)
        val inScience = repo.observeFeedArticles(FeedScope.Branch(science.id, science.slug, science.name), null, FeedSortOrder.NEW, 20).first().first()
        assertTrue(inScience.isRead && inScience.isBookmarked)
    }

    @Test
    fun `hot sorting surfaces multi-branch diversity and real engagement while new sorting is strictly chronological`() = runTest {
        val tech = createBranchInfo("Technology")
        val funny = createBranchInfo("Funny")
        val gaming = createBranchInfo("Gaming")

        val techSub = dao.insertSubscription(SubscriptionEntity(title = "Tech Flood", feedUrl = "https://techflood.example/rss"))
        val funnySub = dao.insertSubscription(SubscriptionEntity(title = "Comedy Feed", feedUrl = "https://comedy.example/rss"))
        val gamingSub = dao.insertSubscription(SubscriptionEntity(title = "Indie Games", feedUrl = "https://indie.example/rss"))
        repo.setSubscriptionBranches(techSub, listOf(tech.id))
        repo.setSubscriptionBranches(funnySub, listOf(funny.id))
        repo.setSubscriptionBranches(gamingSub, listOf(gaming.id))

        val now = System.currentTimeMillis()
        // 4 very recent zero-engagement Tech articles
        for (i in 1..4) {
            insertArticleForSubscription(
                subId = techSub,
                sourceName = "Tech Flood",
                title = "Tech Story $i",
                url = "https://techflood.example/$i",
                publishedAt = now - i * 60_000L,
                engagementScore = null
            )
        }
        // Slightly older Funny and Gaming articles (with real engagement score on Funny)
        insertArticleForSubscription(
            subId = funnySub,
            sourceName = "Comedy Feed",
            title = "Viral Comic Strip",
            url = "https://comedy.example/comic",
            publishedAt = now - 45 * 60_000L,
            engagementScore = 420
        )
        insertArticleForSubscription(
            subId = gamingSub,
            sourceName = "Indie Games",
            title = "Co-op Dungeon Release",
            url = "https://indie.example/coop",
            publishedAt = now - 25 * 60_000L,
            engagementScore = 80
        )

        val newOrder = repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.NEW, 20).first()
        assertEquals(
            listOf("Tech Story 1", "Tech Story 2", "Tech Story 3", "Tech Story 4", "Co-op Dungeon Release", "Viral Comic Strip"),
            newOrder.map { it.title }
        )

        val hotOrder = repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.HOT, 20).first()
        assertEquals(6, hotOrder.size)
        // Top 3 slots in //all Hot represent multiple distinct branches rather than 3 consecutive Tech Flood posts
        val topThreeBranches = hotOrder.take(3).mapNotNull { it.primaryBranchHandle }.toSet()
        assertTrue(
            "Expected >= 2 distinct branches in top 3 Hot items, got $topThreeBranches from ${hotOrder.map { it.title to it.primaryBranchHandle }}",
            topThreeBranches.size >= 2
        )
        // Viral Comic Strip with real engagement 420 rises ahead of older Tech flood tail
        val comicIndex = hotOrder.indexOfFirst { it.title == "Viral Comic Strip" }
        val lastTechIndex = hotOrder.indexOfLast { it.title.startsWith("Tech Story") }
        assertTrue("Engaged //funny post should rank above flooded //technology tail", comicIndex < lastTechIndex)
    }

    @Test
    fun `feed screen switches between all and user branches and toggles hot vs new`() {
        val techBranch = BranchInfo(1L, "technology", "Technology", 0, true, 1, 2)
        val funnyBranch = BranchInfo(2L, "funny", "Funny", 1, true, 1, 1)
        val branches = listOf(techBranch, funnyBranch)

        var currentScope by mutableStateOf<FeedScope>(FeedScope.All)
        var currentSort by mutableStateOf(FeedSortOrder.HOT)
        var createdBranchName: String? = null

        val techArticle = com.example.model.ArticleItem(
            id = "t1",
            subscriptionId = 10L,
            sourceName = "Ars Technica",
            primaryBranchHandle = "//technology",
            branchHandles = listOf("//technology"),
            branchIds = listOf(1L),
            title = "Hot Tech Dispatch",
            url = "https://ars.example/1",
            excerpt = "Tech summary",
            contentHtml = null,
            author = null,
            thumbnailUrl = null,
            publishedAt = 2_000L,
            updatedAt = null,
            fetchedAt = 2_000L,
            isRead = false,
            isBookmarked = false,
            bookmarkedAt = null,
            lastOpenedAt = null,
            engagementScore = 100
        )
        val funnyArticle = com.example.model.ArticleItem(
            id = "f1",
            subscriptionId = 20L,
            sourceName = "xkcd",
            primaryBranchHandle = "//funny",
            branchHandles = listOf("//funny"),
            branchIds = listOf(2L),
            title = "Chronological Funny Strip",
            url = "https://xkcd.com/9999",
            excerpt = "Funny alt text",
            contentHtml = null,
            author = null,
            thumbnailUrl = null,
            publishedAt = 5_000L,
            updatedAt = null,
            fetchedAt = 5_000L,
            isRead = false,
            isBookmarked = false,
            bookmarkedAt = null,
            lastOpenedAt = null,
            engagementScore = null
        )

        composeTestRule.setContent {
            PulseTheme {
                val visibleArticles = when (val scope = currentScope) {
                    is FeedScope.All -> if (currentSort == FeedSortOrder.HOT) {
                        listOf(techArticle, funnyArticle)
                    } else {
                        listOf(funnyArticle, techArticle)
                    }
                    is FeedScope.Branch -> listOf(techArticle, funnyArticle).filter { scope.branchId in it.branchIds }
                    else -> emptyList()
                }
                FeedScreen(
                    articles = visibleArticles,
                    branches = branches,
                    subscriptions = emptyList(),
                    customFeeds = emptyList(),
                    feedScope = currentScope,
                    sortOrder = currentSort,
                    preferences = UserPreferences(),
                    totalCount = visibleArticles.size,
                    totalUnreadCount = 3,
                    isSyncing = false,
                    lastSyncSummary = null,
                    onSelectScope = { currentScope = it },
                    onSelectSortOrder = { currentSort = it },
                    onSelectDensity = {},
                    onRefresh = {},
                    onMarkAllRead = {},
                    onArticleClick = {},
                    onToggleBookmark = {},
                    onToggleRead = { _, _ -> },
                    onAutoMarkScrolledRead = {},
                    onCreateBranch = { createdBranchName = it },
                    onCreateCustomFeed = { _, _, _, _ -> },
                    onDeleteCustomFeed = {},
                    onOpenSearch = {},
                    onOpenDiscover = {},
                    onOpenSubscriptionDetail = {}
                )
            }
        }

        // Default front page is //all with both Hot Tech and Funny items visible
        composeTestRule.onNodeWithTag("branch_switcher_trigger").assertIsDisplayed()
        composeTestRule.onNodeWithText("Hot Tech Dispatch", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Chronological Funny Strip", useUnmergedTree = true).assertIsDisplayed()

        // Switch Hot -> New
        composeTestRule.onNodeWithTag("sort_toggle_new").performClick()
        composeTestRule.waitForIdle()
        assertEquals(FeedSortOrder.NEW, currentSort)

        // Tap //funny quick chip filters feed to //funny
        composeTestRule.onNodeWithTag("scope_branch_funny").performClick()
        composeTestRule.waitForIdle()
        assertTrue(currentScope is FeedScope.Branch && (currentScope as FeedScope.Branch).branchSlug == "funny")
        composeTestRule.onNodeWithText("Chronological Funny Strip", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("Hot Tech Dispatch", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())

        // Open top //branch switcher sheet and return to //all
        composeTestRule.onNodeWithTag("branch_switcher_trigger").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("switcher_item_all").performClick()
        composeTestRule.waitForIdle()
        assertEquals(FeedScope.All, currentScope)
        assertTrue(createdBranchName == null)
    }

    @Test
    fun `branch manager attaches and detaches sources without global unsubscribe`() {
        val tech = BranchInfo(1L, "technology", "Technology", 0, true, 1, 0)
        val gaming = BranchInfo(2L, "gaming", "Gaming", 1, true, 0, 0)
        val sub = SubscriptionInfo(
            id = 10L,
            title = "Ars Technica",
            customTitle = null,
            feedUrl = "https://ars.example/rss",
            siteUrl = null,
            description = null,
            isPaused = false,
            lastSyncedAt = null,
            lastSuccessfulSyncAt = null,
            lastError = null,
            unreadCount = 0,
            branches = listOf(tech)
        )
        val removedCalls = mutableListOf<Pair<Long, Long>>()
        val addedCalls = mutableListOf<Pair<Long, Long>>()

        composeTestRule.setContent {
            PulseTheme {
                BranchManagerScreen(
                    branches = listOf(tech, gaming),
                    subscriptions = listOf(sub),
                    onBack = {},
                    onCreateBranch = {},
                    onRenameBranch = { _, _ -> },
                    onDeleteBranch = {},
                    onAddSourceToBranch = { subId, branchId -> addedCalls.add(subId to branchId) },
                    onRemoveSourceFromBranch = { subId, branchId -> removedCalls.add(subId to branchId) },
                    onSetSubscriptionBranches = { _, _ -> },
                    onOpenBranchFeed = {},
                    onOpenDiscoverForBranch = {},
                    onOpenSubscriptionDetail = {}
                )
            }
        }

        // Open //technology sources sheet and detach Ars Technica without global unsubscribe
        composeTestRule.onNodeWithTag("branch_sources_button_technology").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("remove_source_10_from_technology").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(10L to 1L), removedCalls)

        // Dismiss sheet and attach Ars Technica to //gaming
        composeTestRule.onNodeWithTag("branch_sources_done").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("branch_sources_button_gaming").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_source_10_to_gaming").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(10L to 2L), addedCalls)
    }

    @Test
    fun `migration 2 to 3 preserves subscriptions, articles, bookmarks, history, read states, and evolves categories into branches`() = runTest {
        val dbFile = File(context.cacheDir, "pulse_v2_migration_test_${System.nanoTime()}.db")
        if (dbFile.exists()) dbFile.delete()

        val v2Helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 2) {
            override fun onCreate(sqLite: SQLiteDatabase) {
                sqLite.execSQL("PRAGMA foreign_keys=ON;")
                sqLite.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `categories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                sqLite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name` ON `categories` (`name`)")

                sqLite.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subscriptions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `customTitle` TEXT,
                        `feedUrl` TEXT NOT NULL,
                        `siteUrl` TEXT,
                        `description` TEXT,
                        `isPaused` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER,
                        `lastSuccessfulSyncAt` INTEGER,
                        `lastError` TEXT,
                        `etag` TEXT,
                        `lastModified` TEXT,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                sqLite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_subscriptions_feedUrl` ON `subscriptions` (`feedUrl`)")

                sqLite.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subscription_category_cross_ref` (
                        `subscriptionId` INTEGER NOT NULL,
                        `categoryId` INTEGER NOT NULL,
                        PRIMARY KEY(`subscriptionId`, `categoryId`),
                        FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_subscription_category_cross_ref_subscriptionId` ON `subscription_category_cross_ref` (`subscriptionId`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_subscription_category_cross_ref_categoryId` ON `subscription_category_cross_ref` (`categoryId`)")

                sqLite.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_feeds` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `categoryIdsCsv` TEXT NOT NULL,
                        `subscriptionIdsCsv` TEXT NOT NULL,
                        `unreadOnly` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                sqLite.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `articles` (
                        `id` TEXT NOT NULL,
                        `canonicalKey` TEXT NOT NULL,
                        `subscriptionId` INTEGER,
                        `sourceNameSnapshot` TEXT,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `excerpt` TEXT,
                        `contentHtml` TEXT,
                        `author` TEXT,
                        `thumbnailUrl` TEXT,
                        `publishedAt` INTEGER,
                        `updatedAt` INTEGER,
                        `fetchedAt` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `isBookmarked` INTEGER NOT NULL,
                        `bookmarkedAt` INTEGER,
                        `lastOpenedAt` INTEGER,
                        `engagementScore` INTEGER,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_subscriptionId` ON `articles` (`subscriptionId`)")
                sqLite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_articles_canonicalKey` ON `articles` (`canonicalKey`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_publishedAt` ON `articles` (`publishedAt`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_fetchedAt` ON `articles` (`fetchedAt`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_updatedAt` ON `articles` (`updatedAt`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isRead` ON `articles` (`isRead`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isBookmarked_bookmarkedAt` ON `articles` (`isBookmarked`, `bookmarkedAt`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_lastOpenedAt` ON `articles` (`lastOpenedAt`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_engagementScore` ON `articles` (`engagementScore`)")

                sqLite.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `article_subscriptions` (
                        `articleId` TEXT NOT NULL,
                        `subscriptionId` INTEGER NOT NULL,
                        `guidInFeed` TEXT,
                        `urlInFeed` TEXT NOT NULL,
                        `discoveredAt` INTEGER NOT NULL,
                        PRIMARY KEY(`articleId`, `subscriptionId`),
                        FOREIGN KEY(`articleId`) REFERENCES `articles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_article_subscriptions_articleId` ON `article_subscriptions` (`articleId`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_article_subscriptions_subscriptionId` ON `article_subscriptions` (`subscriptionId`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_article_subscriptions_discoveredAt` ON `article_subscriptions` (`discoveredAt`)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val writable = v2Helper.writableDatabase
        writable.execSQL("INSERT INTO categories (id, name, sortOrder, isDefault, createdAt) VALUES (1, 'Technology', 0, 1, 100)")
        writable.execSQL("INSERT INTO categories (id, name, sortOrder, isDefault, createdAt) VALUES (2, 'Science & Space', 1, 1, 100)")
        writable.execSQL("INSERT INTO categories (id, name, sortOrder, isDefault, createdAt) VALUES (3, 'Australian News', 2, 1, 100)")
        writable.execSQL("INSERT INTO subscriptions (id, title, customTitle, feedUrl, isPaused, createdAt) VALUES (10, 'Ars Technica', NULL, 'https://ars.example/rss', 0, 100)")
        writable.execSQL("INSERT INTO subscriptions (id, title, customTitle, feedUrl, isPaused, createdAt) VALUES (11, 'ABC Australia', NULL, 'https://abc.au.example/rss', 0, 100)")
        writable.execSQL("INSERT INTO subscription_category_cross_ref (subscriptionId, categoryId) VALUES (10, 1)")
        writable.execSQL("INSERT INTO subscription_category_cross_ref (subscriptionId, categoryId) VALUES (10, 2)")
        writable.execSQL("INSERT INTO subscription_category_cross_ref (subscriptionId, categoryId) VALUES (11, 3)")
        writable.execSQL("INSERT INTO custom_feeds (id, name, categoryIdsCsv, subscriptionIdsCsv, unreadOnly, createdAt) VALUES (7, 'Morning Brief', '1,3', '10', 1, 100)")

        val artSaved = FeedParser.sha256("https://ars.example/saved")
        val artHistory = FeedParser.sha256("https://abc.au.example/history")
        writable.execSQL(
            """
            INSERT INTO articles (id, canonicalKey, subscriptionId, sourceNameSnapshot, title, url, excerpt, publishedAt, fetchedAt, isRead, isBookmarked, bookmarkedAt, lastOpenedAt, engagementScore)
            VALUES ('$artSaved', '$artSaved', 10, 'Ars Technica', 'Saved V2 Story', 'https://ars.example/saved', 'Saved excerpt', 50000, 60000, 0, 1, 70000, NULL, 95)
            """.trimIndent()
        )
        writable.execSQL(
            """
            INSERT INTO articles (id, canonicalKey, subscriptionId, sourceNameSnapshot, title, url, excerpt, publishedAt, fetchedAt, isRead, isBookmarked, bookmarkedAt, lastOpenedAt, engagementScore)
            VALUES ('$artHistory', '$artHistory', 11, 'ABC Australia', 'Read V2 Story', 'https://abc.au.example/history', 'History excerpt', 45000, 61000, 1, 0, NULL, 80000, NULL)
            """.trimIndent()
        )
        writable.execSQL("INSERT INTO article_subscriptions (articleId, subscriptionId, urlInFeed, discoveredAt) VALUES ('$artSaved', 10, 'https://ars.example/saved', 60000)")
        writable.execSQL("INSERT INTO article_subscriptions (articleId, subscriptionId, urlInFeed, discoveredAt) VALUES ('$artHistory', 11, 'https://abc.au.example/history', 61000)")
        writable.close()
        v2Helper.close()

        val migratedDb = Room.databaseBuilder(context, PulseDatabase::class.java, dbFile.absolutePath)
            .addMigrations(PulseDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        try {
            val migratedDao = migratedDb.pulseDao()
            val migratedRepo = PulseRepository(
                dao = migratedDao,
                networkClient = FeedNetworkClient(),
                prefsRepo = UserPreferencesRepository(context),
                database = migratedDb
            )

            // Categories evolved into clean //branch slugs while preserving IDs
            val branches = migratedDao.getBranchesOnce().associateBy { it.id }
            assertEquals(3, branches.size)
            assertEquals("technology", branches[1L]!!.slug)
            assertEquals("science", branches[2L]!!.slug)
            assertEquals("australia", branches[3L]!!.slug)

            // Subscriptions & many-to-many memberships preserved
            val sub10 = migratedRepo.observeSubscription(10L).first()!!
            assertEquals(setOf("technology", "science"), sub10.branches.map { it.slug }.toSet())
            val sub11 = migratedRepo.observeSubscription(11L).first()!!
            assertEquals(listOf("australia"), sub11.branches.map { it.slug })

            // Custom feeds preserved with branchIds
            val customFeeds = migratedRepo.customFeedsFlow.first()
            assertEquals(1, customFeeds.size)
            assertEquals(listOf(1L, 3L), customFeeds.first().branchIds)
            assertEquals(listOf(10L), customFeeds.first().subscriptionIds)
            assertTrue(customFeeds.first().unreadOnly)

            // Articles, bookmarks, reading history, and read states preserved
            val savedArticle = migratedRepo.observeArticle(artSaved).first()!!
            assertTrue(savedArticle.isBookmarked)
            assertFalse(savedArticle.isRead)
            assertEquals(setOf("//technology", "//science"), savedArticle.branchHandles.toSet())

            val historyArticle = migratedRepo.observeArticle(artHistory).first()!!
            assertTrue(historyArticle.isRead)
            assertEquals(80000L, historyArticle.lastOpenedAt)
            assertEquals("//australia", historyArticle.primaryBranchHandle)

            assertEquals(1, migratedRepo.observeSavedCount(unreadOnly = false).first())
            assertEquals(1, migratedRepo.observeHistoryCount().first())
            assertEquals(1, migratedRepo.totalUnreadCountFlow.first())

            // BranchNameUtils slug check
            assertEquals("//worldnews", BranchNameUtils.formatHandle("World News"))
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    private suspend fun createBranchInfo(rawName: String): BranchInfo {
        val id = repo.createBranch(rawName).getOrThrow()
        return repo.branchesFlow.first().first { it.id == id }
    }

    private suspend fun insertArticleForSubscription(
        subId: Long,
        sourceName: String,
        title: String,
        url: String,
        publishedAt: Long,
        engagementScore: Int? = null
    ) {
        val key = FeedParser.sha256(FeedParser.canonicalizeUrl(url))
        dao.insertArticleIgnore(
            ArticleEntity(
                id = key,
                canonicalKey = key,
                subscriptionId = subId,
                sourceNameSnapshot = sourceName,
                title = title,
                url = url,
                excerpt = "Summary for $title",
                contentHtml = null,
                author = null,
                thumbnailUrl = null,
                publishedAt = publishedAt,
                updatedAt = null,
                fetchedAt = publishedAt,
                engagementScore = engagementScore
            )
        )
        dao.insertArticleSubscriptionIgnore(
            ArticleSubscriptionEntity(
                articleId = key,
                subscriptionId = subId,
                urlInFeed = url,
                discoveredAt = publishedAt
            )
        )
    }
}
