package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "categories",
    indices = [Index(value = ["name"], unique = true)]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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
    tableName = "subscription_category_cross_ref",
    primaryKeys = ["subscriptionId", "categoryId"],
    foreignKeys = [
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["subscriptionId"]),
        Index(value = ["categoryId"])
    ]
)
data class SubscriptionCategoryCrossRef(
    val subscriptionId: Long,
    val categoryId: Long
)

data class SubscriptionWithCategories(
    @Embedded val subscription: SubscriptionEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = SubscriptionCategoryCrossRef::class,
            parentColumn = "subscriptionId",
            entityColumn = "categoryId"
        )
    )
    val categories: List<CategoryEntity>
)

@Entity(tableName = "custom_feeds")
data class CustomFeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val categoryIdsCsv: String = "",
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
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["subscriptionId"]),
        Index(value = ["canonicalKey"]),
        Index(value = ["publishedAt"]),
        Index(value = ["isRead"]),
        Index(value = ["isBookmarked"]),
        Index(value = ["lastOpenedAt"])
    ]
)
data class ArticleEntity(
    @PrimaryKey val id: String,
    val canonicalKey: String,
    val subscriptionId: Long,
    val title: String,
    val url: String,
    val excerpt: String?,
    val contentHtml: String?,
    val author: String?,
    val thumbnailUrl: String?,
    val publishedAt: Long,
    val updatedAt: Long,
    val fetchedAt: Long,
    val isRead: Boolean = false,
    val isBookmarked: Boolean = false,
    val bookmarkedAt: Long? = null,
    val lastOpenedAt: Long? = null,
    val engagementScore: Int? = null
)
