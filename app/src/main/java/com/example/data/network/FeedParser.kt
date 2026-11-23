package com.example.data.network

import android.util.Xml
import androidx.core.text.HtmlCompat
import com.example.model.ParsedArticle
import com.example.model.ParsedFeed
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URI
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object FeedParser {

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss zzz",
        "dd MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss Z",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd"
    )

    fun parse(xmlRaw: String, feedUrl: String): ParsedFeed {
        val cleanedXml = xmlRaw
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .let { str ->
                val idx = str.indexOf('<')
                if (idx > 0) str.substring(idx) else str
            }

        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(StringReader(cleanedXml))
        }

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                return when (parser.name.lowercase(Locale.US)) {
                    "rss" -> parseRss(parser, feedUrl)
                    "feed" -> parseAtom(parser, feedUrl)
                    "rdf" -> parseRdf(parser, feedUrl)
                    else -> throw IllegalArgumentException("Unsupported feed root tag: <${parser.name}>")
                }
            }
            eventType = parser.next()
        }
        throw IllegalArgumentException("Empty XML document")
    }

    private fun parseRss(parser: XmlPullParser, feedUrl: String): ParsedFeed {
        var feedTitle = ""
        var feedDescription: String? = null
        var feedSiteUrl: String? = null
        val articles = mutableListOf<ParsedArticle>()

        var inChannel = false
        var inItem = false
        var inImage = false

        var itemTitle = ""
        var itemLink = ""
        var itemGuid: String? = null
        var itemDescription: String? = null
        var itemContentEncoded: String? = null
        var itemAuthor: String? = null
        var itemPubDate: Long? = null
        var itemThumb: String? = null
        var itemCommentsCount: Int? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.US)
                    val prefix = parser.prefix?.lowercase(Locale.US) ?: ""
                    when {
                        tag == "channel" -> inChannel = true
                        tag == "image" && inChannel && !inItem -> inImage = true
                        tag == "item" -> {
                            inItem = true
                            itemTitle = ""
                            itemLink = ""
                            itemGuid = null
                            itemDescription = null
                            itemContentEncoded = null
                            itemAuthor = null
                            itemPubDate = null
                            itemThumb = null
                            itemCommentsCount = null
                        }
                        inItem -> {
                            when {
                                tag == "title" -> itemTitle = readText(parser)
                                tag == "link" -> itemLink = readText(parser)
                                tag == "guid" -> itemGuid = readText(parser)
                                tag == "description" -> itemDescription = readText(parser)
                                tag == "encoded" || (prefix == "content" && tag == "encoded") ->
                                    itemContentEncoded = readText(parser)
                                tag == "author" || tag == "creator" ->
                                    if (itemAuthor.isNullOrBlank()) itemAuthor = readText(parser)
                                tag == "pubdate" || tag == "date" ->
                                    itemPubDate = parseDate(readText(parser))
                                tag == "thumbnail" -> {
                                    val url = parser.getAttributeValue(null, "url")
                                    if (!url.isNullOrBlank() && itemThumb == null) {
                                        itemThumb = resolveUrl(feedUrl, url)
                                    }
                                    skipTag(parser)
                                }
                                tag == "content" && prefix == "media" -> {
                                    val url = parser.getAttributeValue(null, "url")
                                    val medium = parser.getAttributeValue(null, "medium")
                                    val type = parser.getAttributeValue(null, "type")
                                    if (!url.isNullOrBlank() && itemThumb == null &&
                                        (medium == null || medium == "image" || type?.startsWith("image/") == true)
                                    ) {
                                        itemThumb = resolveUrl(feedUrl, url)
                                    }
                                    skipTag(parser)
                                }
                                tag == "enclosure" -> {
                                    val type = parser.getAttributeValue(null, "type") ?: ""
                                    val url = parser.getAttributeValue(null, "url")
                                    if (!url.isNullOrBlank() && type.startsWith("image/") && itemThumb == null) {
                                        itemThumb = resolveUrl(feedUrl, url)
                                    }
                                    skipTag(parser)
                                }
                                prefix == "slash" && tag == "comments" -> {
                                    itemCommentsCount = readText(parser).toIntOrNull()
                                }
                            }
                        }
                        inChannel && !inImage -> {
                            when (tag) {
                                "title" -> if (feedTitle.isBlank()) feedTitle = readText(parser)
                                "description" -> if (feedDescription.isNullOrBlank()) feedDescription = readText(parser)
                                "link" -> if (feedSiteUrl.isNullOrBlank()) feedSiteUrl = readText(parser)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.lowercase(Locale.US)) {
                        "image" -> inImage = false
                        "item" -> {
                            inItem = false
                            buildParsedArticle(
                                feedUrl = feedUrl,
                                title = itemTitle,
                                link = itemLink,
                                guid = itemGuid,
                                summary = itemDescription,
                                content = itemContentEncoded,
                                author = itemAuthor,
                                thumb = itemThumb,
                                publishedAt = itemPubDate,
                                updatedAt = itemPubDate,
                                engagementScore = itemCommentsCount
                            )?.let { articles.add(it) }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return ParsedFeed(
            title = cleanPlainText(feedTitle).ifBlank { hostFromUrl(feedUrl) },
            siteUrl = feedSiteUrl?.let { resolveUrl(feedUrl, it) },
            description = feedDescription?.let { cleanPlainText(it) }?.takeIf { it.isNotBlank() },
            feedUrl = feedUrl,
            articles = articles
        )
    }

    private fun parseAtom(parser: XmlPullParser, feedUrl: String): ParsedFeed {
        var feedTitle = ""
        var feedSubtitle: String? = null
        var feedSiteUrl: String? = null
        val articles = mutableListOf<ParsedArticle>()

        var inEntry = false
        var inAuthor = false

        var entryTitle = ""
        var entryLink = ""
        var entryId: String? = null
        var entrySummary: String? = null
        var entryContent: String? = null
        var entryAuthor: String? = null
        var entryPublished: Long? = null
        var entryUpdated: Long? = null
        var entryThumb: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.US)
                    val prefix = parser.prefix?.lowercase(Locale.US) ?: ""
                    when {
                        tag == "entry" -> {
                            inEntry = true
                            entryTitle = ""
                            entryLink = ""
                            entryId = null
                            entrySummary = null
                            entryContent = null
                            entryAuthor = null
                            entryPublished = null
                            entryUpdated = null
                            entryThumb = null
                        }
                        inEntry -> {
                            when {
                                tag == "title" -> entryTitle = readText(parser)
                                tag == "id" -> entryId = readText(parser)
                                tag == "summary" -> entrySummary = readText(parser)
                                tag == "content" && prefix != "media" -> entryContent = readText(parser)
                                tag == "published" -> entryPublished = parseDate(readText(parser))
                                tag == "updated" -> entryUpdated = parseDate(readText(parser))
                                tag == "author" -> inAuthor = true
                                tag == "name" && inAuthor -> if (entryAuthor.isNullOrBlank()) entryAuthor = readText(parser)
                                tag == "link" -> {
                                    val rel = parser.getAttributeValue(null, "rel")
                                    val href = parser.getAttributeValue(null, "href")
                                    val type = parser.getAttributeValue(null, "type")
                                    if (!href.isNullOrBlank()) {
                                        if (rel == "enclosure" && type?.startsWith("image/") == true && entryThumb == null) {
                                            entryThumb = resolveUrl(feedUrl, href)
                                        } else if (rel == null || rel == "alternate" || entryLink.isBlank()) {
                                            if (rel != "self" && rel != "enclosure") {
                                                entryLink = resolveUrl(feedUrl, href)
                                            }
                                        }
                                    }
                                    skipTag(parser)
                                }
                                tag == "thumbnail" || (prefix == "media" && tag == "content") -> {
                                    val url = parser.getAttributeValue(null, "url")
                                    if (!url.isNullOrBlank() && entryThumb == null) {
                                        entryThumb = resolveUrl(feedUrl, url)
                                    }
                                    skipTag(parser)
                                }
                            }
                        }
                        !inEntry -> {
                            when (tag) {
                                "title" -> if (feedTitle.isBlank()) feedTitle = readText(parser)
                                "subtitle" -> if (feedSubtitle.isNullOrBlank()) feedSubtitle = readText(parser)
                                "link" -> {
                                    val rel = parser.getAttributeValue(null, "rel")
                                    val href = parser.getAttributeValue(null, "href")
                                    if (!href.isNullOrBlank() && (rel == "alternate" || rel == null) && feedSiteUrl == null) {
                                        feedSiteUrl = resolveUrl(feedUrl, href)
                                    }
                                    skipTag(parser)
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.lowercase(Locale.US)) {
                        "author" -> inAuthor = false
                        "entry" -> {
                            inEntry = false
                            val pub = entryPublished ?: entryUpdated
                            val upd = entryUpdated ?: entryPublished
                            buildParsedArticle(
                                feedUrl = feedUrl,
                                title = entryTitle,
                                link = entryLink.ifBlank { entryId ?: "" },
                                guid = entryId,
                                summary = entrySummary,
                                content = entryContent,
                                author = entryAuthor,
                                thumb = entryThumb,
                                publishedAt = pub,
                                updatedAt = upd,
                                engagementScore = null
                            )?.let { articles.add(it) }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return ParsedFeed(
            title = cleanPlainText(feedTitle).ifBlank { hostFromUrl(feedUrl) },
            siteUrl = feedSiteUrl,
            description = feedSubtitle?.let { cleanPlainText(it) }?.takeIf { it.isNotBlank() },
            feedUrl = feedUrl,
            articles = articles
        )
    }

    private fun parseRdf(parser: XmlPullParser, feedUrl: String): ParsedFeed {
        return parseRss(parser, feedUrl)
    }

    private fun buildParsedArticle(
        feedUrl: String,
        title: String,
        link: String,
        guid: String?,
        summary: String?,
        content: String?,
        author: String?,
        thumb: String?,
        publishedAt: Long?,
        updatedAt: Long?,
        engagementScore: Int?
    ): ParsedArticle? {
        val cleanedTitle = cleanPlainText(title)
        val resolvedLink = resolveUrl(feedUrl, link.ifBlank { guid ?: "" })
        if (cleanedTitle.isBlank() || resolvedLink.isBlank()) return null

        val rawBestHtml = content?.takeIf { it.isNotBlank() } ?: summary?.takeIf { it.isNotBlank() }
        val resolvedThumb = thumb ?: extractFirstImageUrl(rawBestHtml, feedUrl)

        val excerptSource = summary?.takeIf { it.isNotBlank() } ?: content
        val excerpt = excerptSource?.let { cleanPlainText(it) }
            ?.takeIf { it.isNotBlank() && it != cleanedTitle }
            ?.let { if (it.length > 260) it.take(257).trimEnd() + "…" else it }

        val now = System.currentTimeMillis()
        val pubMillis = publishedAt ?: updatedAt ?: now
        val updMillis = updatedAt ?: pubMillis

        return ParsedArticle(
            guid = guid?.trim(),
            title = cleanedTitle,
            url = resolvedLink,
            excerpt = excerpt,
            contentHtml = rawBestHtml,
            author = author?.let { cleanPlainText(it) }?.takeIf { it.isNotBlank() },
            thumbnailUrl = resolvedThumb,
            publishedAt = pubMillis,
            updatedAt = updMillis,
            engagementScore = engagementScore
        )
    }

    private fun readText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text ?: "")
                XmlPullParser.START_TAG -> {
                    sb.append("<").append(parser.name)
                    for (i in 0 until parser.attributeCount) {
                        sb.append(" ")
                            .append(parser.getAttributeName(i))
                            .append("=\"")
                            .append(parser.getAttributeValue(i))
                            .append("\"")
                    }
                    sb.append(">")
                    depth++
                }
                XmlPullParser.END_TAG -> {
                    depth--
                    if (depth > 0) {
                        sb.append("</").append(parser.name).append(">")
                    }
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString().trim()
    }

    private fun skipTag(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) return
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
    }

    fun cleanPlainText(raw: String): String {
        if (raw.isBlank()) return ""
        val decoded = HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
        return decoded
            .replace('\u00A0', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private val imgRegex = Regex("<img[^>]+src\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    private fun extractFirstImageUrl(html: String?, baseUrl: String): String? {
        if (html.isNullOrBlank()) return null
        val match = imgRegex.find(html) ?: return null
        val src = match.groupValues.getOrNull(1)?.trim() ?: return null
        if (src.startsWith("data:") || src.contains("pixel", ignoreCase = true) || src.contains("1x1")) {
            return null
        }
        return resolveUrl(baseUrl, src)
    }

    fun parseDate(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        for (pattern in dateFormats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = true
                    if (!pattern.contains("Z") && !pattern.contains("X") && !pattern.contains("z")) {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                }
                val parsed = sdf.parse(trimmed)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    fun resolveUrl(baseUrl: String, candidate: String): String {
        val trimmed = candidate.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (trimmed.startsWith("//")) return "https:$trimmed"
        return try {
            URI(baseUrl).resolve(trimmed).toString()
        } catch (_: Exception) {
            trimmed
        }
    }

    fun canonicalizeUrl(url: String): String {
        return try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase(Locale.US) ?: "https"
            val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: ""
            val path = uri.path?.trimEnd('/') ?: ""
            val cleanQuery = uri.query
                ?.split("&")
                ?.filter { param ->
                    val key = param.substringBefore("=").lowercase(Locale.US)
                    !key.startsWith("utm_") && key != "fbclid" && key != "gclid" && key != "ref"
                }
                ?.sorted()
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            if (cleanQuery != null) "$scheme://$host$path?$cleanQuery" else "$scheme://$host$path"
        } catch (_: Exception) {
            url.trim().lowercase(Locale.US)
        }
    }

    fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hostFromUrl(url: String): String {
        return try {
            URI(url).host?.removePrefix("www.") ?: url
        } catch (_: Exception) {
            url
        }
    }
}
