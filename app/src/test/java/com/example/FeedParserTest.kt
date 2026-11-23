package com.example

import com.example.data.network.FeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FeedParserTest {

    @Test
    fun `parses RFC 822 and ISO 8601 dates to identical UTC epoch millis`() {
        val rfc = FeedParser.parseDate("Sun, 22 Nov 2026 10:00:00 GMT")
        val isoUtc = FeedParser.parseDate("2026-11-22T10:00:00Z")
        val isoPlusTwo = FeedParser.parseDate("2026-11-22T12:00:00+02:00")
        val rfcMinusFive = FeedParser.parseDate("Sun, 22 Nov 2026 05:00:00 -0500")
        val rfcEst = FeedParser.parseDate("Sun, 22 Nov 2026 05:00:00 EST")

        assertNotNull(rfc)
        assertEquals(rfc, isoUtc)
        assertEquals(rfc, isoPlusTwo)
        assertEquals(rfc, rfcMinusFive)
        assertEquals(rfc, rfcEst)
    }

    @Test
    fun `parses fractional seconds without misinterpreting microseconds as extra seconds`() {
        val base = FeedParser.parseDate("2026-11-22T10:00:00Z")!!
        val micro = FeedParser.parseDate("2026-11-22T10:00:00.123456Z")!!
        val singleDigit = FeedParser.parseDate("2026-11-22T10:00:00.5+00:00")!!

        assertEquals(base + 123L, micro)
        assertEquals(base + 500L, singleDigit)
    }

    @Test
    fun `missing or malformed dates return null instead of current time`() {
        assertNull(FeedParser.parseDate(null))
        assertNull(FeedParser.parseDate(""))
        assertNull(FeedParser.parseDate("   "))
        assertNull(FeedParser.parseDate("not a valid date"))
        assertNull(FeedParser.parseDate("yesterday"))
        assertNull(FeedParser.parseDate("2026-13-45T99:00:00Z"))
        assertNull(FeedParser.parseDate("2026-11-22T10:00:00Z unexpected-suffix"))
        assertNull(FeedParser.parseDate("Sun, 32 Nov 2026 10:00:00 GMT"))
    }

    @Test
    fun `resolves relative URLs and blocks unsafe script or file schemes`() {
        assertEquals(
            "https://indie.example.org/articles/minimalist-readers",
            FeedParser.resolveUrl("https://indie.example.org/atom.xml", "/articles/minimalist-readers")
        )
        assertEquals(
            "https://cdn.example.org/hero.png",
            FeedParser.resolveUrl("https://example.org/feed.xml", "//cdn.example.org/hero.png")
        )
        assertEquals("", FeedParser.resolveUrl("https://example.org/feed.xml", "javascript:alert(1)"))
        assertEquals("", FeedParser.resolveUrl("https://example.org/feed.xml", "data:text/html,<script>"))
        assertEquals("", FeedParser.resolveUrl("https://example.org/feed.xml", "file:///etc/passwd"))
        assertEquals("", FeedParser.resolveUrl("https://example.org/feed.xml", "vbscript:msgbox(1)"))
    }

    @Test
    fun `canonicalizeUrl deduplicates equivalent URLs without merging distinct articles`() {
        val urlA = "https://www.example.com/news/story/?utm_source=rss&utm_medium=feed&id=42#top"
        val urlB = "http://example.com/news/story?id=42&fbclid=abc123"
        assertEquals(FeedParser.canonicalizeUrl(urlA), FeedParser.canonicalizeUrl(urlB))

        // Distinct meaningful query parameters remain separate
        val id1 = FeedParser.canonicalizeUrl("https://example.com/news/story?id=1")
        val id2 = FeedParser.canonicalizeUrl("https://example.com/news/story?id=2")
        assertNotEquals(id1, id2)

        // Case-sensitive path segments remain distinct
        val upperPath = FeedParser.canonicalizeUrl("https://example.com/PostA")
        val lowerPath = FeedParser.canonicalizeUrl("https://example.com/posta")
        assertNotEquals(upperPath, lowerPath)

        // Default port 443 / 80 vs explicit non-default port
        assertEquals(
            FeedParser.canonicalizeUrl("https://example.com:443/feed"),
            FeedParser.canonicalizeUrl("http://example.com:80/feed/")
        )
        assertNotEquals(
            FeedParser.canonicalizeUrl("https://example.com/feed"),
            FeedParser.canonicalizeUrl("https://example.com:8443/feed")
        )
    }

    @Test
    fun `sha256 produces deterministic article identifiers`() {
        val a = FeedParser.sha256("https://example.com/post")
        val b = FeedParser.sha256("https://example.com/post")
        assertEquals(64, a.length)
        assertEquals(a, b)
    }
}
