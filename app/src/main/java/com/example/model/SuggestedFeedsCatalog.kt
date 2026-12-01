package com.example.model

object SuggestedFeedsCatalog {
    val defaultBranchNames = listOf(
        "World News",
        "Technology",
        "Australia",
        "Funny",
        "Gaming",
        "Science",
        "Entertainment",
        "General"
    )

    val directory: List<SuggestedFeed> = listOf(
        // Technology (//technology)
        SuggestedFeed(
            title = "Ars Technica",
            feedUrl = "https://feeds.arstechnica.com/arstechnica/index",
            siteUrl = "https://arstechnica.com",
            branchName = "Technology",
            description = "Deep-dive technology news, science, policy, and hardware reviews.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "Hacker News",
            feedUrl = "https://hnrss.org/frontpage",
            siteUrl = "https://news.ycombinator.com",
            branchName = "Technology",
            description = "Front-page programming, startup, and computer science links.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "Lobste.rs",
            feedUrl = "https://lobste.rs/rss",
            siteUrl = "https://lobste.rs",
            branchName = "Technology",
            description = "Computing-focused link aggregator and engineering discussions.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "The Verge",
            feedUrl = "https://www.theverge.com/rss/index.xml",
            siteUrl = "https://www.theverge.com",
            branchName = "Technology",
            description = "Consumer tech, platforms, culture, and product reporting.",
            starterDefault = false
        ),
        SuggestedFeed(
            title = "Simon Willison's Weblog",
            feedUrl = "https://simonwillison.net/atom/everything/",
            siteUrl = "https://simonwillison.net",
            branchName = "Technology",
            description = "Independent software engineering notes, databases, and web tooling.",
            starterDefault = false
        ),

        // Science (//science)
        SuggestedFeed(
            title = "NASA Breaking News",
            feedUrl = "https://www.nasa.gov/rss/dyn/breaking_news.rss",
            siteUrl = "https://www.nasa.gov",
            branchName = "Science",
            description = "Official NASA mission updates, launches, and spaceflight news.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "Quanta Magazine",
            feedUrl = "https://api.quantamagazine.org/feed/",
            siteUrl = "https://www.quantamagazine.org",
            branchName = "Science",
            description = "Illuminating journalism on physics, mathematics, biology, and CS.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "Space.com",
            feedUrl = "https://www.space.com/feeds/all",
            siteUrl = "https://www.space.com",
            branchName = "Science",
            description = "Astronomy, skywatching, astrophysics, and space exploration.",
            starterDefault = false
        ),

        // Gaming (//gaming)
        SuggestedFeed(
            title = "PC Gamer",
            feedUrl = "https://www.pcgamer.com/rss/",
            siteUrl = "https://www.pcgamer.com",
            branchName = "Gaming",
            description = "PC gaming news, hardware benchmarks, and critical reviews.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "Eurogamer",
            feedUrl = "https://www.eurogamer.net/feed",
            siteUrl = "https://www.eurogamer.net",
            branchName = "Gaming",
            description = "European video game reporting, Digital Foundry analysis, and reviews.",
            starterDefault = false
        ),
        SuggestedFeed(
            title = "Rock Paper Shotgun",
            feedUrl = "https://www.rockpapershotgun.com/feed",
            siteUrl = "https://www.rockpapershotgun.com",
            branchName = "Gaming",
            description = "Independent PC gaming criticism, strategy, and indie spotlights.",
            starterDefault = false
        ),

        // World News (//worldnews)
        SuggestedFeed(
            title = "BBC World News",
            feedUrl = "https://feeds.bbci.co.uk/news/world/rss.xml",
            siteUrl = "https://www.bbc.com/news/world",
            branchName = "World News",
            description = "Global breaking news and international reporting from BBC News.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "NPR News",
            feedUrl = "https://feeds.npr.org/1001/rss.xml",
            siteUrl = "https://www.npr.org",
            branchName = "World News",
            description = "US and international journalism from National Public Radio.",
            starterDefault = false
        ),
        SuggestedFeed(
            title = "The Guardian World",
            feedUrl = "https://www.theguardian.com/world/rss",
            siteUrl = "https://www.theguardian.com/world",
            branchName = "World News",
            description = "International news, geopolitics, and investigative reporting.",
            starterDefault = false
        ),

        // Australia (//australia)
        SuggestedFeed(
            title = "ABC News Australia",
            feedUrl = "https://www.abc.net.au/news/feed/2942460/rss.xml",
            siteUrl = "https://www.abc.net.au/news",
            branchName = "Australia",
            description = "Top Australian national, state, and regional stories from the ABC.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "The Guardian Australia",
            feedUrl = "https://www.theguardian.com/au/rss",
            siteUrl = "https://www.theguardian.com/au",
            branchName = "Australia",
            description = "Australian politics, environment, economy, and culture.",
            starterDefault = false
        ),

        // Funny (//funny)
        SuggestedFeed(
            title = "xkcd",
            feedUrl = "https://xkcd.com/atom.xml",
            siteUrl = "https://xkcd.com",
            branchName = "Funny",
            description = "A webcomic of romance, sarcasm, math, and language.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "The Onion",
            feedUrl = "https://theonion.com/feed/",
            siteUrl = "https://theonion.com",
            branchName = "Funny",
            description = "Satirical news, commentary, and cultural parody.",
            starterDefault = false
        ),

        // Entertainment (//entertainment)
        SuggestedFeed(
            title = "Polygon",
            feedUrl = "https://www.polygon.com/rss/index.xml",
            siteUrl = "https://www.polygon.com",
            branchName = "Entertainment",
            description = "Film, television, comics, tabletop, and gaming culture.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "IndieWire",
            feedUrl = "https://www.indiewire.com/feed/",
            siteUrl = "https://www.indiewire.com",
            branchName = "Entertainment",
            description = "Independent cinema, television criticism, and festival coverage.",
            starterDefault = false
        ),

        // General (//general)
        SuggestedFeed(
            title = "Kottke.org",
            feedUrl = "https://feeds.kottke.org/main",
            siteUrl = "https://kottke.org",
            branchName = "General",
            description = "Curated essays, design, science, art, and cultural oddities since 1998.",
            starterDefault = true
        ),
        SuggestedFeed(
            title = "Aeon",
            feedUrl = "https://aeon.co/feed.rss",
            siteUrl = "https://aeon.co",
            branchName = "General",
            description = "Long-form essays on philosophy, psychology, society, and ideas.",
            starterDefault = false
        )
    )
}
