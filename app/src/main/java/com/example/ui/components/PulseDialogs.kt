package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BranchInfo
import com.example.model.BranchNameUtils
import com.example.model.DiscoveredFeedPreview
import com.example.model.SubscriptionInfo

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String = "",
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dialog_text_input")
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = value.isNotBlank(),
                modifier = Modifier.testTag("dialog_confirm_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun BranchInputDialog(
    title: String,
    initialValue: String = "",
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initialValue) }
    val normalizedSlug = BranchNameUtils.normalizeSlug(value)
    val isReserved = BranchNameUtils.isReservedSlug(normalizedSlug)
    val isValid = BranchNameUtils.cleanDisplayName(value).isNotBlank() &&
        normalizedSlug.isNotBlank() &&
        !isReserved

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Branch name (e.g. //technology)") },
                    singleLine = true,
                    isError = value.isNotBlank() && !isValid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("branch_name_input")
                )
                Spacer(modifier = Modifier.height(6.dp))
                val helperText = when {
                    isReserved -> "//all is reserved for the network front page"
                    normalizedSlug.isNotBlank() -> "Address: //$normalizedSlug"
                    else -> "Enter letters or numbers for your //branch handle"
                }
                Text(
                    text = helperText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isReserved) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = isValid,
                modifier = Modifier.testTag("branch_dialog_confirm")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AssignBranchesDialog(
    title: String,
    branches: List<BranchInfo>,
    initialSelectedIds: List<Long>,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
    onCreateBranch: ((String) -> Unit)? = null
) {
    val selected = remember(branches, initialSelectedIds) {
        mutableStateListOf<Long>().apply { addAll(initialSelectedIds) }
    }
    var showInlineCreate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (onCreateBranch != null) {
                    TextButton(
                        onClick = { showInlineCreate = true },
                        modifier = Modifier.testTag("assign_branches_new_branch")
                    ) {
                        Text("+ //branch")
                    }
                }
            }
        },
        text = {
            if (branches.isEmpty()) {
                Text(
                    text = "No branches yet. Create one to organize this source.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(branches, key = { it.id }) { branch ->
                        val checked = branch.id in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selected.remove(branch.id) else selected.add(branch.id)
                                }
                                .padding(vertical = 4.dp)
                                .testTag("assign_branch_row_${branch.slug}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selected.add(branch.id) else selected.remove(branch.id)
                                }
                            )
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                Text(
                                    text = branch.handle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (!branch.name.equals(branch.slug, ignoreCase = true)) {
                                    Text(
                                        text = branch.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected.toList()) },
                modifier = Modifier.testTag("assign_branches_confirm")
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )

    if (showInlineCreate && onCreateBranch != null) {
        BranchInputDialog(
            title = "Create //branch",
            confirmLabel = "Create",
            onDismiss = { showInlineCreate = false },
            onConfirm = { newName ->
                onCreateBranch(newName)
                showInlineCreate = false
            }
        )
    }
}

@Composable
fun CreateCustomFeedDialog(
    branches: List<BranchInfo>,
    subscriptions: List<SubscriptionInfo>,
    onDismiss: () -> Unit,
    onCreate: (name: String, branchIds: List<Long>, subscriptionIds: List<Long>, unreadOnly: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var unreadOnly by remember { mutableStateOf(false) }
    val selectedBranches = remember { mutableStateListOf<Long>() }
    val selectedSubscriptions = remember { mutableStateListOf<Long>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Custom View", style = MaterialTheme.typography.titleLarge) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Custom view name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_feed_name_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Unread articles only", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = unreadOnly, onCheckedChange = { unreadOnly = it })
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Include //branches",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(branches, key = { "branch_${it.id}" }) { branch ->
                    val checked = branch.id in selectedBranches
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedBranches.remove(branch.id) else selectedBranches.add(branch.id)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it) selectedBranches.add(branch.id) else selectedBranches.remove(branch.id)
                            }
                        )
                        Text(branch.handle, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Include Subscriptions",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(subscriptions, key = { "sub_${it.id}" }) { sub ->
                    val checked = sub.id in selectedSubscriptions
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedSubscriptions.remove(sub.id)
                                else selectedSubscriptions.add(sub.id)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it) selectedSubscriptions.add(sub.id)
                                else selectedSubscriptions.remove(sub.id)
                            }
                        )
                        Text(
                            text = sub.displayTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onCreate(
                        name.trim(),
                        selectedBranches.toList(),
                        selectedSubscriptions.toList(),
                        unreadOnly
                    )
                },
                enabled = name.isNotBlank() && (selectedBranches.isNotEmpty() || selectedSubscriptions.isNotEmpty()),
                modifier = Modifier.testTag("create_custom_feed_confirm")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun FeedPreviewDialog(
    preview: DiscoveredFeedPreview,
    branches: List<BranchInfo>,
    preferredBranchIds: List<Long> = emptyList(),
    isAlreadySubscribed: Boolean,
    isSubscribing: Boolean,
    onDismiss: () -> Unit,
    onSubscribe: (List<Long>) -> Unit,
    onCreateBranch: ((String) -> Unit)? = null
) {
    val defaultBranchId = preferredBranchIds.firstOrNull()
        ?: branches.firstOrNull { it.slug == "general" }?.id
        ?: branches.firstOrNull()?.id
    val selectedBranchIds = remember(preview.feedUrl, preferredBranchIds) {
        mutableStateListOf<Long>().apply {
            if (preferredBranchIds.isNotEmpty()) {
                addAll(preferredBranchIds)
            } else if (defaultBranchId != null) {
                add(defaultBranchId)
            }
        }
    }
    var showCreateBranchDialog by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(preview.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = preview.feedUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                if (!preview.description.isNullOrBlank()) {
                    item {
                        Text(
                            text = preview.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Assign //branches",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (onCreateBranch != null) {
                            TextButton(onClick = { showCreateBranchDialog = true }) {
                                Text("+ New")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
                items(branches, key = { "preview_branch_${it.id}" }) { branch ->
                    val checked = branch.id in selectedBranchIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedBranchIds.remove(branch.id) else selectedBranchIds.add(branch.id)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it) selectedBranchIds.add(branch.id) else selectedBranchIds.remove(branch.id)
                            }
                        )
                        Text(branch.handle, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Recent Items (${preview.sampleArticles.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
                items(preview.sampleArticles) { article ->
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Text(
                            text = article.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = TimeFormatters.formatRelativeCompact(article.publishedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubscribe(selectedBranchIds.toList()) },
                enabled = !isSubscribing && (!isAlreadySubscribed || selectedBranchIds.isNotEmpty()),
                modifier = Modifier.testTag("preview_subscribe_button")
            ) {
                Text(
                    when {
                        isSubscribing -> "Adding…"
                        isAlreadySubscribed -> "Add to Branches"
                        else -> "Subscribe"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )

    if (showCreateBranchDialog && onCreateBranch != null) {
        BranchInputDialog(
            title = "Create //branch",
            confirmLabel = "Create",
            onDismiss = { showCreateBranchDialog = false },
            onConfirm = { newName ->
                onCreateBranch(newName)
                showCreateBranchDialog = false
            }
        )
    }
}
