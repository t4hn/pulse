package com.example.data.local

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.example.model.CustomFeedInfo
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.ReadFilter
import com.example.model.SavedSortOrder

object FeedQueryBuilder {

    fun buildFeedArticlesQuery(
        scope: FeedScope,
        customFeed: CustomFeedInfo?,
        sortOrder: FeedSortOrder,
        limit: Int,
        offset: Int = 0
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val whereClause = buildScopeWhereClause(scope, customFeed, args)
        val orderClause = buildFeedOrderClause(sortOrder)
        val sql = "SELECT a.* FROM articles a $whereClause $orderClause LIMIT ? OFFSET ?"
        args.add(limit.coerceAtLeast(1))
        args.add(offset.coerceAtLeast(0))
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun buildFeedCountQuery(
        scope: FeedScope,
        customFeed: CustomFeedInfo?
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val whereClause = buildScopeWhereClause(scope, customFeed, args)
        val sql = "SELECT COUNT(*) FROM articles a $whereClause"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun buildUnreadIdsForScopeQuery(
        scope: FeedScope,
        customFeed: CustomFeedInfo?
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val whereClause = buildScopeWhereClause(scope, customFeed, args)
        val sql = "SELECT a.id FROM articles a $whereClause AND a.isRead = 0"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    private fun buildScopeWhereClause(
        scope: FeedScope,
        customFeed: CustomFeedInfo?,
        args: MutableList<Any>
    ): String {
        return when (scope) {
            is FeedScope.All -> {
                """
                WHERE EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                    WHERE asub.articleId = a.id AND s.isPaused = 0
                )
                """.trimIndent()
            }
            is FeedScope.UnreadOnly -> {
                """
                WHERE a.isRead = 0 AND EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                    WHERE asub.articleId = a.id AND s.isPaused = 0
                )
                """.trimIndent()
            }
            is FeedScope.Category -> {
                args.add(scope.categoryId)
                """
                WHERE EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                    INNER JOIN subscription_category_cross_ref sc ON sc.subscriptionId = s.id
                    WHERE asub.articleId = a.id AND s.isPaused = 0 AND sc.categoryId = ?
                )
                """.trimIndent()
            }
            is FeedScope.Subscription -> {
                args.add(scope.subscriptionId)
                """
                WHERE EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    WHERE asub.articleId = a.id AND asub.subscriptionId = ?
                )
                """.trimIndent()
            }
            is FeedScope.CustomFeed -> {
                if (customFeed == null) {
                    """
                    WHERE EXISTS (
                        SELECT 1 FROM article_subscriptions asub
                        INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                        WHERE asub.articleId = a.id AND s.isPaused = 0
                    )
                    """.trimIndent()
                } else {
                    val hasSubs = customFeed.subscriptionIds.isNotEmpty()
                    val hasCats = customFeed.categoryIds.isNotEmpty()
                    val unreadFilter = if (customFeed.unreadOnly) "a.isRead = 0 AND " else ""

                    val sourceCondition = when {
                        hasSubs && hasCats -> {
                            val subPlaceholders = customFeed.subscriptionIds.joinToString(",") { "?" }
                            val catPlaceholders = customFeed.categoryIds.joinToString(",") { "?" }
                            customFeed.subscriptionIds.forEach { args.add(it) }
                            customFeed.categoryIds.forEach { args.add(it) }
                            """
                            (
                                s.id IN ($subPlaceholders)
                                OR EXISTS (
                                    SELECT 1 FROM subscription_category_cross_ref sc
                                    WHERE sc.subscriptionId = s.id AND sc.categoryId IN ($catPlaceholders)
                                )
                            )
                            """.trimIndent()
                        }
                        hasSubs -> {
                            val subPlaceholders = customFeed.subscriptionIds.joinToString(",") { "?" }
                            customFeed.subscriptionIds.forEach { args.add(it) }
                            "s.id IN ($subPlaceholders)"
                        }
                        hasCats -> {
                            val catPlaceholders = customFeed.categoryIds.joinToString(",") { "?" }
                            customFeed.categoryIds.forEach { args.add(it) }
                            """
                            EXISTS (
                                SELECT 1 FROM subscription_category_cross_ref sc
                                WHERE sc.subscriptionId = s.id AND sc.categoryId IN ($catPlaceholders)
                            )
                            """.trimIndent()
                        }
                        else -> "1 = 1"
                    }

                    """
                    WHERE ${unreadFilter}EXISTS (
                        SELECT 1 FROM article_subscriptions asub
                        INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                        WHERE asub.articleId = a.id AND s.isPaused = 0 AND $sourceCondition
                    )
                    """.trimIndent()
                }
            }
        }
    }

    private fun buildFeedOrderClause(sortOrder: FeedSortOrder): String {
        return when (sortOrder) {
            FeedSortOrder.NEWEST_FIRST ->
                "ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt DESC, a.fetchedAt DESC, a.id ASC"
            FeedSortOrder.OLDEST_FIRST ->
                "ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt ASC, a.fetchedAt ASC, a.id ASC"
            FeedSortOrder.RECENTLY_UPDATED ->
                "ORDER BY (a.updatedAt IS NULL AND a.publishedAt IS NULL) ASC, MAX(COALESCE(a.updatedAt, 0), COALESCE(a.publishedAt, 0)) DESC, a.fetchedAt DESC, a.id ASC"
            FeedSortOrder.POPULAR ->
                "ORDER BY COALESCE(a.engagementScore, -1) DESC, (a.publishedAt IS NULL) ASC, a.publishedAt DESC, a.fetchedAt DESC, a.id ASC"
        }
    }

    fun buildSavedArticlesQuery(
        sortOrder: SavedSortOrder,
        unreadOnly: Boolean,
        limit: Int,
        offset: Int = 0
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val unreadSql = if (unreadOnly) "AND a.isRead = 0" else ""
        val orderSql = when (sortOrder) {
            SavedSortOrder.BOOKMARKED_NEWEST ->
                "ORDER BY COALESCE(a.bookmarkedAt, a.publishedAt, a.fetchedAt) DESC, a.fetchedAt DESC, a.id ASC"
            SavedSortOrder.PUBLISHED_NEWEST ->
                "ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt DESC, a.fetchedAt DESC, a.id ASC"
            SavedSortOrder.PUBLISHED_OLDEST ->
                "ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt ASC, a.fetchedAt ASC, a.id ASC"
            SavedSortOrder.TITLE_ASC ->
                "ORDER BY LOWER(a.title) ASC, a.id ASC"
        }
        val sql = "SELECT a.* FROM articles a WHERE a.isBookmarked = 1 $unreadSql $orderSql LIMIT ? OFFSET ?"
        args.add(limit.coerceAtLeast(1))
        args.add(offset.coerceAtLeast(0))
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun buildSearchArticlesQuery(
        queryText: String,
        readFilter: ReadFilter,
        publishedAfterMillis: Long?,
        limit: Int,
        offset: Int = 0
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val where = buildSearchWhereClause(queryText, readFilter, publishedAfterMillis, args)
        val sql = """
            SELECT a.* FROM articles a
            $where
            ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt DESC, a.fetchedAt DESC, a.id ASC
            LIMIT ? OFFSET ?
        """.trimIndent()
        args.add(limit.coerceAtLeast(1))
        args.add(offset.coerceAtLeast(0))
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun buildSearchCountQuery(
        queryText: String,
        readFilter: ReadFilter,
        publishedAfterMillis: Long?
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val where = buildSearchWhereClause(queryText, readFilter, publishedAfterMillis, args)
        val sql = "SELECT COUNT(*) FROM articles a $where"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    private fun buildSearchWhereClause(
        queryText: String,
        readFilter: ReadFilter,
        publishedAfterMillis: Long?,
        args: MutableList<Any>
    ): String {
        val escaped = queryText.trim()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        val pattern = "%$escaped%"

        val clauses = mutableListOf<String>()

        when (readFilter) {
            ReadFilter.ALL -> Unit
            ReadFilter.UNREAD -> clauses.add("a.isRead = 0")
            ReadFilter.READ -> clauses.add("a.isRead = 1")
        }

        if (publishedAfterMillis != null) {
            clauses.add("(a.publishedAt IS NOT NULL AND a.publishedAt >= ?)")
            args.add(publishedAfterMillis)
        }

        clauses.add(
            """
            (
                a.title LIKE ? ESCAPE '\'
                OR COALESCE(a.excerpt, '') LIKE ? ESCAPE '\'
                OR COALESCE(a.contentHtml, '') LIKE ? ESCAPE '\'
                OR COALESCE(a.author, '') LIKE ? ESCAPE '\'
                OR COALESCE(a.sourceNameSnapshot, '') LIKE ? ESCAPE '\'
                OR EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                    LEFT JOIN subscription_category_cross_ref sc ON sc.subscriptionId = s.id
                    LEFT JOIN categories c ON c.id = sc.categoryId
                    WHERE asub.articleId = a.id AND (
                        s.title LIKE ? ESCAPE '\'
                        OR COALESCE(s.customTitle, '') LIKE ? ESCAPE '\'
                        OR COALESCE(c.name, '') LIKE ? ESCAPE '\'
                    )
                )
            )
            """.trimIndent()
        )
        repeat(8) { args.add(pattern) }

        return "WHERE " + clauses.joinToString(" AND ")
    }
}
