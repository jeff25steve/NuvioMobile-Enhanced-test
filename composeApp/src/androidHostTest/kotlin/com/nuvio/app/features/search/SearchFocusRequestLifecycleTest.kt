package com.nuvio.app.features.search

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.LocalScreenActive
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SearchFocusRequestLifecycleTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun retapIsConsumedOnceAcrossRoutesTabRemountAndOwnerChanges() {
        val active = mutableStateOf(true)
        val mounted = mutableStateOf(true)
        val owner = mutableIntStateOf(1)
        val delivered = mutableListOf<Int>()
        lateinit var requests: SearchFocusRequests
        compose.setContent {
            val current = rememberSearchFocusRequests(owner.intValue)
            SideEffect { requests = current }
            val holder = rememberSaveableStateHolder()
            if (mounted.value) {
                holder.SaveableStateProvider("search") {
                    CompositionLocalProvider(LocalScreenActive provides active.value) {
                        SearchFocusRequestEffect(current.count) { delivered += current.count }
                    }
                }
            }
        }
        fun step(change: () -> Unit, expected: List<Int>) {
            compose.runOnIdle(change)
            compose.waitForIdle()
            compose.runOnIdle { assertEquals(expected, delivered) }
        }

        // Initial tab selection, without a retap, does not open the keyboard.
        step({}, emptyList())
        step({ requests.request() }, listOf(1))
        // Detail overlay/back keeps Search alive with the same positive ID.
        step({ active.value = false }, listOf(1))
        step({ active.value = true }, listOf(1))
        step({ requests.request() }, listOf(1, 2))
        // A genuine new request admitted while inactive is consumed once
        // when the tab becomes active, unlike an already delivered request.
        step({ active.value = false }, listOf(1, 2))
        step({ requests.request() }, listOf(1, 2))
        step({ active.value = true }, listOf(1, 2, 3))
        step({ active.value = false }, listOf(1, 2, 3))
        step({ active.value = true }, listOf(1, 2, 3))

        // A saved-but-unmounted tab may never observe the zero reset. Its
        // next retap still receives a different identity.
        step({ mounted.value = false }, listOf(1, 2, 3))
        step({ requests.clear(); requests.request() }, listOf(1, 2, 3))
        step({ mounted.value = true }, listOf(1, 2, 3, 4))
        step({ requests.clear() }, listOf(1, 2, 3, 4))
        step({ requests.request() }, listOf(1, 2, 3, 4, 5))

        // An old owner's pending request must not leak into a new profile.
        step({ active.value = false }, listOf(1, 2, 3, 4, 5))
        step({ requests.request() }, listOf(1, 2, 3, 4, 5))
        step({ owner.intValue = 2 }, listOf(1, 2, 3, 4, 5))
        step({ active.value = true }, listOf(1, 2, 3, 4, 5))
        step({ requests.request() }, listOf(1, 2, 3, 4, 5, 7))
    }

    @Test
    fun rolloverNeverCreatesTheZeroSentinelOrRepeatsThePreviousIdentity() {
        val requests = SearchFocusRequests(mutableIntStateOf(Int.MAX_VALUE - 1))
        requests.request()
        assertEquals(Int.MAX_VALUE, requests.count)
        requests.clear()
        assertEquals(0, requests.count)
        requests.request()
        assertEquals(1, requests.count)
        requests.request()
        assertEquals(2, requests.count)
    }
}
