package com.example.data.network

import android.util.Xml
import androidx.core.text.HtmlCompat
import com.example.model.ParsedArticle
import com.example.model.ParsedFeed
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URI
import java.security.MessageDigest
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object FeedParser {

    private val trackingParamExact = setOf(
        "fbclid",
        "gclid",
        "dclid",
        "gbraid",
        "wbraid",
        "msclkid",
        "mc_cid",
        "mc_eid",
        "igshid",
        "yclid",
        "mkt_tok",
        "vero_id",
        "_hsenc",
        "_hsmi",
        "oly_enc_id",
        "oly_anon_id",
        "rb_clickid",
        "s_cid",
        "ref",
        "ref_src",
        "ref_url",
        "guccounter",
        "guce_referrer",
        "guce_referrer_sig"
    )

    private val isoTimezoneFormats = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd HH:mm:ss.SSSZ",
        "yyyy-MM-dd HH:mm:ssZ"
    )

    private val isoNoTimezoneFormats = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss.SSS",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd"
    )

    private val rfcNumericZoneFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm Z",
        "EEE, d MMM yyyy HH:mm Z",
        "dd MMM yyyy HH:mm:ss Z",
        "d MMM yyyy HH:mm:ss Z"
    )

    private val rfcNamedZoneFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss zzz",
        "EEE, dd MMM yyyy HH:mm zzz",
        "EEE, d MMM yyyy HH:mm zzz",
        "dd MMM yyyy HH:mm:ss zzz",
        "d MMM yyyy HH:mm:ss zzz"
    )

    private val rfcNoZoneFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss",
        "EEE, d MMM yyyy HH:mm:ss",
        "dd MMM yyyy HH:mm:ss",
        "d MMM yyyy HH:mm:ss"
    )

    private val namedZoneOffsets = mapOf(
        "UTC" to "+0000",
        "UT" to "+0000",
        "GMT" to "+0000",
        "Z" to "+0000",
        "EST" to "-0500",
        "EDT" to "-0400",
        "CST" to "-0600",
        "CDT" to "-0500",
        "MST" to "-0700",
        "MDT" to "-0600",
        "PST" to "-0800",
        "PDT" to "-0700",
        "AEST" to "+1000",
        "AEDT" to "+1100",
        "ACST" to "+0930",
        "ACDT" to "+1030",
        "AWST" to "+0800",
        "BST" to "+0100",
        "CET" to "+0100",
        "CEST" to "+0200",
        "EET" to "+0200",
        "EEST" to "+0300",
        "JST" to "+0900",
        "IST" to "+0530"
    )

    private val fractionalSecondsRegex = Regex("\\.(\\d+)(?=(Z|[+-]\\d{2}:?\\d{2})?$)")
    private val isoColonOffsetRegex = Regex("([+-]\\d{2}):(\\d{2})$")
    private val trailingNamedZoneRegex = Regex("\\s+([A-Za-z]{1,5})$")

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
        var itemUpdatedDate: Long? = null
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
                            itemUpdatedDate = null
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
                                tag == "pubdate" || tag == "date" || tag == "published" ->
                                    itemPubDate = parseDate(readText(parser))
                                tag == "updated" || tag == "modified" ->
                                    itemUpdatedDate = parseDate(readText(parser))
                                tag == "thumbnail" -> {
                                    val url = parser.getAttributeValue(null, "url")
                                    if (!url.isNullOrBlank() && itemThumb == null) {
                                        itemThumb = resolveUrl(feedUrl, url).takeIf { it.isNotBlank() }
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
                                        itemThumb = resolveUrl(feedUrl, url).takeIf { it.isNotBlank() }
                                    }
                                    skipTag(parser)
                                }
                                tag == "enclosure" -> {
                                    val type = parser.getAttributeValue(null, "type") ?: ""
                                    val url = parser.getAttributeValue(null, "url")
                                    if (!url.isNullOrBlank() && type.startsWith("image/") && itemThumb == null) {
                                        itemThumb = resolveUrl(feedUrl, url).takeIf { it.isNotBlank() }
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
                                updatedAt = itemUpdatedDate ?: itemPubDate,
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
            siteUrl = feedSiteUrl?.let { resolveUrl(feedUrl, it).takeIf { u -> u.isNotBlank() } },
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
        var sawPublishedTag = false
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
                            sawPublishedTag = false
                            entryThumb = null
                        }
                        inEntry -> {
                            when {
                                tag == "title" -> entryTitle = readText(parser)
                                tag == "id" -> entryId = readText(parser)
                                tag == "summary" -> entrySummary = readText(parser)
                                tag == "content" && prefix != "media" -> entryContent = readText(parser)
                                tag == "published" -> {
                                    sawPublishedTag = true
                                    entryPublished = parseDate(readText(parser))
                                }
                                tag == "updated" -> entryUpdated = parseDate(readText(parser))
                                tag == "author" -> inAuthor = true
                                tag == "name" && inAuthor -> if (entryAuthor.isNullOrBlank()) entryAuthor = readText(parser)
                                tag == "link" -> {
                                    val rel = parser.getAttributeValue(null, "rel")
                                    val href = parser.getAttributeValue(null, "href")
                                    val type = parser.getAttributeValue(null, "type")
                                    if (!href.isNullOrBlank()) {
                                        if (rel == "enclosure" && type?.startsWith("image/") == true && entryThumb == null) {
                                            entryThumb = resolveUrl(feedUrl, href).takeIf { it.isNotBlank() }
                                        } else if (rel == null || rel == "alternate" || entryLink.isBlank()) {
                                            if (rel != "self" && rel != "enclosure") {
                                                val resolved = resolveUrl(feedUrl, href)
                                                if (resolved.isNotBlank()) entryLink = resolved
                                            }
                                        }
                                    }
                                    skipTag(parser)
                                }
                                tag == "thumbnail" || (prefix == "media" && tag == "content") -> {
                                    val url = parser.getAttributeValue(null, "url")
                                    if (!url.isNullOrBlank() && entryThumb == null) {
                                        entryThumb = resolveUrl(feedUrl, url).takeIf { it.isNotBlank() }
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
                                        feedSiteUrl = resolveUrl(feedUrl, href).takeIf { it.isNotBlank() }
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
                            // If <published> tag was explicitly provided, trust its parsed result (even if null/malformed);
                            // only fall back to <updated> when <published> is absent from the Atom entry.
                            val pub = if (sawPublishedTag) entryPublished else entryUpdated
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

        return ParsedArticle(
            guid = guid?.trim()?.takeIf { it.isNotBlank() },
            title = cleanedTitle,
            url = resolvedLink,
            excerpt = excerpt,
            contentHtml = rawBestHtml,
            author = author?.let { cleanPlainText(it) }?.takeIf { it.isNotBlank() },
            thumbnailUrl = resolvedThumb,
            publishedAt = publishedAt,
            updatedAt = updatedAt,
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
        if (src.startsWith("data:", ignoreCase = true) ||
            src.contains("pixel", ignoreCase = true) ||
            src.contains("1x1")
        ) {
            return null
        }
        return resolveUrl(baseUrl, src).takeIf { it.isNotBlank() }
    }

    /**
     * Strictly parses RSS (RFC 822 / 1123 / 2822) and Atom (RFC 3339 / ISO 8601) timestamps,
     * preserving timezone offsets. Returns null when missing or malformed—never invents "now".
     */
    fun parseDate(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")

        // 1. Try ISO-8601 / RFC-3339 variants
        val isoNormalized = normalizeIsoTimestamp(trimmed)
        if (isoNormalized != null) {
            val (candidate, hasExplicitZone) = isoNormalized
            val formats = if (hasExplicitZone) isoTimezoneFormats else isoNoTimezoneFormats
            parseWithPatterns(candidate, formats, defaultUtc = !hasExplicitZone)?.let { return it }
        }

        // 2. Try RFC-822 / RFC-1123 / RFC-2822 variants
        val rfcNormalized = normalizeRfcTimestamp(trimmed)
        parseWithPatterns(rfcNormalized, rfcNumericZoneFormats, defaultUtc = false)?.let { return it }
        parseWithPatterns(trimmed, rfcNamedZoneFormats, defaultUtc = false)?.let { return it }
        parseWithPatterns(trimmed, rfcNoZoneFormats, defaultUtc = true)?.let { return it }

        return null
    }

    private fun normalizeIsoTimestamp(input: String): Pair<String, Boolean>? {
        // Quick structural check so non-ISO strings don't go through unnecessary regex normalization
        if (input.length < 10 || input[4] != '-' || input[7] != '-') return null

        // Normalize fractional seconds to exactly 3 digits (.SSS) so .123456 isn't parsed as 123,456 ms
        var s = fractionalSecondsRegex.replace(input) { m ->
            val digits = m.groupValues[1]
            val millis = digits.take(3).padEnd(3, '0')
            ".$millis"
        }

        var hasZone = false
        if (s.endsWith("Z", ignoreCase = true)) {
            s = s.dropLast(1) + "+0000"
            hasZone = true
        } else if (isoColonOffsetRegex.containsMatchIn(s)) {
            s = isoColonOffsetRegex.replace(s) { m ->
                "${m.groupValues[1]}${m.groupValues[2]}"
            }
            hasZone = true
        } else if (Regex("[+-]\\d{4}$").containsMatchIn(s)) {
            hasZone = true
        }
        return s to hasZone
    }

    private fun normalizeRfcTimestamp(input: String): String {
        var s = isoColonOffsetRegex.replace(input) { m ->
            "${m.groupValues[1]}${m.groupValues[2]}"
        }
        val zoneMatch = trailingNamedZoneRegex.find(s)
        if (zoneMatch != null) {
            val abbr = zoneMatch.groupValues[1].uppercase(Locale.US)
            val offset = namedZoneOffsets[abbr]
            if (offset != null) {
                s = s.substring(0, zoneMatch.range.first) + " $offset"
            }
        }
        return s
    }

    private fun parseWithPatterns(
        input: String,
        patterns: List<String>,
        defaultUtc: Boolean
    ): Long? {
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    if (defaultUtc) {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                }
                val pos = ParsePosition(0)
                val parsed = sdf.parse(input, pos)
                if (parsed != null && pos.index == input.length && pos.errorIndex == -1) {
                    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
                        time = parsed
                    }
                    val year = cal.get(Calendar.YEAR)
                    if (year in 1970..2100) {
                        return parsed.time
                    }
                }
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    fun resolveUrl(baseUrl: String, candidate: String): String {
        val trimmed = candidate.trim()
        if (trimmed.isBlank()) return ""
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("javascript:") ||
            lower.startsWith("data:") ||
            lower.startsWith("vbscript:") ||
            lower.startsWith("file:")
        ) {
            return ""
        }
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return trimmed
        }
        if (trimmed.startsWith("//")) {
            val baseScheme = baseUrl.toHttpUrlOrNull()?.scheme ?: "https"
            return "$baseScheme:$trimmed"
        }
        return try {
            val resolved = URI(baseUrl).resolve(trimmed).toString()
            val resolvedLower = resolved.lowercase(Locale.US)
            if (resolvedLower.startsWith("http://") || resolvedLower.startsWith("https://")) {
                resolved
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Normalizes equivalent article URLs without over-normalizing distinct articles:
     * - Normalizes scheme (http/https -> https) and lowercases host (removing www.)
     * - Strips default ports (80/443) and URL fragments (#...)
     * - Collapses duplicate path slashes and strips trailing slashes consistently
     * - Strips known analytics/tracking query parameters while preserving meaningful query params
     * - Preserves case sensitivity of paths and meaningful query values
     */
    fun canonicalizeUrl(url: String): String {
        val trimmed = url.trim()
        val parsed = trimmed.toHttpUrlOrNull()
        if (parsed != null) {
            val scheme = if (parsed.scheme == "http" || parsed.scheme == "https") {
                "https"
            } else {
                parsed.scheme.lowercase(Locale.US)
            }
            val host = parsed.host.lowercase(Locale.US).removePrefix("www.")
            val isDefaultPort = (parsed.scheme == "http" && parsed.port == 80) ||
                (parsed.scheme == "https" && parsed.port == 443)
            val portSuffix = if (isDefaultPort) "" else ":${parsed.port}"
            val cleanPath = parsed.encodedPath
                .replace(Regex("/+"), "/")
                .trimEnd('/')

            val meaningfulParams = (0 until parsed.querySize)
                .mapNotNull { idx ->
                    val name = parsed.queryParameterName(idx)
                    val value = parsed.queryParameterValue(idx)
                    val lowerName = name.lowercase(Locale.US)
                    if (lowerName.isBlank() ||
                        lowerName.startsWith("utm_") ||
                        lowerName in trackingParamExact
                    ) {
                        null
                    } else {
                        name to value
                    }
                }
                .sortedWith(compareBy({ it.first }, { it.second ?: "" }))

            val rebuilt = parsed.newBuilder()
                .scheme(if (scheme == "http" || scheme == "https") "https" else scheme)
                .host(host)
                .apply {
                    if (isDefaultPort) {
                        port(443)
                    }
                    encodedPath(if (cleanPath.isEmpty()) "/" else cleanPath)
                    query(null)
                    fragment(null)
                    for ((k, v) in meaningfulParams) {
                        addQueryParameter(k, v)
                    }
                }
                .build()

            val serialized = rebuilt.toString()
            // Remove trailing slash on root-only or path URLs consistently
            val withoutTrailingSlash = if (cleanPath.isEmpty()) {
                val queryPart = rebuilt.encodedQuery?.let { "?$it" } ?: ""
                "$scheme://$host$portSuffix$queryPart"
            } else {
                serialized
            }
            return withoutTrailingSlash
        }

        // Fallback if non-HTTP or unparseable
        return try {
            val uri = URI(trimmed)
            val scheme = when (val s = uri.scheme?.lowercase(Locale.US)) {
                null, "http", "https" -> "https"
                else -> s
            }
            val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: ""
            val path = uri.path?.replace(Regex("/+"), "/")?.trimEnd('/') ?: ""
            val cleanQuery = uri.rawQuery
                ?.split("&")
                ?.filter { param ->
                    val key = param.substringBefore("=").lowercase(Locale.US)
                    key.isNotBlank() && !key.startsWith("utm_") && key !in trackingParamExact
                }
                ?.sorted()
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            if (cleanQuery != null) "$scheme://$host$path?$cleanQuery" else "$scheme://$host$path"
        } catch (_: Exception) {
            trimmed
        }
    }

    fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hostFromUrl(url: String): String {
        return url.toHttpUrlOrNull()?.host?.removePrefix("www.") ?: try {
            URI(url).host?.removePrefix("www.") ?: url
        } catch (_: Exception) {
            url
        }
    }
}
