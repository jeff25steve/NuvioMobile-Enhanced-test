package com.nuvio.app.features.streams

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.nuvio.app.features.profiles.ProfileRepository
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BingeGroupCacheStorageTest {
    private lateinit var preferences: RecordingPreferences

    @BeforeTest
    fun initialize() {
        ProfileRepository.clearInMemory()
        val context = RuntimeEnvironment.getApplication()
        val stored = context.getSharedPreferences("nuvio_binge_group_cache", Context.MODE_PRIVATE)
        stored.edit().clear().commit()
        preferences = RecordingPreferences(stored)
        BingeGroupCacheStorage.initialize(object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        })
    }

    @AfterTest
    fun reset() {
        ProfileRepository.clearInMemory()
    }

    @Test
    fun savingSelectionUsesOnePreferenceEditAndKeepsAllFields() {
        BingeGroupCacheRepository.save("show", "group", "episode.mkv", "hash")
        assertEquals(1, preferences.editCount)
        assertEquals("group", BingeGroupCacheRepository.get("show"))
        assertEquals("episode.mkv", BingeGroupCacheRepository.getFilename("show"))
        assertEquals("hash", BingeGroupCacheRepository.getInfoHash("show"))
    }

    @Test
    fun replacementClearsAbsentFieldsInOnePreferenceEdit() {
        BingeGroupCacheRepository.save("show", "old", "episode.mkv", "hash")
        val edits = preferences.editCount
        BingeGroupCacheRepository.save("show", "new", " ", null)
        assertEquals(edits + 1, preferences.editCount)
        assertEquals("new", BingeGroupCacheRepository.get("show"))
        assertNull(BingeGroupCacheRepository.getFilename("show"))
        assertNull(BingeGroupCacheRepository.getInfoHash("show"))
    }

    @Test
    fun removingSelectionUsesOnePreferenceEditAndPreservesOtherSelections() {
        BingeGroupCacheRepository.save("show", "group", "episode.mkv", "hash")
        BingeGroupCacheRepository.save("another", "other")
        val edits = preferences.editCount
        BingeGroupCacheRepository.remove("show")
        assertEquals(edits + 1, preferences.editCount)
        assertNull(BingeGroupCacheRepository.get("show"))
        assertNull(BingeGroupCacheRepository.getFilename("show"))
        assertNull(BingeGroupCacheRepository.getInfoHash("show"))
        assertEquals("other", BingeGroupCacheRepository.get("another"))
    }

    private class RecordingPreferences(private val delegate: SharedPreferences) : SharedPreferences by delegate {
        var editCount = 0
        override fun edit(): SharedPreferences.Editor {
            editCount += 1
            return delegate.edit()
        }
    }
}
