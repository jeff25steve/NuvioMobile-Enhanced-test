package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThemeBackgroundImageLoadGenerationTest {
    @Test
    fun newerProfileLoadSupersedesAnOlderImageRead() {
        val generation = ThemeBackgroundImageLoadGeneration()

        val firstProfileLoad = generation.begin()
        val secondProfileLoad = generation.begin()

        assertFalse(generation.isCurrent(firstProfileLoad))
        assertTrue(generation.isCurrent(secondProfileLoad))
    }

    @Test
    fun clearingSettingsInvalidatesAnInFlightImageRead() {
        val generation = ThemeBackgroundImageLoadGeneration()
        val inFlightLoad = generation.begin()

        generation.invalidate()

        assertFalse(generation.isCurrent(inFlightLoad))
    }

    @Test
    fun invalidatingOneImageDoesNotInvalidateTheOtherImageRead() {
        val settingsGeneration = ThemeBackgroundImageLoadGeneration()
        val libraryCloudGeneration = ThemeBackgroundImageLoadGeneration()
        val settingsLoad = settingsGeneration.begin()
        val libraryCloudLoad = libraryCloudGeneration.begin()

        settingsGeneration.invalidate()

        assertFalse(settingsGeneration.isCurrent(settingsLoad))
        assertTrue(libraryCloudGeneration.isCurrent(libraryCloudLoad))
    }
}
