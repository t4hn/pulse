package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.model.ArticleItem
import com.example.model.FeedDensity
import com.example.model.UserPreferences

private enum class ReadArrowChoice {
    UP,
    DOWN
}

@Composable
fun ArticleRow(
    article: ArticleItem,
    preferences: UserPreferences,
    onArticleClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleRead: () -> Unit,
    modifier: Modifier = Modifier,
    showSourcePrefix: Boolean = true,
    showBranchAttribution: Boolean = true
) {
    val verticalPadding = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> 6.dp
        FeedDensity.COMFORTABLE -> 8.dp
        FeedDensity.EXPANDED -> 10.dp
    }
    val endPadding = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> 4.dp
        FeedDensity.COMFORTABLE -> 6.dp
        FeedDensity.EXPANDED -> 8.dp
    }
    val titleStyle = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp)
        FeedDensity.COMFORTABLE -> MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp)
        FeedDensity.EXPANDED -> MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 21.sp)
    }
    val thumbSize = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> 48.dp
        FeedDensity.COMFORTABLE -> 64.dp
        FeedDensity.EXPANDED -> 82.dp
    }

    val relativeTime = remember(article.publishedAt) {
        TimeFormatters.formatRelativeCompact(article.publishedAt)
    }

    val titleColor = if (article.isRead) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val titleWeight = if (article.isRead) FontWeight.Normal else FontWeight.SemiBold

    val indicatorColor = if (article.isRead) Color.Transparent else MaterialTheme.colorScheme.primary

    var lastArrowChoice by rememberSaveable(article.id) { mutableStateOf<ReadArrowChoice?>(null) }
    LaunchedEffect(article.isRead) {
        if (!article.isRead) {
            lastArrowChoice = null
        }
    }
    val upSelected = article.isRead && lastArrowChoice != ReadArrowChoice.DOWN
    val downSelected = article.isRead && lastArrowChoice == ReadArrowChoice.DOWN

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onArticleClick)
            .testTag("article_row_${article.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            // Unread left bar (RiF-inspired instant status indicator)
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(indicatorColor)
            )

            // Far-left compact arrow controls for toggling read/acknowledged state
            ReadStateArrowControls(
                articleId = article.id,
                isRead = article.isRead,
                upSelected = upSelected,
                downSelected = downSelected,
                onArrowClick = { arrow ->
                    lastArrowChoice = if (article.isRead) null else arrow
                    onToggleRead()
                }
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = 4.dp,
                        end = endPadding,
                        top = verticalPadding,
                        bottom = verticalPadding
                    )
            ) {
                if (preferences.feedDensity == FeedDensity.EXPANDED &&
                    preferences.showThumbnails &&
                    !article.thumbnailUrl.isNullOrBlank()
                ) {
                    AsyncImage(
                        model = article.thumbnailUrl,
                        contentDescription = "Article preview image for ${article.title}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .padding(end = 6.dp, bottom = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }

                val extraSourceCount = (article.sources.size - 1).coerceAtLeast(0)
                val metaText = buildString {
                    if (showSourcePrefix) {
                        append(article.sourceName)
                        if (extraSourceCount > 0) {
                            append(" (+$extraSourceCount)")
                        }
                    } else if (extraSourceCount > 0) {
                        append("Also in +$extraSourceCount")
                    }
                    if (showBranchAttribution && !article.primaryBranchHandle.isNullOrBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(article.primaryBranchHandle)
                    }
                    if (preferences.showTimestamps) {
                        if (isNotEmpty()) append(" · ")
                        append(relativeTime)
                    }
                    if (article.engagementScore != null && article.engagementScore > 0) {
                        append(" · ${article.engagementScore}c")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (article.isRead) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        Text(
                            text = article.title,
                            style = titleStyle,
                            fontWeight = titleWeight,
                            color = titleColor
                        )

                        if (preferences.showDescriptions && !article.excerpt.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = article.excerpt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                    alpha = if (article.isRead) 0.68f else 0.9f
                                )
                            )
                        }
                    }

                    if (preferences.feedDensity != FeedDensity.EXPANDED &&
                        preferences.showThumbnails &&
                        !article.thumbnailUrl.isNullOrBlank()
                    ) {
                        Spacer(modifier = Modifier.width(8.dp))
                        AsyncImage(
                            model = article.thumbnailUrl,
                            contentDescription = "Thumbnail for ${article.title}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(thumbSize)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                    }
                }

                ArticleActionRow(
                    articleId = article.id,
                    author = article.author,
                    showAuthor = preferences.feedDensity != FeedDensity.COMPACT,
                    isBookmarked = article.isBookmarked,
                    onToggleBookmark = onToggleBookmark
                )
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun ArticleActionRow(
    articleId: String,
    author: String?,
    showAuthor: Boolean,
    isBookmarked: Boolean,
    onToggleBookmark: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .testTag("article_action_row_$articleId"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!author.isNullOrBlank() && showAuthor) {
            Text(
                text = author,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookmarkActionButton(
                articleId = articleId,
                isBookmarked = isBookmarked,
                onToggleBookmark = onToggleBookmark
            )
        }
    }
}

@Composable
private fun BookmarkActionButton(
    articleId: String,
    isBookmarked: Boolean,
    onToggleBookmark: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 32.dp)
            .clip(RoundedCornerShape(6.dp))
            .testTag("toggle_bookmark_$articleId")
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true),
                onClick = onToggleBookmark
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isBookmarked) {
                Icons.Filled.Bookmark
            } else {
                Icons.Outlined.BookmarkBorder
            },
            contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark article",
            tint = if (isBookmarked) {
                MaterialTheme.colorScheme.tertiary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            },
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ReadStateArrowControls(
    articleId: String,
    isRead: Boolean,
    upSelected: Boolean,
    downSelected: Boolean,
    onArrowClick: (ReadArrowChoice) -> Unit
) {
    val actionLabel = if (isRead) "Mark as unread" else "Mark as read"
    val inactiveTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Column(
        modifier = Modifier
            .width(42.dp)
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectTapGestures { /* Absorb stray taps around the arrows so row click does not fire */ }
            }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 27.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (upSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    } else {
                        Color.Transparent
                    }
                )
                .testTag("read_up_arrow_$articleId")
                .semantics { selected = upSelected }
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true),
                    onClick = { onArrowClick(ReadArrowChoice.UP) }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.ArrowUpward,
                contentDescription = actionLabel,
                tint = if (upSelected) MaterialTheme.colorScheme.primary else inactiveTint,
                modifier = Modifier.size(18.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 27.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (downSelected) {
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                    } else {
                        Color.Transparent
                    }
                )
                .testTag("read_down_arrow_$articleId")
                .semantics { selected = downSelected }
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true),
                    onClick = { onArrowClick(ReadArrowChoice.DOWN) }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.ArrowDownward,
                contentDescription = actionLabel,
                tint = if (downSelected) MaterialTheme.colorScheme.tertiary else inactiveTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
