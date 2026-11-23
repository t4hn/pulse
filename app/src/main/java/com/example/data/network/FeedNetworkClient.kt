package com.example.data.network

import com.example.model.DiscoveredFeedPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class FetchFeedResponse(
    val notModified: Boolean = false,
    val body: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val finalUrl: String
)

class FeedNetworkClient(
    val securityPolicy: FeedSecurityPolicy = FeedSecurityPolicy(),
    val dns: Dns = Dns.SYSTEM,
    clientBuilderCustomizer: ((OkHttpClient.Builder) -> OkHttpClient.Builder)? = null
) {

    private val safeDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = dns.lookup(hostname)
            if (securityPolicy.blockPrivateAndLoopbackHosts) {
                for (addr in addresses) {
                    if (FeedUrlValidator.isRestrictedAddress(addr)) {
                        throw UnsafeUrlException(
                            "Blocked connection to '$hostname' resolving to restricted IP address"
                        )
                    }
                }
            }
            return addresses
        }
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(securityPolicy.connectTimeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(securityPolicy.readTimeoutSeconds, TimeUnit.SECONDS)
        .writeTimeout(securityPolicy.readTimeoutSeconds, TimeUnit.SECONDS)
        .callTimeout(securityPolicy.callTimeoutSeconds, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(safeDns)
        .let { builder -> clientBuilderCustomizer?.invoke(builder) ?: builder }
        .build()

    suspend fun fetchRaw(
        url: String,
        etag: String? = null,
        lastModified: String? = null
    ): FetchFeedResponse = withContext(Dispatchers.IO) {
        val parsed = FeedUrlValidator.parseAndNormalizeUserUrl(url)
        FeedUrlValidator.validateUrlTarget(parsed, securityPolicy, dns)

        if (!parsed.isHttps) {
            if (securityPolicy.preferHttpsUpgrade) {
                val upgraded = parsed.newBuilder().scheme("https").build()
                try {
                    return@withContext executeWithSafeRedirects(upgraded, etag, lastModified)
                } catch (e: CancellationException) {
                    throw e
                } catch (httpsError: Exception) {
                    if (httpsError is FeedNetworkSecurityException &&
                        httpsError !is InsecureConnectionException
                    ) {
                        throw httpsError
                    }
                    if (!securityPolicy.isCleartextPermitted(parsed.host)) {
                        throw InsecureConnectionException(
                            "Cleartext HTTP is blocked by security policy for ${parsed.host}, and HTTPS connection failed: ${httpsError.message ?: "unavailable"}",
                            httpsError
                        )
                    }
                }
            } else if (!securityPolicy.isCleartextPermitted(parsed.host)) {
                throw InsecureConnectionException(
                    "Cleartext HTTP is blocked by security policy for ${parsed.host}. Use HTTPS instead."
                )
            }
        }

        executeWithSafeRedirects(parsed, etag, lastModified)
    }

    private suspend fun executeWithSafeRedirects(
        initialUrl: HttpUrl,
        etag: String?,
        lastModified: String?
    ): FetchFeedResponse {
        var currentUrl = initialUrl
        var redirectsFollowed = 0

        while (true) {
            currentCoroutineContext().ensureActive()
            FeedUrlValidator.validateUrlTarget(currentUrl, securityPolicy, dns)
            if (!currentUrl.isHttps && !securityPolicy.isCleartextPermitted(currentUrl.host)) {
                throw InsecureConnectionException(
                    "Cleartext HTTP connection to ${currentUrl.host} is not permitted by security policy."
                )
            }

            val requestBuilder = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", "PULSE-Reader/1.0 (Android; RSS/Atom Aggregator)")
                .header(
                    "Accept",
                    "application/rss+xml, application/atom+xml, application/xml, text/xml, text/html;q=0.8, */*;q=0.5"
                )

            if (currentUrl.host.equals(initialUrl.host, ignoreCase = true)) {
                if (!etag.isNullOrBlank()) {
                    requestBuilder.header("If-None-Match", etag)
                }
                if (!lastModified.isNullOrBlank()) {
                    requestBuilder.header("If-Modified-Since", lastModified)
                }
            }

            val response = try {
                okHttpClient.newCall(requestBuilder.build()).execute()
            } catch (e: FeedNetworkSecurityException) {
                throw e
            } catch (e: SocketTimeoutException) {
                throw IOException("Connection timed out while fetching ${currentUrl.host}", e)
            } catch (e: UnknownHostException) {
                throw IOException("Could not resolve host ${currentUrl.host}", e)
            } catch (e: SSLException) {
                throw InsecureConnectionException(
                    "Secure HTTPS connection failed for ${currentUrl.host}: ${e.message ?: "TLS error"}",
                    e
                )
            } catch (e: ConnectException) {
                throw IOException("Could not connect to ${currentUrl.host}: ${e.message ?: "connection refused"}", e)
            } catch (e: IOException) {
                val msg = e.message ?: ""
                if (msg.contains("CLEARTEXT", ignoreCase = true)) {
                    throw InsecureConnectionException(
                        "Cleartext HTTP traffic to ${currentUrl.host} is blocked by Android network security policy.",
                        e
                    )
                }
                throw IOException("Network error fetching ${currentUrl.host}: ${msg.ifBlank { "request failed" }}", e)
            }

            response.use { resp ->
                if (resp.code in REDIRECT_CODES) {
                    if (redirectsFollowed >= securityPolicy.maxRedirects) {
                        throw UnsafeRedirectException(
                            "Too many redirects (exceeded maximum of ${securityPolicy.maxRedirects})"
                        )
                    }
                    val location = resp.header("Location")?.trim()
                        ?: throw UnsafeRedirectException("Redirect response (${resp.code}) missing Location header")

                    val nextUrl = resolveRedirectTarget(currentUrl, location)
                    FeedUrlValidator.validateUrlTarget(nextUrl, securityPolicy, dns)

                    if (currentUrl.isHttps && !nextUrl.isHttps && !securityPolicy.allowHttpsToHttpDowngrade) {
                        throw InsecureConnectionException(
                            "Blocked insecure redirect downgrade from HTTPS to HTTP (${nextUrl.host})"
                        )
                    }
                    if (!nextUrl.isHttps && !securityPolicy.isCleartextPermitted(nextUrl.host)) {
                        throw InsecureConnectionException(
                            "Blocked redirect to unencrypted HTTP endpoint (${nextUrl.host})"
                        )
                    }

                    currentUrl = nextUrl
                    redirectsFollowed++
                    return@use
                }

                if (resp.code == 304) {
                    return FetchFeedResponse(
                        notModified = true,
                        etag = resp.header("ETag") ?: etag,
                        lastModified = resp.header("Last-Modified") ?: lastModified,
                        finalUrl = currentUrl.toString()
                    )
                }

                if (!resp.isSuccessful) {
                    throw IOException(
                        "HTTP ${resp.code}: ${resp.message.ifBlank { "Request failed" }}"
                    )
                }

                val body = resp.body ?: throw IOException("Empty response body")
                val bodyString = readBoundedBody(body, securityPolicy.maxResponseBytes)
                return FetchFeedResponse(
                    notModified = false,
                    body = bodyString,
                    etag = resp.header("ETag"),
                    lastModified = resp.header("Last-Modified"),
                    finalUrl = currentUrl.toString()
                )
            }
        }
    }

    private fun resolveRedirectTarget(currentUrl: HttpUrl, location: String): HttpUrl {
        if (location.any { it.isWhitespace() || it.isISOControl() }) {
            throw UnsafeRedirectException("Malformed redirect location")
        }
        val lower = location.lowercase()
        if (location.contains("://") && !lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw UnsafeRedirectException("Blocked redirect to unsupported URL scheme")
        }
        if (lower.startsWith("javascript:") ||
            lower.startsWith("data:") ||
            lower.startsWith("file:") ||
            lower.startsWith("ftp:")
        ) {
            throw UnsafeRedirectException("Blocked redirect to unsupported URL scheme")
        }
        return currentUrl.resolve(location)
            ?: throw UnsafeRedirectException("Invalid redirect target URL")
    }

    private fun readBoundedBody(body: ResponseBody, maxBytes: Long): String {
        val declaredLength = body.contentLength()
        if (declaredLength > maxBytes) {
            throw FeedTooLargeException(
                "Feed response size ($declaredLength bytes) exceeds maximum allowed limit ($maxBytes bytes)"
            )
        }
        val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L

        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw FeedTooLargeException(
                        "Feed response exceeded maximum allowed size limit of $maxBytes bytes"
                    )
                }
                out.write(buffer, 0, read)
            }
        }
        return String(out.toByteArray(), charset)
    }

    suspend fun discoverAndPreviewFeeds(rawInput: String): List<DiscoveredFeedPreview> = withContext(Dispatchers.IO) {
        val normalizedUrl = FeedUrlValidator.parseAndNormalizeUserUrl(rawInput).toString()
        val initial = fetchRaw(normalizedUrl)
        val content = initial.body ?: return@withContext emptyList()
        val finalUrl = initial.finalUrl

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

        val candidateUrls = extractAlternateFeedLinks(content, finalUrl).toMutableList()
        if (candidateUrls.isEmpty()) {
            val parsedFinal = finalUrl.toHttpUrlOrNull()
            if (parsedFinal != null) {
                val baseRoot = parsedFinal.newBuilder()
                    .encodedPath("/")
                    .query(null)
                    .fragment(null)
                    .build()
                    .toString()
                    .trimEnd('/')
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
        }

        val previews = mutableListOf<DiscoveredFeedPreview>()
        for (candidate in candidateUrls.distinct().take(4)) {
            try {
                val validated = FeedUrlValidator.parseAndNormalizeUserUrl(candidate)
                FeedUrlValidator.validateUrlTarget(validated, securityPolicy, dns)
                val resp = fetchRaw(validated.toString())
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Skip unreachable or non-feed candidate URLs
            }
        }
        previews
    }

    suspend fun previewFeed(feedUrl: String): DiscoveredFeedPreview = withContext(Dispatchers.IO) {
        val normalized = FeedUrlValidator.parseAndNormalizeUserUrl(feedUrl).toString()
        val resp = fetchRaw(normalized)
        val xml = resp.body ?: throw IOException("Feed returned empty content")
        val parsed = FeedParser.parse(xml, resp.finalUrl)
        DiscoveredFeedPreview(
            feedUrl = resp.finalUrl,
            title = parsed.title,
            siteUrl = parsed.siteUrl,
            description = parsed.description,
            sampleArticles = parsed.articles.take(8)
        )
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
                val resolved = FeedParser.resolveUrl(baseUrl, href)
                if (resolved.isNotBlank()) {
                    results.add(resolved)
                }
            }
        }
        return results
    }

    companion object {
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
