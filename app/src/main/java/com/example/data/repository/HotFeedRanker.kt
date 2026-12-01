package com.example.data.repository

import com.example.model.ArticleItem
import kotlin.math.ln
import kotlin.math.pow

/**
 * Deterministic Hot ranking engine for //all and //branch feeds.
 *
 * Combines:
 * 1. Recency gravity decay based on real publication/fetch timestamps.
 * 2. Real engagement score boost when a feed supplies score/comment counts (never invented).
 * 3. Anti-dominance branch & source diversity interleaving so a single noisy branch or feed
 *    cannot monopolize the top of //all.
 */
object HotFeedRanker {

    private data class ScoredCandidate(
        val article: ArticleItem,
        val baseScore: Double,
        val branchKey: String,
        val referenceTimestamp: Long
    )

    fun rankHot(
        candidates: List<ArticleItem>,
        limit: Int,
        diversifyByBranch: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ArticleItem> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val unique = candidates.distinctBy { it.id }
        val scored = unique.map { article ->
            val refTimestamp = article.publishedAt ?: article.fetchedAt
            val ageHours = ((nowMillis - refTimestamp).coerceAtLeast(0L)) / 3_600_000.0
            val recencyScore = 100.0 / (ageHours + 2.0).pow(1.35)

            // Only amplify when real engagement metrics were parsed from the source.
            val realEngagement = article.engagementScore?.takeIf { it > 0 }
            val engagementBoost = if (realEngagement != null) {
                1.0 + ln(1.0 + realEngagement.toDouble()) * 0.45
            } else {
                1.0
            }

            val datedFactor = if (article.publishedAt != null) 1.0 else 0.55
            val unreadFactor = if (!article.isRead) 1.08 else 0.92
            val baseScore = recencyScore * engagementBoost * datedFactor * unreadFactor
            val branchKey = article.primaryBranchHandle
                ?: article.branchHandles.firstOrNull()
                ?: "unbranched_${article.subscriptionId}"

            ScoredCandidate(
                article = article,
                baseScore = baseScore,
                branchKey = branchKey,
                referenceTimestamp = refTimestamp
            )
        }.sortedWith(
            compareByDescending<ScoredCandidate> { it.baseScore }
                .thenByDescending { it.referenceTimestamp }
                .thenBy { it.article.id }
        )

        val remaining = scored.toMutableList()
        val selected = ArrayList<ArticleItem>(minOf(limit, remaining.size))
        val branchCounts = mutableMapOf<String, Int>()
        val sourceCounts = mutableMapOf<Long, Int>()
        var lastBranchKey: String? = null
        var lastSourceId: Long? = null

        while (remaining.isNotEmpty() && selected.size < limit) {
            var bestIdx = 0
            var bestAdjustedScore = Double.NEGATIVE_INFINITY

            for (i in remaining.indices) {
                val cand = remaining[i]
                val branchApp = branchCounts[cand.branchKey] ?: 0
                val sourceApp = sourceCounts[cand.article.subscriptionId] ?: 0

                val branchPenalty = if (diversifyByBranch) {
                    1.0 / (1.0 + 0.90 * branchApp)
                } else {
                    1.0
                }
                val consecutiveBranchPenalty = if (diversifyByBranch && cand.branchKey == lastBranchKey) {
                    0.30
                } else {
                    1.0
                }
                val sourcePenalty = 1.0 / (1.0 + 0.65 * sourceApp)
                val consecutiveSourcePenalty = if (cand.article.subscriptionId == lastSourceId) {
                    0.35
                } else {
                    1.0
                }

                val adjusted = cand.baseScore *
                    branchPenalty *
                    consecutiveBranchPenalty *
                    sourcePenalty *
                    consecutiveSourcePenalty

                if (adjusted > bestAdjustedScore) {
                    bestAdjustedScore = adjusted
                    bestIdx = i
                }
            }

            val winner = remaining.removeAt(bestIdx)
            selected.add(winner.article)
            branchCounts[winner.branchKey] = (branchCounts[winner.branchKey] ?: 0) + 1
            sourceCounts[winner.article.subscriptionId] =
                (sourceCounts[winner.article.subscriptionId] ?: 0) + 1
            lastBranchKey = winner.branchKey
            lastSourceId = winner.article.subscriptionId
        }

        return selected
    }
}
