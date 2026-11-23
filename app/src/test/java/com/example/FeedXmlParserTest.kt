package com.example

import com.example.data.network.FeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedXmlParserTest {

    @Test
    fun `rss parser preserves valid pubDate and sets null when missing or malformed`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Test Feed</title>
                <link>https://news.example.org</link>
                <item>
                  <title>Dated Story</title>
                  <link>https://news.example.org/dated</link>
                  <pubDate>Sun, 22 Nov 2026 14:30:00 +0200</pubDate>
                </item>
                <item>
                  <title>Undated Story</title>
                  <link>https://news.example.org/undated</link>
                  <description>No date metadata in this item.</description>
                </item>
                <item>
                  <title>Malformed Date Story</title>
                  <link>https://news.example.org/malformed</link>
                  <pubDate>Someday last week</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val feed = FeedParser.parse(xml, "https://news.example.org/rss.xml")
        assertEquals(3, feed.articles.size)

        val dated = feed.articles[0]
        assertEquals("Dated Story", dated.title)
        assertEquals(FeedParser.parseDate("2026-11-22T12:30:00Z"), dated.publishedAt)

        val undated = feed.articles[1]
        assertEquals("Undated Story", undated.title)
        assertNull(undated.publishedAt)
        assertNull(undated.updatedAt)

        val malformed = feed.articles[2]
        assertEquals("Malformed Date Story", malformed.title)
        assertNull(malformed.publishedAt)
    }

    @Test
    fun `atom parser handles published, updated fallback only when published omitted, and malformed published`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom Feed</title>
              <entry>
                <title>Published And Updated</title>
                <id>tag:example.org,2026:1</id>
                <link rel="alternate" href="https://atom.example.org/1"/>
                <published>2026-11-20T08:00:00Z</published>
                <updated>2026-11-21T09:00:00Z</updated>
              </entry>
              <entry>
                <title>Only Updated</title>
                <id>tag:example.org,2026:2</id>
                <link rel="alternate" href="/2"/>
                <updated>2026-11-19T12:00:00-05:00</updated>
              </entry>
              <entry>
                <title>Malformed Published</title>
                <id>tag:example.org,2026:3</id>
                <link rel="alternate" href="/3"/>
                <published>bad-timestamp</published>
                <updated>2026-11-22T10:00:00Z</updated>
              </entry>
              <entry>
                <title>No Dates At All</title>
                <id>tag:example.org,2026:4</id>
                <link rel="alternate" href="/4"/>
              </entry>
            </feed>
        """.trimIndent()

        val feed = FeedParser.parse(xml, "https://atom.example.org/feed.atom")
        assertEquals(4, feed.articles.size)

        val e1 = feed.articles[0]
        assertEquals(FeedParser.parseDate("2026-11-20T08:00:00Z"), e1.publishedAt)
        assertEquals(FeedParser.parseDate("2026-11-21T09:00:00Z"), e1.updatedAt)

        val e2 = feed.articles[1]
        assertEquals("https://atom.example.org/2", e2.url)
        assertEquals(FeedParser.parseDate("2026-11-19T17:00:00Z"), e2.publishedAt)

        val e3 = feed.articles[2]
        assertNull(e3.publishedAt)
        assertNotNull(e3.updatedAt)

        val e4 = feed.articles[3]
        assertNull(e4.publishedAt)
        assertNull(e4.updatedAt)
    }
}
