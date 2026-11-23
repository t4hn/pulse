package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.model.ArticleItem
import com.example.model.FeedDensity
import com.example.model.UserPreferences

@Composable
fun ArticleRow(
    article: ArticleItem,
    preferences: UserPreferences,
    onArticleClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleRead: () -> Unit,
    modifier: Modifier = Modifier,
    showSourcePrefix: Boolean = true
) {
    val verticalPadding = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> 7.dp
        FeedDensity.COMFORTABLE -> 11.dp
        FeedDensity.EXPANDED -> 14.dp
    }
    val horizontalPadding = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> 12.dp
        FeedDensity.COMFORTABLE -> 14.dp
        FeedDensity.EXPANDED -> 16.dp
    }
    val titleStyle = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp)
        FeedDensity.COMFORTABLE -> MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp)
        FeedDensity.EXPANDED -> MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 21.sp)
    }
    val excerptMaxLines = when (preferences.feedDensity) {
        FeedDensity.COMPACT -> 1
        FeedDensity.COMFORTABLE -> 2
        FeedDensity.EXPANDED -> 3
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

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = horizontalPadding - 3.dp,
                        end = horizontalPadding,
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
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }

                // Metadata header line
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                        if (!article.primaryCategoryName.isNullOrBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(article.primaryCategoryName)
                        }
                        if (preferences.showTimestamps) {
                            if (isNotEmpty()) append(" · ")
                            append(relativeTime)
                        }
                        if (article.engagementScore != null && article.engagementScore > 0) {
                            append(" · ${article.engagementScore}c")
                        }
                    }

                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (article.isRead) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = article.title,
                            style = titleStyle,
                            fontWeight = titleWeight,
                            color = titleColor,
                            maxLines = if (preferences.feedDensity == FeedDensity.COMPACT) 2 else 3,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (preferences.showDescriptions && !article.excerpt.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = article.excerpt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                    alpha = if (article.isRead) 0.68f else 0.9f
                                ),
                                maxLines = excerptMaxLines,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (preferences.feedDensity != FeedDensity.EXPANDED &&
                        preferences.showThumbnails &&
                        !article.thumbnailUrl.isNullOrBlank()
                    ) {
                        Spacer(modifier = Modifier.width(10.dp))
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

                // Compact inline utility strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!article.author.isNullOrBlank() && preferences.feedDensity != FeedDensity.COMPACT) {
                        Text(
                            text = article.author,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    IconButton(
                        onClick = onToggleRead,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("toggle_read_${article.id}")
                    ) {
                        Icon(
                            imageVector = if (article.isRead) {
                                Icons.Filled.CheckCircle
                            } else {
                                Icons.Outlined.RadioButtonUnchecked
                            },
                            contentDescription = if (article.isRead) "Mark as unread" else "Mark as read",
                            tint = if (article.isRead) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = onToggleBookmark,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("toggle_bookmark_${article.id}")
                    ) {
                        Icon(
                            imageVector = if (article.isBookmarked) {
                                Icons.Filled.Bookmark
                            } else {
                                Icons.Outlined.BookmarkBorder
                            },
                            contentDescription = if (article.isBookmarked) "Remove bookmark" else "Bookmark article",
                            tint = if (article.isBookmarked) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}
