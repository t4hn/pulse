package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface PulseDao {

    // Branches
    @Query("SELECT * FROM branches ORDER BY sortOrder ASC, slug ASC")
    fun observeBranches(): Flow<List<BranchEntity>>

    @Query("SELECT * FROM branches ORDER BY sortOrder ASC, slug ASC")
    suspend fun getBranchesOnce(): List<BranchEntity>

    @Query("SELECT * FROM branches WHERE id = :branchId LIMIT 1")
    suspend fun getBranchById(branchId: Long): BranchEntity?

    @Query("SELECT * FROM branches WHERE LOWER(slug) = LOWER(:slug) LIMIT 1")
    suspend fun getBranchBySlug(slug: String): BranchEntity?

    @Query("SELECT * FROM branches WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getBranchByName(name: String): BranchEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBranch(branch: BranchEntity): Long

    @Query("UPDATE branches SET slug = :newSlug, name = :newName WHERE id = :branchId")
    suspend fun updateBranch(branchId: Long, newSlug: String, newName: String)

    @Query("DELETE FROM branches WHERE id = :branchId")
    suspend fun deleteBranch(branchId: Long)

    // Subscriptions
    @Transaction
    @Query("SELECT * FROM subscriptions ORDER BY COALESCE(customTitle, title) ASC")
    fun observeSubscriptionsWithBranches(): Flow<List<SubscriptionWithBranches>>

    @Transaction
    @Query("SELECT * FROM subscriptions WHERE id = :subscriptionId")
    fun observeSubscriptionWithBranches(subscriptionId: Long): Flow<SubscriptionWithBranches?>

    @Query("SELECT * FROM subscriptions")
    suspend fun getSubscriptionsOnce(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE id = :id LIMIT 1")
    suspend fun getSubscriptionById(id: Long): SubscriptionEntity?

    @Query("SELECT * FROM subscriptions WHERE feedUrl = :feedUrl LIMIT 1")
    suspend fun getSubscriptionByFeedUrl(feedUrl: String): SubscriptionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSubscription(subscription: SubscriptionEntity): Long

    @Update
    suspend fun updateSubscription(subscription: SubscriptionEntity)

    @Query("UPDATE subscriptions SET isPaused = :paused WHERE id = :subscriptionId")
    suspend fun setSubscriptionPaused(subscriptionId: Long, paused: Boolean)

    @Query("UPDATE subscriptions SET customTitle = :customTitle WHERE id = :subscriptionId")
    suspend fun renameSubscription(subscriptionId: Long, customTitle: String?)

    @Query(
        "UPDATE subscriptions SET lastSyncedAt = :syncedAt, lastSuccessfulSyncAt = COALESCE(:successAt, lastSuccessfulSyncAt), lastError = :error, etag = COALESCE(:etag, etag), lastModified = COALESCE(:lastModified, lastModified) WHERE id = :subscriptionId"
    )
    suspend fun updateSubscriptionSyncStatus(
        subscriptionId: Long,
        syncedAt: Long,
        successAt: Long?,
        error: String?,
        etag: String?,
        lastModified: String?
    )

    @Query("DELETE FROM subscriptions WHERE id = :subscriptionId")
    suspend fun deleteSubscription(subscriptionId: Long)

    // Many-to-many branch <-> subscription cross-refs
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBranchCrossRefs(refs: List<SubscriptionBranchCrossRef>)

    @Query("DELETE FROM subscription_branch_cross_ref WHERE subscriptionId = :subscriptionId")
    suspend fun clearBranchesForSubscription(subscriptionId: Long)

    @Query("DELETE FROM subscription_branch_cross_ref WHERE subscriptionId = :subscriptionId AND branchId = :branchId")
    suspend fun removeSubscriptionFromBranch(subscriptionId: Long, branchId: Long)

    @Query("SELECT branchId FROM subscription_branch_cross_ref WHERE subscriptionId = :subscriptionId")
    suspend fun getBranchIdsForSubscriptionOnce(subscriptionId: Long): List<Long>

    @Query("SELECT subscriptionId FROM subscription_branch_cross_ref WHERE branchId = :branchId")
    suspend fun getSubscriptionIdsForBranchOnce(branchId: Long): List<Long>

    @Transaction
    suspend fun setBranchesForSubscription(subscriptionId: Long, branchIds: List<Long>) {
        clearBranchesForSubscription(subscriptionId)
        if (branchIds.isNotEmpty()) {
            insertBranchCrossRefs(branchIds.distinct().map {
                SubscriptionBranchCrossRef(subscriptionId = subscriptionId, branchId = it)
            })
        }
    }

    @Transaction
    suspend fun addBranchesToSubscription(subscriptionId: Long, branchIds: List<Long>) {
        if (branchIds.isNotEmpty()) {
            insertBranchCrossRefs(branchIds.distinct().map {
                SubscriptionBranchCrossRef(subscriptionId = subscriptionId, branchId = it)
            })
        }
    }

    // Custom feeds
    @Query("SELECT * FROM custom_feeds ORDER BY createdAt ASC")
    fun observeCustomFeeds(): Flow<List<CustomFeedEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomFeed(customFeed: CustomFeedEntity): Long

    @Query("DELETE FROM custom_feeds WHERE id = :customFeedId")
    suspend fun deleteCustomFeed(customFeedId: Long)

    // Unread counts (computed directly in SQL across entire DB without loading articles)
    @Query(
        """
        SELECT asub.subscriptionId AS subscriptionId, COUNT(DISTINCT a.id) AS unreadCount
        FROM article_subscriptions asub
        INNER JOIN articles a ON a.id = asub.articleId
        WHERE a.isRead = 0
        GROUP BY asub.subscriptionId
        """
    )
    fun observeUnreadCountsBySubscription(): Flow<List<SubscriptionUnreadCount>>

    @Query(
        """
        SELECT sb.branchId AS branchId, COUNT(DISTINCT a.id) AS unreadCount
        FROM subscription_branch_cross_ref sb
        INNER JOIN subscriptions s ON s.id = sb.subscriptionId
        INNER JOIN article_subscriptions asub ON asub.subscriptionId = s.id
        INNER JOIN articles a ON a.id = asub.articleId
        WHERE s.isPaused = 0 AND a.isRead = 0
        GROUP BY sb.branchId
        """
    )
    fun observeUnreadCountsByBranch(): Flow<List<BranchUnreadCount>>

    @Query(
        """
        SELECT COUNT(DISTINCT a.id)
        FROM articles a
        INNER JOIN article_subscriptions asub ON asub.articleId = a.id
        INNER JOIN subscriptions s ON s.id = asub.subscriptionId
        WHERE a.isRead = 0 AND s.isPaused = 0
        """
    )
    fun observeTotalUnreadCount(): Flow<Int>

    // Paginated & feature-specific article queries (no 1500 global cap)
    @Transaction
    @RawQuery(
        observedEntities = [
            ArticleEntity::class,
            ArticleSubscriptionEntity::class,
            SubscriptionEntity::class,
            SubscriptionBranchCrossRef::class,
            BranchEntity::class
        ]
    )
    fun observeArticlesRaw(query: SupportSQLiteQuery): Flow<List<ArticleWithSources>>

    @RawQuery(
        observedEntities = [
            ArticleEntity::class,
            ArticleSubscriptionEntity::class,
            SubscriptionEntity::class,
            SubscriptionBranchCrossRef::class,
            BranchEntity::class
        ]
    )
    fun observeCountRaw(query: SupportSQLiteQuery): Flow<Int>

    @RawQuery
    suspend fun getArticleIdsRaw(query: SupportSQLiteQuery): List<String>

    @Query("SELECT COUNT(*) FROM articles WHERE isBookmarked = 1 AND (:unreadOnly = 0 OR isRead = 0)")
    fun observeSavedCount(unreadOnly: Boolean): Flow<Int>

    @Transaction
    @Query("SELECT * FROM articles WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC LIMIT :limit")
    fun observeHistoryArticles(limit: Int): Flow<List<ArticleWithSources>>

    @Query("SELECT COUNT(*) FROM articles WHERE lastOpenedAt IS NOT NULL")
    fun observeHistoryCount(): Flow<Int>

    @Transaction
    @Query(
        """
        SELECT a.* FROM articles a
        INNER JOIN article_subscriptions asub ON asub.articleId = a.id
        WHERE asub.subscriptionId = :subscriptionId
        ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt DESC, a.fetchedAt DESC, a.id ASC
        LIMIT :limit
        """
    )
    fun observeArticlesForSubscription(subscriptionId: Long, limit: Int): Flow<List<ArticleWithSources>>

    @Query(
        """
        SELECT COUNT(DISTINCT a.id) FROM articles a
        INNER JOIN article_subscriptions asub ON asub.articleId = a.id
        WHERE asub.subscriptionId = :subscriptionId
        """
    )
    fun observeSubscriptionArticleCount(subscriptionId: Long): Flow<Int>

    @Transaction
    @Query("SELECT * FROM articles WHERE id = :articleId LIMIT 1")
    fun observeArticleWithSourcesById(articleId: String): Flow<ArticleWithSources?>

    @Query("SELECT * FROM articles WHERE id = :articleId LIMIT 1")
    suspend fun getArticleById(articleId: String): ArticleEntity?

    @Query("SELECT * FROM articles WHERE canonicalKey = :canonicalKey LIMIT 1")
    suspend fun getArticleByCanonicalKey(canonicalKey: String): ArticleEntity?

    @Query("SELECT COUNT(*) FROM articles")
    suspend fun getTotalArticleCountOnce(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArticleIgnore(article: ArticleEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArticleSubscriptionIgnore(link: ArticleSubscriptionEntity): Long

    @Query("SELECT * FROM article_subscriptions WHERE articleId = :articleId")
    suspend fun getAssociationsForArticle(articleId: String): List<ArticleSubscriptionEntity>

    @Query(
        """
        UPDATE articles
        SET title = :title,
            excerpt = COALESCE(:excerpt, excerpt),
            contentHtml = COALESCE(:contentHtml, contentHtml),
            thumbnailUrl = COALESCE(:thumbnailUrl, thumbnailUrl),
            author = COALESCE(:author, author),
            publishedAt = COALESCE(publishedAt, :publishedAt),
            updatedAt = COALESCE(:updatedAt, updatedAt),
            engagementScore = COALESCE(:engagementScore, engagementScore)
        WHERE id = :id
        """
    )
    suspend fun updateArticleContent(
        id: String,
        title: String,
        excerpt: String?,
        contentHtml: String?,
        thumbnailUrl: String?,
        author: String?,
        publishedAt: Long?,
        updatedAt: Long?,
        engagementScore: Int?
    )

    @Query("UPDATE articles SET isRead = :isRead WHERE id = :articleId")
    suspend fun setArticleRead(articleId: String, isRead: Boolean)

    @Query("UPDATE articles SET isRead = 1 WHERE id IN (:articleIds)")
    suspend fun markArticlesRead(articleIds: List<String>)

    @Query("UPDATE articles SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllRead()

    @Query(
        """
        UPDATE articles SET isRead = 1
        WHERE isRead = 0 AND EXISTS (
            SELECT 1 FROM article_subscriptions asub
            WHERE asub.articleId = articles.id AND asub.subscriptionId = :subscriptionId
        )
        """
    )
    suspend fun markSubscriptionRead(subscriptionId: Long)

    @Query("UPDATE articles SET isRead = 1, lastOpenedAt = :openedAt WHERE id = :articleId")
    suspend fun markOpenedAndRead(articleId: String, openedAt: Long)

    @Query("UPDATE articles SET lastOpenedAt = :openedAt WHERE id = :articleId")
    suspend fun markOpenedOnly(articleId: String, openedAt: Long)

    @Query("UPDATE articles SET isBookmarked = :bookmarked, bookmarkedAt = :bookmarkedAt WHERE id = :articleId")
    suspend fun setBookmarked(articleId: String, bookmarked: Boolean, bookmarkedAt: Long?)

    @Query("UPDATE articles SET lastOpenedAt = NULL WHERE lastOpenedAt IS NOT NULL")
    suspend fun clearReadingHistory()

    @Query(
        """
        UPDATE articles
        SET subscriptionId = (
            SELECT asub.subscriptionId FROM article_subscriptions asub
            WHERE asub.articleId = articles.id
            ORDER BY asub.discoveredAt ASC
            LIMIT 1
        ),
        sourceNameSnapshot = COALESCE(
            (
                SELECT COALESCE(NULLIF(s.customTitle, ''), s.title)
                FROM article_subscriptions asub
                INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                WHERE asub.articleId = articles.id
                ORDER BY asub.discoveredAt ASC
                LIMIT 1
            ),
            sourceNameSnapshot
        )
        WHERE subscriptionId IS NULL
          AND EXISTS (SELECT 1 FROM article_subscriptions asub WHERE asub.articleId = articles.id)
        """
    )
    suspend fun reassignOrphanedPrimarySubscriptions()

    @Query(
        """
        DELETE FROM articles
        WHERE isBookmarked = 0
          AND lastOpenedAt IS NULL
          AND NOT EXISTS (
              SELECT 1 FROM article_subscriptions asub WHERE asub.articleId = articles.id
          )
        """
    )
    suspend fun deleteOrphanedUnprotectedArticles()

    @Query(
        """
        DELETE FROM articles
        WHERE isBookmarked = 0
          AND lastOpenedAt IS NULL
          AND fetchedAt < :olderThanMillis
          AND NOT EXISTS (
              SELECT 1 FROM article_subscriptions asub
              WHERE asub.articleId = articles.id AND asub.discoveredAt >= :olderThanMillis
          )
        """
    )
    suspend fun pruneOldArticles(olderThanMillis: Long)
}
