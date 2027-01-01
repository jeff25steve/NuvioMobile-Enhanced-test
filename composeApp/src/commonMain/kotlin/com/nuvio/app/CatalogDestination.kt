package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.catalog.CatalogRepository
import com.nuvio.app.features.catalog.CatalogRouteLifetime
import com.nuvio.app.features.catalog.CatalogScreen
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.navigation.CatalogRoute
import com.nuvio.app.navigation.NuvioNavigator

internal data class CatalogLaunch(
    val title: String,
    val subtitle: String,
    val target: CatalogTarget,
    val retentionOwner: MetadataAccessOwner? = null,
    val lifetime: CatalogRouteLifetime = CatalogRouteLifetime(),
)

internal object CatalogLaunchStore {
    private var nextLaunchId = 1L
    private val launches = mutableMapOf<Long, CatalogLaunch>()

    fun put(launch: CatalogLaunch): Long {
        val launchId = nextLaunchId++
        val target = launch.target
        val owner = if (target is CatalogTarget.Addon) {
            captureMetadataAccessOwner()?.takeIf {
                AddonRepository.captureCatalogRetentionLease(target.manifestUrl, target.contentType, target.catalogId, it.key) != null
            }
        } else null
        launches[launchId] = launch.copy(retentionOwner = owner, lifetime = CatalogRouteLifetime())
        return launchId
    }

    fun get(launchId: Long): CatalogLaunch? = launches[launchId]

    fun remove(launchId: Long) {
        launches.remove(launchId)?.lifetime?.retire()
    }
}

internal fun NuvioNavigator.openPreview(meta: MetaPreview) = openPreview(meta, null)

internal fun NuvioNavigator.openPreview(meta: MetaPreview, sourceTarget: CatalogTarget?) {
    val resolvedMeta = meta.withCatalogDetailsProvider(sourceTarget)
    val collection = ServerCatalog.collectionTarget(resolvedMeta)
    if (collection == null) {
        navigate(resolvedMeta.toDetailRoute())
        return
    }
    val subtitle = ServerCatalog.sourceLabel(collection)
    val launchId = CatalogLaunchStore.put(CatalogLaunch(title = meta.name, subtitle = subtitle, target = collection))
    navigate(CatalogRoute(launchId = launchId, title = meta.name, subtitle = subtitle))
}

@Composable
internal fun CatalogDestination(
    route: CatalogRoute,
    navController: NuvioNavigator,
    onPosterLongClick: (PosterActionTarget) -> Unit,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    val launch = remember(route.launchId) { CatalogLaunchStore.get(route.launchId) }
    if (launch == null) {
        LaunchedEffect(route.launchId) { onBack() }
        return
    }

    val routeActive = navController.currentRoute == route
    val retentionOwner = launch.retentionOwner
    var ownerCurrent by remember(retentionOwner) { mutableStateOf(retentionOwner?.isCurrent() != false) }
    LaunchedEffect(retentionOwner) {
        if (retentionOwner != null) metadataOwnershipChanges().collect {
            ownerCurrent = retentionOwner.isCurrent()
        }
    }
    // A formerly admitted private launch cannot become a fresh route for a replacement account.
    if (!ownerCurrent || retentionOwner?.isCurrent() == false) {
        LaunchedEffect(route.launchId, routeActive) {
            CatalogRepository.retireRoute(route.launchId)
            if (routeActive) onBack()
        }
        return
    }

    val target = launch.target
    val openCatalogMeta = rememberOpenMeta(navController, target)
    CatalogScreen(
        title = launch.title,
        subtitle = launch.subtitle,
        target = target,
        onBack = onBack,
        onPosterClick = openCatalogMeta,
        onPosterLongClick = { meta: MetaPreview ->
            val detailsPreview = meta.withCatalogDetailsProvider(target)
            onPosterLongClick(
                if (target is CatalogTarget.Library) {
                    PosterActionTarget(
                        preview = detailsPreview,
                        libraryItem = detailsPreview.toLibraryItem(savedAtEpochMs = 0L),
                        libraryListKey = target.sectionType,
                    )
                } else {
                    PosterActionTarget(preview = detailsPreview)
                },
            )
        },
        modifier = Modifier.fillMaxSize(),
        routeLaunchId = route.launchId,
        routeActive = routeActive,
        retainInstalledAddon = retentionOwner != null,
        routeOwnerKey = retentionOwner?.key,
        routeLifetime = launch.lifetime,
    )
}
