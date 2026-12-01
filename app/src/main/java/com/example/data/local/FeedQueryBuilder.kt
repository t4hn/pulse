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

    /**
     * Fetches a branch-representative candidate pool for Hot ranking in minSdk-24-compatible SQLite
     * without duplicating canonical articles. For //all, combines recent global items, top
     * engagement-scored items, and recent items per active branch so quieter branches are never
     * crowded out before diversity re-ranking.
     */
    fun buildHotCandidatePoolQuery(
        scope: FeedScope,
        customFeed: CustomFeedInfo?,
        activeBranchIds: List<Long>,
        requestedLimit: Int
    ): SupportSQLiteQuery {
        val candidatePoolLimit = maxOf(requestedLimit * 4, 240)
        if (scope !is FeedScope.All || activeBranchIds.isEmpty()) {
            val args = mutableListOf<Any>()
            val whereClause = buildScopeWhereClause(scope, customFeed, args)
            val sql = """
                SELECT a.* FROM articles a
                $whereClause
                ORDER BY (a.publishedAt IS NULL) ASC,
                         COALESCE(a.publishedAt, a.fetchedAt) DESC,
                         COALESCE(a.engagementScore, -1) DESC,
                         a.fetchedAt DESC,
                         a.id ASC
                LIMIT ?
            """.trimIndent()
            args.add(candidatePoolLimit)
            return SimpleSQLiteQuery(sql, args.toTypedArray())
        }

        val cappedBranches = activeBranchIds.take(40)
        val perBranchLimit = maxOf(requestedLimit / 2, 24).coerceAtMost(40)
        val globalRecentLimit = maxOf(requestedLimit * 2, 120)
        val globalEngagedLimit = maxOf(requestedLimit, 60)

        val args = mutableListOf<Any>()
        val inConditions = mutableListOf<String>()

        // 1. Fresh global active items (including unbranched feeds)
        inConditions.add(
            """
            a.id IN (
                SELECT a0.id FROM articles a0
                WHERE EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                    WHERE asub.articleId = a0.id AND s.isPaused = 0
                )
                ORDER BY (a0.publishedAt IS NULL) ASC,
                         COALESCE(a0.publishedAt, a0.fetchedAt) DESC,
                         a0.fetchedAt DESC
                LIMIT ?
            )
            """.trimIndent()
        )
        args.add(globalRecentLimit)

        // 2. High-engagement recent items when sources provide engagement scores
        inConditions.add(
            """
            a.id IN (
                SELECT a1.id FROM articles a1
                WHERE a1.engagementScore IS NOT NULL AND a1.engagementScore > 0
                  AND EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                    WHERE asub.articleId = a1.id AND s.isPaused = 0
                )
                ORDER BY a1.engagementScore DESC,
                         (a1.publishedAt IS NULL) ASC,
                         COALESCE(a1.publishedAt, a1.fetchedAt) DESC
                LIMIT ?
            )
            """.trimIndent()
        )
        args.add(globalEngagedLimit)

        // 3. Per-branch fresh items so low-volume branches still compete on //all
        for (branchId in cappedBranches) {
            inConditions.add(
                """
                a.id IN (
                    SELECT ab.id FROM articles ab
                    WHERE EXISTS (
                        SELECT 1 FROM article_subscriptions asub
                        INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                        INNER JOIN subscription_branch_cross_ref sb ON sb.subscriptionId = s.id
                        WHERE asub.articleId = ab.id AND s.isPaused = 0 AND sb.branchId = ?
                    )
                    ORDER BY (ab.publishedAt IS NULL) ASC,
                             COALESCE(ab.publishedAt, ab.fetchedAt) DESC,
                             ab.fetchedAt DESC
                    LIMIT ?
                )
                """.trimIndent()
            )
            args.add(branchId)
            args.add(perBranchLimit)
        }

        val sql = """
            SELECT a.* FROM articles a
            WHERE (${inConditions.joinToString(" OR ")})
            ORDER BY (a.publishedAt IS NULL) ASC,
                     COALESCE(a.publishedAt, a.fetchedAt) DESC,
                     a.fetchedAt DESC,
                     a.id ASC
        """.trimIndent()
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
            is FeedScope.Branch -> {
                args.add(scope.branchId)
                """
                WHERE EXISTS (
                    SELECT 1 FROM article_subscriptions asub
                    INNER JOIN subscriptions s ON s.id = asub.subscriptionId
                    INNER JOIN subscription_branch_cross_ref sb ON sb.subscriptionId = s.id
                    WHERE asub.articleId = a.id AND s.isPaused = 0 AND sb.branchId = ?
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
                    val hasBranches = customFeed.branchIds.isNotEmpty()
                    val unreadFilter = if (customFeed.unreadOnly) "a.isRead = 0 AND " else ""

                    val sourceCondition = when {
                        hasSubs && hasBranches -> {
                            val subPlaceholders = customFeed.subscriptionIds.joinToString(",") { "?" }
                            val branchPlaceholders = customFeed.branchIds.joinToString(",") { "?" }
                            customFeed.subscriptionIds.forEach { args.add(it) }
                            customFeed.branchIds.forEach { args.add(it) }
                            """
                            (
                                s.id IN ($subPlaceholders)
                                OR EXISTS (
                                    SELECT 1 FROM subscription_branch_cross_ref sb
                                    WHERE sb.subscriptionId = s.id AND sb.branchId IN ($branchPlaceholders)
                                )
                            )
                            """.trimIndent()
                        }
                        hasSubs -> {
                            val subPlaceholders = customFeed.subscriptionIds.joinToString(",") { "?" }
                            customFeed.subscriptionIds.forEach { args.add(it) }
                            "s.id IN ($subPlaceholders)"
                        }
                        hasBranches -> {
                            val branchPlaceholders = customFeed.branchIds.joinToString(",") { "?" }
                            customFeed.branchIds.forEach { args.add(it) }
                            """
                            EXISTS (
                                SELECT 1 FROM subscription_branch_cross_ref sb
                                WHERE sb.subscriptionId = s.id AND sb.branchId IN ($branchPlaceholders)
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
            FeedSortOrder.NEW ->
                "ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt DESC, a.fetchedAt DESC, a.id ASC"
            FeedSortOrder.OLDEST_FIRST ->
                "ORDER BY (a.publishedAt IS NULL) ASC, a.publishedAt ASC, a.fetchedAt ASC, a.id ASC"
            FeedSortOrder.RECENTLY_UPDATED ->
                "ORDER BY (a.updatedAt IS NULL AND a.publishedAt IS NULL) ASC, MAX(COALESCE(a.updatedAt, 0), COALESCE(a.publishedAt, 0)) DESC, a.fetchedAt DESC, a.id ASC"
            FeedSortOrder.HOT ->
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
                    LEFT JOIN subscription_branch_cross_ref sb ON sb.subscriptionId = s.id
                    LEFT JOIN branches b ON b.id = sb.branchId
                    WHERE asub.articleId = a.id AND (
                        s.title LIKE ? ESCAPE '\'
                        OR COALESCE(s.customTitle, '') LIKE ? ESCAPE '\'
                        OR COALESCE(b.name, '') LIKE ? ESCAPE '\'
                        OR COALESCE(b.slug, '') LIKE ? ESCAPE '\'
                        OR ('//' || COALESCE(b.slug, '')) LIKE ? ESCAPE '\'
                    )
                )
            )
            """.trimIndent()
        )
        repeat(10) { args.add(pattern) }

        return "WHERE " + clauses.joinToString(" AND ")
    }
}
