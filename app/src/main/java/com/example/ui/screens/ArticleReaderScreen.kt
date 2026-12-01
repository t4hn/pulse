package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.ArticleItem
import com.example.ui.components.ArticleBodyRenderer
import com.example.ui.components.HtmlArticleFormatter
import com.example.ui.components.TimeFormatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleReaderScreen(
    article: ArticleItem?,
    onBack: () -> Unit,
    onToggleBookmark: (String) -> Unit,
    onToggleRead: (String, Boolean) -> Unit,
    onOpenOriginal: (String) -> Unit,
    onShareLink: (String, String) -> Unit,
    onOpenSubscription: (Long) -> Unit,
    onOpenBranch: (String) -> Unit = {},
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
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("reader_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Navigate back")
                        }
                    },
                    title = {
                        Text(
                            text = article?.sourceName ?: "Article",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (article != null) {
                            IconButton(
                                onClick = { onToggleRead(article.id, !article.isRead) },
                                modifier = Modifier.testTag("reader_toggle_read")
                            ) {
                                Icon(
                                    imageVector = if (article.isRead) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = if (article.isRead) "Mark as unread" else "Mark as read",
                                    tint = if (article.isRead) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { onToggleBookmark(article.id) },
                                modifier = Modifier.testTag("reader_toggle_bookmark")
                            ) {
                                Icon(
                                    imageVector = if (article.isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = if (article.isBookmarked) "Remove bookmark" else "Bookmark article",
                                    tint = if (article.isBookmarked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onShareLink(article.title, article.url) },
                                modifier = Modifier.testTag("reader_share_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = "Share link")
                            }
                            IconButton(
                                onClick = { onOpenOriginal(article.url) },
                                modifier = Modifier.testTag("reader_open_browser")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open original article")
                            }
                        }
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
            }
        }
    ) { innerPadding ->
        if (article == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else {
            val formattedDate = remember(article.publishedAt) {
                TimeFormatters.formatFullDateTime(article.publishedAt)
            }
            val parsedPlainLength = remember(article.contentHtml) {
                HtmlArticleFormatter.parseToBlocks(article.contentHtml).sumOf {
                    when (it) {
                        is com.example.ui.components.ReaderBlock.Heading -> it.text.length
                        is com.example.ui.components.ReaderBlock.Paragraph -> it.text.length
                        is com.example.ui.components.ReaderBlock.Quote -> it.text.length
                        is com.example.ui.components.ReaderBlock.Bullet -> it.text.length
                    }
                }
            }
            val likelyPreviewOnly = parsedPlainLength < 450

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .testTag("reader_scroll_container")
                ) {
                    // Source & //branch strip
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = article.sourceName.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(enabled = article.subscriptionId > 0L) {
                                    onOpenSubscription(article.subscriptionId)
                                }
                                .padding(vertical = 2.dp)
                        )
                        val handles = article.branchHandles.ifEmpty {
                            listOfNotNull(article.primaryBranchHandle)
                        }
                        handles.forEach { handle ->
                            Text(
                                text = handle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                                    .clickable { onOpenBranch(handle) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    val otherSources = article.sources.filter { it.subscriptionId != article.subscriptionId }
                    if (otherSources.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reader_additional_sources"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Also in:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            otherSources.forEachIndexed { index, src ->
                                Text(
                                    text = if (index < otherSources.lastIndex) "${src.title}," else src.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(3.dp))
                                        .clickable { onOpenSubscription(src.subscriptionId) }
                                        .padding(vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = article.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    val metaLine = buildString {
                        append(formattedDate)
                        if (article.publishedAt == null && article.fetchedAt > 0L) {
                            append(" · Retrieved ${TimeFormatters.formatRelativeCompact(article.fetchedAt)}")
                        }
                        if (!article.author.isNullOrBlank()) {
                            append(" · By ${article.author}")
                        }
                    }
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!article.thumbnailUrl.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        AsyncImage(
                            model = article.thumbnailUrl,
                            contentDescription = "Article header image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(16.dp))

                    if (!article.contentHtml.isNullOrBlank() || !article.excerpt.isNullOrBlank()) {
                        ArticleBodyRenderer(
                            contentHtml = article.contentHtml,
                            fallbackExcerpt = article.excerpt,
                            onLinkClick = onOpenOriginal
                        )
                    } else {
                        Text(
                            text = "No article excerpt was included in this feed item.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    if (likelyPreviewOnly) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(14.dp)
                        ) {
                            Text(
                                text = "Feed Preview",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "This publication shares a summary in its RSS/Atom feed. Open the original link to view the full story.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { onOpenOriginal(article.url) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("open_original_article_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Open original article")
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onOpenOriginal(article.url) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_original_article_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("View on original website")
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}
