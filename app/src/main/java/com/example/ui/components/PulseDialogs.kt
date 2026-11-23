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
import com.example.model.CategoryInfo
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
fun AssignCategoriesDialog(
    title: String,
    categories: List<CategoryInfo>,
    initialSelectedIds: List<Long>,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit
) {
    val selected = remember { mutableStateListOf<Long>().apply { addAll(initialSelectedIds) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                items(categories, key = { it.id }) { category ->
                    val checked = category.id in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selected.remove(category.id) else selected.add(category.id)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it) selected.add(category.id) else selected.remove(category.id)
                            }
                        )
                        Text(
                            text = category.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected.toList()) },
                modifier = Modifier.testTag("assign_categories_confirm")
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
}

@Composable
fun CreateCustomFeedDialog(
    categories: List<CategoryInfo>,
    subscriptions: List<SubscriptionInfo>,
    onDismiss: () -> Unit,
    onCreate: (name: String, categoryIds: List<Long>, subscriptionIds: List<Long>, unreadOnly: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var unreadOnly by remember { mutableStateOf(false) }
    val selectedCategories = remember { mutableStateListOf<Long>() }
    val selectedSubscriptions = remember { mutableStateListOf<Long>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Custom Feed", style = MaterialTheme.typography.titleLarge) },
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
                        label = { Text("Custom feed name") },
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
                        text = "Include Categories",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(categories, key = { "cat_${it.id}" }) { cat ->
                    val checked = cat.id in selectedCategories
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedCategories.remove(cat.id) else selectedCategories.add(cat.id)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it) selectedCategories.add(cat.id) else selectedCategories.remove(cat.id)
                            }
                        )
                        Text(cat.name, style = MaterialTheme.typography.bodyMedium)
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
                        selectedCategories.toList(),
                        selectedSubscriptions.toList(),
                        unreadOnly
                    )
                },
                enabled = name.isNotBlank() && (selectedCategories.isNotEmpty() || selectedSubscriptions.isNotEmpty()),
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
    categories: List<CategoryInfo>,
    isAlreadySubscribed: Boolean,
    isSubscribing: Boolean,
    onDismiss: () -> Unit,
    onSubscribe: (List<Long>) -> Unit
) {
    val defaultCatId = categories.firstOrNull { it.name == "General" }?.id ?: categories.firstOrNull()?.id
    val selectedCategoryIds = remember {
        mutableStateListOf<Long>().apply {
            if (defaultCatId != null) add(defaultCatId)
        }
    }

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
                    Text(
                        text = "Assign Categories",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                items(categories, key = { "preview_cat_${it.id}" }) { cat ->
                    val checked = cat.id in selectedCategoryIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedCategoryIds.remove(cat.id) else selectedCategoryIds.add(cat.id)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it) selectedCategoryIds.add(cat.id) else selectedCategoryIds.remove(cat.id)
                            }
                        )
                        Text(cat.name, style = MaterialTheme.typography.bodyMedium)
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
                onClick = { onSubscribe(selectedCategoryIds.toList()) },
                enabled = !isAlreadySubscribed && !isSubscribing,
                modifier = Modifier.testTag("preview_subscribe_button")
            ) {
                Text(
                    when {
                        isSubscribing -> "Adding…"
                        isAlreadySubscribed -> "Subscribed"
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
}
