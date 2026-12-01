package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PulseApplication
import com.example.model.ArticleItem
import com.example.model.BranchInfo
import com.example.model.BranchNameUtils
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class PulseViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val PAGE_SIZE = 60
    }

    private val app = application as PulseApplication
    private val repo = app.repository
    private val prefsRepo = app.preferencesRepository

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val branches: StateFlow<List<BranchInfo>> = repo.branchesFlow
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
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FeedSortOrder.HOT)

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncSummary = MutableStateFlow<SyncSummary?>(null)
    val lastSyncSummary: StateFlow<SyncSummary?> = _lastSyncSummary.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _feedLimit = MutableStateFlow(PAGE_SIZE)

    val feedTotalCount: StateFlow<Int> = combine(
        customFeeds,
        _feedScope
    ) { customList, scope ->
        val cf = (scope as? FeedScope.CustomFeed)?.let { sc ->
            customList.find { it.id == sc.customFeedId }
        }
        scope to cf
    }.flatMapLatest { (scope, cf) ->
        repo.observeFeedCount(scope, cf)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val feedArticles: StateFlow<List<ArticleItem>> = combine(
        customFeeds,
        _feedScope,
        activeSortOrder,
        _feedLimit
    ) { customList, scope, sortOrder, limit ->
        val cf = (scope as? FeedScope.CustomFeed)?.let { sc ->
            customList.find { it.id == sc.customFeedId }
        }
        FeedQueryParams(scope, cf, sortOrder, limit)
    }.flatMapLatest { params ->
        repo.observeFeedArticles(
            scope = params.scope,
            customFeed = params.customFeed,
            sortOrder = params.sortOrder,
            limit = params.limit
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalUnreadCount: StateFlow<Int> = repo.totalUnreadCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _savedSortOrder = MutableStateFlow(SavedSortOrder.BOOKMARKED_NEWEST)
    val savedSortOrder: StateFlow<SavedSortOrder> = _savedSortOrder.asStateFlow()

    private val _savedUnreadOnly = MutableStateFlow(false)
    val savedUnreadOnly: StateFlow<Boolean> = _savedUnreadOnly.asStateFlow()

    private val _savedLimit = MutableStateFlow(PAGE_SIZE)

    val savedTotalCount: StateFlow<Int> = _savedUnreadOnly
        .flatMapLatest { unreadOnly -> repo.observeSavedCount(unreadOnly) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val savedArticles: StateFlow<List<ArticleItem>> = combine(
        _savedSortOrder,
        _savedUnreadOnly,
        _savedLimit
    ) { sortOrder, unreadOnly, limit ->
        Triple(sortOrder, unreadOnly, limit)
    }.flatMapLatest { (sortOrder, unreadOnly, limit) ->
        repo.observeSavedArticles(sortOrder, unreadOnly, limit)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _historyLimit = MutableStateFlow(PAGE_SIZE)

    val historyTotalCount: StateFlow<Int> = repo.observeHistoryCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val historyArticles: StateFlow<List<ArticleItem>> = _historyLimit
        .flatMapLatest { limit -> repo.observeHistoryArticles(limit) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchReadFilter = MutableStateFlow(ReadFilter.ALL)
    val searchReadFilter: StateFlow<ReadFilter> = _searchReadFilter.asStateFlow()

    private val _searchDateFilter = MutableStateFlow(DateRangeFilter.ANY_TIME)
    val searchDateFilter: StateFlow<DateRangeFilter> = _searchDateFilter.asStateFlow()

    private val _searchLimit = MutableStateFlow(PAGE_SIZE)

    val searchTotalCount: StateFlow<Int> = combine(
        _searchQuery,
        _searchReadFilter,
        _searchDateFilter
    ) { query, readFilter, dateFilter ->
        Triple(query, readFilter, dateFilter)
    }.flatMapLatest { (query, readFilter, dateFilter) ->
        repo.observeSearchCount(query, readFilter, dateFilter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val searchResults: StateFlow<List<ArticleItem>> = combine(
        _searchQuery,
        _searchReadFilter,
        _searchDateFilter,
        _searchLimit
    ) { query, readFilter, dateFilter, limit ->
        SearchQueryParams(query, readFilter, dateFilter, limit)
    }.flatMapLatest { params ->
        repo.observeSearchArticles(
            queryText = params.query,
            readFilter = params.readFilter,
            dateFilter = params.dateFilter,
            limit = params.limit
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _subscriptionArticleLimit = MutableStateFlow(PAGE_SIZE)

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

    fun observeArticle(articleId: String): Flow<ArticleItem?> = repo.observeArticle(articleId)

    fun observeSubscription(subscriptionId: Long): Flow<SubscriptionInfo?> =
        repo.observeSubscription(subscriptionId)

    fun articlesForSubscription(subscriptionId: Long): Flow<List<ArticleItem>> =
        _subscriptionArticleLimit.flatMapLatest { limit ->
            repo.observeArticlesForSubscription(subscriptionId, limit)
        }

    fun subscriptionArticleCount(subscriptionId: Long): Flow<Int> =
        repo.observeSubscriptionArticleCount(subscriptionId)

    fun loadMoreFeedArticles() {
        val loaded = feedArticles.value.size
        val total = feedTotalCount.value
        if (loaded >= _feedLimit.value && loaded < total) {
            _feedLimit.value += PAGE_SIZE
        }
    }

    fun loadMoreSavedArticles() {
        val loaded = savedArticles.value.size
        val total = savedTotalCount.value
        if (loaded >= _savedLimit.value && loaded < total) {
            _savedLimit.value += PAGE_SIZE
        }
    }

    fun loadMoreHistoryArticles() {
        val loaded = historyArticles.value.size
        val total = historyTotalCount.value
        if (loaded >= _historyLimit.value && loaded < total) {
            _historyLimit.value += PAGE_SIZE
        }
    }

    fun loadMoreSearchResults() {
        val loaded = searchResults.value.size
        val total = searchTotalCount.value
        if (loaded >= _searchLimit.value && loaded < total) {
            _searchLimit.value += PAGE_SIZE
        }
    }

    fun resetSubscriptionPagination() {
        _subscriptionArticleLimit.value = PAGE_SIZE
    }

    fun loadMoreSubscriptionArticles(loadedCount: Int, totalCount: Int) {
        if (loadedCount >= _subscriptionArticleLimit.value && loadedCount < totalCount) {
            _subscriptionArticleLimit.value += PAGE_SIZE
        }
    }

    fun setFeedScope(scope: FeedScope) {
        _feedScope.value = scope
        _feedLimit.value = PAGE_SIZE
    }

    fun openBranchByHandleOrId(handleOrSlug: String) {
        val cleanSlug = BranchNameUtils.normalizeSlug(handleOrSlug)
        val matched = branches.value.firstOrNull { it.slug.equals(cleanSlug, ignoreCase = true) }
        if (matched != null) {
            setFeedScope(FeedScope.Branch(matched.id, matched.slug, matched.name))
        }
    }

    fun setSessionSortOrder(sortOrder: FeedSortOrder) {
        _sessionSortOrder.value = sortOrder
        _feedLimit.value = PAGE_SIZE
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
            } catch (e: CancellationException) {
                throw e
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
            try {
                val result = repo.refreshSubscription(subscriptionId)
                result.onSuccess { count ->
                    _statusMessage.value = if (count > 0) "Fetched $count new articles" else "Feed is up to date"
                }.onFailure { err ->
                    _statusMessage.value = err.message ?: "Feed sync failed"
                }
            } finally {
                _isSyncing.value = false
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
            val scope = _feedScope.value
            val cf = (scope as? FeedScope.CustomFeed)?.let { sc ->
                customFeeds.value.find { it.id == sc.customFeedId }
            }
            val markedCount = repo.markScopeRead(scope, cf)
            _statusMessage.value = if (markedCount == 0) {
                "Already all read"
            } else {
                "Marked $markedCount articles as read"
            }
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
        _savedLimit.value = PAGE_SIZE
    }

    fun toggleSavedUnreadOnly() {
        _savedUnreadOnly.value = !_savedUnreadOnly.value
        _savedLimit.value = PAGE_SIZE
    }

    fun clearHistory() {
        viewModelScope.launch {
            repo.clearReadingHistory()
            _statusMessage.value = "Reading history cleared"
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        _searchLimit.value = PAGE_SIZE
    }

    fun setSearchReadFilter(filter: ReadFilter) {
        _searchReadFilter.value = filter
        _searchLimit.value = PAGE_SIZE
    }

    fun setSearchDateFilter(filter: DateRangeFilter) {
        _searchDateFilter.value = filter
        _searchLimit.value = PAGE_SIZE
    }

    // Subscription & Branch management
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

    fun setSubscriptionBranches(subscriptionId: Long, branchIds: List<Long>) {
        viewModelScope.launch {
            repo.setSubscriptionBranches(subscriptionId, branchIds)
        }
    }

    fun addSourceToBranch(subscriptionId: Long, branchId: Long) {
        viewModelScope.launch {
            repo.addSourceToBranch(subscriptionId, branchId)
            val branchHandle = branches.value.firstOrNull { it.id == branchId }?.handle ?: "branch"
            val subName = subscriptions.value.firstOrNull { it.id == subscriptionId }?.displayTitle ?: "Source"
            _statusMessage.value = "Added $subName to $branchHandle"
        }
    }

    fun removeSourceFromBranch(subscriptionId: Long, branchId: Long) {
        viewModelScope.launch {
            repo.removeSourceFromBranch(subscriptionId, branchId)
            val branchHandle = branches.value.firstOrNull { it.id == branchId }?.handle ?: "branch"
            val subName = subscriptions.value.firstOrNull { it.id == subscriptionId }?.displayTitle ?: "Source"
            _statusMessage.value = "Removed $subName from $branchHandle (still subscribed)"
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

    fun createBranch(name: String) {
        viewModelScope.launch {
            repo.createBranch(name)
                .onSuccess {
                    val handle = BranchNameUtils.formatHandle(name)
                    _statusMessage.value = "Created $handle"
                }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun renameBranch(branchId: Long, newName: String) {
        viewModelScope.launch {
            repo.renameBranch(branchId, newName)
                .onSuccess { updated ->
                    val current = _feedScope.value
                    if (current is FeedScope.Branch && current.branchId == branchId) {
                        _feedScope.value = FeedScope.Branch(updated.id, updated.slug, updated.name)
                    }
                    _statusMessage.value = "Renamed to //${updated.slug}"
                }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun deleteBranch(branchId: Long) {
        viewModelScope.launch {
            val current = _feedScope.value
            if (current is FeedScope.Branch && current.branchId == branchId) {
                _feedScope.value = FeedScope.All
            }
            repo.deleteBranch(branchId)
            _statusMessage.value = "Branch deleted (sources remain subscribed)"
        }
    }

    fun createCustomFeed(
        name: String,
        branchIds: List<Long>,
        subscriptionIds: List<Long>,
        unreadOnly: Boolean
    ) {
        viewModelScope.launch {
            repo.createCustomFeed(name, branchIds, subscriptionIds, unreadOnly)
                .onSuccess { id ->
                    _feedScope.value = FeedScope.CustomFeed(id, name.trim())
                    _feedLimit.value = PAGE_SIZE
                    _statusMessage.value = "Created custom view \"$name\""
                }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun deleteCustomFeed(customFeedId: Long) {
        viewModelScope.launch {
            val current = _feedScope.value
            if (current is FeedScope.CustomFeed && current.customFeedId == customFeedId) {
                _feedScope.value = FeedScope.All
                _feedLimit.value = PAGE_SIZE
            }
            repo.deleteCustomFeed(customFeedId)
        }
    }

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

private data class FeedQueryParams(
    val scope: FeedScope,
    val customFeed: CustomFeedInfo?,
    val sortOrder: FeedSortOrder,
    val limit: Int
)

private data class SearchQueryParams(
    val query: String,
    val readFilter: ReadFilter,
    val dateFilter: DateRangeFilter,
    val limit: Int
)
