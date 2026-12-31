package com.nuvio.app.navigation

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import com.nuvio.app.features.details.CreditSource
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.MetadataOwnerSlot
import com.nuvio.app.features.details.captureCreditRouteOrigin
import com.nuvio.app.navigationSavedStateConfiguration
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.PolymorphicSerializer
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Recreate a real host Activity and use the application's actual polymorphic NavKey saved-state configuration. */
@OptIn(ExperimentalSerializationApi::class)
class CreditRouteSavedStateActivity : ComponentActivity() {
    var route: NavKey = TabsRoute

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val serializer = PolymorphicSerializer(NavKey::class)
        savedStateRegistry.consumeRestoredStateForKey("credit-route")?.let {
            route = decodeFromSavedState(
                deserializer = serializer,
                savedState = it,
                configuration = navigationSavedStateConfiguration,
            )
        }
        savedStateRegistry.registerSavedStateProvider("credit-route") {
            encodeToSavedState(
                serializer = serializer,
                value = route,
                configuration = navigationSavedStateConfiguration,
            )
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CreditRouteConfigurationHostTest {
    @Test
    fun actualActivityRecreationRestoresOnlySameProcessCurrentOwnerEpoch() {
        var current = true
        var epoch = 0L
        val slot = MetadataOwnerSlot()
        val first = MetadataAccessOwner("same-index-owner-one") { action ->
            if (current) { action(); true } else false
        }
        assertTrue(slot.admit(first) { epoch++ })
        val grant = assertNotNull(captureCreditRouteOrigin(first, { true }, epoch) { CreditSource(wikiId = "Q42") }).first
        fun exact(expected: Long) = slot.currentIfValidWhen { epoch == expected }
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application.packageManager).addActivityIfNotPresent(ComponentName(application, CreditRouteSavedStateActivity::class.java))
        val controller = Robolectric.buildActivity(CreditRouteSavedStateActivity::class.java).setup()
        try {
            val initial = controller.get()
            initial.route = PersonDetailRoute(0, "Actor", creditSource = CreditSource(wikiId = "Q42"),
                creditRouteOwner = grant, creditRestoreWitness = grant.witness)
            controller.recreate()
            val recreated = controller.get()
            assertNotSame(initial, recreated)
            val person = recreated.route as PersonDetailRoute
            assertNull(person.creditRouteOwner)
            assertSame(first, person.creditRestoreWitness?.restore(::exact)?.ownerIfCurrent())
            val navigator = NuvioNavigator(NavBackStack<NavKey>(TabsRoute, person))
            assertSame(person, navigator.currentRoute)

            recreated.route = EntityBrowseRoute("company", 0, "Studio", creditRouteOwner = grant,
                creditRestoreWitness = grant.witness)
            controller.recreate()
            val companyActivity = controller.get()
            assertNotSame(recreated, companyActivity)
            val company = companyActivity.route as EntityBrowseRoute
            assertNull(company.creditRouteOwner)
            assertSame(first, company.creditRestoreWitness?.restore(::exact)?.ownerIfCurrent())

            current = false
            val replacement = MetadataAccessOwner("same-index-owner-two") { action -> action(); true }
            assertTrue(slot.admit(replacement) { epoch++ })
            controller.recreate()
            val retired = controller.get().route as EntityBrowseRoute
            assertNull(retired.creditRouteOwner)
            assertNull(retired.creditRestoreWitness?.restore(::exact))
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
