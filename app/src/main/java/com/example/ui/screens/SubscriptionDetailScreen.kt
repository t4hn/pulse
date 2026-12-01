package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ArticleItem
import com.example.model.BranchInfo
import com.example.model.SubscriptionInfo
import com.example.model.UserPreferences
import com.example.ui.components.ArticleRow
import com.example.ui.components.AssignBranchesDialog
import com.example.ui.components.TextInputDialog
import com.example.ui.components.TimeFormatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionDetailScreen(
    subscription: SubscriptionInfo?,
    articles: List<ArticleItem>,
    totalArticleCount: Int = articles.size,
    allBranches: List<BranchInfo>,
    preferences: UserPreferences,
    onBack: () -> Unit,
    onRefreshFeed: (Long) -> Unit,
    onMarkAllRead: (Long) -> Unit,
    onTogglePaused: (Long, Boolean) -> Unit,
    onRename: (Long, String?) -> Unit,
    onAssignBranches: (Long, List<Long>) -> Unit,
    onCreateBranch: (String) -> Unit = {},
    onDelete: (Long) -> Unit,
    onArticleClick: (ArticleItem) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onToggleRead: (String, Boolean) -> Unit,
    onLoadMore: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showRenameDialog by remember { mutableStateOf(false) }
    var showBranchesDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index, articles.size, totalArticleCount) {
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (articles.isNotEmpty() && articles.size < totalArticleCount && lastVisible >= articles.size - 8) {
            onLoadMore()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("sub_detail_back")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Navigate back")
                        }
                    },
                    title = {
                        Text(
                            text = subscription?.displayTitle ?: "Subscription",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (subscription != null) {
                            IconButton(
                                onClick = { onRefreshFeed(subscription.id) },
                                modifier = Modifier.testTag("sub_detail_refresh")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh subscription")
                            }
                            IconButton(
                                onClick = { onMarkAllRead(subscription.id) },
                                modifier = Modifier.testTag("sub_detail_mark_read")
                            ) {
                                Icon(Icons.Filled.DoneAll, contentDescription = "Mark subscription as read")
                            }
                        }
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
            }
        }
    ) { innerPadding ->
        if (subscription == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Subscription not found", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(14.dp)
                    ) {
                        Text(
                            text = subscription.feedUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!subscription.description.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = subscription.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        val branchText = if (subscription.branches.isEmpty()) {
                            "Unbranched"
                        } else {
                            subscription.branches.joinToString(", ") { it.handle }
                        }
                        Text(
                            text = "Branches: $branchText · ${subscription.unreadCount} unread",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        val syncText = subscription.lastSuccessfulSyncAt?.let {
                            "Last synced: ${TimeFormatters.formatFullDateTime(it)}"
                        } ?: "Not yet synced"
                        Text(
                            text = syncText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )

                        if (!subscription.lastError.isNullOrBlank()) {
                            Text(
                                text = "Sync error: ${subscription.lastError}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onTogglePaused(subscription.id, !subscription.isPaused) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = if (subscription.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (subscription.isPaused) "Resume" else "Pause", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showRenameDialog = true },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Rename", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showBranchesDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sub_detail_branches"),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Branches", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showDeleteConfirm = true },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    "Unsubscribe",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                }

                items(articles, key = { it.id }) { article ->
                    ArticleRow(
                        article = article,
                        preferences = preferences,
                        onArticleClick = { onArticleClick(article) },
                        onToggleBookmark = { onToggleBookmark(article.id) },
                        onToggleRead = { onToggleRead(article.id, !article.isRead) },
                        showSourcePrefix = false
                    )
                }
            }
        }
    }

    if (subscription != null && showRenameDialog) {
        TextInputDialog(
            title = "Rename Subscription",
            label = "Display name",
            initialValue = subscription.displayTitle,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                onRename(subscription.id, newName)
                showRenameDialog = false
            }
        )
    }

    if (subscription != null && showBranchesDialog) {
        AssignBranchesDialog(
            title = "Assign //branches",
            branches = allBranches,
            initialSelectedIds = subscription.branches.map { it.id },
            onDismiss = { showBranchesDialog = false },
            onConfirm = { ids ->
                onAssignBranches(subscription.id, ids)
                showBranchesDialog = false
            },
            onCreateBranch = onCreateBranch
        )
    }

    if (subscription != null && showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Unsubscribe from ${subscription.displayTitle}?") },
            text = { Text("This removes the source globally from all branches and deletes unbookmarked articles not shared with other feeds.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDelete(subscription.id)
                    onBack()
                }) {
                    Text("Unsubscribe", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
