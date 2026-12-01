package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BranchInfo
import com.example.model.SubscriptionInfo
import com.example.ui.components.AssignBranchesDialog
import com.example.ui.components.BranchInputDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BranchManagerScreen(
    branches: List<BranchInfo>,
    subscriptions: List<SubscriptionInfo>,
    initialBranchId: Long? = null,
    onBack: () -> Unit,
    onCreateBranch: (String) -> Unit,
    onRenameBranch: (Long, String) -> Unit,
    onDeleteBranch: (Long) -> Unit,
    onAddSourceToBranch: (subscriptionId: Long, branchId: Long) -> Unit,
    onRemoveSourceFromBranch: (subscriptionId: Long, branchId: Long) -> Unit,
    onSetSubscriptionBranches: (subscriptionId: Long, branchIds: List<Long>) -> Unit,
    onOpenBranchFeed: (BranchInfo) -> Unit,
    onOpenDiscoverForBranch: (BranchInfo?) -> Unit,
    onOpenSubscriptionDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingBranch by remember { mutableStateOf<BranchInfo?>(null) }
    var deletingBranch by remember { mutableStateOf<BranchInfo?>(null) }
    var managingSourcesBranchId by remember(initialBranchId) { mutableStateOf(initialBranchId) }
    var assigningSubscription by remember { mutableStateOf<SubscriptionInfo?>(null) }

    val activeManagedBranch = remember(managingSourcesBranchId, branches) {
        managingSourcesBranchId?.let { id -> branches.firstOrNull { it.id == id } }
    }
    val unbranchedSubscriptions = remember(subscriptions) {
        subscriptions.filter { it.branches.isEmpty() }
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
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("branch_manager_back")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Navigate back")
                        }
                    },
                    title = {
                        Column {
                            Text("Branch Network", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${branches.size} branches · ${subscriptions.size} global sources",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = { showCreateDialog = true },
                            modifier = Modifier.testTag("branch_manager_create_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New")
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
                .padding(innerPadding)
                .testTag("branch_manager_list"),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = "USER-DEFINED //BRANCHES",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Group your feeds into //branches. One source can belong to multiple branches without duplicating articles, and removing a source from a branch keeps it subscribed globally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }

            if (branches.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Filled.Hub,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No //branches yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Create your first branch like //technology or //worldnews to organize your network.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(onClick = { showCreateDialog = true }) {
                            Text("Create //branch")
                        }
                    }
                }
            } else {
                items(branches, key = { "branch_${it.id}" }) { branch ->
                    val branchSources = subscriptions.filter { sub ->
                        sub.branches.any { it.id == branch.id }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { managingSourcesBranchId = branch.id }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("branch_card_${branch.slug}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = branch.handle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (!branch.name.equals(branch.slug, ignoreCase = true)) {
                                        Text(
                                            text = branch.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${branchSources.size} source(s) · ${branch.unreadCount} unread",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (branchSources.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = branchSources.joinToString(" · ") { it.displayTitle },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onOpenBranchFeed(branch) },
                                modifier = Modifier.testTag("open_branch_${branch.slug}")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = "Open ${branch.handle} feed",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { renamingBranch = branch },
                                modifier = Modifier.testTag("rename_branch_${branch.slug}")
                            ) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = "Rename ${branch.handle}",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { deletingBranch = branch },
                                modifier = Modifier.testTag("delete_branch_${branch.slug}")
                            ) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete ${branch.handle}",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { managingSourcesBranchId = branch.id },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("branch_sources_button_${branch.slug}")
                            ) {
                                Text(
                                    text = "Manage Sources (${branchSources.size})",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            TextButton(
                                onClick = { onOpenDiscoverForBranch(branch) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Filled.Explore, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add via Discover", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            if (unbranchedSubscriptions.isNotEmpty()) {
                item {
                    Text(
                        text = "UNBRANCHED SUBSCRIPTIONS (${unbranchedSubscriptions.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp)
                    )
                }
                items(unbranchedSubscriptions, key = { "unbranched_${it.id}" }) { sub ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onOpenSubscriptionDetail(sub.id) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sub.displayTitle, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Still subscribed globally · appears in //all",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { assigningSubscription = sub },
                            modifier = Modifier.testTag("assign_unbranched_${sub.id}")
                        ) {
                            Text("Assign")
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }

    if (activeManagedBranch != null) {
        val assigned = subscriptions.filter { sub -> sub.branches.any { it.id == activeManagedBranch.id } }
        val available = subscriptions.filter { sub -> sub.branches.none { it.id == activeManagedBranch.id } }

        ModalBottomSheet(
            onDismissRequest = { managingSourcesBranchId = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${activeManagedBranch.handle} Sources",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Removing a source here only detaches it from ${activeManagedBranch.handle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val b = activeManagedBranch
                            managingSourcesBranchId = null
                            onOpenDiscoverForBranch(b)
                        }) {
                            Text("Discover")
                        }
                        TextButton(
                            onClick = { managingSourcesBranchId = null },
                            modifier = Modifier.testTag("branch_sources_done")
                        ) {
                            Text("Done")
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    item {
                        Text(
                            text = "IN ${activeManagedBranch.handle.uppercase()} (${assigned.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                    if (assigned.isEmpty()) {
                        item {
                            Text(
                                text = "No sources assigned to ${activeManagedBranch.handle} yet. Add an existing source below or discover a new feed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    } else {
                        items(assigned, key = { "assigned_${it.id}" }) { sub ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        managingSourcesBranchId = null
                                        onOpenSubscriptionDetail(sub.id)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sub.displayTitle, style = MaterialTheme.typography.titleSmall)
                                    val otherHandles = sub.branches
                                        .filter { it.id != activeManagedBranch.id }
                                        .joinToString(" · ") { it.handle }
                                    if (otherHandles.isNotBlank()) {
                                        Text(
                                            text = "Also in $otherHandles",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        onRemoveSourceFromBranch(sub.id, activeManagedBranch.id)
                                    },
                                    modifier = Modifier.testTag("remove_source_${sub.id}_from_${activeManagedBranch.slug}")
                                ) {
                                    Icon(
                                        Icons.Filled.RemoveCircleOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Remove", color = MaterialTheme.colorScheme.error)
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }

                    item {
                        Text(
                            text = "AVAILABLE SUBSCRIPTIONS (${available.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)
                        )
                    }
                    if (available.isEmpty()) {
                        item {
                            Text(
                                text = "All subscribed sources are already in ${activeManagedBranch.handle}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    } else {
                        items(available, key = { "avail_${it.id}" }) { sub ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sub.displayTitle, style = MaterialTheme.typography.titleSmall)
                                    val existingHandles = sub.branches.joinToString(" · ") { it.handle }
                                        .ifBlank { "Unbranched" }
                                    Text(
                                        text = existingHandles,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .clickable {
                                            onAddSourceToBranch(sub.id, activeManagedBranch.id)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("add_source_${sub.id}_to_${activeManagedBranch.slug}")
                                ) {
                                    Text(
                                        text = "+ Add",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        BranchInputDialog(
            title = "Create //branch",
            confirmLabel = "Create",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                onCreateBranch(name)
                showCreateDialog = false
            }
        )
    }

    renamingBranch?.let { branch ->
        BranchInputDialog(
            title = "Rename ${branch.handle}",
            initialValue = branch.name,
            confirmLabel = "Save",
            onDismiss = { renamingBranch = null },
            onConfirm = { newName ->
                onRenameBranch(branch.id, newName)
                renamingBranch = null
            }
        )
    }

    deletingBranch?.let { branch ->
        AlertDialog(
            onDismissRequest = { deletingBranch = null },
            title = { Text("Delete ${branch.handle}?") },
            text = {
                Text("This deletes ${branch.handle} and its branch assignments. Subscribed sources and saved articles remain subscribed globally.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteBranch(branch.id)
                        deletingBranch = null
                    },
                    modifier = Modifier.testTag("confirm_delete_branch")
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingBranch = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    assigningSubscription?.let { sub ->
        AssignBranchesDialog(
            title = "Assign ${sub.displayTitle}",
            branches = branches,
            initialSelectedIds = sub.branches.map { it.id },
            onDismiss = { assigningSubscription = null },
            onConfirm = { ids ->
                onSetSubscriptionBranches(sub.id, ids)
                assigningSubscription = null
            },
            onCreateBranch = onCreateBranch
        )
    }
}
