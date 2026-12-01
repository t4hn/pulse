package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.ArticleEntity
import com.example.data.local.ArticleSubscriptionEntity
import com.example.data.local.ArticleWithSources
import com.example.data.local.BranchEntity
import com.example.data.local.CustomFeedEntity
import com.example.data.local.FeedQueryBuilder
import com.example.data.local.PulseDao
import com.example.data.local.PulseDatabase
import com.example.data.local.SubscriptionEntity
import com.example.data.local.SubscriptionWithBranches
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.FeedNetworkClient
import com.example.data.network.FeedParser
import com.example.data.network.FeedUrlValidator
import com.example.model.ArticleItem
import com.example.model.ArticleSourceInfo
import com.example.model.BranchInfo
import com.example.model.BranchNameUtils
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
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
        dao.observeSubscriptionsWithBranches(),
        dao.observeUnreadCountsBySubscription()
    ) { subs, unreadCounts ->
        val unreadBySub = unreadCounts.associate { it.subscriptionId to it.unreadCount }
        subs.map { swb ->
            mapSubscription(swb, unreadBySub[swb.subscription.id] ?: 0)
        }
    }

    val branchesFlow: Flow<List<BranchInfo>> = combine(
        dao.observeBranches(),
        dao.observeSubscriptionsWithBranches(),
        dao.observeUnreadCountsByBranch()
    ) { branches, subs, unreadCounts ->
        val unreadByBranch = unreadCounts.associate { it.branchId to it.unreadCount }
        branches.map { branch ->
            val matchingSubs = subs.filter { swb -> swb.branches.any { it.id == branch.id } }
            BranchInfo(
                id = branch.id,
                slug = branch.slug,
                name = branch.name,
                sortOrder = branch.sortOrder,
                isDefault = branch.isDefault,
                subscriptionCount = matchingSubs.size,
                unreadCount = unreadByBranch[branch.id] ?: 0
            )
        }
    }

    val customFeedsFlow: Flow<List<CustomFeedInfo>> = combine(
        dao.observeCustomFeeds(),
        dao.observeBranches()
    ) { entities, _ ->
        entities.map { entity ->
            CustomFeedInfo(
                id = entity.id,
                name = entity.name,
                branchIds = entity.branchIdsCsv.split(",").mapNotNull { it.trim().toLongOrNull() },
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
        val preferredSubId = (scope as? FeedScope.Subscription)?.subscriptionId
        val preferredBranchId = (scope as? FeedScope.Branch)?.branchId

        if (sortOrder == FeedSortOrder.HOT) {
            val branchIdsFlow: Flow<List<Long>> = if (scope is FeedScope.All) {
                dao.observeBranches().map { list -> list.map { it.id } }
            } else {
                flowOf(emptyList())
            }
            return branchIdsFlow.flatMapLatest { activeBranchIds ->
                val query = FeedQueryBuilder.buildHotCandidatePoolQuery(
                    scope = scope,
                    customFeed = customFeed,
                    activeBranchIds = activeBranchIds,
                    requestedLimit = limit
                )
                combine(
                    dao.observeArticlesRaw(query),
                    dao.observeSubscriptionsWithBranches()
                ) { articles, subs ->
                    val subMap = subs.associateBy { it.subscription.id }
                    val mapped = articles.map { aws ->
                        mapArticle(
                            aws = aws,
                            subMap = subMap,
                            preferredSubscriptionId = preferredSubId,
                            preferredBranchId = preferredBranchId
                        )
                    }
                    HotFeedRanker.rankHot(
                        candidates = mapped,
                        limit = limit,
                        diversifyByBranch = scope is FeedScope.All ||
                            scope is FeedScope.UnreadOnly ||
                            scope is FeedScope.CustomFeed
                    )
                }
            }
        }

        val query = FeedQueryBuilder.buildFeedArticlesQuery(
            scope = scope,
            customFeed = customFeed,
            sortOrder = sortOrder,
            limit = limit
        )
        return combine(
            dao.observeArticlesRaw(query),
            dao.observeSubscriptionsWithBranches()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws ->
                mapArticle(
                    aws = aws,
                    subMap = subMap,
                    preferredSubscriptionId = preferredSubId,
                    preferredBranchId = preferredBranchId
                )
            }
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
            dao.observeSubscriptionsWithBranches()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws -> mapArticle(aws, subMap) }
        }
    }

    fun observeSavedCount(unreadOnly: Boolean): Flow<Int> = dao.observeSavedCount(unreadOnly)

    fun observeHistoryArticles(limit: Int): Flow<List<ArticleItem>> {
        return combine(
            dao.observeHistoryArticles(limit),
            dao.observeSubscriptionsWithBranches()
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
            dao.observeSubscriptionsWithBranches()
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
            dao.observeSubscriptionsWithBranches()
        ) { articles, subs ->
            val subMap = subs.associateBy { it.subscription.id }
            articles.map { aws -> mapArticle(aws, subMap, preferredSubscriptionId = subscriptionId) }
        }
    }

    fun observeSubscriptionArticleCount(subscriptionId: Long): Flow<Int> =
        dao.observeSubscriptionArticleCount(subscriptionId)

    fun observeArticle(articleId: String): Flow<ArticleItem?> = combine(
        dao.observeArticleWithSourcesById(articleId),
        dao.observeSubscriptionsWithBranches()
    ) { aws, subs ->
        if (aws == null) return@combine null
        val subMap = subs.associateBy { it.subscription.id }
        mapArticle(aws, subMap)
    }

    fun observeSubscription(subscriptionId: Long): Flow<SubscriptionInfo?> = combine(
        dao.observeSubscriptionWithBranches(subscriptionId),
        dao.observeUnreadCountsBySubscription()
    ) { swb, unreadCounts ->
        if (swb == null) return@combine null
        val unreadCount = unreadCounts.firstOrNull { it.subscriptionId == subscriptionId }?.unreadCount ?: 0
        mapSubscription(swb, unreadCount)
    }

    private fun mapSubscription(swb: SubscriptionWithBranches, unreadCount: Int): SubscriptionInfo {
        return SubscriptionInfo(
            id = swb.subscription.id,
            title = swb.subscription.title,
            customTitle = swb.subscription.customTitle,
            feedUrl = swb.subscription.feedUrl,
            siteUrl = swb.subscription.siteUrl,
            description = swb.subscription.description,
            isPaused = swb.subscription.isPaused,
            lastSyncedAt = swb.subscription.lastSyncedAt,
            lastSuccessfulSyncAt = swb.subscription.lastSuccessfulSyncAt,
            lastError = swb.subscription.lastError,
            unreadCount = unreadCount,
            branches = swb.branches.sortedWith(
                compareBy<BranchEntity> { it.sortOrder }.thenBy { it.slug }
            ).map {
                BranchInfo(
                    id = it.id,
                    slug = it.slug,
                    name = it.name,
                    sortOrder = it.sortOrder,
                    isDefault = it.isDefault
                )
            }
        )
    }

    private fun mapArticle(
        aws: ArticleWithSources,
        subMap: Map<Long, SubscriptionWithBranches>,
        preferredSubscriptionId: Long? = null,
        preferredBranchId: Long? = null
    ): ArticleItem {
        val article = aws.article
        val linkedSubs = aws.subscriptions.mapNotNull { sub ->
            val swb = subMap[sub.id]
            val sortedBranches = swb?.branches?.sortedWith(
                compareByDescending<BranchEntity> { it.id == preferredBranchId }
                    .thenBy { it.sortOrder }
                    .thenBy { it.slug }
            ).orEmpty()
            val handles = sortedBranches.map { "//${it.slug}" }
            val displayTitle = sub.customTitle?.takeIf { it.isNotBlank() } ?: sub.title
            ArticleSourceInfo(
                subscriptionId = sub.id,
                title = displayTitle,
                branchIds = sortedBranches.map { it.id },
                branchHandles = handles,
                primaryBranchHandle = handles.firstOrNull()
            )
        }.sortedWith(
            compareByDescending<ArticleSourceInfo> { it.subscriptionId == preferredSubscriptionId }
                .thenByDescending { preferredBranchId != null && preferredBranchId in it.branchIds }
                .thenByDescending { it.subscriptionId == article.subscriptionId }
                .thenBy { it.title.lowercase() }
        )

        val primarySource = linkedSubs.firstOrNull()
        val allBranchIds = linkedSubs.flatMap { it.branchIds }.distinct()
        val allBranchHandles = linkedSubs.flatMap { it.branchHandles }.distinct()
        val fallbackSub = article.subscriptionId?.let { subMap[it] }
        val fallbackName = fallbackSub?.let {
            it.subscription.customTitle?.takeIf { c -> c.isNotBlank() } ?: it.subscription.title
        } ?: article.sourceNameSnapshot ?: "Saved Archive"

        return ArticleItem(
            id = article.id,
            subscriptionId = primarySource?.subscriptionId ?: article.subscriptionId ?: 0L,
            sourceName = primarySource?.title ?: fallbackName,
            primaryBranchHandle = primarySource?.primaryBranchHandle
                ?: allBranchHandles.firstOrNull(),
            branchHandles = allBranchHandles,
            branchIds = allBranchIds,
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

        val branchIdsBySlug = mutableMapOf<String, Long>()
        SuggestedFeedsCatalog.defaultBranchNames.forEachIndexed { index, name ->
            val slug = BranchNameUtils.normalizeSlug(name)
            val existing = dao.getBranchBySlug(slug) ?: dao.getBranchByName(name)
            val id = existing?.id ?: dao.insertBranch(
                BranchEntity(
                    slug = slug,
                    name = name,
                    sortOrder = index,
                    isDefault = true
                )
            )
            val resolvedId = if (id > 0) id else dao.getBranchBySlug(slug)?.id ?: 0L
            if (resolvedId > 0) branchIdsBySlug[slug] = resolvedId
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
                val branchId = branchIdsBySlug[starter.branchSlug]
                if (branchId != null) {
                    dao.setBranchesForSubscription(subId, listOf(branchId))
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
        branchIds: List<Long>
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
                if (branchIds.isNotEmpty()) {
                    dao.addBranchesToSubscription(existing.id, branchIds)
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
            if (branchIds.isNotEmpty()) {
                dao.setBranchesForSubscription(subId, branchIds)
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

    suspend fun setSubscriptionBranches(subscriptionId: Long, branchIds: List<Long>) {
        dao.setBranchesForSubscription(subscriptionId, branchIds)
    }

    suspend fun addSourceToBranch(subscriptionId: Long, branchId: Long) {
        dao.addBranchesToSubscription(subscriptionId, listOf(branchId))
    }

    suspend fun removeSourceFromBranch(subscriptionId: Long, branchId: Long) {
        dao.removeSubscriptionFromBranch(subscriptionId, branchId)
    }

    suspend fun deleteSubscription(subscriptionId: Long) {
        runInWriteTransaction {
            dao.deleteSubscription(subscriptionId)
            dao.reassignOrphanedPrimarySubscriptions()
            dao.deleteOrphanedUnprotectedArticles()
        }
    }

    suspend fun createBranch(rawName: String): Result<Long> {
        val displayName = BranchNameUtils.cleanDisplayName(rawName)
        val slug = BranchNameUtils.normalizeSlug(rawName)
        if (displayName.isBlank() || slug.isBlank()) {
            return Result.failure(IllegalArgumentException("Branch name must include letters or numbers"))
        }
        if (BranchNameUtils.isReservedSlug(slug)) {
            return Result.failure(IllegalArgumentException("//all is reserved for the front page"))
        }
        if (dao.getBranchBySlug(slug) != null || dao.getBranchByName(displayName) != null) {
            return Result.failure(IllegalArgumentException("Branch //$slug already exists"))
        }
        val maxSort = dao.getBranchesOnce().maxOfOrNull { it.sortOrder } ?: 0
        val id = dao.insertBranch(
            BranchEntity(
                slug = slug,
                name = displayName,
                sortOrder = maxSort + 1,
                isDefault = false
            )
        )
        return if (id > 0) Result.success(id) else Result.failure(IllegalArgumentException("Branch already exists"))
    }

    suspend fun ensureBranchForName(rawName: String): Long? {
        val slug = BranchNameUtils.normalizeSlug(rawName)
        if (slug.isBlank() || BranchNameUtils.isReservedSlug(slug)) return null
        val existing = dao.getBranchBySlug(slug) ?: dao.getBranchByName(BranchNameUtils.cleanDisplayName(rawName))
        if (existing != null) return existing.id
        return createBranch(rawName).getOrNull()
    }

    suspend fun renameBranch(branchId: Long, rawNewName: String): Result<BranchEntity> {
        val displayName = BranchNameUtils.cleanDisplayName(rawNewName)
        val newSlug = BranchNameUtils.normalizeSlug(rawNewName)
        if (displayName.isBlank() || newSlug.isBlank()) {
            return Result.failure(IllegalArgumentException("Branch name must include letters or numbers"))
        }
        if (BranchNameUtils.isReservedSlug(newSlug)) {
            return Result.failure(IllegalArgumentException("//all is reserved for the front page"))
        }
        val existingSlug = dao.getBranchBySlug(newSlug)
        if (existingSlug != null && existingSlug.id != branchId) {
            return Result.failure(IllegalArgumentException("Another branch already uses //$newSlug"))
        }
        val existingName = dao.getBranchByName(displayName)
        if (existingName != null && existingName.id != branchId) {
            return Result.failure(IllegalArgumentException("Another branch already has that name"))
        }
        dao.updateBranch(branchId, newSlug, displayName)
        val updated = dao.getBranchById(branchId)
            ?: return Result.failure(IllegalStateException("Branch not found"))
        return Result.success(updated)
    }

    suspend fun deleteBranch(branchId: Long) {
        dao.deleteBranch(branchId)
    }

    suspend fun createCustomFeed(
        name: String,
        branchIds: List<Long>,
        subscriptionIds: List<Long>,
        unreadOnly: Boolean
    ): Result<Long> {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("Custom feed name is required"))
        val id = dao.insertCustomFeed(
            CustomFeedEntity(
                name = trimmed,
                branchIdsCsv = branchIds.joinToString(","),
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
