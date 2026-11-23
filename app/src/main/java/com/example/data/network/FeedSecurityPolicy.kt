package com.example.data.network

import kotlinx.coroutines.CancellationException
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Locale

enum class CleartextPolicy {
    /** Reject all unencrypted HTTP connections. */
    BLOCKED,

    /** Reject HTTP unless the host is explicitly listed in [FeedSecurityPolicy.allowedCleartextHosts]. */
    ALLOWLIST_ONLY,

    /** Permit explicit HTTP URLs (still disallows HTTPS -> HTTP redirect downgrades and internal IPs). */
    ALLOW_EXPLICIT_HTTP
}

data class FeedSecurityPolicy(
    val preferHttpsUpgrade: Boolean = true,
    val cleartextPolicy: CleartextPolicy = CleartextPolicy.ALLOWLIST_ONLY,
    val allowedCleartextHosts: Set<String> = emptySet(),
    val allowHttpsToHttpDowngrade: Boolean = false,
    val blockPrivateAndLoopbackHosts: Boolean = true,
    val maxRedirects: Int = 5,
    val maxResponseBytes: Long = 5L * 1024 * 1024,
    val connectTimeoutSeconds: Long = 12L,
    val readTimeoutSeconds: Long = 15L,
    val callTimeoutSeconds: Long = 30L
) {
    fun isCleartextPermitted(host: String): Boolean {
        val normalizedHost = host.lowercase(Locale.US)
        return when (cleartextPolicy) {
            CleartextPolicy.BLOCKED -> false
            CleartextPolicy.ALLOWLIST_ONLY -> allowedCleartextHosts.any {
                it.equals(normalizedHost, ignoreCase = true)
            }
            CleartextPolicy.ALLOW_EXPLICIT_HTTP -> true
        }
    }
}

open class FeedNetworkSecurityException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

class UnsafeUrlException(message: String, cause: Throwable? = null) :
    FeedNetworkSecurityException(message, cause)

class InsecureConnectionException(message: String, cause: Throwable? = null) :
    FeedNetworkSecurityException(message, cause)

class UnsafeRedirectException(message: String, cause: Throwable? = null) :
    FeedNetworkSecurityException(message, cause)

class FeedTooLargeException(message: String) :
    IOException(message)

object FeedUrlValidator {

    private val explicitSchemePrefixRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$")
    private val blockedHostnames = setOf(
        "localhost",
        "localhost.localdomain",
        "ip6-localhost",
        "ip6-loopback",
        "metadata.google.internal",
        "metadata"
    )

