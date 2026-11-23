package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.text.HtmlCompat

sealed interface ReaderBlock {
    data class Heading(val text: String) : ReaderBlock
    data class Paragraph(val text: String) : ReaderBlock
    data class Quote(val text: String) : ReaderBlock
    data class Bullet(val text: String) : ReaderBlock
}

object HtmlArticleFormatter {

    fun parseToBlocks(rawHtml: String?): List<ReaderBlock> {
        if (rawHtml.isNullOrBlank()) return emptyList()

        // Normalize structural block tags into markers before stripping HTML
        val normalized = rawHtml
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<h[1-3][^>]*>", RegexOption.IGNORE_CASE), "\n[[H]]")
            .replace(Regex("</h[1-3]>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<blockquote[^>]*>", RegexOption.IGNORE_CASE), "\n[[Q]]")
            .replace(Regex("</blockquote>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<li[^>]*>", RegexOption.IGNORE_CASE), "\n[[LI]]")
            .replace(Regex("</li>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<(p|div|br|tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div)>", RegexOption.IGNORE_CASE), "\n")

        val plain = HtmlCompat.fromHtml(normalized, HtmlCompat.FROM_HTML_MODE_COMPACT)
            .toString()
            .replace('\u00A0', ' ')

        val blocks = mutableListOf<ReaderBlock>()
        for (line in plain.split('\n')) {
            val trimmed = line.replace(Regex("\\s+"), " ").trim()
            if (trimmed.isBlank()) continue
            when {
                trimmed.startsWith("[[H]]") -> {
                    val text = trimmed.removePrefix("[[H]]").trim()
                    if (text.isNotBlank()) blocks.add(ReaderBlock.Heading(text))
                }
                trimmed.startsWith("[[Q]]") -> {
                    val text = trimmed.removePrefix("[[Q]]").trim()
                    if (text.isNotBlank()) blocks.add(ReaderBlock.Quote(text))
                }
                trimmed.startsWith("[[LI]]") -> {
                    val text = trimmed.removePrefix("[[LI]]").trim()
                    if (text.isNotBlank()) blocks.add(ReaderBlock.Bullet(text))
                }
                else -> blocks.add(ReaderBlock.Paragraph(trimmed))
            }
        }
        return blocks
    }

    private val urlRegex = Regex("https?://[^\\s\\)\\]>\"']+")

    fun linkify(text: String, linkColor: androidx.compose.ui.graphics.Color): AnnotatedString {
        return buildAnnotatedString {
            append(text)
            urlRegex.findAll(text).forEach { match ->
                addStyle(
                    style = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    ),
                    start = match.range.first,
                    end = match.range.last + 1
                )
                addStringAnnotation(
                    tag = "URL",
                    annotation = match.value,
                    start = match.range.first,
                    end = match.range.last + 1
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
fun ArticleBodyRenderer(
    contentHtml: String?,
    fallbackExcerpt: String?,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val blocks = remember(contentHtml, fallbackExcerpt) {
        val parsed = HtmlArticleFormatter.parseToBlocks(contentHtml)
        if (parsed.isNotEmpty()) parsed
        else if (!fallbackExcerpt.isNullOrBlank()) listOf(ReaderBlock.Paragraph(fallbackExcerpt))
        else emptyList()
    }

    val linkColor = MaterialTheme.colorScheme.primary
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 16.sp,
        lineHeight = 25.sp,
        color = MaterialTheme.colorScheme.onSurface
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is ReaderBlock.Heading -> {
                    Text(
                        text = block.text,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 24.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                is ReaderBlock.Quote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(vertical = 8.dp, horizontal = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .padding(end = 8.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Text(
                            text = block.text,
                            style = bodyStyle.copy(
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
                is ReaderBlock.Bullet -> {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "•",
                            style = bodyStyle,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = block.text,
                            style = bodyStyle,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is ReaderBlock.Paragraph -> {
                    val annotated = remember(block.text, linkColor) {
                        HtmlArticleFormatter.linkify(block.text, linkColor)
                    }
                    ClickableText(
                        text = annotated,
                        style = bodyStyle,
                        onClick = { offset ->
                            annotated.getStringAnnotations("URL", offset, offset)
                                .firstOrNull()?.let { onLinkClick(it.item) }
                        }
                    )
                }
            }
        }
    }
}
