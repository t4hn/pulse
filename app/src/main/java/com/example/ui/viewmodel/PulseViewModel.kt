package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PulseApplication
import com.example.model.ArticleItem
import com.example.model.CategoryInfo
import com.example.model.CustomFeedInfo
import com.example.model.DateRangeFilter
import com.example.model.FeedDensity
import com.example.model.FeedScope
import com.example.model.FeedSortOrder
import com.example.model.LandingDestination
import com.example.model.ReadFilter
import com.example.model.SavedSortOrder
import com.example.model.SubscriptionInfo
import com.example.model.SyncSummary
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.worker.FeedSyncWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PulseViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PulseApplication
    private val repo = app.repository
    private val prefsRepo = app.preferencesRepository

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val categories: StateFlow<List<CategoryInfo>> = repo.categoriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val subscriptions: StateFlow<List<SubscriptionInfo>> = repo.subscriptionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customFeeds: StateFlow<List<CustomFeedInfo>> = repo.customFeedsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _feedScope = MutableStateFlow<FeedScope>(FeedScope.All)
    val feedScope: StateFlow<FeedScope> = _feedScope.asStateFlow()

    private val _sessionSortOrder = MutableStateFlow<FeedSortOrder?>(null)
    val activeSortOrder: StateFlow<FeedSortOrder> = combine(
        _sessionSortOrder,
        preferences
    ) { overrideSort, prefs ->
        overrideSort ?: prefs.defaultSortOrder
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FeedSortOrder.NEWEST_FIRST)

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncSummary = MutableStateFlow<SyncSummary?>(null)
    val lastSyncSummary: StateFlow<SyncSummary?> = _lastSyncSummary.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // Feed items
    val feedArticles: StateFlow<List<ArticleItem>> = combine(
        repo.allArticlesFlow,
        subscriptions,
        customFeeds,
        _feedScope,
        activeSortOrder
    ) { articles, subs, customList, scope, sortOrder ->
        val pausedSubIds = subs.filter { it.isPaused }.map { it.id }.toSet()

        val scoped = when (scope) {
            is FeedScope.All -> articles.filter { it.subscriptionId !in pausedSubIds }
            is FeedScope.UnreadOnly -> articles.filter { it.subscriptionId !in pausedSubIds && !it.isRead }
            is FeedScope.Category -> articles.filter {
                it.subscriptionId !in pausedSubIds && scope.categoryId in it.categoryIds
            }
            is FeedScope.Subscription -> articles.filter { it.subscriptionId == scope.subscriptionId }
            is FeedScope.CustomFeed -> {
                val cf = customList.find { it.id == scope.customFeedId }
                if (cf == null) {
                    articles.filter { it.subscriptionId !in pausedSubIds }
                } else {
                    articles.filter { art ->
                        if (art.subscriptionId in pausedSubIds) return@filter false
                        val matchesSub = cf.subscriptionIds.isEmpty() || art.subscriptionId in cf.subscriptionIds
                        val matchesCat = cf.categoryIds.isEmpty() || art.categoryIds.any { it in cf.categoryIds }
                        val matchesSource = if (cf.subscriptionIds.isNotEmpty() && cf.categoryIds.isNotEmpty()) {
                            matchesSub || matchesCat
                        } else {
                            matchesSub && matchesCat
                        }
                        matchesSource && (!cf.unreadOnly || !art.isRead)
                    }
                }
            }
        }

        sortArticles(scoped, sortOrder)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalUnreadCount: StateFlow<Int> = combine(
        repo.allArticlesFlow,
        subscriptions
    ) { articles, subs ->
        val pausedSubIds = subs.filter { it.isPaused }.map { it.id }.toSet()
        articles.count { !it.isRead && it.subscriptionId !in pausedSubIds }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Saved items
    private val _savedSortOrder = MutableStateFlow(SavedSortOrder.BOOKMARKED_NEWEST)
    val savedSortOrder: StateFlow<SavedSortOrder> = _savedSortOrder.asStateFlow()

    private val _savedUnreadOnly = MutableStateFlow(false)
    val savedUnreadOnly: StateFlow<Boolean> = _savedUnreadOnly.asStateFlow()

    val savedArticles: StateFlow<List<ArticleItem>> = combine(
        repo.allArticlesFlow,
        _savedSortOrder,
        _savedUnreadOnly
    ) { articles, sortOrder, unreadOnly ->
        val bookmarked = articles.filter { it.isBookmarked && (!unreadOnly || !it.isRead) }
        when (sortOrder) {
            SavedSortOrder.BOOKMARKED_NEWEST -> bookmarked.sortedByDescending { it.bookmarkedAt ?: it.publishedAt }
            SavedSortOrder.PUBLISHED_NEWEST -> bookmarked.sortedByDescending { it.publishedAt }
            SavedSortOrder.PUBLISHED_OLDEST -> bookmarked.sortedBy { it.publishedAt }
            SavedSortOrder.TITLE_ASC -> bookmarked.sortedBy { it.title.lowercase() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // History items
    val historyArticles: StateFlow<List<ArticleItem>> = repo.allArticlesFlow
        .map { articles ->
            articles.filter { it.lastOpenedAt != null }
                .sortedByDescending { it.lastOpenedAt ?: 0L }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Search
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchReadFilter = MutableStateFlow(ReadFilter.ALL)
    val searchReadFilter: StateFlow<ReadFilter> = _searchReadFilter.asStateFlow()

    private val _searchDateFilter = MutableStateFlow(DateRangeFilter.ANY_TIME)
    val searchDateFilter: StateFlow<DateRangeFilter> = _searchDateFilter.asStateFlow()

    val searchResults: StateFlow<List<ArticleItem>> = combine(
        repo.allArticlesFlow,
        _searchQuery,
        _searchReadFilter,
        _searchDateFilter
    ) { articles, query, readFilter, dateFilter ->
        val trimmed = query.trim().lowercase()
        val cutoff = dateFilter.windowMillis?.let { System.currentTimeMillis() - it }

        articles.filter { article ->
            val matchesRead = when (readFilter) {
                ReadFilter.ALL -> true
                ReadFilter.UNREAD -> !article.isRead
                ReadFilter.READ -> article.isRead
            }
            val matchesDate = cutoff == null || article.publishedAt >= cutoff
            val matchesQuery = if (trimmed.isBlank()) {
                false
            } else {
                article.title.lowercase().contains(trimmed) ||
                    (article.excerpt?.lowercase()?.contains(trimmed) == true) ||
                    article.sourceName.lowercase().contains(trimmed) ||
                    (article.primaryCategoryName?.lowercase()?.contains(trimmed) == true) ||
                    (article.author?.lowercase()?.contains(trimmed) == true) ||
                    (article.contentHtml?.lowercase()?.contains(trimmed) == true)
            }
            matchesRead && matchesDate && matchesQuery
        }.sortedByDescending { it.publishedAt }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            repo.ensureSeeded()
            val prefs = prefsRepo.preferencesFlow.first()
            FeedSyncWorker.schedule(app, prefs.backgroundRefreshHours)
            refreshAll(silent = true)
        }

        viewModelScope.launch {
            prefsRepo.preferencesFlow
                .map { it.backgroundRefreshHours }
                .distinctUntilChanged()
                .collect { hours ->
                    FeedSyncWorker.schedule(app, hours)
                }
        }
    }

    private fun sortArticles(articles: List<ArticleItem>, sortOrder: FeedSortOrder): List<ArticleItem> {
        return when (sortOrder) {
            FeedSortOrder.NEWEST_FIRST -> articles.sortedByDescending { it.publishedAt }
            FeedSortOrder.OLDEST_FIRST -> articles.sortedBy { it.publishedAt }
            FeedSortOrder.RECENTLY_UPDATED -> articles.sortedByDescending { maxOf(it.updatedAt, it.publishedAt) }
            FeedSortOrder.POPULAR -> articles.sortedWith(
                compareByDescending<ArticleItem> { it.engagementScore ?: -1 }
                    .thenByDescending { it.publishedAt }
            )
        }
    }

    fun observeArticle(articleId: String): Flow<ArticleItem?> = repo.observeArticle(articleId)

    fun observeSubscription(subscriptionId: Long): Flow<SubscriptionInfo?> =
        repo.observeSubscription(subscriptionId)

    fun articlesForSubscription(subscriptionId: Long): Flow<List<ArticleItem>> =
        repo.allArticlesFlow.map { list ->
            list.filter { it.subscriptionId == subscriptionId }
                .sortedByDescending { it.publishedAt }
        }

    fun setFeedScope(scope: FeedScope) {
        _feedScope.value = scope
    }

    fun setSessionSortOrder(sortOrder: FeedSortOrder) {
        _sessionSortOrder.value = sortOrder
    }

    fun refreshAll(silent: Boolean = false) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val summary = repo.refreshAllActiveFeeds()
                _lastSyncSummary.value = summary
                if (!silent) {
                    val msg = buildString {
                        append("Synced ${summary.syncedFeeds} feeds")
                        if (summary.newArticlesCount > 0) {
                            append(" · ${summary.newArticlesCount} new")
                        }
                        if (summary.failedFeeds.isNotEmpty()) {
                            append(" · ${summary.failedFeeds.size} failed")
                        }
                    }
                    _statusMessage.value = msg
                }
            } catch (e: Exception) {
                if (!silent) {
                    _statusMessage.value = e.message ?: "Refresh failed"
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun refreshSubscription(subscriptionId: Long) {
        viewModelScope.launch {
            _isSyncing.value = true
            val result = repo.refreshSubscription(subscriptionId)
            _isSyncing.value = false
            result.onSuccess { count ->
                _statusMessage.value = if (count > 0) "Fetched $count new articles" else "Feed is up to date"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Feed sync failed"
            }
        }
    }

    fun onArticleOpened(articleId: String) {
        viewModelScope.launch {
            repo.recordArticleOpened(articleId, preferences.value.autoMarkReadOnOpen)
        }
    }

    fun setArticleRead(articleId: String, isRead: Boolean) {
        viewModelScope.launch {
            repo.setArticleRead(articleId, isRead)
        }
    }

    fun markArticlesRead(articleIds: List<String>) {
        viewModelScope.launch {
            repo.markArticlesRead(articleIds)
        }
    }

    fun markCurrentScopeRead() {
        viewModelScope.launch {
            val ids = feedArticles.value.filter { !it.isRead }.map { it.id }
            repo.markArticlesRead(ids)
            _statusMessage.value = if (ids.isEmpty()) "Already all read" else "Marked ${ids.size} articles as read"
        }
    }

    fun markSubscriptionRead(subscriptionId: Long) {
        viewModelScope.launch {
            repo.markSubscriptionRead(subscriptionId)
            _statusMessage.value = "Marked feed as read"
        }
    }

    fun toggleBookmark(articleId: String) {
        viewModelScope.launch {
            repo.toggleBookmark(articleId)
        }
    }

    fun setSavedSortOrder(order: SavedSortOrder) {
        _savedSortOrder.value = order
    }

    fun toggleSavedUnreadOnly() {
        _savedUnreadOnly.value = !_savedUnreadOnly.value
    }

    fun clearHistory() {
        viewModelScope.launch {
            repo.clearReadingHistory()
            _statusMessage.value = "Reading history cleared"
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSearchReadFilter(filter: ReadFilter) {
        _searchReadFilter.value = filter
    }

    fun setSearchDateFilter(filter: DateRangeFilter) {
        _searchDateFilter.value = filter
    }

    // Subscription & Category management
    fun setSubscriptionPaused(subscriptionId: Long, paused: Boolean) {
        viewModelScope.launch {
            repo.setSubscriptionPaused(subscriptionId, paused)
        }
    }

    fun renameSubscription(subscriptionId: Long, customTitle: String?) {
        viewModelScope.launch {
            repo.renameSubscription(subscriptionId, customTitle)
        }
    }

    fun setSubscriptionCategories(subscriptionId: Long, categoryIds: List<Long>) {
        viewModelScope.launch {
            repo.setSubscriptionCategories(subscriptionId, categoryIds)
        }
    }

    fun deleteSubscription(subscriptionId: Long) {
        viewModelScope.launch {
            val current = _feedScope.value
            if (current is FeedScope.Subscription && current.subscriptionId == subscriptionId) {
                _feedScope.value = FeedScope.All
            }
            repo.deleteSubscription(subscriptionId)
            _statusMessage.value = "Subscription removed"
        }
    }

    fun createCategory(name: String) {
        viewModelScope.launch {
            repo.createCategory(name)
                .onSuccess { _statusMessage.value = "Created category \"$name\"" }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun renameCategory(categoryId: Long, newName: String) {
        viewModelScope.launch {
            repo.renameCategory(categoryId, newName)
                .onSuccess { _statusMessage.value = "Renamed category" }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun deleteCategory(categoryId: Long) {
        viewModelScope.launch {
            val current = _feedScope.value
            if (current is FeedScope.Category && current.categoryId == categoryId) {
                _feedScope.value = FeedScope.All
            }
            repo.deleteCategory(categoryId)
            _statusMessage.value = "Category deleted"
        }
    }

    fun createCustomFeed(
        name: String,
        categoryIds: List<Long>,
        subscriptionIds: List<Long>,
        unreadOnly: Boolean
    ) {
        viewModelScope.launch {
            repo.createCustomFeed(name, categoryIds, subscriptionIds, unreadOnly)
                .onSuccess { id ->
                    _feedScope.value = FeedScope.CustomFeed(id, name.trim())
                    _statusMessage.value = "Created custom feed \"$name\""
                }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun deleteCustomFeed(customFeedId: Long) {
        viewModelScope.launch {
            val current = _feedScope.value
            if (current is FeedScope.CustomFeed && current.customFeedId == customFeedId) {
                _feedScope.value = FeedScope.All
            }
            repo.deleteCustomFeed(customFeedId)
        }
    }

    // Preferences
    fun setFeedDensity(density: FeedDensity) = viewModelScope.launch { prefsRepo.setFeedDensity(density) }
    fun setDefaultSortOrder(order: FeedSortOrder) = viewModelScope.launch { prefsRepo.setDefaultSortOrder(order) }
    fun setShowThumbnails(show: Boolean) = viewModelScope.launch { prefsRepo.setShowThumbnails(show) }
    fun setShowDescriptions(show: Boolean) = viewModelScope.launch { prefsRepo.setShowDescriptions(show) }
    fun setShowTimestamps(show: Boolean) = viewModelScope.launch { prefsRepo.setShowTimestamps(show) }
    fun setAutoMarkReadOnOpen(enabled: Boolean) = viewModelScope.launch { prefsRepo.setAutoMarkReadOnOpen(enabled) }
    fun setAutoMarkReadOnScroll(enabled: Boolean) = viewModelScope.launch { prefsRepo.setAutoMarkReadOnScroll(enabled) }
    fun setDefaultLandingDestination(dest: LandingDestination) =
        viewModelScope.launch { prefsRepo.setDefaultLandingDestination(dest) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    fun setBackgroundRefreshHours(hours: Int) =
        viewModelScope.launch { prefsRepo.setBackgroundRefreshHours(hours) }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
