package com.nuvio.app

import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.CatalogRoute
import com.nuvio.app.navigation.RouteDisposalRegistry
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Real Nav3 pop registry invokes the production CatalogRoute disposal arm. */
class CatalogRouteDisposalHostTest {
    @Test fun poppingNestedCatalogClosesOnlyChildLaunchAndKeepsAncestorAvailable() {
        val ancestorId = CatalogLaunchStore.put(
            CatalogLaunch("Saved fixture", "Library", CatalogTarget.Library("movie", "saved")),
        )
        val childId = CatalogLaunchStore.put(
            CatalogLaunch("Queue fixture", "Library", CatalogTarget.Library("series", "queue")),
        )
        val ancestor = CatalogRoute(ancestorId, "Saved fixture", "Library")
        val child = CatalogRoute(childId, "Queue fixture", "Library")
        val ancestorLaunch = assertNotNull(CatalogLaunchStore.get(ancestorId))
        val childLaunch = assertNotNull(CatalogLaunchStore.get(childId))
        val registry = RouteDisposalRegistry<AppRoute>(::disposeRouteResources)
        registry.register("ancestor", ancestor)
        registry.register("child", child)
        try {
            assertTrue(ancestorLaunch.lifetime.isOpen())
            assertTrue(childLaunch.lifetime.isOpen())
            registry.dispose("child")
            assertFalse(childLaunch.lifetime.isOpen())
            assertNull(CatalogLaunchStore.get(childId))
            assertTrue(ancestorLaunch.lifetime.isOpen())
            assertSame(ancestorLaunch, CatalogLaunchStore.get(ancestorId))
            // A delayed duplicate pop cannot retire a different route.
            registry.dispose("child")
            assertTrue(ancestorLaunch.lifetime.isOpen())
            registry.dispose("ancestor")
            assertFalse(ancestorLaunch.lifetime.isOpen())
            assertNull(CatalogLaunchStore.get(ancestorId))
        } finally {
            registry.dispose("child")
            registry.dispose("ancestor")
        }
    }
}
