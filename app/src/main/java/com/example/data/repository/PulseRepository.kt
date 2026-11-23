package com.example.data.repository

import com.example.data.local.ArticleEntity
import com.example.data.local.CategoryEntity
import com.example.data.local.CustomFeedEntity
import com.example.data.local.PulseDao
import com.example.data.local.SubscriptionEntity
import com.example.data.local.SubscriptionWithCategories
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.FeedNetworkClient
import com.example.data.network.FeedParser
import com.example.model.ArticleItem
import com.example.model.CategoryInfo
import com.example.model.CustomFeedInfo
import com.example.model.DiscoveredFeedPreview
import com.example.model.SubscriptionInfo
import com.example.model.SuggestedFeedsCatalog
import com.example.model.SyncSummary
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class PulseRepository(
    private val dao: PulseDao,
    private val networkClient: FeedNetworkClient,
    private val prefsRepo: UserPreferencesRepository
) {

    val subscriptionsFlow: Flow<List<SubscriptionInfo>> = combine(
        dao.observeSubscriptionsWithCategories(),
        dao.observeAllArticles()
    ) { subs, articles ->
        val unreadBySub = articles.filter { !it.isRead }.groupingBy { it.subscriptionId }.eachCount()
        subs.map { swc ->
            SubscriptionInfo(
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
                unreadCount = unreadBySub[swc.subscription.id] ?: 0,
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
    }

    val categoriesFlow: Flow<List<CategoryInfo>> = combine(
        dao.observeCategories(),
        dao.observeSubscriptionsWithCategories(),
        dao.observeAllArticles()
    ) { categories, subs, articles ->
        val unreadBySub = articles.filter { !it.isRead }.groupingBy { it.subscriptionId }.eachCount()
        categories.map { cat ->
            val matchingSubs = subs.filter { swc -> swc.categories.any { it.id == cat.id } }
            val unreadCount = matchingSubs
                .filter { !it.subscription.isPaused }
                .sumOf { unreadBySub[it.subscription.id] ?: 0 }
            CategoryInfo(
                id = cat.id,
                name = cat.name,
                sortOrder = cat.sortOrder,
                isDefault = cat.isDefault,
                subscriptionCount = matchingSubs.size,
                unreadCount = unreadCount
            )
        }
    }

    val customFeedsFlow: Flow<List<CustomFeedInfo>> = dao.observeCustomFeeds().let { flow ->
        combine(flow, dao.observeCategories()) { entities, _ ->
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
    }

    val allArticlesFlow: Flow<List<ArticleItem>> = combine(
        dao.observeAllArticles(),
        dao.observeSubscriptionsWithCategories()
    ) { articles, subs ->
        val subMap = subs.associateBy { it.subscription.id }
        articles.mapNotNull { article ->
            val swc = subMap[article.subscriptionId] ?: return@mapNotNull null
            mapArticle(article, swc)
        }
    }

    fun observeArticle(articleId: String): Flow<ArticleItem?> = combine(
        dao.observeArticleById(articleId),
        dao.observeSubscriptionsWithCategories()
    ) { article, subs ->
        if (article == null) return@combine null
        val swc = subs.find { it.subscription.id == article.subscriptionId } ?: return@combine null
        mapArticle(article, swc)
    }

    fun observeSubscription(subscriptionId: Long): Flow<SubscriptionInfo?> = combine(
        dao.observeSubscriptionWithCategories(subscriptionId),
        dao.observeAllArticles()
    ) { swc, articles ->
        if (swc == null) return@combine null
        val unreadCount = articles.count { it.subscriptionId == subscriptionId && !it.isRead }
        SubscriptionInfo(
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
                CategoryInfo(id = it.id, name = it.name, sortOrder = it.sortOrder, isDefault = it.isDefault)
            }
        )
    }

    private fun mapArticle(article: ArticleEntity, swc: SubscriptionWithCategories): ArticleItem {
        val sortedCats = swc.categories.sortedBy { it.sortOrder }
        return ArticleItem(
            id = article.id,
            subscriptionId = article.subscriptionId,
            sourceName = swc.subscription.customTitle?.takeIf { it.isNotBlank() } ?: swc.subscription.title,
            primaryCategoryName = sortedCats.firstOrNull()?.name,
            categoryIds = sortedCats.map { it.id },
            title = article.title,
            url = article.url,
            excerpt = article.excerpt,
            contentHtml = article.contentHtml,
            author = article.author,
            thumbnailUrl = article.thumbnailUrl,
            publishedAt = article.publishedAt,
            updatedAt = article.updatedAt,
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

        // Keep DB crisp by pruning unbookmarked, unread-history-free articles older than 45 days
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
            var addedCount = 0

            for (article in parsed.articles) {
                val canonicalUrl = FeedParser.canonicalizeUrl(article.url)
                val canonicalKey = FeedParser.sha256(canonicalUrl)
                val articleId = FeedParser.sha256("${sub.id}|${article.guid ?: canonicalUrl}")

                val existingSameSub = dao.getArticleById(articleId)
                if (existingSameSub != null) {
                    if (article.updatedAt > existingSameSub.updatedAt ||
                        (existingSameSub.contentHtml == null && article.contentHtml != null)
                    ) {
                        dao.updateArticleContent(
                            id = existingSameSub.id,
                            title = article.title,
                            excerpt = article.excerpt,
                            contentHtml = article.contentHtml,
                            thumbnailUrl = article.thumbnailUrl,
                            updatedAt = article.updatedAt,
                            engagementScore = article.engagementScore
                        )
                    }
                    continue
                }

                // Cross-feed deduplication check by canonical URL
                val existingCanonical = dao.getArticleByCanonicalKey(canonicalKey)
                if (existingCanonical != null) {
                    continue
                }

                val inserted = dao.insertArticleIgnore(
                    ArticleEntity(
                        id = articleId,
                        canonicalKey = canonicalKey,
                        subscriptionId = sub.id,
                        title = article.title,
                        url = article.url,
                        excerpt = article.excerpt,
                        contentHtml = article.contentHtml,
                        author = article.author,
                        thumbnailUrl = article.thumbnailUrl,
                        publishedAt = article.publishedAt,
                        updatedAt = article.updatedAt,
                        fetchedAt = now,
                        engagementScore = article.engagementScore
                    )
                )
                if (inserted != -1L) addedCount++
            }

            dao.updateSubscriptionSyncStatus(
                subscriptionId = sub.id,
                syncedAt = now,
                successAt = now,
                error = null,
                etag = response.etag,
                lastModified = response.lastModified
            )
            Triple(sub, addedCount, null)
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

    suspend fun discoverFeeds(queryOrUrl: String): Result<List<DiscoveredFeedPreview>> {
        return runCatching {
            networkClient.discoverAndPreviewFeeds(queryOrUrl)
        }
    }

    suspend fun previewFeed(feedUrl: String): Result<DiscoveredFeedPreview> {
        return runCatching {
            networkClient.previewFeed(feedUrl)
        }
    }

    suspend fun subscribeToFeed(
        feedUrl: String,
        title: String,
        siteUrl: String?,
        description: String?,
        categoryIds: List<Long>
    ): Result<Long> {
        return runCatching {
            val existing = dao.getSubscriptionByFeedUrl(feedUrl)
            if (existing != null) {
                if (categoryIds.isNotEmpty()) {
                    dao.setCategoriesForSubscription(existing.id, categoryIds)
                }
                return@runCatching existing.id
            }
            val subId = dao.insertSubscription(
                SubscriptionEntity(
                    title = title.ifBlank { FeedParser.hostFromUrl(feedUrl) },
                    feedUrl = feedUrl.trim(),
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
            subId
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
        dao.deleteSubscription(subscriptionId)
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
            articleIds.chunked(200).forEach { chunk ->
                dao.markArticlesRead(chunk)
            }
        }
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
