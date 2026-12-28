package com.nuvio.app.features.details

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OmdbEpisodeRatingsStorageTest {
    @Test
    fun initializationDoesNotOpenDiskCacheUntilFirstRead() {
        val app = RuntimeEnvironment.getApplication()
        val backing = app.getSharedPreferences("nuvio_omdb_episode_ratings", Context.MODE_PRIVATE)
        val payloadKey = "omdb_episode_ratings_cache"
        backing.edit().clear().putString(payloadKey, "cached ratings").commit()
        val context = RecordingContext(app)

        OmdbEpisodeRatingsStorage.initialize(context)
        assertEquals(0, context.opens)
        assertEquals("cached ratings", OmdbEpisodeRatingsStorage.loadPayload())
        assertEquals(1, context.opens)
        OmdbEpisodeRatingsStorage.savePayload("updated ratings")
        assertEquals("updated ratings", backing.getString(payloadKey, null))
        assertEquals(1, context.opens)

        // Activity recreation still rebinds the app context. Another caller can clear the
        // backing preferences before demand without leaving a stale decoded snapshot.
        val nextContext = RecordingContext(app)
        OmdbEpisodeRatingsStorage.initialize(nextContext)
        backing.edit().clear().commit()
        assertEquals(0, nextContext.opens)
        assertNull(OmdbEpisodeRatingsStorage.loadPayload())
        assertEquals(1, nextContext.opens)
    }

    @Test
    fun firstWriteAlsoOpensExactlyOnce() {
        val app = RuntimeEnvironment.getApplication()
        val backing = app.getSharedPreferences("nuvio_omdb_episode_ratings", Context.MODE_PRIVATE)
        val payloadKey = "omdb_episode_ratings_cache"
        backing.edit().clear().commit()
        val context = RecordingContext(app)

        OmdbEpisodeRatingsStorage.initialize(context)
        assertEquals(0, context.opens)
        OmdbEpisodeRatingsStorage.savePayload("new ratings")
        assertEquals("new ratings", backing.getString(payloadKey, null))
        assertEquals("new ratings", OmdbEpisodeRatingsStorage.loadPayload())
        assertEquals(1, context.opens)
    }

    private class RecordingContext(base: Context) : ContextWrapper(base) {
        var opens = 0
            private set
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            opens++
            return super.getSharedPreferences(name, mode)
        }
    }
}
