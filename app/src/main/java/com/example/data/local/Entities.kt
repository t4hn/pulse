package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "branches",
    indices = [
        Index(value = ["slug"], unique = true),
        Index(value = ["name"], unique = true)
    ]
)
data class BranchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val slug: String,
    val name: String,
    val sortOrder: Int = 0,
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "subscriptions",
    indices = [Index(value = ["feedUrl"], unique = true)]
)
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val customTitle: String? = null,
    val feedUrl: String,
    val siteUrl: String? = null,
    val description: String? = null,
    val isPaused: Boolean = false,
    val lastSyncedAt: Long? = null,
    val lastSuccessfulSyncAt: Long? = null,
    val lastError: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "subscription_branch_cross_ref",
    primaryKeys = ["subscriptionId", "branchId"],
    foreignKeys = [
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = BranchEntity::class,
            parentColumns = ["id"],
            childColumns = ["branchId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["subscriptionId"]),
        Index(value = ["branchId"])
    ]
)
data class SubscriptionBranchCrossRef(
    val subscriptionId: Long,
    val branchId: Long
)

data class SubscriptionWithBranches(
    @Embedded val subscription: SubscriptionEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = SubscriptionBranchCrossRef::class,
            parentColumn = "subscriptionId",
            entityColumn = "branchId"
        )
    )
    val branches: List<BranchEntity>
)

@Entity(tableName = "custom_feeds")
data class CustomFeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val branchIdsCsv: String = "",
    val subscriptionIdsCsv: String = "",
    val unreadOnly: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "articles",
    foreignKeys = [
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["subscriptionId"]),
        Index(value = ["canonicalKey"], unique = true),
        Index(value = ["publishedAt"]),
        Index(value = ["fetchedAt"]),
        Index(value = ["updatedAt"]),
        Index(value = ["isRead"]),
        Index(value = ["isBookmarked", "bookmarkedAt"]),
        Index(value = ["lastOpenedAt"]),
        Index(value = ["engagementScore"])
    ]
)
data class ArticleEntity(
    @PrimaryKey val id: String,
    val canonicalKey: String,
    val subscriptionId: Long?,
    val sourceNameSnapshot: String? = null,
    val title: String,
    val url: String,
    val excerpt: String?,
    val contentHtml: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val publishedAt: Long?,
    val updatedAt: Long?,
    val fetchedAt: Long,
    val isRead: Boolean = false,
    val isBookmarked: Boolean = false,
    val bookmarkedAt: Long? = null,
    val lastOpenedAt: Long? = null,
    val engagementScore: Int? = null
)

@Entity(
    tableName = "article_subscriptions",
    primaryKeys = ["articleId", "subscriptionId"],
    foreignKeys = [
        ForeignKey(
            entity = ArticleEntity::class,
            parentColumns = ["id"],
            childColumns = ["articleId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["articleId"]),
        Index(value = ["subscriptionId"]),
        Index(value = ["discoveredAt"])
    ]
)
data class ArticleSubscriptionEntity(
    val articleId: String,
    val subscriptionId: Long,
    val guidInFeed: String? = null,
    val urlInFeed: String,
    val discoveredAt: Long
)

data class ArticleWithSources(
    @Embedded val article: ArticleEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = ArticleSubscriptionEntity::class,
            parentColumn = "articleId",
            entityColumn = "subscriptionId"
        )
    )
    val subscriptions: List<SubscriptionEntity>
)

data class SubscriptionUnreadCount(
    val subscriptionId: Long,
    val unreadCount: Int
)

data class BranchUnreadCount(
    val branchId: Long,
    val unreadCount: Int
)
