package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PulseApplication
import com.example.model.DiscoveredFeedPreview
import com.example.model.SuggestedFeed
import com.example.model.SuggestedFeedsCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val urlOrQuery: String = "",
    val directorySearch: String = "",
    val selectedCategoryFilter: String? = null,
    val isDiscovering: Boolean = false,
    val discoveredFeeds: List<DiscoveredFeedPreview> = emptyList(),
    val activePreview: DiscoveredFeedPreview? = null,
    val discoveryError: String? = null,
    val subscribingUrl: String? = null,
    val message: String? = null
)

class DiscoverViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as PulseApplication).repository

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    val subscribedFeedUrls: StateFlow<Set<String>> = repo.subscriptionsFlow
        .map { list -> list.map { it.feedUrl }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val filteredDirectory: StateFlow<List<SuggestedFeed>> = _uiState
        .map { state ->
            val q = state.directorySearch.trim().lowercase()
            SuggestedFeedsCatalog.directory.filter { item ->
                val matchesCat = state.selectedCategoryFilter == null || item.categoryName == state.selectedCategoryFilter
                val matchesQuery = q.isBlank() ||
                    item.title.lowercase().contains(q) ||
                    item.description.lowercase().contains(q) ||
                    item.categoryName.lowercase().contains(q) ||
                    item.feedUrl.lowercase().contains(q)
                matchesCat && matchesQuery
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SuggestedFeedsCatalog.directory)

    val categoryFilters: List<String> = SuggestedFeedsCatalog.defaultCategoryNames

    fun onUrlInputChanged(value: String) {
        _uiState.value = _uiState.value.copy(urlOrQuery = value, discoveryError = null)
    }

    fun onDirectorySearchChanged(value: String) {
        _uiState.value = _uiState.value.copy(directorySearch = value)
    }

    fun onCategoryFilterSelected(category: String?) {
        _uiState.value = _uiState.value.copy(selectedCategoryFilter = category)
    }

    fun discoverUrl() {
        val raw = _uiState.value.urlOrQuery.trim()
        if (raw.isBlank()) {
            _uiState.value = _uiState.value.copy(discoveryError = "Enter a website or RSS/Atom feed URL")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isDiscovering = true,
                discoveryError = null,
                discoveredFeeds = emptyList()
            )
            val result = repo.discoverFeeds(raw)
            result.onSuccess { feeds ->
                if (feeds.isEmpty()) {
                    _uiState.value = _uiState.value.copy(
                        isDiscovering = false,
                        discoveryError = "No RSS or Atom feeds found at that address. Try entering the direct feed URL."
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isDiscovering = false,
                        discoveredFeeds = feeds,
                        activePreview = if (feeds.size == 1) feeds.first() else null
                    )
                }
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isDiscovering = false,
                    discoveryError = err.message ?: "Unable to fetch website or feed"
                )
            }
        }
    }

    fun previewSuggestedFeed(feed: SuggestedFeed) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isDiscovering = true, discoveryError = null)
            repo.previewFeed(feed.feedUrl)
                .onSuccess { preview ->
                    _uiState.value = _uiState.value.copy(
                        isDiscovering = false,
                        activePreview = preview
                    )
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        isDiscovering = false,
                        discoveryError = "Could not preview ${feed.title}: ${err.message}"
                    )
                }
        }
    }

    fun openPreview(preview: DiscoveredFeedPreview) {
        _uiState.value = _uiState.value.copy(activePreview = preview)
    }

    fun closePreview() {
        _uiState.value = _uiState.value.copy(activePreview = null)
    }

    fun subscribe(
        feedUrl: String,
        title: String,
        siteUrl: String?,
        description: String?,
        categoryIds: List<Long>
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(subscribingUrl = feedUrl)
            repo.subscribeToFeed(
                feedUrl = feedUrl,
                title = title,
                siteUrl = siteUrl,
                description = description,
                categoryIds = categoryIds
            ).onSuccess {
                _uiState.value = _uiState.value.copy(
                    subscribingUrl = null,
                    activePreview = null,
                    message = "Subscribed to $title"
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    subscribingUrl = null,
                    message = err.message ?: "Failed to subscribe"
                )
            }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
