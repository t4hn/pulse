package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.BranchNameUtils

@Database(
    entities = [
        BranchEntity::class,
        SubscriptionEntity::class,
        SubscriptionBranchCrossRef::class,
        CustomFeedEntity::class,
        ArticleEntity::class,
        ArticleSubscriptionEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun pulseDao(): PulseDao

    companion object {
        @Volatile
        private var INSTANCE: PulseDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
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

                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_subscriptionId` ON `articles` (`subscriptionId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_articles_canonicalKey` ON `articles` (`canonicalKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_publishedAt` ON `articles` (`publishedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_fetchedAt` ON `articles` (`fetchedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_updatedAt` ON `articles` (`updatedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isRead` ON `articles` (`isRead`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isBookmarked_bookmarkedAt` ON `articles` (`isBookmarked`, `bookmarkedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_lastOpenedAt` ON `articles` (`lastOpenedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_engagementScore` ON `articles` (`engagementScore`)")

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

        /**
         * Deliberate v2 -> v3 migration:
         * - Evolves existing `categories` into user-defined `branches` with normalized //slug handles
         *   (e.g., "Technology" -> `technology`, "World News" -> `worldnews`,
         *   "Australian News" -> `australia`, "Science & Space" -> `science`) while preserving IDs.
         * - Migrates `subscription_category_cross_ref` -> `subscription_branch_cross_ref`.
         * - Evolves `custom_feeds.categoryIdsCsv` -> `branchIdsCsv`.
         * - Leaves `subscriptions`, `articles`, `article_subscriptions`, bookmarks, reading history,
         *   and read/unread states completely intact.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `branches` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `slug` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_branches_slug` ON `branches` (`slug`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_branches_name` ON `branches` (`name`)")

                val usedSlugs = mutableSetOf<String>()
                db.query(
                    "SELECT id, name, sortOrder, isDefault, createdAt FROM categories ORDER BY sortOrder ASC, id ASC"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val name = cursor.getString(1)
                        val sortOrder = cursor.getInt(2)
                        val isDefault = cursor.getInt(3)
                        val createdAt = cursor.getLong(4)

                        var baseSlug = BranchNameUtils.normalizeSlug(name)
                        if (baseSlug.isEmpty() || BranchNameUtils.isReservedSlug(baseSlug)) {
                            baseSlug = "branch$id"
                        }
                        var candidateSlug = baseSlug
                        var suffix = 2
                        while (!usedSlugs.add(candidateSlug.lowercase())) {
                            candidateSlug = "${baseSlug}_$suffix"
                            suffix++
                        }

                        db.execSQL(
                            "INSERT INTO `branches` (`id`, `slug`, `name`, `sortOrder`, `isDefault`, `createdAt`) VALUES (?, ?, ?, ?, ?, ?)",
                            arrayOf<Any>(id, candidateSlug, name, sortOrder, isDefault, createdAt)
                        )
                    }
                }

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subscription_branch_cross_ref` (
                        `subscriptionId` INTEGER NOT NULL,
                        `branchId` INTEGER NOT NULL,
                        PRIMARY KEY(`subscriptionId`, `branchId`),
                        FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`branchId`) REFERENCES `branches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subscription_branch_cross_ref_subscriptionId` ON `subscription_branch_cross_ref` (`subscriptionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subscription_branch_cross_ref_branchId` ON `subscription_branch_cross_ref` (`branchId`)")

                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `subscription_branch_cross_ref` (`subscriptionId`, `branchId`)
                    SELECT sc.`subscriptionId`, sc.`categoryId`
                    FROM `subscription_category_cross_ref` sc
                    INNER JOIN `subscriptions` s ON s.`id` = sc.`subscriptionId`
                    INNER JOIN `branches` b ON b.`id` = sc.`categoryId`
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_feeds_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `branchIdsCsv` TEXT NOT NULL,
                        `subscriptionIdsCsv` TEXT NOT NULL,
                        `unreadOnly` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `custom_feeds_new` (`id`, `name`, `branchIdsCsv`, `subscriptionIdsCsv`, `unreadOnly`, `createdAt`)
                    SELECT `id`, `name`, `categoryIdsCsv`, `subscriptionIdsCsv`, `unreadOnly`, `createdAt`
                    FROM `custom_feeds`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `custom_feeds`")
                db.execSQL("ALTER TABLE `custom_feeds_new` RENAME TO `custom_feeds`")

                db.execSQL("DROP TABLE IF EXISTS `subscription_category_cross_ref`")
                db.execSQL("DROP TABLE IF EXISTS `categories`")
            }
        }

        fun getInstance(context: Context): PulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseDatabase::class.java,
                    "pulse_reader.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
