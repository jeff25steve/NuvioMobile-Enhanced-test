package com.nuvio.app.features.profiles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ProfilePinCacheTest {
    @Test
    fun generatedSaltContains256BitsOfLowercaseHexadecimalEntropy() {
        val salt = generateProfilePinSalt()

        assertEquals(64, salt.length)
        assertTrue(salt.all { it in "0123456789abcdef" })
    }

    @Test
    fun sameProfileSaltAndPinProduceAStableDigest() {
        val first = hashProfilePin(profileIndex = 1, salt = "ab".repeat(32), pin = "4826")
        val second = hashProfilePin(profileIndex = 1, salt = "ab".repeat(32), pin = "4826")

        assertEquals(first, second)
        assertEquals(64, first.length)
        assertTrue(first.all { it in "0123456789abcdef" })
    }

    @Test
    fun changingTheSaltChangesTheDigestForTheSamePin() {
        val first = hashProfilePin(profileIndex = 1, salt = "ab".repeat(32), pin = "4826")
        val second = hashProfilePin(profileIndex = 1, salt = "cd".repeat(32), pin = "4826")

        assertNotEquals(first, second)
    }

    @Test
    fun changingTheProfileIndexChangesTheDigestEvenWhenSaltAndPinMatch() {
        val first = hashProfilePin(profileIndex = 1, salt = "ab".repeat(32), pin = "4826")
        val second = hashProfilePin(profileIndex = 2, salt = "ab".repeat(32), pin = "4826")

        assertNotEquals(first, second)
    }

    @Test
    fun changingThePinChangesTheDigestForTheSameProfileAndSalt() {
        val first = hashProfilePin(profileIndex = 1, salt = "ab".repeat(32), pin = "4826")
        val second = hashProfilePin(profileIndex = 1, salt = "ab".repeat(32), pin = "4827")

        assertNotEquals(first, second)
    }
}