    fun parseAndNormalizeUserUrl(rawInput: String): HttpUrl {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            throw UnsafeUrlException("Feed URL cannot be empty")
        }
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
            throw UnsafeUrlException("Malformed URL: contains whitespace or control characters")
        }

        val candidate = if (trimmed.contains("://")) {
            val scheme = trimmed.substringBefore("://").lowercase(Locale.US)
            if (scheme != "http" && scheme != "https") {
                throw UnsafeUrlException("Unsupported URL scheme '$scheme'. Only HTTP and HTTPS are supported.")
            }
            trimmed
        } else {
            val match = explicitSchemePrefixRegex.matchEntire(trimmed)
            if (match != null) {
                val prefix = match.groupValues[1].lowercase(Locale.US)
                val rest = match.groupValues[2]
                // Distinguish host:port (e.g. example.com:8080/rss) from scheme:opaque (e.g. javascript:alert(1), file:/etc/passwd)
                val looksLikeHostPort = prefix.contains('.') && rest.substringBefore('/').toIntOrNull() != null
                if (!looksLikeHostPort && prefix != "http" && prefix != "https") {
                    throw UnsafeUrlException("Unsupported URL scheme '$prefix'. Only HTTP and HTTPS are supported.")
                }
            }
            if (trimmed.startsWith("//")) {
                "https:$trimmed"
            } else {
                "https://$trimmed"
            }
        }

        val parsed = candidate.toHttpUrlOrNull()
            ?: throw UnsafeUrlException("Malformed feed URL: unable to parse address")

        if (parsed.scheme != "http" && parsed.scheme != "https") {
            throw UnsafeUrlException("Unsupported URL scheme '${parsed.scheme}'.")
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            throw UnsafeUrlException("URLs containing embedded credentials are not allowed")
        }
        if (parsed.host.isBlank()) {
            throw UnsafeUrlException("Malformed URL: missing host name")
        }

        return parsed
    }

    fun validateUrlTarget(
        url: HttpUrl,
        policy: FeedSecurityPolicy,
        dns: Dns = Dns.SYSTEM
    ) {
        if (url.scheme != "http" && url.scheme != "https") {
            throw UnsafeUrlException("Unsupported URL scheme '${url.scheme}'.")
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw UnsafeUrlException("URLs containing embedded credentials are not allowed")
        }

        val host = url.host.lowercase(Locale.US)
        if (host.isBlank()) {
            throw UnsafeUrlException("Malformed URL: missing host name")
        }

        if (policy.blockPrivateAndLoopbackHosts) {
            validateHostNameAndIps(host, dns)
        }
    }

    fun validateHostNameAndIps(host: String, dns: Dns = Dns.SYSTEM) {
        val normalized = host.lowercase(Locale.US).trimEnd('.')
        if (normalized in blockedHostnames ||
            normalized.endsWith(".localhost") ||
            normalized.endsWith(".local") ||
            normalized.endsWith(".internal") ||
            normalized.endsWith(".localdomain")
        ) {
            throw UnsafeUrlException("Blocked access to restricted local or internal host '$host'")
        }

        // Check literal IP or resolve via DNS
        val literalIp = parseLiteralIpIfPresent(normalized)
        if (literalIp != null) {
            if (isRestrictedAddress(literalIp)) {
                throw UnsafeUrlException("Blocked access to private or loopback IP address '$host'")
            }
            return
        }

        // Resolve hostnames so DNS records pointing to private/loopback/metadata IPs are rejected before connect
        val resolved = try {
            dns.lookup(normalized)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Let OkHttp's connect phase report UnknownHostException cleanly if offline/unresolvable
            emptyList()
        }
        for (addr in resolved) {
            if (isRestrictedAddress(addr)) {
                throw UnsafeUrlException("Blocked access to host '$host' resolving to restricted IP address")
            }
        }
    }

    private fun parseLiteralIpIfPresent(host: String): InetAddress? {
        val unwrapped = host.removePrefix("[").removeSuffix("]")
        val looksLikeIpv4 = unwrapped.all { it in '0'..'9' || it == '.' } && unwrapped.contains('.')
        val looksLikeIpv6 = unwrapped.contains(':')
        if (!looksLikeIpv4 && !looksLikeIpv6) return null
        return runCatching { InetAddress.getByName(unwrapped) }.getOrNull()
    }

    fun isRestrictedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }

        return when (address) {
            is Inet4Address -> isRestrictedIpv4Bytes(address.address)
            is Inet6Address -> {
                val bytes = address.address
                if (bytes.size != 16) return true
                // :: (unspecified) or ::1 (loopback)
                val allZeroPrefix = (0 until 15).all { bytes[it].toInt() == 0 }
                if (allZeroPrefix && (bytes[15].toInt() == 0 || bytes[15].toInt() == 1)) {
                    return true
                }
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                // fc00::/7 Unique Local Address
                if ((b0 and 0xFE) == 0xFC) return true
                // fe80::/10 Link-local
                if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true
                // ff00::/8 Multicast
                if (b0 == 0xFF) return true
                // IPv4-mapped IPv6 ::ffff:0:0/96
                val isV4Mapped = (0 until 10).all { bytes[it].toInt() == 0 } &&
                    (bytes[10].toInt() and 0xFF) == 0xFF &&
                    (bytes[11].toInt() and 0xFF) == 0xFF
                if (isV4Mapped) {
                    val v4 = bytes.copyOfRange(12, 16)
                    return isRestrictedIpv4Bytes(v4)
                }
                false
            }
            else -> true
        }
    }

    private fun isRestrictedIpv4Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        return when {
            b0 == 0 -> true // 0.0.0.0/8
            b0 == 10 -> true // 10.0.0.0/8 (RFC 1918)
            b0 == 100 && b1 in 64..127 -> true // 100.64.0.0/10 (CGNAT)
            b0 == 127 -> true // 127.0.0.0/8 (loopback)
            b0 == 169 && b1 == 254 -> true // 169.254.0.0/16 (link-local / cloud metadata)
            b0 == 172 && b1 in 16..31 -> true // 172.16.0.0/12 (RFC 1918)
            b0 == 192 && b1 == 0 && b2 == 0 -> true // 192.0.0.0/24
            b0 == 192 && b1 == 168 -> true // 192.168.0.0/16 (RFC 1918)
            b0 == 198 && b1 in 18..19 -> true // 198.18.0.0/15
            b0 >= 224 -> true // 224.0.0.0/4 multicast + 240.0.0.0/4 reserved
            else -> false
        }
    }
}
