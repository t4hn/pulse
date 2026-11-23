package com.example

import android.app.Application
import com.example.data.local.PulseDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.FeedNetworkClient
import com.example.data.repository.PulseRepository

class PulseApplication : Application() {
    val database: PulseDatabase by lazy { PulseDatabase.getInstance(this) }
    val preferencesRepository: UserPreferencesRepository by lazy { UserPreferencesRepository(this) }
    val networkClient: FeedNetworkClient by lazy { FeedNetworkClient() }
    val repository: PulseRepository by lazy {
        PulseRepository(
            dao = database.pulseDao(),
            networkClient = networkClient,
            prefsRepo = preferencesRepository,
            database = database
        )
    }
}
