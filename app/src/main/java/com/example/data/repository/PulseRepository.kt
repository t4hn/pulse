package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.ArticleEntity
import com.example.data.local.ArticleSubscriptionEntity
import com.example.data.local.ArticleWithSources
import com.example.data.local.CategoryEntity
import com.example.data.local.CustomFeedEntity
import com.example.data.local.FeedQueryBuilder
import com.example.data.local.PulseDao
import com.example.data.local.PulseDatabase
import com.example.data.local.SubscriptionEntity
import com.example.data.local.SubscriptionWithCategories
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.FeedNetworkClient
import com.example.data.network.FeedParser
import com.example.data.network.FeedUrlValidator
import com.example.model.ArticleItem
import com.example.model.ArticleSourceInfo
import com.example.model.CategoryInfo
import com.example.model.CustomFeedInfo
import com.example.model.DateRangeFilter
import com.example.model.DiscoveredFeedPreview
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.ParsedFeed
import com.example.model.ReadFilter
import com.example.model.SavedSortOrder
import com.example.model.SubscriptionInfo
import com.example.model.SuggestedFeedsCatalog
import com.example.model.SyncSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class PulseRepository(
    private val dao: PulseDao,
    private val networkClient: FeedNetworkClient,
    private val prefsRepo: UserPreferencesRepository,
    private val database: PulseDatabase? = null
) {

    private val dbWriteMutex = Mutex()

    private suspend fun <T> runInWriteTransaction(block: suspend () -> T): T {
        return dbWriteMutex.withLock {
            if (database != null) {
                database.withTransaction { block() }
            } else {
                block()
            }
        }
    }

    val subscriptionsFlow: Flow<List<SubscriptionInfo>> = combine(
        dao.observeSubscriptionsWithCategories(),
        dao.observeUnreadCountsBySubscription()
    ) { subs, unreadCounts ->
        val unreadBySub = unreadCounts.associate { it.subscriptionId to it.unreadCount }
        subs.map { swc ->
            mapSubscription(swc, unreadBySub[swc.subscription.id] ?: 0)
        }
    }

    val categoriesFlow: Flow<List<CategoryInfo>> = combine(
        dao.observeCategories(),
        dao.observeSubscriptionsWithCategories(),
        dao.observeUnreadCountsByCategory()
    ) { categories, subs, unreadCounts ->
        val unreadByCategory = unreadCounts.associate { it.categoryId to it.unreadCount }
        categories.map { cat ->
            val matchingSubs = subs.filter { swc -> swc.categories.any { it.id == cat.id } }
            CategoryInfo(
                id = cat.id,
                name = cat.name,
                sortOrder = cat.sortOrder,
                isDefault = cat.isDefault,
                subscriptionCount = matchingSubs.size,
                unreadCount = unreadByCategory[cat.id] ?: 0
            )
        }
    }

    val customFeedsFlow: Flow<List<CustomFeedInfo>> = combine(
        dao.observeCustomFeeds(),
        dao.observeCategories()
    ) { entities, _ ->
        entities.map { entity ->
            CustomFeedInfo(
                id = entity.id,
                name = entity.name,
                categoryIds = entity.categoryIdsCsv.split(",").mapNotNull { it.trim().toLongOrNull() },
                subscriptionIds = entity.subscriptionIdsCsv.split(",").mapNotNull { it.trim().toLongOrNull() },
                unreadOnly = entity.unreadOnly
            )
        }
    }

    val totalUnreadCountFlow: Flow<Int> = dao.observeTotalUnreadCount()

    fun observeFeedArticles(
        scope: FeedScope,
        customFeed: CustomFeedInfo?,
        sortOrder: FeedSortOrder,
        limit: Int
    ): Flow<List<ArticleItem>> {
        val query = FeedQueryBuilder.buildFeedArticlesQuery(
            scope = scope,
            customFeed = customFeed,
            sortOrder = sortOrder,
            limit = limit
        )
        val preferredSubId = (scope as? FeedScope.Subscription)?.subscriptionId
        return combine(
            dao.observeArticlesRaw(query),
            dao.observeSubscriptionsWithCategories()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws -> mapArticle(aws, subMap, preferredSubId) }
        }
    }

    fun observeFeedCount(scope: FeedScope, customFeed: CustomFeedInfo?): Flow<Int> {
        val query = FeedQueryBuilder.buildFeedCountQuery(scope, customFeed)
        return dao.observeCountRaw(query)
    }

    fun observeSavedArticles(
        sortOrder: SavedSortOrder,
        unreadOnly: Boolean,
        limit: Int
    ): Flow<List<ArticleItem>> {
        val query = FeedQueryBuilder.buildSavedArticlesQuery(
            sortOrder = sortOrder,
            unreadOnly = unreadOnly,
            limit = limit
        )
        return combine(
            dao.observeArticlesRaw(query),
            dao.observeSubscriptionsWithCategories()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws -> mapArticle(aws, subMap) }
        }
    }

    fun observeSavedCount(unreadOnly: Boolean): Flow<Int> = dao.observeSavedCount(unreadOnly)

    fun observeHistoryArticles(limit: Int): Flow<List<ArticleItem>> {
        return combine(
            dao.observeHistoryArticles(limit),
            dao.observeSubscriptionsWithCategories()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws -> mapArticle(aws, subMap) }
        }
    }

    fun observeHistoryCount(): Flow<Int> = dao.observeHistoryCount()

    fun observeSearchArticles(
        queryText: String,
        readFilter: ReadFilter,
        dateFilter: DateRangeFilter,
        limit: Int
    ): Flow<List<ArticleItem>> {
        val trimmed = queryText.trim()
        if (trimmed.isBlank()) return flowOf(emptyList())
        val cutoff = dateFilter.windowMillis?.let { System.currentTimeMillis() - it }
        val query = FeedQueryBuilder.buildSearchArticlesQuery(
            queryText = trimmed,
            readFilter = readFilter,
            publishedAfterMillis = cutoff,
            limit = limit
        )
        return combine(
            dao.observeArticlesRaw(query),
            dao.observeSubscriptionsWithCategories()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws -> mapArticle(aws, subMap) }
        }
    }

    fun observeSearchCount(
        queryText: String,
        readFilter: ReadFilter,
        dateFilter: DateRangeFilter
    ): Flow<Int> {
        val trimmed = queryText.trim()
        if (trimmed.isBlank()) return flowOf(0)
        val cutoff = dateFilter.windowMillis?.let { System.currentTimeMillis() - it }
        val query = FeedQueryBuilder.buildSearchCountQuery(
            queryText = trimmed,
            readFilter = readFilter,
            publishedAfterMillis = cutoff
        )
        return dao.observeCountRaw(query)
    }

    fun observeArticlesForSubscription(subscriptionId: Long, limit: Int): Flow<List<ArticleItem>> {
        return combine(
            dao.observeArticlesForSubscription(subscriptionId, limit),
            dao.observeSubscriptionsWithCategories()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws -> mapArticle(aws, subMap, preferredSubscriptionId = subscriptionId) }
        }
    }

    fun observeSubscriptionArticleCount(subscriptionId: Long): Flow<Int> =
        dao.observeSubscriptionArticleCount(subscriptionId)

    fun observeArticle(articleId: String): Flow<ArticleItem?> = combine(
        dao.observeArticleWithSourcesById(articleId),
        dao.observeSubscriptionsWithCategories()
    ) { aws, subs ->
        if (aws == null) return@combine null
        val subMap = subs.associateBy { it.subscription.id }
        mapArticle(aws, subMap)
    }

    fun observeSubscription(subscriptionId: Long): Flow<SubscriptionInfo?> = combine(
        dao.observeSubscriptionWithCategories(subscriptionId),
        dao.observeUnreadCountsBySubscription()
    ) { swc, unreadCounts ->
        if (swc == null) return@combine null
        val unreadCount = unreadCounts.firstOrNull { it.subscriptionId == subscriptionId }?.unreadCount ?: 0
        mapSubscription(swc, unreadCount)
    }

    private fun mapSubscription(swc: SubscriptionWithCategories, unreadCount: Int): SubscriptionInfo {
        return SubscriptionInfo(
            id = swc.subscription.id,
            title = swc.subscription.title,
            customTitle = swc.subscription.customTitle,
            feedUrl = swc.subscription.feedUrl,
            siteUrl = swc.subscription.siteUrl,
            description = swc.subscription.description,
            isPaused = swc.subscription.isPaused,
            lastSyncedAt = swc.subscription.lastSyncedAt,
            lastSuccessfulSyncAt = swc.subscription.lastSuccessfulSyncAt,
            lastError = swc.subscription.lastError,
            unreadCount = unreadCount,
            categories = swc.categories.sortedBy { it.sortOrder }.map {
                CategoryInfo(
                    id = it.id,
                    name = it.name,
                    sortOrder = it.sortOrder,
                    isDefault = it.isDefault
                )
            }
        )
    }

    private fun mapArticle(
        aws: ArticleWithSources,
        subMap: Map<Long, SubscriptionWithCategories>,
        preferredSubscriptionId: Long? = null
    ): ArticleItem {
        val article = aws.article
        val linkedSubs = aws.subscriptions.mapNotNull { sub ->
            val swc = subMap[sub.id]
            val sortedCats = swc?.categories?.sortedBy { it.sortOrder }.orEmpty()
            val displayTitle = sub.customTitle?.takeIf { it.isNotBlank() } ?: sub.title
            ArticleSourceInfo(
                subscriptionId = sub.id,
                title = displayTitle,
                categoryIds = sortedCats.map { it.id },
                primaryCategoryName = sortedCats.firstOrNull()?.name
            )
        }.sortedWith(
            compareByDescending<ArticleSourceInfo> { it.subscriptionId == preferredSubscriptionId }
                .thenByDescending { it.subscriptionId == article.subscriptionId }
                .thenBy { it.title.lowercase() }
        )

        val primarySource = linkedSubs.firstOrNull()
        val allCategoryIds = linkedSubs.flatMap { it.categoryIds }.distinct()
        val fallbackSub = article.subscriptionId?.let { subMap[it] }
        val fallbackName = fallbackSub?.let {
            it.subscription.customTitle?.takeIf { c -> c.isNotBlank() } ?: it.subscription.title
        } ?: article.sourceNameSnapshot ?: "Saved Archive"

        return ArticleItem(
            id = article.id,
            subscriptionId = primarySource?.subscriptionId ?: article.subscriptionId ?: 0L,
            sourceName = primarySource?.title ?: fallbackName,
            primaryCategoryName = primarySource?.primaryCategoryName
                ?: linkedSubs.firstNotNullOfOrNull { it.primaryCategoryName },
            categoryIds = allCategoryIds,
            sources = linkedSubs,
            title = article.title,
            url = article.url,
            excerpt = article.excerpt,
            contentHtml = article.contentHtml,
            author = article.author,
            thumbnailUrl = article.thumbnailUrl,
            publishedAt = article.publishedAt,
            updatedAt = article.updatedAt,
            fetchedAt = article.fetchedAt,
            isRead = article.isRead,
            isBookmarked = article.isBookmarked,
            bookmarkedAt = article.bookmarkedAt,
            lastOpenedAt = article.lastOpenedAt,
            engagementScore = article.engagementScore
        )
    }

    suspend fun ensureSeeded(): Boolean {
        val alreadySeeded = prefsRepo.isInitialSeedDone.first()
        if (alreadySeeded) return false

        val categoryIdsByName = mutableMapOf<String, Long>()
        SuggestedFeedsCatalog.defaultCategoryNames.forEachIndexed { index, name ->
            val existing = dao.getCategoryByName(name)
            val id = existing?.id ?: dao.insertCategory(
                CategoryEntity(name = name, sortOrder = index, isDefault = true)
            )
            val resolvedId = if (id > 0) id else dao.getCategoryByName(name)?.id ?: 0L
            if (resolvedId > 0) categoryIdsByName[name] = resolvedId
        }

        val existingSubs = dao.getSubscriptionsOnce()
        if (existingSubs.isEmpty()) {
            SuggestedFeedsCatalog.directory.filter { it.starterDefault }.forEach { starter ->
                val subId = dao.insertSubscription(
                    SubscriptionEntity(
                        title = starter.title,
                        feedUrl = starter.feedUrl,
                        siteUrl = starter.siteUrl,
                        description = starter.description
                    )
                )
                val catId = categoryIdsByName[starter.categoryName]
                if (catId != null) {
                    dao.setCategoriesForSubscription(subId, listOf(catId))
                }
            }
        }

        prefsRepo.markInitialSeedDone()
        return true
    }

    suspend fun refreshAllActiveFeeds(): SyncSummary = coroutineScope {
        val activeSubs = dao.getSubscriptionsOnce().filter { !it.isPaused }
        if (activeSubs.isEmpty()) {
            return@coroutineScope SyncSummary(syncedFeeds = 0, newArticlesCount = 0, failedFeeds = emptyList())
        }
        val semaphore = Semaphore(4)
        val results = activeSubs.map { sub ->
            async {
                semaphore.withPermit {
                    syncSingleSubscriptionInternal(sub)
                }
            }
        }.awaitAll()

        var newCount = 0
        val failures = mutableListOf<Pair<String, String>>()
        results.forEach { (sub, added, err) ->
            newCount += added
            if (err != null) {
                failures.add((sub.customTitle ?: sub.title) to err)
            }
        }

        // Prune unbookmarked, reading-history-free articles older than 45 days
        val cutoff = System.currentTimeMillis() - 45L * 24 * 60 * 60 * 1000
        dao.pruneOldArticles(cutoff)

        SyncSummary(
            syncedFeeds = activeSubs.size,
            newArticlesCount = newCount,
            failedFeeds = failures
        )
    }

    suspend fun refreshSubscription(subscriptionId: Long): Result<Int> {
        val sub = dao.getSubscriptionById(subscriptionId)
            ?: return Result.failure(IllegalArgumentException("Subscription not found"))
        val (_, added, err) = syncSingleSubscriptionInternal(sub)
        return if (err == null) Result.success(added) else Result.failure(IllegalStateException(err))
    }

    private suspend fun syncSingleSubscriptionInternal(sub: SubscriptionEntity): Triple<SubscriptionEntity, Int, String?> {
        val now = System.currentTimeMillis()
        return try {
            val response = networkClient.fetchRaw(
                url = sub.feedUrl,
                etag = sub.etag,
                lastModified = sub.lastModified
            )
            if (response.notModified) {
                dao.updateSubscriptionSyncStatus(
                    subscriptionId = sub.id,
                    syncedAt = now,
                    successAt = now,
                    error = null,
                    etag = response.etag,
                    lastModified = response.lastModified
                )
                return Triple(sub, 0, null)
            }

            val xml = response.body ?: throw IllegalStateException("Empty feed response")
            val parsed = FeedParser.parse(xml, response.finalUrl)
            val addedCount = persistParsedFeed(sub, parsed, fetchedAt = now)

            dao.updateSubscriptionSyncStatus(
                subscriptionId = sub.id,
                syncedAt = now,
                successAt = now,
                error = null,
                etag = response.etag,
                lastModified = response.lastModified
            )
            Triple(sub, addedCount, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message?.take(180) ?: "Failed to sync feed"
            dao.updateSubscriptionSyncStatus(
                subscriptionId = sub.id,
                syncedAt = now,
                successAt = null,
                error = message,
                etag = null,
                lastModified = null
            )
            Triple(sub, 0, message)
        }
    }

    suspend fun persistParsedFeed(
        sub: SubscriptionEntity,
        parsed: ParsedFeed,
        fetchedAt: Long = System.currentTimeMillis()
    ): Int = runInWriteTransaction {
        var addedCount = 0
        val sourceSnapshot = sub.customTitle?.takeIf { it.isNotBlank() } ?: sub.title

        for (article in parsed.articles) {
            val canonicalUrl = FeedParser.canonicalizeUrl(article.url)
            val canonicalKey = FeedParser.sha256(canonicalUrl)

            val existing = dao.getArticleByCanonicalKey(canonicalKey)
            if (existing != null) {
                // Record association with this subscription without duplicating the article row
                dao.insertArticleSubscriptionIgnore(
                    ArticleSubscriptionEntity(
                        articleId = existing.id,
                        subscriptionId = sub.id,
                        guidInFeed = article.guid,
                        urlInFeed = article.url,
                        discoveredAt = fetchedAt
                    )
                )

                val hasNewerUpdate = article.updatedAt != null &&
                    (existing.updatedAt == null || article.updatedAt > existing.updatedAt)
                val fillsMissingMetadata = (existing.publishedAt == null && article.publishedAt != null) ||
                    (existing.contentHtml == null && article.contentHtml != null) ||
                    (existing.thumbnailUrl == null && article.thumbnailUrl != null) ||
                    (existing.excerpt == null && article.excerpt != null) ||
                    (existing.author == null && article.author != null) ||
                    (article.engagementScore != null && (existing.engagementScore == null || article.engagementScore > existing.engagementScore))

                if (hasNewerUpdate || fillsMissingMetadata) {
                    dao.updateArticleContent(
                        id = existing.id,
                        title = if (hasNewerUpdate) article.title else existing.title,
                        excerpt = article.excerpt,
                        contentHtml = article.contentHtml,
                        thumbnailUrl = article.thumbnailUrl,
                        author = article.author,
                        publishedAt = article.publishedAt,
                        updatedAt = article.updatedAt,
                        engagementScore = article.engagementScore
                    )
                }
                continue
            }

            val inserted = dao.insertArticleIgnore(
                ArticleEntity(
                    id = canonicalKey,
                    canonicalKey = canonicalKey,
                    subscriptionId = sub.id,
                    sourceNameSnapshot = sourceSnapshot,
                    title = article.title,
                    url = article.url,
                    excerpt = article.excerpt,
                    contentHtml = article.contentHtml,
                    author = article.author,
                    thumbnailUrl = article.thumbnailUrl,
                    publishedAt = article.publishedAt,
                    updatedAt = article.updatedAt,
                    fetchedAt = fetchedAt,
                    engagementScore = article.engagementScore
                )
            )
            dao.insertArticleSubscriptionIgnore(
                ArticleSubscriptionEntity(
                    articleId = canonicalKey,
                    subscriptionId = sub.id,
                    guidInFeed = article.guid,
                    urlInFeed = article.url,
                    discoveredAt = fetchedAt
                )
            )
            if (inserted != -1L) addedCount++
        }
        addedCount
    }

    suspend fun discoverFeeds(queryOrUrl: String): Result<List<DiscoveredFeedPreview>> {
        return try {
            Result.success(networkClient.discoverAndPreviewFeeds(queryOrUrl))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun previewFeed(feedUrl: String): Result<DiscoveredFeedPreview> {
        return try {
            Result.success(networkClient.previewFeed(feedUrl))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun subscribeToFeed(
        feedUrl: String,
        title: String,
        siteUrl: String?,
        description: String?,
        categoryIds: List<Long>
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val parsedFeedUrl = FeedUrlValidator.parseAndNormalizeUserUrl(feedUrl)
            FeedUrlValidator.validateUrlTarget(
                parsedFeedUrl,
                networkClient.securityPolicy,
                networkClient.dns
            )
            val validatedUrl = parsedFeedUrl.toString()
            val existing = dao.getSubscriptionByFeedUrl(validatedUrl)
                ?: dao.getSubscriptionByFeedUrl(feedUrl.trim())
            if (existing != null) {
                if (categoryIds.isNotEmpty()) {
                    dao.setCategoriesForSubscription(existing.id, categoryIds)
                }
                return@withContext Result.success(existing.id)
            }
            val subId = dao.insertSubscription(
                SubscriptionEntity(
                    title = title.ifBlank { FeedParser.hostFromUrl(validatedUrl) },
                    feedUrl = validatedUrl,
                    siteUrl = siteUrl,
                    description = description
                )
            )
            if (categoryIds.isNotEmpty()) {
                dao.setCategoriesForSubscription(subId, categoryIds)
            }
            val inserted = dao.getSubscriptionById(subId)
            if (inserted != null) {
                syncSingleSubscriptionInternal(inserted)
            }
            Result.success(subId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setSubscriptionPaused(subscriptionId: Long, paused: Boolean) {
        dao.setSubscriptionPaused(subscriptionId, paused)
    }

    suspend fun renameSubscription(subscriptionId: Long, customTitle: String?) {
        dao.renameSubscription(subscriptionId, customTitle?.trim()?.takeIf { it.isNotBlank() })
    }

    suspend fun setSubscriptionCategories(subscriptionId: Long, categoryIds: List<Long>) {
        dao.setCategoriesForSubscription(subscriptionId, categoryIds)
    }

    suspend fun deleteSubscription(subscriptionId: Long) {
        runInWriteTransaction {
            dao.deleteSubscription(subscriptionId)
            dao.reassignOrphanedPrimarySubscriptions()
            dao.deleteOrphanedUnprotectedArticles()
        }
    }

    suspend fun createCategory(name: String): Result<Long> {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("Category name cannot be empty"))
        val existing = dao.getCategoryByName(trimmed)
        if (existing != null) return Result.failure(IllegalArgumentException("Category already exists"))
        val maxSort = dao.getCategoriesOnce().maxOfOrNull { it.sortOrder } ?: 0
        val id = dao.insertCategory(CategoryEntity(name = trimmed, sortOrder = maxSort + 1, isDefault = false))
        return Result.success(id)
    }

    suspend fun renameCategory(categoryId: Long, newName: String): Result<Unit> {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("Name cannot be empty"))
        val existing = dao.getCategoryByName(trimmed)
        if (existing != null && existing.id != categoryId) {
            return Result.failure(IllegalArgumentException("Another category already has that name"))
        }
        dao.renameCategory(categoryId, trimmed)
        return Result.success(Unit)
    }

    suspend fun deleteCategory(categoryId: Long) {
        dao.deleteCategory(categoryId)
    }

    suspend fun createCustomFeed(
        name: String,
        categoryIds: List<Long>,
        subscriptionIds: List<Long>,
        unreadOnly: Boolean
    ): Result<Long> {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("Custom feed name is required"))
        val id = dao.insertCustomFeed(
            CustomFeedEntity(
                name = trimmed,
                categoryIdsCsv = categoryIds.joinToString(","),
                subscriptionIdsCsv = subscriptionIds.joinToString(","),
                unreadOnly = unreadOnly
            )
        )
        return Result.success(id)
    }

    suspend fun deleteCustomFeed(customFeedId: Long) {
        dao.deleteCustomFeed(customFeedId)
    }

    suspend fun setArticleRead(articleId: String, isRead: Boolean) {
        dao.setArticleRead(articleId, isRead)
    }

    suspend fun markArticlesRead(articleIds: List<String>) {
        if (articleIds.isNotEmpty()) {
            articleIds.chunked(500).forEach { chunk ->
                dao.markArticlesRead(chunk)
            }
        }
    }

    suspend fun markScopeRead(scope: FeedScope, customFeed: CustomFeedInfo?): Int {
        val query = FeedQueryBuilder.buildUnreadIdsForScopeQuery(scope, customFeed)
        val ids = dao.getArticleIdsRaw(query)
        if (ids.isNotEmpty()) {
            runInWriteTransaction {
                ids.chunked(500).forEach { chunk ->
                    dao.markArticlesRead(chunk)
                }
            }
        }
        return ids.size
    }

    suspend fun markAllRead() {
        dao.markAllRead()
    }

    suspend fun markSubscriptionRead(subscriptionId: Long) {
        dao.markSubscriptionRead(subscriptionId)
    }

    suspend fun recordArticleOpened(articleId: String, autoMarkRead: Boolean) {
        val now = System.currentTimeMillis()
        if (autoMarkRead) {
            dao.markOpenedAndRead(articleId, now)
        } else {
            dao.markOpenedOnly(articleId, now)
        }
    }

    suspend fun toggleBookmark(articleId: String) {
        val article = dao.getArticleById(articleId) ?: return
        val newState = !article.isBookmarked
        dao.setBookmarked(articleId, newState, if (newState) System.currentTimeMillis() else null)
    }

    suspend fun clearReadingHistory() {
        dao.clearReadingHistory()
    }
}
