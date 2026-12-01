package com.example.ui.navigation

import kotlinx.serialization.Serializable

sealed interface PulseRoute {
    @Serializable
    data object Feed : PulseRoute

    @Serializable
    data object Discover : PulseRoute

    @Serializable
    data object Saved : PulseRoute

    @Serializable
    data object History : PulseRoute

    @Serializable
    data object Settings : PulseRoute

    @Serializable
    data object Search : PulseRoute

    @Serializable
    data class Branches(val initialBranchId: Long? = null) : PulseRoute

    @Serializable
    data class Article(val articleId: String) : PulseRoute

    @Serializable
    data class Subscription(val subscriptionId: Long) : PulseRoute
}
