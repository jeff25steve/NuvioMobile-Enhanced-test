package com.nuvio.app

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.features.profiles.CachedAutomaticProfileSelection
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import com.nuvio.app.features.profiles.cachedProfileAssociation
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercises the production transient remember seam on an actual Compose host. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class CachedAutomaticProfileSelectionRouteTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyAStillExactRouteCanKeepItsCachedAdmission() {
        val profile = NuvioProfile(id = "row", userId = "account", profileIndex = 2)
        val ownership = ProfileSettingsOwnership(2)
        val lease = ownership.beginSelection(2) {}
        assertTrue(ownership.finishSelection(lease))
        val association = checkNotNull(cachedProfileAssociation("account", 2, 2, "account", "row"))
        fun isCurrent(owner: ProfileSettingsOwner, expected: CachedProfileAssociation, expectedProfile: NuvioProfile): Boolean =
            ownership.runIfCurrent(owner) { expected == association && expectedProfile == profile } == true

        fun record(admission: CachedAutomaticProfileSelection) =
            admission.record(profile, AuthState.Loading, NetworkCondition.NoInternet, false, lease, association, ::isCurrent)

        fun retains(admission: CachedAutomaticProfileSelection): Boolean =
            admission.retain(profile, AuthState.Loading, NetworkCondition.NoInternet, true, false, false, ::isCurrent)

        val controller = mutableStateOf(AppGateController())
        val renderMainContent = mutableStateOf(true)
        val ownsAppRuntime = mutableStateOf(true)
        val pulse = mutableIntStateOf(0)
        lateinit var observed: CachedAutomaticProfileSelection
        compose.setContent {
            val admission = rememberCachedAutomaticProfileSelection(controller.value, renderMainContent.value, ownsAppRuntime.value)
            val compositionPulse = pulse.intValue
            SideEffect { observed = admission }
            Text(compositionPulse.toString())
        }

        lateinit var previous: CachedAutomaticProfileSelection
        compose.runOnIdle {
            previous = observed
            record(previous)
            assertTrue(retains(previous))
            pulse.intValue++
        }
        compose.runOnIdle {
            assertSame(previous, observed)
            assertTrue(retains(observed))
            controller.value = AppGateController()
        }

        compose.runOnIdle {
            assertNotSame(previous, observed)
            assertFalse(retains(observed))
            record(observed)
            previous = observed
            renderMainContent.value = false
        }
        compose.runOnIdle {
            assertNotSame(previous, observed)
            assertFalse(retains(observed))
            record(observed)
            previous = observed
            ownsAppRuntime.value = false
        }
        compose.runOnIdle {
            assertNotSame(previous, observed)
            assertFalse(retains(observed))
        }
    }
}
