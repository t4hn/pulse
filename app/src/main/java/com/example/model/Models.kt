package com.example.model

enum class FeedDensity(val label: String, val description: String) {
    COMPACT("Compact", "Minimal vertical spacing, text-first, maximum visibility"),
    COMFORTABLE("Comfortable", "Balanced spacing and 2-line previews"),
    EXPANDED("Expanded", "Generous previews and larger thumbnails")
}

enum class FeedSortOrder(val label: String) {
    HOT("Hot"),
    NEW("New"),
    RECENTLY_UPDATED("Recently updated"),
    OLDEST_FIRST("Oldest first")
}

enum class SavedSortOrder(val label: String) {
    BOOKMARKED_NEWEST("Recently saved"),
    PUBLISHED_NEWEST("Newest published"),
    PUBLISHED_OLDEST("Oldest published"),
    TITLE_ASC("Title (A-Z)")
}

enum class ThemeMode(val label: String) {
    DARK("Dark (Charcoal)"),
    LIGHT("Light (Paper)"),
    SYSTEM("Follow system")
}

enum class LandingDestination(val label: String) {
    FEED("//all Front Page"),
    DISCOVER("Discover"),
    SAVED("Saved"),
    HISTORY("History")
}

enum class ReadFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    READ("Read")
}

enum class DateRangeFilter(val label: String, val windowMillis: Long?) {
    ANY_TIME("Any time", null),
    TODAY("Past 24h", 24L * 60 * 60 * 1000),
    THIS_WEEK("Past 7d", 7L * 24 * 60 * 60 * 1000),
    THIS_MONTH("Past 30d", 30L * 24 * 60 * 60 * 1000)
}

object BranchNameUtils {
    private val legacySlugAliases = mapOf(
        "science & space" to "science",
        "science and space" to "science",
        "australian news" to "australia"
    )

    fun cleanDisplayName(rawInput: String): String {
        return rawInput.trim().trimStart('/').trim()
    }

    fun normalizeSlug(rawInput: String): String {
        val cleaned = cleanDisplayName(rawInput).lowercase()
        legacySlugAliases[cleaned]?.let { return it }

        val sb = StringBuilder(cleaned.length)
        for (ch in cleaned) {
            when {
                ch in 'a'..'z' || ch in '0'..'9' -> sb.append(ch)
                ch == '-' || ch == '_' -> sb.append(ch)
                // Collapse whitespace and punctuation (e.g., "World News" -> "worldnews")
            }
        }
        return sb.toString()
            .replace(Regex("[-_]{2,}"), "-")
            .trim('-', '_')
    }

    fun formatHandle(slug: String): String {
        val clean = normalizeSlug(slug)
        return if (clean.isEmpty()) "//" else "//$clean"
    }

    fun isReservedSlug(slug: String): Boolean {
        return normalizeSlug(slug) == "all"
    }
}

sealed interface FeedScope {
    data object All : FeedScope
    data object UnreadOnly : FeedScope
    data class Branch(
        val branchId: Long,
        val branchSlug: String,
        val branchName: String
    ) : FeedScope {
        val handle: String
            get() = "//$branchSlug"
    }
    data class Subscription(val subscriptionId: Long, val title: String) : FeedScope
    data class CustomFeed(val customFeedId: Long, val name: String) : FeedScope
}

data class UserPreferences(
    val feedDensity: FeedDensity = FeedDensity.COMPACT,
    val defaultSortOrder: FeedSortOrder = FeedSortOrder.HOT,
    val showThumbnails: Boolean = true,
    val showDescriptions: Boolean = true,
    val showTimestamps: Boolean = true,
    val autoMarkReadOnOpen: Boolean = true,
    val autoMarkReadOnScroll: Boolean = false,
    val defaultLandingDestination: LandingDestination = LandingDestination.FEED,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val backgroundRefreshHours: Int = 4
)

data class BranchInfo(
    val id: Long,
    val slug: String,
    val name: String,
    val sortOrder: Int,
    val isDefault: Boolean,
    val subscriptionCount: Int = 0,
    val unreadCount: Int = 0
) {
    val handle: String
        get() = "//$slug"
}

data class SubscriptionInfo(
    val id: Long,
    val title: String,
    val customTitle: String?,
    val feedUrl: String,
    val siteUrl: String?,
    val description: String?,
    val isPaused: Boolean,
    val lastSyncedAt: Long?,
    val lastSuccessfulSyncAt: Long?,
    val lastError: String?,
    val unreadCount: Int,
    val branches: List<BranchInfo>
) {
    val displayTitle: String
        get() = customTitle?.takeIf { it.isNotBlank() } ?: title
}

data class CustomFeedInfo(
    val id: Long,
    val name: String,
    val branchIds: List<Long>,
    val subscriptionIds: List<Long>,
    val unreadOnly: Boolean
)

data class ArticleSourceInfo(
    val subscriptionId: Long,
    val title: String,
    val branchIds: List<Long>,
    val branchHandles: List<String>,
    val primaryBranchHandle: String?
)

data class ArticleItem(
    val id: String,
    val subscriptionId: Long,
    val sourceName: String,
    val primaryBranchHandle: String?,
    val branchHandles: List<String> = emptyList(),
    val branchIds: List<Long> = emptyList(),
    val sources: List<ArticleSourceInfo> = emptyList(),
    val title: String,
    val url: String,
    val excerpt: String?,
    val contentHtml: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val publishedAt: Long?,
    val updatedAt: Long?,
    val fetchedAt: Long = 0L,
    val isRead: Boolean,
    val isBookmarked: Boolean,
    val bookmarkedAt: Long?,
    val lastOpenedAt: Long?,
    val engagementScore: Int?
)

data class SuggestedFeed(
    val title: String,
    val feedUrl: String,
    val siteUrl: String,
    val branchName: String,
    val description: String,
    val starterDefault: Boolean = false
) {
    val branchSlug: String
        get() = BranchNameUtils.normalizeSlug(branchName)

    val branchHandle: String
        get() = "//$branchSlug"
}

data class ParsedArticle(
    val guid: String?,
    val title: String,
    val url: String,
    val excerpt: String?,
    val contentHtml: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val publishedAt: Long?,
    val updatedAt: Long?,
    val engagementScore: Int? = null
)

data class ParsedFeed(
    val title: String,
    val siteUrl: String?,
    val description: String?,
    val feedUrl: String,
    val articles: List<ParsedArticle>
)

data class DiscoveredFeedPreview(
    val feedUrl: String,
    val title: String,
    val siteUrl: String?,
    val description: String?,
    val sampleArticles: List<ParsedArticle>
)

data class SyncSummary(
    val syncedFeeds: Int,
    val newArticlesCount: Int,
    val failedFeeds: List<Pair<String, String>>
)
