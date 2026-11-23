package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CategoryEntity::class,
        SubscriptionEntity::class,
        SubscriptionCategoryCrossRef::class,
        CustomFeedEntity::class,
        ArticleEntity::class,
        ArticleSubscriptionEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun pulseDao(): PulseDao

    companion object {
        @Volatile
        private var INSTANCE: PulseDatabase? = null

        /**
         * Deliberate v1 -> v2 migration:
         * - Preserves existing article rows, bookmarks, reading history, read/unread states,
         *   and existing publication/update timestamps verbatim (since v1 did not track whether
         *   a timestamp was synthesized vs parsed, we avoid falsely nullifying genuinely fresh items).
         * - Deduplicates any rare concurrent-sync v1 duplicate canonicalKey entries by merging
         *   read/bookmark/history states onto a single canonical article and preserving all
         *   subscription links in the new article_subscriptions junction table.
         * - Changes articles.subscriptionId FK to ON DELETE SET NULL and adds sourceNameSnapshot
         *   so deleting one subscription preserves articles shared with other subscriptions or
         *   retained in Saved/History.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Identify canonical winner per canonicalKey and merge user states
                db.execSQL(
                    """
                    CREATE TEMP TABLE _v1_canonical_winners AS
                    SELECT
                        a.canonicalKey AS canonicalKey,
                        (
                            SELECT a2.id
                            FROM articles a2
                            WHERE a2.canonicalKey = a.canonicalKey
                            ORDER BY a2.isBookmarked DESC, (a2.lastOpenedAt IS NOT NULL) DESC, a2.fetchedAt ASC, a2.rowid ASC
                            LIMIT 1
                        ) AS winnerId,
                        MAX(a.isRead) AS mergedRead,
                        MAX(a.isBookmarked) AS mergedBookmarked,
                        MAX(a.bookmarkedAt) AS mergedBookmarkedAt,
                        MAX(a.lastOpenedAt) AS mergedLastOpenedAt
                    FROM articles a
                    GROUP BY a.canonicalKey
                    """.trimIndent()
                )

                // 2. Capture all (winnerId, subscriptionId) links before rebuilding articles
                db.execSQL(
                    """
                    CREATE TEMP TABLE _v1_article_links AS
                    SELECT
                        w.winnerId AS articleId,
                        a.subscriptionId AS subscriptionId,
                        a.url AS urlInFeed,
                        MIN(a.fetchedAt) AS discoveredAt
                    FROM articles a
                    INNER JOIN _v1_canonical_winners w ON w.canonicalKey = a.canonicalKey
                    GROUP BY w.winnerId, a.subscriptionId
                    """.trimIndent()
                )

                // 3. Rebuild articles table with nullable publishedAt/updatedAt, sourceNameSnapshot, and SET NULL FK
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `articles_new` (
                        `id` TEXT NOT NULL,
                        `canonicalKey` TEXT NOT NULL,
                        `subscriptionId` INTEGER,
                        `sourceNameSnapshot` TEXT,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `excerpt` TEXT,
                        `contentHtml` TEXT,
                        `author` TEXT,
                        `thumbnailUrl` TEXT,
                        `publishedAt` INTEGER,
                        `updatedAt` INTEGER,
                        `fetchedAt` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `isBookmarked` INTEGER NOT NULL,
                        `bookmarkedAt` INTEGER,
                        `lastOpenedAt` INTEGER,
                        `engagementScore` INTEGER,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    INSERT INTO `articles_new` (
                        `id`, `canonicalKey`, `subscriptionId`, `sourceNameSnapshot`,
                        `title`, `url`, `excerpt`, `contentHtml`, `author`, `thumbnailUrl`,
                        `publishedAt`, `updatedAt`, `fetchedAt`,
                        `isRead`, `isBookmarked`, `bookmarkedAt`, `lastOpenedAt`, `engagementScore`
                    )
                    SELECT
                        a.id,
                        a.canonicalKey,
                        a.subscriptionId,
                        (
                            SELECT COALESCE(NULLIF(s.customTitle, ''), s.title)
                            FROM subscriptions s
                            WHERE s.id = a.subscriptionId
                        ),
                        a.title,
                        a.url,
                        a.excerpt,
                        a.contentHtml,
                        a.author,
                        a.thumbnailUrl,
                        a.publishedAt,
                        a.updatedAt,
                        a.fetchedAt,
                        w.mergedRead,
                        w.mergedBookmarked,
                        w.mergedBookmarkedAt,
                        w.mergedLastOpenedAt,
                        a.engagementScore
                    FROM articles a
                    INNER JOIN _v1_canonical_winners w ON w.winnerId = a.id
                    """.trimIndent()
                )

                db.execSQL("DROP TABLE `articles`")
                db.execSQL("ALTER TABLE `articles_new` RENAME TO `articles`")

                // 4. Recreate indexes matching Room @Entity indices exactly
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_subscriptionId` ON `articles` (`subscriptionId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_articles_canonicalKey` ON `articles` (`canonicalKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_publishedAt` ON `articles` (`publishedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_fetchedAt` ON `articles` (`fetchedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_updatedAt` ON `articles` (`updatedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isRead` ON `articles` (`isRead`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isBookmarked_bookmarkedAt` ON `articles` (`isBookmarked`, `bookmarkedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_lastOpenedAt` ON `articles` (`lastOpenedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_engagementScore` ON `articles` (`engagementScore`)")

                // 5. Create article_subscriptions junction table and populate existing links
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `article_subscriptions` (
                        `articleId` TEXT NOT NULL,
                        `subscriptionId` INTEGER NOT NULL,
                        `guidInFeed` TEXT,
                        `urlInFeed` TEXT NOT NULL,
                        `discoveredAt` INTEGER NOT NULL,
                        PRIMARY KEY(`articleId`, `subscriptionId`),
                        FOREIGN KEY(`articleId`) REFERENCES `articles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_article_subscriptions_articleId` ON `article_subscriptions` (`articleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_article_subscriptions_subscriptionId` ON `article_subscriptions` (`subscriptionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_article_subscriptions_discoveredAt` ON `article_subscriptions` (`discoveredAt`)")

                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `article_subscriptions` (`articleId`, `subscriptionId`, `guidInFeed`, `urlInFeed`, `discoveredAt`)
                    SELECT articleId, subscriptionId, NULL, urlInFeed, discoveredAt
                    FROM _v1_article_links
                    """.trimIndent()
                )

                db.execSQL("DROP TABLE IF EXISTS _v1_article_links")
                db.execSQL("DROP TABLE IF EXISTS _v1_canonical_winners")
            }
        }

        fun getInstance(context: Context): PulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseDatabase::class.java,
                    "pulse_reader.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
