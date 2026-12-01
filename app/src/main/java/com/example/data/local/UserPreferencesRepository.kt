package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.FeedDensity
import com.example.model.FeedSortOrder
import com.example.model.LandingDestination
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pulseDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulse_preferences")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val FEED_DENSITY = stringPreferencesKey("feed_density")
        val DEFAULT_SORT = stringPreferencesKey("default_sort")
        val SHOW_THUMBNAILS = booleanPreferencesKey("show_thumbnails")
        val SHOW_DESCRIPTIONS = booleanPreferencesKey("show_descriptions")
        val SHOW_TIMESTAMPS = booleanPreferencesKey("show_timestamps")
        val AUTO_MARK_READ_ON_OPEN = booleanPreferencesKey("auto_mark_read_on_open")
        val AUTO_MARK_READ_ON_SCROLL = booleanPreferencesKey("auto_mark_read_on_scroll")
        val DEFAULT_LANDING = stringPreferencesKey("default_landing")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val BACKGROUND_REFRESH_HOURS = intPreferencesKey("background_refresh_hours")
        val INITIAL_SEED_DONE = booleanPreferencesKey("initial_seed_done")
    }

    val preferencesFlow: Flow<UserPreferences> = context.pulseDataStore.data.map { prefs ->
        val sortOrder = when (val rawSort = prefs[Keys.DEFAULT_SORT]) {
            null -> FeedSortOrder.HOT
            "POPULAR", "HOT" -> FeedSortOrder.HOT
            "NEWEST_FIRST", "NEW" -> FeedSortOrder.NEW
            else -> runCatching { FeedSortOrder.valueOf(rawSort) }.getOrDefault(FeedSortOrder.HOT)
        }
        UserPreferences(
            feedDensity = prefs[Keys.FEED_DENSITY]?.let { runCatching { FeedDensity.valueOf(it) }.getOrNull() }
                ?: FeedDensity.COMPACT,
            defaultSortOrder = sortOrder,
            showThumbnails = prefs[Keys.SHOW_THUMBNAILS] ?: true,
            showDescriptions = prefs[Keys.SHOW_DESCRIPTIONS] ?: true,
            showTimestamps = prefs[Keys.SHOW_TIMESTAMPS] ?: true,
            autoMarkReadOnOpen = prefs[Keys.AUTO_MARK_READ_ON_OPEN] ?: true,
            autoMarkReadOnScroll = prefs[Keys.AUTO_MARK_READ_ON_SCROLL] ?: false,
            defaultLandingDestination = prefs[Keys.DEFAULT_LANDING]?.let {
                runCatching { LandingDestination.valueOf(it) }.getOrNull()
            } ?: LandingDestination.FEED,
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.DARK,
            backgroundRefreshHours = prefs[Keys.BACKGROUND_REFRESH_HOURS] ?: 4
        )
    }

    val isInitialSeedDone: Flow<Boolean> = context.pulseDataStore.data.map { prefs ->
        prefs[Keys.INITIAL_SEED_DONE] ?: false
    }

    suspend fun markInitialSeedDone() {
        context.pulseDataStore.edit { it[Keys.INITIAL_SEED_DONE] = true }
    }

    suspend fun setFeedDensity(density: FeedDensity) {
        context.pulseDataStore.edit { it[Keys.FEED_DENSITY] = density.name }
    }

    suspend fun setDefaultSortOrder(sortOrder: FeedSortOrder) {
        context.pulseDataStore.edit { it[Keys.DEFAULT_SORT] = sortOrder.name }
    }

    suspend fun setShowThumbnails(show: Boolean) {
        context.pulseDataStore.edit { it[Keys.SHOW_THUMBNAILS] = show }
    }

    suspend fun setShowDescriptions(show: Boolean) {
        context.pulseDataStore.edit { it[Keys.SHOW_DESCRIPTIONS] = show }
    }

    suspend fun setShowTimestamps(show: Boolean) {
        context.pulseDataStore.edit { it[Keys.SHOW_TIMESTAMPS] = show }
    }

    suspend fun setAutoMarkReadOnOpen(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.AUTO_MARK_READ_ON_OPEN] = enabled }
    }

    suspend fun setAutoMarkReadOnScroll(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.AUTO_MARK_READ_ON_SCROLL] = enabled }
    }

    suspend fun setDefaultLandingDestination(destination: LandingDestination) {
        context.pulseDataStore.edit { it[Keys.DEFAULT_LANDING] = destination.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.pulseDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setBackgroundRefreshHours(hours: Int) {
        context.pulseDataStore.edit { it[Keys.BACKGROUND_REFRESH_HOURS] = hours }
    }
}
