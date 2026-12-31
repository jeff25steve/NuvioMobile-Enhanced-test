package com.nuvio.app

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaDetailsScreen
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MoreLikeThisSource
import com.nuvio.app.features.details.CreditRouteOwner
import com.nuvio.app.features.details.CreditRouteRestoreWitness
import com.nuvio.app.features.details.LocalCreditRouteOwner
import com.nuvio.app.features.details.captureCreditRouteOrigin
import com.nuvio.app.features.details.companyCreditSourceForRoute
import com.nuvio.app.features.details.personCreditSourceForRoute
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.details.PersonDetailScreen
import com.nuvio.app.features.details.TmdbEntityBrowseScreen
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.CatalogRoute
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.EntityBrowseRoute
import com.nuvio.app.navigation.NuvioNavigator
import com.nuvio.app.navigation.PersonDetailRoute
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_more_like_this
import nuvio.composeapp.generated.resources.person_role_creator
import nuvio.composeapp.generated.resources.person_role_director
import nuvio.composeapp.generated.resources.person_role_writer
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.flow.first

internal typealias ContentPlayAction = (
    type: String,
    videoId: String,
    parentMetaId: String,
    parentMetaType: String,
    title: String,
    logo: String?,
    poster: String?,
    background: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    episodeThumbnail: String?,
    pauseDescription: String?,
    resumePositionMs: Long?,
) -> Unit

