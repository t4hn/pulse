package com.example

import com.example.data.network.CleartextPolicy
import com.example.data.network.FeedNetworkClient
import com.example.data.network.FeedSecurityPolicy
import com.example.data.network.FeedTooLargeException
import com.example.data.network.FeedUrlValidator
import com.example.data.network.InsecureConnectionException
import com.example.data.network.UnsafeRedirectException
import com.example.data.network.UnsafeUrlException
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.Executors

class FeedNetworkClientTest {

    private val publicDummyDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return listOf(InetAddress.getByAddress(hostname, byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
        }
    }

    @Test
    fun `validator rejects malformed URLs, unsupported schemes, and embedded credentials`() {
        val invalidInputs = listOf(
            "",
            "   ",
            "https://example .com/feed",
            "ftp://example.com/feed.xml",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "data:text/xml,<rss/>",
            "https://user:secret@example.com/feed.xml"
        )
        for (input in invalidInputs) {
            try {
                FeedUrlValidator.parseAndNormalizeUserUrl(input)
                fail("Expected UnsafeUrlException for input: $input")
            } catch (_: UnsafeUrlException) {
                // expected
            }
        }
    }

    @Test
    fun `validator blocks localhost, internal hostnames, private IP literals, and DNS resolving to private IPs`() {
        val defaultPolicy = FeedSecurityPolicy()
        val blockedTargets = listOf(
            "https://localhost/feed.xml",
            "https://sub.localhost/feed.xml",
            "https://printer.local/feed.xml",
            "https://metadata.google.internal/computeMetadata/v1/",
            "https://127.0.0.1/feed.xml",
            "https://10.0.0.5/feed.xml",
            "https://172.16.4.2/feed.xml",
            "https://192.168.1.10/feed.xml",
            "https://169.254.169.254/latest/meta-data/",
            "https://100.64.0.10/feed.xml",
            "https://[::1]/feed.xml",
            "https://[fc00::1]/feed.xml"
        )

        for (target in blockedTargets) {
            try {
                val parsed = FeedUrlValidator.parseAndNormalizeUserUrl(target)
                FeedUrlValidator.validateUrlTarget(parsed, defaultPolicy, publicDummyDns)
                fail("Expected UnsafeUrlException for blocked target: $target")
            } catch (_: UnsafeUrlException) {
                // expected
            }
        }

        // DNS rebinding / split-horizon resolving a public-looking hostname to RFC1918 IP
        val privateResolvingDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return listOf(InetAddress.getByAddress(hostname, byteArrayOf(10, 20, 30, 40)))
            }
        }
        try {
            val parsed = FeedUrlValidator.parseAndNormalizeUserUrl("https://evil-rebind.example.com/rss")
            FeedUrlValidator.validateUrlTarget(parsed, defaultPolicy, privateResolvingDns)
            fail("Expected UnsafeUrlException when hostname resolves to private IP")
        } catch (_: UnsafeUrlException) {
            // expected
        }
    }

    @Test
    fun `default policy upgrades http to https when available and blocks unallowlisted cleartext fallback`() = runTest {
        var observedScheme: String? = null
        val upgradingClient = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(
                preferHttpsUpgrade = true,
                cleartextPolicy = CleartextPolicy.ALLOWLIST_ONLY,
                allowedCleartextHosts = emptySet()
            ),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    val req = chain.request()
                    observedScheme = req.url.scheme
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("<rss version=\"2.0\"><channel><title>Upgraded</title></channel></rss>".toResponseBody("application/xml".toMediaType()))
                        .build()
                }
            }
        )

        val resp = upgradingClient.fetchRaw("http://feeds.example.org/rss.xml")
        assertEquals("https", observedScheme)
        assertEquals("https://feeds.example.org/rss.xml", resp.finalUrl)
        assertTrue(resp.body!!.contains("Upgraded"))

        // When HTTPS fails and host is not in allowlist, cleartext fallback must be rejected
        val failingHttpsClient = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(
                preferHttpsUpgrade = true,
                cleartextPolicy = CleartextPolicy.ALLOWLIST_ONLY,
                allowedCleartextHosts = emptySet()
            ),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    throw IOException("Simulated TLS failure")
                }
            }
        )

        try {
            failingHttpsClient.fetchRaw("http://legacy.example.org/rss.xml")
            fail("Expected InsecureConnectionException when cleartext is not allowlisted")
        } catch (e: InsecureConnectionException) {
            assertTrue(e.message!!.contains("blocked", ignoreCase = true))
        }
    }

    @Test
    fun `blocks HTTPS to HTTP downgrade redirects, private-IP redirects, and excessive redirects`() = runTest {
        // 1. HTTPS -> HTTP downgrade redirect
        val downgradeClient = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(allowHttpsToHttpDowngrade = false),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "http://public.example.org/insecure.xml")
                        .body("".toResponseBody())
                        .build()
                }
            }
        )
        try {
            downgradeClient.fetchRaw("https://public.example.org/feed.xml")
            fail("Expected InsecureConnectionException on HTTPS->HTTP redirect")
        } catch (e: InsecureConnectionException) {
            assertTrue(e.message!!.contains("downgrade", ignoreCase = true))
        }

        // 2. Redirect to internal metadata endpoint
        val ssrfRedirectClient = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(301)
                        .message("Moved")
                        .header("Location", "http://169.254.169.254/latest/meta-data/")
                        .body("".toResponseBody())
                        .build()
                }
            }
        )
        try {
            ssrfRedirectClient.fetchRaw("https://public.example.org/feed.xml")
            fail("Expected UnsafeUrlException on redirect to metadata IP")
        } catch (_: UnsafeUrlException) {
            // expected
        }

        // 3. Redirect loop exceeding maxRedirects
        val loopClient = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(maxRedirects = 2),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://public.example.org/next")
                        .body("".toResponseBody())
                        .build()
                }
            }
        )
        try {
            loopClient.fetchRaw("https://public.example.org/start")
            fail("Expected UnsafeRedirectException when exceeding maxRedirects")
        } catch (e: UnsafeRedirectException) {
            assertTrue(e.message!!.contains("Too many redirects"))
        }
    }

    @Test
    fun `local HttpServer enforces safe redirects, response size limits, 304, and HTTP errors`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/redirect-start") { ex ->
            ex.responseHeaders.add("Location", "/final-feed")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/final-feed") { ex ->
            val payload = "<rss version=\"2.0\"><channel><title>Local OK</title></channel></rss>".toByteArray()
            ex.responseHeaders.add("ETag", "\"v1\"")
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        server.createContext("/not-modified") { ex ->
            ex.sendResponseHeaders(304, -1)
            ex.close()
        }
        server.createContext("/oversized-declared") { ex ->
            val bytes = ByteArray(2048) { 'A'.code.toByte() }
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/oversized-chunked") { ex ->
            ex.sendResponseHeaders(200, 0L) // chunked transfer (unknown Content-Length)
            ex.responseBody.use { out ->
                val chunk = ByteArray(512) { 'B'.code.toByte() }
                repeat(4) { out.write(chunk) } // 2048 bytes total
            }
        }
        server.createContext("/server-error") { ex ->
            ex.sendResponseHeaders(500, -1)
            ex.close()
        }
        server.start()

        try {
            val client = FeedNetworkClient(
                securityPolicy = FeedSecurityPolicy(
                    preferHttpsUpgrade = false,
                    cleartextPolicy = CleartextPolicy.ALLOW_EXPLICIT_HTTP,
                    blockPrivateAndLoopbackHosts = false,
                    maxResponseBytes = 1024L
                )
            )

            // Safe redirect
            val redirected = client.fetchRaw("http://127.0.0.1:$port/redirect-start")
            assertEquals("http://127.0.0.1:$port/final-feed", redirected.finalUrl)
            assertEquals("\"v1\"", redirected.etag)
            assertTrue(redirected.body!!.contains("Local OK"))

            // 304 Not Modified
            val notMod = client.fetchRaw("http://127.0.0.1:$port/not-modified", etag = "\"v1\"")
            assertTrue(notMod.notModified)

            // Declared Content-Length exceeding maxResponseBytes
            try {
                client.fetchRaw("http://127.0.0.1:$port/oversized-declared")
                fail("Expected FeedTooLargeException for declared oversized response")
            } catch (_: FeedTooLargeException) {
                // expected
            }

            // Streaming chunked payload exceeding maxResponseBytes
            try {
                client.fetchRaw("http://127.0.0.1:$port/oversized-chunked")
                fail("Expected FeedTooLargeException for streamed oversized response")
            } catch (_: FeedTooLargeException) {
                // expected
            }

            // Non-2xx response
            try {
                client.fetchRaw("http://127.0.0.1:$port/server-error")
                fail("Expected IOException for HTTP 500")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("500"))
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `enforces read timeout cleanly when server stalls`() = runTest {
        val executor = Executors.newSingleThreadExecutor()
        val serverSocket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort
        executor.submit {
            runCatching {
                serverSocket.accept().use { socket ->
                    Thread.sleep(2500L)
                }
            }
        }

        try {
            val client = FeedNetworkClient(
                securityPolicy = FeedSecurityPolicy(
                    preferHttpsUpgrade = false,
                    cleartextPolicy = CleartextPolicy.ALLOW_EXPLICIT_HTTP,
                    blockPrivateAndLoopbackHosts = false,
                    connectTimeoutSeconds = 2L,
                    readTimeoutSeconds = 1L,
                    callTimeoutSeconds = 5L
                )
            )
            try {
                client.fetchRaw("http://127.0.0.1:$port/slow-feed")
                fail("Expected timeout IOException")
            } catch (e: IOException) {
                assertTrue(
                    e.message!!.contains("timed out", ignoreCase = true) ||
                        e.message!!.contains("timeout", ignoreCase = true) ||
                        e.message!!.contains("Network error", ignoreCase = true)
                )
            }
        } finally {
            runCatching { serverSocket.close() }
            executor.shutdownNow()
        }
    }

    @Test
    fun `cancelling HTTPS upgrade propagates CancellationException without triggering HTTP fallback`() = runTest {
        val observedSchemes = mutableListOf<String>()
        val client = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(
                preferHttpsUpgrade = true,
                cleartextPolicy = CleartextPolicy.ALLOW_EXPLICIT_HTTP
            ),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    val req = chain.request()
                    observedSchemes.add(req.url.scheme)
                    throw CancellationException("Cancelled during HTTPS upgrade")
                }
            }
        )

        var caughtCancellation = false
        try {
            client.fetchRaw("http://feeds.example.org/rss.xml")
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
        assertEquals(listOf("https"), observedSchemes)
    }

    @Test
    fun `cancelling coroutine between redirect hops propagates CancellationException without HTTP fallback`() = runTest {
        val observedRequests = mutableListOf<String>()
        val firstHopEntered = CompletableDeferred<Unit>()
        lateinit var cancelTarget: kotlinx.coroutines.Job

        val client = FeedNetworkClient(
            securityPolicy = FeedSecurityPolicy(
                preferHttpsUpgrade = true,
                cleartextPolicy = CleartextPolicy.ALLOW_EXPLICIT_HTTP
            ),
            dns = publicDummyDns,
            clientBuilderCustomizer = { builder ->
                builder.addInterceptor { chain ->
                    val req = chain.request()
                    observedRequests.add(req.url.toString())
                    cancelTarget.cancel()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://feeds.example.org/hop-2")
                        .body("".toResponseBody())
                        .build()
                }
            }
        )

        var completedNormally = false
        var caughtCancellation = false
        cancelTarget = launch {
            try {
                client.fetchRaw("http://feeds.example.org/start")
                completedNormally = true
            } catch (e: CancellationException) {
                caughtCancellation = true
                throw e
            }
        }
        cancelTarget.join()

        assertTrue(caughtCancellation)
        assertTrue(!completedNormally)
        assertEquals(listOf("https://feeds.example.org/start"), observedRequests)
    }
}
