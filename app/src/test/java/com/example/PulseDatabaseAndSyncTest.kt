package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArticleEntity
import com.example.data.local.ArticleSubscriptionEntity
import com.example.data.local.BranchEntity
import com.example.data.local.FeedQueryBuilder
import com.example.data.local.PulseDao
import com.example.data.local.PulseDatabase
import com.example.data.local.SubscriptionEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.CleartextPolicy
import com.example.data.network.FeedNetworkClient
import com.example.data.network.FeedParser
import com.example.data.network.FeedSecurityPolicy
import com.example.data.repository.PulseRepository
import com.example.model.DateRangeFilter
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.ParsedArticle
import com.example.model.ParsedFeed
import com.example.model.ReadFilter
import com.example.model.SavedSortOrder
import com.example.ui.components.TimeFormatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseDatabaseAndSyncTest {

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
    fun `exceeding 1500 articles preserves saved, history, search, unread counts, and pagination`() = runTest {
        val branchId = dao.insertBranch(BranchEntity(slug = "archive", name = "Archive", sortOrder = 0))
        val subId = dao.insertSubscription(
            SubscriptionEntity(
                title = "High Volume Feed",
                feedUrl = "https://volume.example.org/rss.xml"
            )
        )
        dao.setBranchesForSubscription(subId, listOf(branchId))

        val totalArticles = 1650
        val baseTime = 1_700_000_000_000L

        // Insert 1650 articles where index 1 is oldest and index 1650 is newest
        for (i in 1..totalArticles) {
            val url = "https://volume.example.org/post/$i"
            val key = FeedParser.sha256(FeedParser.canonicalizeUrl(url))
            val isOldestBookmark = (i == 1)
            val isOldestHistory = (i == 2)
            val hasSearchKeyword = (i == 5)
            val entity = ArticleEntity(
                id = key,
                canonicalKey = key,
                subscriptionId = subId,
                sourceNameSnapshot = "High Volume Feed",
                title = if (hasSearchKeyword) "Ancient Archaeopteryx Discovery #$i" else "Dispatch #$i",
                url = url,
                excerpt = "Summary for dispatch $i",
                contentHtml = "<p>Body $i</p>",
                author = "Reporter",
                thumbnailUrl = null,
                publishedAt = baseTime + i * 60_000L,
                updatedAt = null,
                fetchedAt = baseTime + i * 60_000L,
                isRead = isOldestHistory,
                isBookmarked = isOldestBookmark,
                bookmarkedAt = if (isOldestBookmark) baseTime + 10_000L else null,
                lastOpenedAt = if (isOldestHistory) baseTime + 20_000L else null
            )
            dao.insertArticleIgnore(entity)
            dao.insertArticleSubscriptionIgnore(
                ArticleSubscriptionEntity(
                    articleId = key,
                    subscriptionId = subId,
                    urlInFeed = url,
                    discoveredAt = entity.fetchedAt
                )
            )
        }

        // Saved remains accessible beyond 1500 newer articles
        assertEquals(1, repo.observeSavedCount(unreadOnly = false).first())
        val saved = repo.observeSavedArticles(SavedSortOrder.BOOKMARKED_NEWEST, unreadOnly = false, limit = 60).first()
        assertEquals(1, saved.size)
        assertEquals("Dispatch #1", saved.first().title)

        // History remains accessible beyond 1500 newer articles
        assertEquals(1, repo.observeHistoryCount().first())
        val history = repo.observeHistoryArticles(limit = 60).first()
        assertEquals(1, history.size)
        assertEquals("Dispatch #2", history.first().title)

        // Search finds older articles ranked past 1500
        assertEquals(1, repo.observeSearchCount("Archaeopteryx", ReadFilter.ALL, DateRangeFilter.ANY_TIME).first())
        val searchHits = repo.observeSearchArticles("Archaeopteryx", ReadFilter.ALL, DateRangeFilter.ANY_TIME, limit = 60).first()
        assertEquals(1, searchHits.size)
        assertEquals("Ancient Archaeopteryx Discovery #5", searchHits.first().title)

        // Unread count reflects all 1649 unread articles across SQL aggregation
        assertEquals(1649, repo.totalUnreadCountFlow.first())
        assertEquals(1650, repo.observeFeedCount(FeedScope.All, null).first())

        // Pagination walks all 1650 items in chunks of 250 without duplicates or gaps
        val collectedIds = mutableListOf<String>()
        var offset = 0
        while (offset < totalArticles) {
            val pageQuery = FeedQueryBuilder.buildFeedArticlesQuery(
                scope = FeedScope.All,
                customFeed = null,
                sortOrder = FeedSortOrder.NEW,
                limit = 250,
                offset = offset
            )
            val page = dao.observeArticlesRaw(pageQuery).first()
            assertTrue(page.isNotEmpty())
            collectedIds.addAll(page.map { it.article.id })
            offset += 250
        }
        assertEquals(totalArticles, collectedIds.size)
        assertEquals(totalArticles, collectedIds.distinct().size)
    }

    @Test
    fun `undated articles sort after dated articles using retrieval time secondarily`() = runTest {
        val subId = dao.insertSubscription(
            SubscriptionEntity(title = "Mixed Dates", feedUrl = "https://dates.example.org/rss.xml")
        )

        suspend fun insertItem(slug: String, publishedAt: Long?, fetchedAt: Long) {
            val url = "https://dates.example.org/$slug"
            val key = FeedParser.sha256(url)
            dao.insertArticleIgnore(
                ArticleEntity(
                    id = key,
                    canonicalKey = key,
                    subscriptionId = subId,
                    sourceNameSnapshot = "Mixed Dates",
                    title = slug,
                    url = url,
                    excerpt = null,
                    contentHtml = null,
                    author = null,
                    thumbnailUrl = null,
                    publishedAt = publishedAt,
                    updatedAt = null,
                    fetchedAt = fetchedAt
                )
            )
            dao.insertArticleSubscriptionIgnore(
                ArticleSubscriptionEntity(articleId = key, subscriptionId = subId, urlInFeed = url, discoveredAt = fetchedAt)
            )
        }

        insertItem("dated-older", publishedAt = 1_000L, fetchedAt = 10_000L)
        insertItem("dated-newer", publishedAt = 5_000L, fetchedAt = 10_000L)
        insertItem("undated-fetched-last", publishedAt = null, fetchedAt = 99_999L)
        insertItem("undated-fetched-earlier", publishedAt = null, fetchedAt = 50_000L)

        val newestFirst = repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.NEW, limit = 20).first()
        assertEquals(
            listOf("dated-newer", "dated-older", "undated-fetched-last", "undated-fetched-earlier"),
            newestFirst.map { it.title }
        )

        val oldestFirst = repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.OLDEST_FIRST, limit = 20).first()
        assertEquals(
            listOf("dated-older", "dated-newer", "undated-fetched-earlier", "undated-fetched-last"),
            oldestFirst.map { it.title }
        )

        assertEquals("Date unavailable", TimeFormatters.formatRelativeCompact(null))
        assertEquals("Publication date unavailable", TimeFormatters.formatFullDateTime(null))
    }

    @Test
    fun `cross-source duplicates unify in feed, preserve all sources, share state, and survive partial unsubscribe`() = runTest {
        val branchWorld = dao.insertBranch(BranchEntity(slug = "worldnews", name = "World News", sortOrder = 0))
        val branchTech = dao.insertBranch(BranchEntity(slug = "technology", name = "Technology", sortOrder = 1))
        val branchGen = dao.insertBranch(BranchEntity(slug = "general", name = "General", sortOrder = 2))

        val subAbc = dao.insertSubscription(SubscriptionEntity(title = "ABC News", feedUrl = "https://abc.example.org/rss")).let { id ->
            dao.setBranchesForSubscription(id, listOf(branchWorld))
            dao.getSubscriptionById(id)!!
        }
        val subTech = dao.insertSubscription(SubscriptionEntity(title = "Tech RSS", feedUrl = "https://tech.example.org/rss")).let { id ->
            dao.setBranchesForSubscription(id, listOf(branchTech))
            dao.getSubscriptionById(id)!!
        }
        val subGeneral = dao.insertSubscription(SubscriptionEntity(title = "General News", feedUrl = "https://gen.example.org/rss")).let { id ->
            dao.setBranchesForSubscription(id, listOf(branchGen))
            dao.getSubscriptionById(id)!!
        }

        val sharedVariants = listOf(
            subAbc to "https://www.globalnews.example.com/2026/11/quantum-breakthrough/?utm_source=abc",
            subTech to "http://globalnews.example.com/2026/11/quantum-breakthrough#comments",
            subGeneral to "https://globalnews.example.com/2026/11/quantum-breakthrough?fbclid=xyz"
        )

        sharedVariants.forEachIndexed { idx, (sub, urlVariant) ->
            val extraUnshared = if (sub.id == subAbc.id) {
                listOf(
                    ParsedArticle(
                        guid = "abc-only",
                        title = "ABC Exclusive",
                        url = "https://abc.example.org/local-story",
                        excerpt = "Local",
                        contentHtml = null,
                        author = null,
                        thumbnailUrl = null,
                        publishedAt = 2_000L,
                        updatedAt = null,
                        engagementScore = null
                    ),
                    ParsedArticle(
                        guid = "abc-saved",
                        title = "ABC Saved Story",
                        url = "https://abc.example.org/saved-story",
                        excerpt = "Saved",
                        contentHtml = null,
                        author = null,
                        thumbnailUrl = null,
                        publishedAt = 1_500L,
                        updatedAt = null,
                        engagementScore = null
                    )
                )
            } else {
                emptyList()
            }

            repo.persistParsedFeed(
                sub = sub,
                parsed = ParsedFeed(
                    title = sub.title,
                    siteUrl = null,
                    description = null,
                    feedUrl = sub.feedUrl,
                    articles = listOf(
                        ParsedArticle(
                            guid = "guid-${sub.id}",
                            title = "Quantum Breakthrough",
                            url = urlVariant,
                            excerpt = "Shared summary",
                            contentHtml = "<p>Shared</p>",
                            author = "Science Desk",
                            thumbnailUrl = null,
                            publishedAt = 3_000L,
                            updatedAt = null,
                            engagementScore = null
                        )
                    ) + extraUnshared
                ),
                fetchedAt = 10_000L + idx
            )
        }

        val sharedKey = FeedParser.sha256("https://globalnews.example.com/2026/11/quantum-breakthrough")
        val savedAbcKey = FeedParser.sha256("https://abc.example.org/saved-story")
        val abcOnlyKey = FeedParser.sha256("https://abc.example.org/local-story")

        // Only 3 distinct articles in DB (1 shared + 2 ABC exclusives)
        assertEquals(3, dao.getTotalArticleCountOnce())
        assertEquals(3, dao.getAssociationsForArticle(sharedKey).size)

        // Unified feed shows the shared article once, with all 3 sources attached
        val unified = repo.observeFeedArticles(FeedScope.All, null, FeedSortOrder.NEW, 60).first()
        assertEquals(3, unified.size)
        val sharedUnified = unified.first { it.id == sharedKey }
        assertEquals(3, sharedUnified.sources.size)
        assertEquals(setOf("ABC News", "Tech RSS", "General News"), sharedUnified.sources.map { it.title }.toSet())

        // Filtering by each subscription or branch returns the shared article
        for (sub in listOf(subAbc, subTech, subGeneral)) {
            val subFeed = repo.observeFeedArticles(FeedScope.Subscription(sub.id, sub.title), null, FeedSortOrder.NEW, 60).first()
            assertTrue(subFeed.any { it.id == sharedKey })
            assertEquals(sub.title, subFeed.first { it.id == sharedKey }.sourceName)
        }
        assertTrue(repo.observeFeedArticles(FeedScope.Branch(branchTech, "technology", "Technology"), null, FeedSortOrder.NEW, 60).first().any { it.id == sharedKey })
        assertTrue(repo.observeFeedArticles(FeedScope.Branch(branchGen, "general", "General"), null, FeedSortOrder.NEW, 60).first().any { it.id == sharedKey })

        // Bookmark & read state belong to the canonical article
        repo.toggleBookmark(sharedKey)
        repo.toggleBookmark(savedAbcKey)
        repo.setArticleRead(sharedKey, true)

        val techViewShared = repo.observeFeedArticles(FeedScope.Subscription(subTech.id, subTech.title), null, FeedSortOrder.NEW, 60).first().first { it.id == sharedKey }
        val genViewShared = repo.observeFeedArticles(FeedScope.Subscription(subGeneral.id, subGeneral.title), null, FeedSortOrder.NEW, 60).first().first { it.id == sharedKey }
        assertTrue(techViewShared.isBookmarked && techViewShared.isRead)
        assertTrue(genViewShared.isBookmarked && genViewShared.isRead)

        // Delete ABC News subscription:
        // - sharedKey must survive with remaining 2 associations & updated sourceNameSnapshot
        // - abcOnlyKey (unshared, unbookmarked, unopened) must be deleted
        // - savedAbcKey (unshared, bookmarked) must survive for Saved Archive
        repo.deleteSubscription(subAbc.id)

        val survivingShared = dao.getArticleById(sharedKey)
        assertNotNull(survivingShared)
        assertEquals(2, dao.getAssociationsForArticle(sharedKey).size)
        assertTrue(survivingShared!!.subscriptionId == subTech.id || survivingShared.subscriptionId == subGeneral.id)
        assertNull(dao.getArticleById(abcOnlyKey))
        val survivingSavedAbc = dao.getArticleById(savedAbcKey)
        assertNotNull(survivingSavedAbc)
        assertNull(survivingSavedAbc!!.subscriptionId)
        val savedItem = repo.observeArticle(savedAbcKey).first()!!
        assertEquals("ABC News", savedItem.sourceName)
        assertTrue(savedItem.sources.isEmpty())
    }

    @Test
    fun `cancelling feed sync propagates CancellationException and does not record subscription error`() = runTest {
        val publicDummyDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return listOf(InetAddress.getByAddress(hostname, byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
            }
        }
        val cancelNetworkClient = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(
                preferHttpsUpgrade = true,
                cleartextPolicy = CleartextPolicy.ALLOWLIST_ONLY
            ),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    if (url.contains("cancel.example.org")) {
                        throw CancellationException("Sync job cancelled")
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(500)
                        .message("Server Error")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
        )
        val syncRepo = PulseRepository(
            dao = dao,
            networkClient = cancelNetworkClient,
            prefsRepo = UserPreferencesRepository(context),
            database = db
        )

        val cancelSubId = dao.insertSubscription(
            SubscriptionEntity(title = "Cancelled Feed", feedUrl = "https://cancel.example.org/rss.xml")
        )
        val errorSubId = dao.insertSubscription(
            SubscriptionEntity(title = "Error Feed", feedUrl = "https://error.example.org/rss.xml")
        )

        // 1. Direct single-subscription refresh cancellation propagates and leaves sync status untouched
        var singleCancelled = false
        try {
            syncRepo.refreshSubscription(cancelSubId)
            fail("Expected CancellationException from refreshSubscription")
        } catch (_: CancellationException) {
            singleCancelled = true
        }
        assertTrue(singleCancelled)
        val afterSingleCancel = dao.getSubscriptionById(cancelSubId)!!
        assertNull(afterSingleCancel.lastError)
        assertNull(afterSingleCancel.lastSyncedAt)

        // 2. Coroutine cancellation during refreshAllActiveFeeds propagates through coroutineScope
        val started = CompletableDeferred<Unit>()
        var allCancelled = false
        lateinit var refreshJob: kotlinx.coroutines.Job
        val slowNetworkClient = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    if (url.contains("cancel.example.org")) {
                        started.complete(Unit)
                        refreshJob.cancel()
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(302)
                            .message("Found")
                            .header("Location", "https://cancel.example.org/hop2")
                            .body("".toResponseBody())
                            .build()
                    } else {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(500)
                            .message("Server Error")
                            .body("".toResponseBody())
                            .build()
                    }
                }
            }
        )
        val coopRepo = PulseRepository(
            dao = dao,
            networkClient = slowNetworkClient,
            prefsRepo = UserPreferencesRepository(context),
            database = db
        )
        refreshJob = launch {
            try {
                coopRepo.refreshAllActiveFeeds()
            } catch (e: CancellationException) {
                allCancelled = true
                throw e
            }
        }
        refreshJob.join()
        assertTrue(allCancelled)
        assertNull(dao.getSubscriptionById(cancelSubId)!!.lastError)
        assertNull(dao.getSubscriptionById(cancelSubId)!!.lastSyncedAt)

        // 3. Ordinary network failures (HTTP 500) continue to be handled and recorded normally
        val errorResult = syncRepo.refreshSubscription(errorSubId)
        assertTrue(errorResult.isFailure)
        val afterError = dao.getSubscriptionById(errorSubId)!!
        assertNotNull(afterError.lastError)
        assertTrue(afterError.lastError!!.contains("500"))
        assertNotNull(afterError.lastSyncedAt)
    }

    @Test
    fun `migration 1 to 2 preserves authentic v1 schema data, constraints, and populates article_subscriptions`() = runTest {
        val dbFile = File(context.cacheDir, "pulse_v1_migration_test_${System.nanoTime()}.db")
        if (dbFile.exists()) dbFile.delete()

        val v1Helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 1) {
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
                        `subscriptionId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `excerpt` TEXT,
                        `contentHtml` TEXT,
                        `author` TEXT,
                        `thumbnailUrl` TEXT,
                        `publishedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER,
                        `fetchedAt` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `isBookmarked` INTEGER NOT NULL,
                        `bookmarkedAt` INTEGER,
                        `lastOpenedAt` INTEGER,
                        `engagementScore` INTEGER,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_subscriptionId` ON `articles` (`subscriptionId`)")
                sqLite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_articles_canonicalKey` ON `articles` (`canonicalKey`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_publishedAt` ON `articles` (`publishedAt`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isRead` ON `articles` (`isRead`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isBookmarked` ON `articles` (`isBookmarked`)")
                sqLite.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_lastOpenedAt` ON `articles` (`lastOpenedAt`)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val writable = v1Helper.writableDatabase
        writable.execSQL("INSERT INTO categories (id, name, sortOrder, isDefault, createdAt) VALUES (10, 'Technology', 0, 1, 100)")
        writable.execSQL("INSERT INTO categories (id, name, sortOrder, isDefault, createdAt) VALUES (11, 'World News', 1, 1, 100)")
        writable.execSQL("INSERT INTO subscriptions (id, title, customTitle, feedUrl, isPaused, createdAt) VALUES (1, 'Feed One', NULL, 'https://one.example.org/rss', 0, 100)")
        writable.execSQL("INSERT INTO subscriptions (id, title, customTitle, feedUrl, isPaused, createdAt) VALUES (2, 'Feed Two', 'Custom Two', 'https://two.example.org/rss', 0, 100)")
        writable.execSQL("INSERT INTO subscription_category_cross_ref (subscriptionId, categoryId) VALUES (1, 10)")
        writable.execSQL("INSERT INTO subscription_category_cross_ref (subscriptionId, categoryId) VALUES (2, 11)")
        writable.execSQL("INSERT INTO custom_feeds (id, name, categoryIdsCsv, subscriptionIdsCsv, unreadOnly, createdAt) VALUES (5, 'Tech Digest', '10', '1', 0, 100)")

        val keySharedStory = FeedParser.sha256(FeedParser.canonicalizeUrl("https://example.org/v1-bookmarked"))
        val keyHistoryStory = FeedParser.sha256(FeedParser.canonicalizeUrl("https://example.org/v1-history"))
        val keyRegularStory = FeedParser.sha256(FeedParser.canonicalizeUrl("https://example.org/v1-regular"))

        writable.execSQL(
            """
            INSERT INTO articles (id, canonicalKey, subscriptionId, title, url, excerpt, author, publishedAt, updatedAt, fetchedAt, isRead, isBookmarked, bookmarkedAt, lastOpenedAt, engagementScore)
            VALUES ('$keySharedStory', '$keySharedStory', 1, 'Bookmarked V1 Story', 'https://example.org/v1-bookmarked', 'Excerpt 1', 'Alice', 50000, 55000, 60000, 0, 1, 70000, NULL, 42)
            """.trimIndent()
        )
        writable.execSQL(
            """
            INSERT INTO articles (id, canonicalKey, subscriptionId, title, url, excerpt, author, publishedAt, updatedAt, fetchedAt, isRead, isBookmarked, bookmarkedAt, lastOpenedAt, engagementScore)
            VALUES ('$keyHistoryStory', '$keyHistoryStory', 2, 'History V1 Story', 'https://example.org/v1-history', 'Excerpt 2', 'Bob', 45000, NULL, 61000, 1, 0, NULL, 80000, NULL)
            """.trimIndent()
        )
        writable.execSQL(
            """
            INSERT INTO articles (id, canonicalKey, subscriptionId, title, url, excerpt, author, publishedAt, updatedAt, fetchedAt, isRead, isBookmarked, bookmarkedAt, lastOpenedAt, engagementScore)
            VALUES ('$keyRegularStory', '$keyRegularStory', 1, 'Regular V1 Story', 'https://example.org/v1-regular', 'Excerpt 3', NULL, 40000, NULL, 62000, 0, 0, NULL, NULL, NULL)
            """.trimIndent()
        )
        writable.close()
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(context, PulseDatabase::class.java, dbFile.absolutePath)
            .addMigrations(PulseDatabase.MIGRATION_1_2, PulseDatabase.MIGRATION_2_3)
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

            assertEquals(3, migratedDao.getTotalArticleCountOnce())
            assertEquals(2, migratedDao.getBranchesOnce().size)
            assertEquals(2, migratedDao.getSubscriptionsOnce().size)
            assertEquals(1, migratedDao.observeCustomFeeds().first().size)

            val bookmarked = migratedDao.getArticleByCanonicalKey(keySharedStory)!!
            assertTrue(bookmarked.isBookmarked)
            assertEquals(70000L, bookmarked.bookmarkedAt)
            assertEquals(50000L, bookmarked.publishedAt)
            assertEquals(55000L, bookmarked.updatedAt)
            assertEquals(42, bookmarked.engagementScore)
            assertEquals("Feed One", bookmarked.sourceNameSnapshot)
            assertEquals(setOf(1L), migratedDao.getAssociationsForArticle(bookmarked.id).map { it.subscriptionId }.toSet())

            val history = migratedDao.getArticleByCanonicalKey(keyHistoryStory)!!
            assertTrue(history.isRead)
            assertEquals(80000L, history.lastOpenedAt)
            assertEquals("Custom Two", history.sourceNameSnapshot)
            assertEquals(setOf(2L), migratedDao.getAssociationsForArticle(history.id).map { it.subscriptionId }.toSet())

            // Verify v2 cross-source linking & SET NULL unsubscribe behavior work cleanly after migration
            val sub2 = migratedDao.getSubscriptionById(2L)!!
            migratedRepo.persistParsedFeed(
                sub = sub2,
                parsed = ParsedFeed(
                    title = sub2.title,
                    siteUrl = null,
                    description = null,
                    feedUrl = sub2.feedUrl,
                    articles = listOf(
                        ParsedArticle(
                            guid = "v2-cross",
                            title = "Bookmarked V1 Story",
                            url = "https://www.example.org/v1-bookmarked?utm_source=feedtwo",
                            excerpt = null,
                            contentHtml = null,
                            author = null,
                            thumbnailUrl = null,
                            publishedAt = 50000L,
                            updatedAt = null
                        )
                    )
                ),
                fetchedAt = 90000L
            )
            assertEquals(3, migratedDao.getTotalArticleCountOnce())
            assertEquals(setOf(1L, 2L), migratedDao.getAssociationsForArticle(bookmarked.id).map { it.subscriptionId }.toSet())

            // Unsubscribing from Feed One keeps Bookmarked V1 Story (now linked to Feed Two) & removes unbookmarked Regular V1 Story
            migratedRepo.deleteSubscription(1L)
            val survivingBookmarked = migratedDao.getArticleById(bookmarked.id)
            assertNotNull(survivingBookmarked)
            assertEquals(2L, survivingBookmarked!!.subscriptionId)
            assertEquals("Custom Two", survivingBookmarked.sourceNameSnapshot)
            assertNull(migratedDao.getArticleById(keyRegularStory))
            assertNotNull(migratedDao.getArticleById(history.id))
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
