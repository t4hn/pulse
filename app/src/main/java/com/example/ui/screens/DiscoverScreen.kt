package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BranchInfo
import com.example.model.BranchNameUtils
import com.example.model.DiscoveredFeedPreview
import com.example.model.SuggestedFeed
import com.example.ui.components.FeedPreviewDialog
import com.example.ui.viewmodel.DiscoverUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    uiState: DiscoverUiState,
    directory: List<SuggestedFeed>,
    branches: List<BranchInfo>,
    branchFilters: List<String>,
    subscribedUrls: Set<String>,
    onUrlInputChanged: (String) -> Unit,
    onDiscoverUrl: () -> Unit,
    onDirectorySearchChanged: (String) -> Unit,
    onBranchFilterSelected: (String?) -> Unit,
    onPreviewSuggested: (SuggestedFeed, Long?) -> Unit,
    onOpenDiscoveredPreview: (DiscoveredFeedPreview) -> Unit,
    onClosePreview: () -> Unit,
    onSubscribe: (
        feedUrl: String,
        title: String,
        siteUrl: String?,
        description: String?,
        branchIds: List<Long>,
        fallbackBranchName: String?
    ) -> Unit,
    onCreateBranch: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = {
                        Column {
                            Text("Discover", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "Add RSS/Atom URLs, autodiscover sites, or browse sources",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // URL / Website Feed Autodiscovery section
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(14.dp)
                ) {
                    Text(
                        text = "ADD WEBSITE OR FEED URL",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.urlOrQuery,
                            onValueChange = onUrlInputChanged,
                            placeholder = { Text("e.g. arstechnica.com or rss.xml") },
                            leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(onSearch = { onDiscoverUrl() }),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("discover_url_input")
                        )
                        Button(
                            onClick = onDiscoverUrl,
                            enabled = !uiState.isDiscovering,
                            modifier = Modifier.testTag("discover_url_button")
                        ) {
                            if (uiState.isDiscovering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("Find")
                            }
                        }
                    }

                    if (!uiState.discoveryError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = uiState.discoveryError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
            }

            // Discovered feeds results (when website returned multiple feeds)
            if (uiState.discoveredFeeds.isNotEmpty()) {
                item {
                    Text(
                        text = "DISCOVERED FEEDS (${uiState.discoveredFeeds.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
                items(uiState.discoveredFeeds, key = { it.feedUrl }) { discovered ->
                    val alreadySub = discovered.feedUrl in subscribedUrls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onOpenDiscoveredPreview(discovered) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(discovered.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = discovered.feedUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${discovered.sampleArticles.size} recent items available to preview",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(onClick = { onOpenDiscoveredPreview(discovered) }) {
                            Text(if (alreadySub) "Subscribed" else "Preview")
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            // Curated directory search & branch filter chips
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = "SUGGESTED PUBLICATIONS & //BRANCHES",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = uiState.directorySearch,
                        onValueChange = onDirectorySearchChanged,
                        placeholder = { Text("Search publications, topics, //branches…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("discover_directory_search")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DirectoryFilterChip(
                            label = "//all",
                            selected = uiState.selectedBranchFilter == null,
                            onClick = { onBranchFilterSelected(null) }
                        )
                        branchFilters.forEach { branchName ->
                            val chipHandle = BranchNameUtils.formatHandle(branchName)
                            DirectoryFilterChip(
                                label = chipHandle,
                                selected = uiState.selectedBranchFilter?.let {
                                    BranchNameUtils.normalizeSlug(it)
                                } == BranchNameUtils.normalizeSlug(branchName),
                                onClick = { onBranchFilterSelected(branchName) }
                            )
                        }
                    }
                }
            }

            if (directory.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Filled.Explore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No matching sources in directory",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(directory, key = { it.feedUrl }) { feed ->
                    val isSubscribed = feed.feedUrl in subscribedUrls
                    val matchedBranchId = branches.firstOrNull {
                        it.slug.equals(feed.branchSlug, ignoreCase = true) ||
                            it.name.equals(feed.branchName, ignoreCase = true)
                    }?.id

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onPreviewSuggested(feed, matchedBranchId) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("suggested_feed_${feed.title}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = feed.branchHandle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = feed.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = feed.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            if (isSubscribed) {
                                OutlinedButton(
                                    onClick = { onPreviewSuggested(feed, matchedBranchId) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Added", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                Button(
                                    onClick = {
                                        onSubscribe(
                                            feed.feedUrl,
                                            feed.title,
                                            feed.siteUrl,
                                            feed.description,
                                            listOfNotNull(matchedBranchId),
                                            feed.branchName
                                        )
                                    },
                                    enabled = uiState.subscribingUrl != feed.feedUrl,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        if (uiState.subscribingUrl == feed.feedUrl) "Adding" else "Add",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                            TextButton(
                                onClick = { onPreviewSuggested(feed, matchedBranchId) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("Preview", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }

    val activePreview = uiState.activePreview
    if (activePreview != null) {
        FeedPreviewDialog(
            preview = activePreview,
            branches = branches,
            preferredBranchIds = uiState.preferredBranchIdsForPreview,
            isAlreadySubscribed = activePreview.feedUrl in subscribedUrls,
            isSubscribing = uiState.subscribingUrl == activePreview.feedUrl,
            onDismiss = onClosePreview,
            onSubscribe = { selectedBranchIds ->
                onSubscribe(
                    activePreview.feedUrl,
                    activePreview.title,
                    activePreview.siteUrl,
                    activePreview.description,
                    selectedBranchIds,
                    null
                )
            },
            onCreateBranch = onCreateBranch
        )
    }
}

@Composable
private fun DirectoryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
