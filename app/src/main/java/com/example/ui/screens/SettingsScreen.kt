package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CategoryInfo
import com.example.model.CustomFeedInfo
import com.example.model.FeedDensity
import com.example.model.FeedSortOrder
import com.example.model.LandingDestination
import com.example.model.SubscriptionInfo
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.ui.components.CreateCustomFeedDialog
import com.example.ui.components.TextInputDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    categories: List<CategoryInfo>,
    subscriptions: List<SubscriptionInfo>,
    customFeeds: List<CustomFeedInfo>,
    isSyncing: Boolean,
    onSetFeedDensity: (FeedDensity) -> Unit,
    onSetDefaultSort: (FeedSortOrder) -> Unit,
    onSetShowThumbnails: (Boolean) -> Unit,
    onSetShowDescriptions: (Boolean) -> Unit,
    onSetShowTimestamps: (Boolean) -> Unit,
    onSetAutoMarkReadOnOpen: (Boolean) -> Unit,
    onSetAutoMarkReadOnScroll: (Boolean) -> Unit,
    onSetDefaultLanding: (LandingDestination) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetBackgroundRefreshHours: (Int) -> Unit,
    onSyncNow: () -> Unit,
    onCreateCategory: (String) -> Unit,
    onRenameCategory: (Long, String) -> Unit,
    onDeleteCategory: (Long) -> Unit,
    onCreateCustomFeed: (String, List<Long>, List<Long>, Boolean) -> Unit,
    onDeleteCustomFeed: (Long) -> Unit,
    onOpenSubscriptionDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDensityPicker by remember { mutableStateOf(false) }
    var showSortPicker by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var showLandingPicker by remember { mutableStateOf(false) }
    var showRefreshIntervalPicker by remember { mutableStateOf(false) }
    var showCreateCategory by remember { mutableStateOf(false) }
    var renamingCategory by remember { mutableStateOf<CategoryInfo?>(null) }
    var deletingCategory by remember { mutableStateOf<CategoryInfo?>(null) }
    var showCreateCustomFeed by remember { mutableStateOf(false) }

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
                            Text("Settings", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${subscriptions.size} feeds · ${categories.size} categories",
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
                .padding(innerPadding)
                .testTag("settings_list"),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item { SectionHeader("APPEARANCE & DENSITY") }

            item {
                SettingValueRow(
                    title = "Theme",
                    value = preferences.themeMode.label,
                    onClick = { showThemePicker = true },
                    testTag = "setting_theme"
                )
                SettingValueRow(
                    title = "Default feed density",
                    value = preferences.feedDensity.label,
                    onClick = { showDensityPicker = true },
                    testTag = "setting_density"
                )
                SettingToggleRow(
                    title = "Show thumbnails",
                    subtitle = "Display article preview images in the feed list",
                    checked = preferences.showThumbnails,
                    onCheckedChange = onSetShowThumbnails
                )
                SettingToggleRow(
                    title = "Show article descriptions",
                    subtitle = "Display summary excerpts beneath headlines",
                    checked = preferences.showDescriptions,
                    onCheckedChange = onSetShowDescriptions
                )
                SettingToggleRow(
                    title = "Display timestamps",
                    subtitle = "Show publication age on each feed entry",
                    checked = preferences.showTimestamps,
                    onCheckedChange = onSetShowTimestamps
                )
            }

            item { SectionHeader("READING & SORTING") }

            item {
                SettingValueRow(
                    title = "Default feed sorting",
                    value = preferences.defaultSortOrder.label,
                    onClick = { showSortPicker = true },
                    testTag = "setting_sort"
                )
                SettingValueRow(
                    title = "Default landing page",
                    value = preferences.defaultLandingDestination.label,
                    onClick = { showLandingPicker = true },
                    testTag = "setting_landing"
                )
                SettingToggleRow(
                    title = "Mark as read when opened",
                    subtitle = "Automatically clear unread status on tap",
                    checked = preferences.autoMarkReadOnOpen,
                    onCheckedChange = onSetAutoMarkReadOnOpen
                )
                SettingToggleRow(
                    title = "Mark as read when scrolled past",
                    subtitle = "Mark items read after scrolling them off-screen",
                    checked = preferences.autoMarkReadOnScroll,
                    onCheckedChange = onSetAutoMarkReadOnScroll
                )
            }

            item { SectionHeader("SYNC & COLLECTION") }

            item {
                val intervalLabel = when (preferences.backgroundRefreshHours) {
                    0 -> "Manual only"
                    1 -> "Every 1 hour"
                    else -> "Every ${preferences.backgroundRefreshHours} hours"
                }
                SettingValueRow(
                    title = "Background RSS refresh",
                    value = intervalLabel,
                    onClick = { showRefreshIntervalPicker = true }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(enabled = !isSyncing, onClick = onSyncNow)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = if (isSyncing) "Syncing feeds…" else "Refresh all active feeds now",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Uses conditional HTTP headers (ETag/Last-Modified) to save bandwidth",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "Refresh now",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }

            item {
                SectionHeaderWithAction(
                    title = "CATEGORIES (${categories.size})",
                    actionLabel = "New",
                    onAction = { showCreateCategory = true },
                    testTag = "add_category_button"
                )
            }

            items(categories, key = { "cat_${it.id}" }) { cat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(cat.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${cat.subscriptionCount} source(s) · ${cat.unreadCount} unread",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { renamingCategory = cat }) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Rename ${cat.name}",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = { deletingCategory = cat }) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = "Delete ${cat.name}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }

            item {
                SectionHeaderWithAction(
                    title = "CUSTOM FEEDS (${customFeeds.size})",
                    actionLabel = "New",
                    onAction = { showCreateCustomFeed = true },
                    testTag = "settings_add_custom_feed"
                )
            }

            if (customFeeds.isEmpty()) {
                item {
                    Text(
                        text = "No custom feeds created yet. Combine multiple categories or sources into one stream.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            } else {
                items(customFeeds, key = { "cf_${it.id}" }) { cf ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cf.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${cf.categoryIds.size} categories · ${cf.subscriptionIds.size} feeds" +
                                    if (cf.unreadOnly) " · Unread only" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteCustomFeed(cf.id) }) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "Delete ${cf.name}",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            item { SectionHeader("SUBSCRIPTIONS (${subscriptions.size})") }

            items(subscriptions, key = { "sub_${it.id}" }) { sub ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable { onOpenSubscriptionDetail(sub.id) }
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                        .testTag("settings_sub_${sub.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = sub.displayTitle,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (sub.isPaused) {
                                Icon(
                                    Icons.Filled.PauseCircleOutline,
                                    contentDescription = "Paused",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .size(15.dp)
                                )
                            }
                            if (!sub.lastError.isNullOrBlank()) {
                                Icon(
                                    Icons.Filled.ErrorOutline,
                                    contentDescription = "Sync error",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .size(15.dp)
                                )
                            }
                        }
                        Text(
                            text = sub.feedUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${sub.unreadCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }

    if (showThemePicker) {
        EnumChoiceDialog(
            title = "Theme",
            options = ThemeMode.entries,
            selected = preferences.themeMode,
            labelOf = { it.label },
            onSelect = {
                onSetThemeMode(it)
                showThemePicker = false
            },
            onDismiss = { showThemePicker = false }
        )
    }

    if (showDensityPicker) {
        EnumChoiceDialog(
            title = "Feed Density",
            options = FeedDensity.entries,
            selected = preferences.feedDensity,
            labelOf = { "${it.label} — ${it.description}" },
            onSelect = {
                onSetFeedDensity(it)
                showDensityPicker = false
            },
            onDismiss = { showDensityPicker = false }
        )
    }

    if (showSortPicker) {
        EnumChoiceDialog(
            title = "Default Feed Sorting",
            options = FeedSortOrder.entries,
            selected = preferences.defaultSortOrder,
            labelOf = { it.label },
            onSelect = {
                onSetDefaultSort(it)
                showSortPicker = false
            },
            onDismiss = { showSortPicker = false }
        )
    }

    if (showLandingPicker) {
        EnumChoiceDialog(
            title = "Default Landing Page",
            options = LandingDestination.entries,
            selected = preferences.defaultLandingDestination,
            labelOf = { it.label },
            onSelect = {
                onSetDefaultLanding(it)
                showLandingPicker = false
            },
            onDismiss = { showLandingPicker = false }
        )
    }

    if (showRefreshIntervalPicker) {
        EnumChoiceDialog(
            title = "Background Refresh Interval",
            options = listOf(0, 1, 4, 12),
            selected = preferences.backgroundRefreshHours,
            labelOf = {
                when (it) {
                    0 -> "Manual only"
                    1 -> "Every 1 hour"
                    else -> "Every $it hours"
                }
            },
            onSelect = {
                onSetBackgroundRefreshHours(it)
                showRefreshIntervalPicker = false
            },
            onDismiss = { showRefreshIntervalPicker = false }
        )
    }

    if (showCreateCategory) {
        TextInputDialog(
            title = "Create Category",
            label = "Category name",
            confirmLabel = "Create",
            onDismiss = { showCreateCategory = false },
            onConfirm = { name ->
                onCreateCategory(name)
                showCreateCategory = false
            }
        )
    }

    renamingCategory?.let { cat ->
        TextInputDialog(
            title = "Rename Category",
            label = "Category name",
            initialValue = cat.name,
            onDismiss = { renamingCategory = null },
            onConfirm = { newName ->
                onRenameCategory(cat.id, newName)
                renamingCategory = null
            }
        )
    }

    deletingCategory?.let { cat ->
        AlertDialog(
            onDismissRequest = { deletingCategory = null },
            title = { Text("Delete \"${cat.name}\"?") },
            text = { Text("Subscriptions in this category will remain subscribed.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteCategory(cat.id)
                    deletingCategory = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingCategory = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCreateCustomFeed) {
        CreateCustomFeedDialog(
            categories = categories,
            subscriptions = subscriptions,
            onDismiss = { showCreateCustomFeed = false },
            onCreate = { name, catIds, subIds, unreadOnly ->
                onCreateCustomFeed(name, catIds, subIds, unreadOnly)
                showCreateCustomFeed = false
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun SectionHeaderWithAction(
    title: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        TextButton(onClick = onAction, modifier = Modifier.testTag(testTag)) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(" $actionLabel")
        }
    }
}

@Composable
private fun SettingValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    testTag: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun <T> EnumChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = option == selected, onClick = { onSelect(option) })
                        Text(
                            text = labelOf(option),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
