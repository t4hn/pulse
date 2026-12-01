package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PulseApplication
import com.example.model.BranchNameUtils
import com.example.model.DiscoveredFeedPreview
import com.example.model.SuggestedFeed
import com.example.model.SuggestedFeedsCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val urlOrQuery: String = "",
    val directorySearch: String = "",
    val selectedBranchFilter: String? = null,
    val isDiscovering: Boolean = false,
    val discoveredFeeds: List<DiscoveredFeedPreview> = emptyList(),
    val activePreview: DiscoveredFeedPreview? = null,
    val preferredBranchIdsForPreview: List<Long> = emptyList(),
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
                val matchesBranch = state.selectedBranchFilter == null ||
                    item.branchSlug.equals(BranchNameUtils.normalizeSlug(state.selectedBranchFilter), ignoreCase = true)
                val matchesQuery = q.isBlank() ||
                    item.title.lowercase().contains(q) ||
                    item.description.lowercase().contains(q) ||
                    item.branchName.lowercase().contains(q) ||
                    item.branchHandle.lowercase().contains(q) ||
                    item.feedUrl.lowercase().contains(q)
                matchesBranch && matchesQuery
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SuggestedFeedsCatalog.directory)

    val branchFilters: List<String> = SuggestedFeedsCatalog.defaultBranchNames

    fun onUrlInputChanged(value: String) {
        _uiState.value = _uiState.value.copy(urlOrQuery = value, discoveryError = null)
    }

    fun onDirectorySearchChanged(value: String) {
        _uiState.value = _uiState.value.copy(directorySearch = value)
    }

    fun onBranchFilterSelected(branchFilter: String?) {
        _uiState.value = _uiState.value.copy(selectedBranchFilter = branchFilter)
    }

    fun setTargetBranchFilterSlug(branchSlug: String?) {
        val matched = branchSlug?.let { slug ->
            branchFilters.firstOrNull { BranchNameUtils.normalizeSlug(it).equals(slug, ignoreCase = true) }
        }
        _uiState.value = _uiState.value.copy(selectedBranchFilter = matched)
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
                        activePreview = if (feeds.size == 1) feeds.first() else null,
                        preferredBranchIdsForPreview = emptyList()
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

    fun previewSuggestedFeed(feed: SuggestedFeed, suggestedBranchId: Long? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isDiscovering = true, discoveryError = null)
            repo.previewFeed(feed.feedUrl)
                .onSuccess { preview ->
                    _uiState.value = _uiState.value.copy(
                        isDiscovering = false,
                        activePreview = preview,
                        preferredBranchIdsForPreview = listOfNotNull(suggestedBranchId)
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
        _uiState.value = _uiState.value.copy(
            activePreview = preview,
            preferredBranchIdsForPreview = emptyList()
        )
    }

    fun closePreview() {
        _uiState.value = _uiState.value.copy(
            activePreview = null,
            preferredBranchIdsForPreview = emptyList()
        )
    }

    fun subscribe(
        feedUrl: String,
        title: String,
        siteUrl: String?,
        description: String?,
        branchIds: List<Long>,
        fallbackBranchName: String? = null
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(subscribingUrl = feedUrl)
            val resolvedBranchIds = if (branchIds.isNotEmpty()) {
                branchIds
            } else {
                listOfNotNull(fallbackBranchName?.let { repo.ensureBranchForName(it) })
            }
            repo.subscribeToFeed(
                feedUrl = feedUrl,
                title = title,
                siteUrl = siteUrl,
                description = description,
                branchIds = resolvedBranchIds
            ).onSuccess {
                _uiState.value = _uiState.value.copy(
                    subscribingUrl = null,
                    activePreview = null,
                    preferredBranchIdsForPreview = emptyList(),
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