@Composable
internal fun rememberOpenMeta(
    navController: NuvioNavigator,
    sourceTarget: CatalogTarget? = null,
): (MetaPreview) -> Unit = remember(navController, sourceTarget) {
    { preview -> navController.openPreview(preview, sourceTarget) }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun DetailsDestination(
    route: DetailRoute,
    navController: NuvioNavigator,
    onPlay: ContentPlayAction,
    onPlayManually: ContentPlayAction,
    onPlayExternally: ContentPlayAction,
    onPlayFromStart: ContentPlayAction,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    val onOpenMeta = rememberOpenMeta(navController)
    val moreLikeThisTitle = stringResource(Res.string.details_more_like_this)
    val directorRole = stringResource(Res.string.person_role_director)
    val writerRole = stringResource(Res.string.person_role_writer)
    val creatorRole = stringResource(Res.string.person_role_creator)
    val observedCreditOwner = MetaDetailsRepository.ownerAvailability.collectAsStateWithLifecycle().value
    val creditOwner = remember(route, observedCreditOwner) {
        if (!observedCreditOwner.ready) null else MetaDetailsRepository.captureCurrentMetadataOwnerEpoch(observedCreditOwner.epoch)
    }
    fun creditOriginCurrent(): Boolean =
        navController.currentRoute === route && observedCreditOwner.ready &&
            MetaDetailsRepository.isCurrentMetadataOwnerEpoch(observedCreditOwner.epoch)
    fun creditOriginMeta() = if (route.preferredMetaProviderKey != null || route.catalogMetaProviderKey != null) {
        MetaDetailsRepository.peek(route.type, route.id, route.preferredMetaProviderKey, route.catalogMetaProviderKey)
    } else {
        MetaDetailsRepository.currentUiState().meta?.takeIf { it.type == route.type && it.id == route.id }
            ?: MetaDetailsRepository.peek(route.type, route.id)
    }
    MetaDetailsScreen(
        type = route.type,
        id = route.id,
        preferredMetaProviderKey = route.preferredMetaProviderKey,
        catalogMetaProviderKey = route.catalogMetaProviderKey,
        initialArtworkUrl = route.initialArtworkUrl,
        initialArtworkFallbackUrls = route.initialArtworkFallbackUrls,
        initialTitle = route.title,
        initialSeasonNumber = route.initialSeasonNumber,
        initialEpisodeNumber = route.initialEpisodeNumber,
        onBack = onBack,
        onPlay = onPlay,
        onPlayManually = onPlayManually,
        onPlayExternally = onPlayExternally,
        onPlayFromStart = onPlayFromStart,
        onOpenMeta = onOpenMeta,
        onOpenMoreLikeThis = { meta ->
            val source = meta.moreLikeThisSource
            if (source != null && source != MoreLikeThisSource.ADDON) {
                val launchId = CatalogLaunchStore.put(
                    CatalogLaunch(
                        title = moreLikeThisTitle,
                        subtitle = meta.name,
                        target = CatalogTarget.MoreLikeThis(
                            itemId = meta.id,
                            itemType = meta.type,
                            source = source,
                        ),
                    ),
                )
                navController.navigate(
                    CatalogRoute(
                        launchId = launchId,
                        title = moreLikeThisTitle,
                        subtitle = meta.name,
                    ),
                )
            }
        },
        onCastClick = { person, avatarTransitionKey ->
            val admitted = captureCreditRouteOrigin(creditOwner, ::creditOriginCurrent, observedCreditOwner.epoch) {
                creditOriginMeta().personCreditSourceForRoute(route.type, route.id, person)
            }
            if (admitted != null) {
                val (owner, source) = admitted
                navController.navigate(
                    PersonDetailRoute(
                        personId = person.tmdbId?.takeIf { it > 0 } ?: 0,
                        creditSource = source,
                        creditRouteOwner = owner,
                        creditRestoreWitness = owner.witness,
                        personName = person.name,
                        personPhoto = person.photo,
                        castAvatarTransitionKey = avatarTransitionKey,
                        preferCrew = person.role?.let {
                            it.equals("Director", ignoreCase = true) ||
                                it.equals(directorRole, ignoreCase = true) ||
                                it.equals("Writer", ignoreCase = true) ||
                                it.equals(writerRole, ignoreCase = true) ||
                                it.equals("Creator", ignoreCase = true) ||
                                it.equals(creatorRole, ignoreCase = true)
                        } ?: false,
                    ),
                )
            }
        },
        onCompanyClick = { company, entityKind ->
            val admitted = captureCreditRouteOrigin(creditOwner, ::creditOriginCurrent, observedCreditOwner.epoch) {
                creditOriginMeta().companyCreditSourceForRoute(
                    route.type, route.id, company, TmdbEntityKind.fromRouteValue(entityKind),
                )
            }
            if (admitted != null) {
                val (owner, source) = admitted
                navController.navigate(
                    EntityBrowseRoute(
                        entityKind = entityKind,
                        entityId = company.tmdbId?.takeIf { it > 0 } ?: 0,
                        creditSource = source,
                        creditRouteOwner = owner,
                        creditRestoreWitness = owner.witness,
                        entityName = company.name,
                        sourceType = route.type,
                    ),
                )
            }
        },
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        modifier = Modifier.fillMaxSize(),
    )
}

/** Restored or retired credit routes cannot borrow the currently ready account. */
@Composable
private fun rememberCreditDestinationOwner(
    route: AppRoute,
    owner: CreditRouteOwner?,
    witness: CreditRouteRestoreWitness?,
    navController: NuvioNavigator,
    onBack: () -> Unit,
): CreditRouteOwner? {
    val admitted = remember(route, owner, witness) {
        owner ?: witness?.restore(MetaDetailsRepository::captureCurrentMetadataOwnerEpoch)
    }
    var current by remember(admitted) { mutableStateOf(admitted?.isCurrent() == true) }
    LaunchedEffect(admitted) {
        if (admitted != null && admitted.isCurrent()) {
            metadataOwnershipChanges().first { !admitted.isCurrent() }
        }
        current = false
    }
    val active = navController.currentRoute === route
    LaunchedEffect(route, active, current) {
        if (active && !current) onBack()
    }
    return admitted?.takeIf { current && it.isCurrent() }
}

/** Safe neutral fallback while a missing/retired restored grant is being dismissed. */
@Composable
private fun CreditDestinationUnavailable(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        NuvioBackButton(
            onClick = onBack,
            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(12.dp),
            containerColor = Color.Transparent,
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun PersonDestination(
    route: PersonDetailRoute,
    navController: NuvioNavigator,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    val owner = rememberCreditDestinationOwner(route, route.creditRouteOwner, route.creditRestoreWitness, navController, onBack)
    if (owner == null) {
        CreditDestinationUnavailable(onBack)
        return
    }
    val openMeta = rememberOpenMeta(navController)
    CompositionLocalProvider(LocalCreditRouteOwner provides owner) {
        PersonDetailScreen(
            personId = route.personId,
            creditSource = route.creditSource,
            personName = route.personName,
            initialProfilePhoto = route.personPhoto,
            avatarTransitionKey = route.castAvatarTransitionKey,
            preferCrew = route.preferCrew,
            onBack = onBack,
            routeIsCurrent = { owner.isCurrent() && navController.currentRoute === route },
            onOpenMeta = { preview -> if (owner.isCurrent() && navController.currentRoute === route) openMeta(preview) },
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun EntityDestination(
    route: EntityBrowseRoute,
    navController: NuvioNavigator,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    val owner = rememberCreditDestinationOwner(route, route.creditRouteOwner, route.creditRestoreWitness, navController, onBack)
    if (owner == null) {
        CreditDestinationUnavailable(onBack)
        return
    }
    val openMeta = rememberOpenMeta(navController)
    CompositionLocalProvider(LocalCreditRouteOwner provides owner) {
        TmdbEntityBrowseScreen(
            entityKind = TmdbEntityKind.fromRouteValue(route.entityKind),
            entityId = route.entityId,
            creditSource = route.creditSource,
            entityName = route.entityName,
            sourceType = route.sourceType,
            onBack = onBack,
            onOpenMeta = { preview -> if (owner.isCurrent() && navController.currentRoute === route) openMeta(preview) },
            modifier = Modifier.fillMaxSize(),
            routeIsCurrent = { owner.isCurrent() && navController.currentRoute === route },
        )
    }
}
