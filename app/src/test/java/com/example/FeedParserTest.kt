package com.example

import com.example.data.network.FeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class FeedParserTest {

    @Test
    fun `parses RFC 822 and ISO 8601 dates`() {
        val rfc = FeedParser.parseDate("Sun, 22 Nov 2026 10:00:00 GMT")
        val iso = FeedParser.parseDate("2026-11-22T10:00:00Z")
        assertNotNull(rfc)
        assertNotNull(iso)
        assertEquals(rfc, iso)
    }

    @Test
    fun `resolves relative and protocol-relative URLs`() {
        assertEquals(
            "https://indie.example.org/articles/minimalist-readers",
            FeedParser.resolveUrl("https://indie.example.org/atom.xml", "/articles/minimalist-readers")
        )
        assertEquals(
            "https://cdn.example.org/hero.png",
            FeedParser.resolveUrl("https://example.org/feed.xml", "//cdn.example.org/hero.png")
        )
    }

    @Test
    fun `canonicalizeUrl strips tracking parameters for deduplication`() {
        val urlA = "https://www.example.com/news/story/?utm_source=rss&utm_medium=feed&id=42"
        val urlB = "https://example.com/news/story?id=42&fbclid=abc123"
        assertEquals(FeedParser.canonicalizeUrl(urlA), FeedParser.canonicalizeUrl(urlB))
    }

    @Test
    fun `sha256 produces deterministic article identifiers`() {
        val a = FeedParser.sha256("1|https://example.com/post")
        val b = FeedParser.sha256("1|https://example.com/post")
        assertEquals(64, a.length)
        assertEquals(a, b)
    }
}
