package com.nuvio.app.features.details

import android.content.Context
import android.content.SharedPreferences

actual object OmdbEpisodeRatingsStorage {
    private const val preferencesName = "nuvio_omdb_episode_ratings"
    private const val payloadKey = "omdb_episode_ratings_cache"

    @Volatile
    private var preferencesProvider: Lazy<SharedPreferences>? = null
    private val preferences: SharedPreferences?
        get() = preferencesProvider?.value

    fun initialize(context: Context) {
        val applicationContext = context.getApplicationContext()
        // Ratings are optional and loaded by the background detail-enrichment path.
        // Do not open their preference file during Activity startup.
        preferencesProvider = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            applicationContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        }
    }

    actual fun loadPayload(): String? =
        preferences?.getString(payloadKey, null)

    actual fun savePayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(payloadKey, payload)
            ?.apply()
    }
}
