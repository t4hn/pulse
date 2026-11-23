package com.example.data.network

import com.example.model.DiscoveredFeedPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class FetchFeedResponse(
    val notModified: Boolean = false,
    val body: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val finalUrl: String
)

class FeedNetworkClient {

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun fetchRaw(
        url: String,
        etag: String? = null,
        lastModified: String? = null
    ): FetchFeedResponse = withContext(Dispatchers.IO) {
        val requestBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "PULSE-Reader/1.0 (Android; RSS/Atom Aggregator)")
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, text/html;q=0.8, */*;q=0.5")

        if (!etag.isNullOrBlank()) {
            requestBuilder.header("If-None-Match", etag)
        }
        if (!lastModified.isNullOrBlank()) {
            requestBuilder.header("If-Modified-Since", lastModified)
        }

        okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                return@withContext FetchFeedResponse(
                    notModified = true,
                    etag = response.header("ETag") ?: etag,
                    lastModified = response.header("Last-Modified") ?: lastModified,
                    finalUrl = response.request.url.toString()
                )
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${response.message.ifBlank { "Request failed" }}")
            }
            val bodyString = response.body?.string() ?: throw IllegalStateException("Empty response body")
            FetchFeedResponse(
                notModified = false,
                body = bodyString,
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                finalUrl = response.request.url.toString()
            )
        }
    }

    suspend fun discoverAndPreviewFeeds(rawInput: String): List<DiscoveredFeedPreview> = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeInputUrl(rawInput)
        val initial = fetchRaw(normalizedUrl)
        val content = initial.body ?: return@withContext emptyList()
        val finalUrl = initial.finalUrl

        // Check if URL directly serves RSS/Atom XML
        if (looksLikeFeed(content)) {
            val parsed = FeedParser.parse(content, finalUrl)
            return@withContext listOf(
                DiscoveredFeedPreview(
                    feedUrl = finalUrl,
                    title = parsed.title,
                    siteUrl = parsed.siteUrl,
                    description = parsed.description,
                    sampleArticles = parsed.articles.take(6)
                )
            )
        }

        // Otherwise extract <link rel="alternate" ...> feeds from HTML
        val candidateUrls = extractAlternateFeedLinks(content, finalUrl).toMutableList()
        if (candidateUrls.isEmpty()) {
            val baseRoot = try {
                val uri = java.net.URI(finalUrl)
                "${uri.scheme}://${uri.authority}"
            } catch (_: Exception) {
                finalUrl.trimEnd('/')
            }
            candidateUrls.addAll(
                listOf(
                    "$baseRoot/feed",
                    "$baseRoot/rss",
                    "$baseRoot/rss.xml",
                    "$baseRoot/atom.xml",
                    "$baseRoot/feed.xml",
                    "$baseRoot/index.xml"
                )
            )
        }

        val previews = mutableListOf<DiscoveredFeedPreview>()
        for (candidate in candidateUrls.distinct().take(4)) {
            runCatching {
                val resp = fetchRaw(candidate)
                val xml = resp.body
                if (!xml.isNullOrBlank() && looksLikeFeed(xml)) {
                    val parsed = FeedParser.parse(xml, resp.finalUrl)
                    previews.add(
                        DiscoveredFeedPreview(
                            feedUrl = resp.finalUrl,
                            title = parsed.title,
                            siteUrl = parsed.siteUrl ?: finalUrl,
                            description = parsed.description,
                            sampleArticles = parsed.articles.take(6)
                        )
                    )
                }
            }
        }
        previews
    }

    suspend fun previewFeed(feedUrl: String): DiscoveredFeedPreview = withContext(Dispatchers.IO) {
        val normalized = normalizeInputUrl(feedUrl)
        val resp = fetchRaw(normalized)
        val xml = resp.body ?: throw IllegalStateException("Feed returned empty content")
        val parsed = FeedParser.parse(xml, resp.finalUrl)
        DiscoveredFeedPreview(
            feedUrl = resp.finalUrl,
            title = parsed.title,
            siteUrl = parsed.siteUrl,
            description = parsed.description,
            sampleArticles = parsed.articles.take(8)
        )
    }

    private fun normalizeInputUrl(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun looksLikeFeed(body: String): Boolean {
        val head = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n').take(600).lowercase()
        return head.startsWith("<?xml") ||
            head.contains("<rss") ||
            head.contains("<feed") ||
            head.contains("<rdf:rdf")
    }

    private fun extractAlternateFeedLinks(html: String, baseUrl: String): List<String> {
        val linkTagRegex = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
        val attrRegex = Regex("([a-zA-Z0-9_-]+)\\s*=\\s*[\"']([^\"']*)[\"']")
        val results = mutableListOf<String>()

        linkTagRegex.findAll(html).forEach { match ->
            val tag = match.value
            val attrs = mutableMapOf<String, String>()
            attrRegex.findAll(tag).forEach { attrMatch ->
                attrs[attrMatch.groupValues[1].lowercase()] = attrMatch.groupValues[2]
            }
            val rel = attrs["rel"]?.lowercase() ?: ""
            val type = attrs["type"]?.lowercase() ?: ""
            val href = attrs["href"]
            if (rel.contains("alternate") && !href.isNullOrBlank() &&
                (type.contains("rss") || type.contains("atom") || type.contains("xml"))
            ) {
                results.add(FeedParser.resolveUrl(baseUrl, href))
            }
        }
        return results
    }
}
