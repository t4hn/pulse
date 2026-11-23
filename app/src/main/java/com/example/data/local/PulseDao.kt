package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PulseDao {

    // Categories
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name ASC")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name ASC")
    suspend fun getCategoriesOnce(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getCategoryByName(name: String): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategory(category: CategoryEntity): Long

    @Query("UPDATE categories SET name = :newName WHERE id = :categoryId")
    suspend fun renameCategory(categoryId: Long, newName: String)

    @Query("DELETE FROM categories WHERE id = :categoryId")
    suspend fun deleteCategory(categoryId: Long)

    // Subscriptions
    @Transaction
    @Query("SELECT * FROM subscriptions ORDER BY COALESCE(customTitle, title) ASC")
    fun observeSubscriptionsWithCategories(): Flow<List<SubscriptionWithCategories>>

    @Transaction
    @Query("SELECT * FROM subscriptions WHERE id = :subscriptionId")
    fun observeSubscriptionWithCategories(subscriptionId: Long): Flow<SubscriptionWithCategories?>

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

    // Cross-refs
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRefs(refs: List<SubscriptionCategoryCrossRef>)

    @Query("DELETE FROM subscription_category_cross_ref WHERE subscriptionId = :subscriptionId")
    suspend fun clearCategoriesForSubscription(subscriptionId: Long)

    @Transaction
    suspend fun setCategoriesForSubscription(subscriptionId: Long, categoryIds: List<Long>) {
        clearCategoriesForSubscription(subscriptionId)
        if (categoryIds.isNotEmpty()) {
            insertCrossRefs(categoryIds.distinct().map {
                SubscriptionCategoryCrossRef(subscriptionId = subscriptionId, categoryId = it)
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

    // Articles
    @Query("SELECT * FROM articles ORDER BY publishedAt DESC LIMIT 1500")
    fun observeAllArticles(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE id = :articleId LIMIT 1")
    fun observeArticleById(articleId: String): Flow<ArticleEntity?>

    @Query("SELECT * FROM articles WHERE id = :articleId LIMIT 1")
    suspend fun getArticleById(articleId: String): ArticleEntity?

    @Query("SELECT * FROM articles WHERE canonicalKey = :canonicalKey LIMIT 1")
    suspend fun getArticleByCanonicalKey(canonicalKey: String): ArticleEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArticleIgnore(article: ArticleEntity): Long

    @Query(
        "UPDATE articles SET title = :title, excerpt = COALESCE(:excerpt, excerpt), contentHtml = COALESCE(:contentHtml, contentHtml), thumbnailUrl = COALESCE(:thumbnailUrl, thumbnailUrl), updatedAt = :updatedAt, engagementScore = COALESCE(:engagementScore, engagementScore) WHERE id = :id"
    )
    suspend fun updateArticleContent(
        id: String,
        title: String,
        excerpt: String?,
        contentHtml: String?,
        thumbnailUrl: String?,
        updatedAt: Long,
        engagementScore: Int?
    )

    @Query("UPDATE articles SET isRead = :isRead WHERE id = :articleId")
    suspend fun setArticleRead(articleId: String, isRead: Boolean)

    @Query("UPDATE articles SET isRead = 1 WHERE id IN (:articleIds)")
    suspend fun markArticlesRead(articleIds: List<String>)

    @Query("UPDATE articles SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllRead()

    @Query("UPDATE articles SET isRead = 1 WHERE subscriptionId = :subscriptionId AND isRead = 0")
    suspend fun markSubscriptionRead(subscriptionId: Long)

    @Query("UPDATE articles SET isRead = 1, lastOpenedAt = :openedAt WHERE id = :articleId")
    suspend fun markOpenedAndRead(articleId: String, openedAt: Long)

    @Query("UPDATE articles SET lastOpenedAt = :openedAt WHERE id = :articleId")
    suspend fun markOpenedOnly(articleId: String, openedAt: Long)

    @Query("UPDATE articles SET isBookmarked = :bookmarked, bookmarkedAt = :bookmarkedAt WHERE id = :articleId")
    suspend fun setBookmarked(articleId: String, bookmarked: Boolean, bookmarkedAt: Long?)

    @Query("UPDATE articles SET lastOpenedAt = NULL WHERE lastOpenedAt IS NOT NULL")
    suspend fun clearReadingHistory()

    @Query("DELETE FROM articles WHERE isBookmarked = 0 AND lastOpenedAt IS NULL AND fetchedAt < :olderThanMillis")
    suspend fun pruneOldArticles(olderThanMillis: Long)
}
