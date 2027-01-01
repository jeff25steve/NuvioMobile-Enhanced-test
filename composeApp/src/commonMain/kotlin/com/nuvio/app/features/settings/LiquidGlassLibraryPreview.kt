package com.nuvio.app.features.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.nuvio.app.core.ui.LocalNuvioSheetBackdrop
import com.nuvio.app.core.ui.FloatingNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSwitch
import com.nuvio.app.core.ui.NuvioSystemBackHandler
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
import com.nuvio.app.core.ui.glass.LiquidGlassStyle
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceGroup
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceRecipe
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewOverrides
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewSettings
import com.nuvio.app.core.ui.glass.canUseClearLiquidGlassMaterial
import com.nuvio.app.core.ui.glass.effectiveLiquidGlassMaterial
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassBackdropReady
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassIconTint
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.ui.glass.liquidGlassStandaloneSurfaces
import com.nuvio.app.core.ui.glass.liquidGlassSurfaceRecipe
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSheetSurface
import com.nuvio.app.core.ui.shouldDrawNuvioInputFieldOutline
import com.nuvio.app.core.ui.usesNativeNuvioBottomSheet
import com.nuvio.app.features.catalog.CATEGORY_HEADER_PREVIEW_SUBTITLE
import com.nuvio.app.features.catalog.CATEGORY_HEADER_PREVIEW_TITLE
import com.nuvio.app.features.catalog.CatalogHeader
import com.nuvio.app.features.catalog.CatalogHeaderPreviewGrid
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.components.DetailActions
import com.nuvio.app.features.details.components.DetailFloatingHeader
import com.nuvio.app.features.details.components.DetailGlassChipsPreview
import com.nuvio.app.features.details.components.DetailGlassContentCardPreview
import com.nuvio.app.features.details.components.DetailTrailersSection
import com.nuvio.app.features.details.components.EpisodeGoToSheet
import com.nuvio.app.features.details.components.EpisodeNavigatorBar
import com.nuvio.app.features.details.components.EpisodeNavigatorEmptyState
import com.nuvio.app.features.details.components.EpisodeSortSheet
import com.nuvio.app.features.details.components.filteredAndSortedForNavigator
import com.nuvio.app.features.details.components.rememberEpisodeNavigatorState
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsSettingsRepository
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeCatalogRowSection

import com.nuvio.app.features.library.ActiveDownloadCard
import com.nuvio.app.features.library.ActiveDownloadPosterCard
import com.nuvio.app.features.library.CloudLibrarySearchField
import com.nuvio.app.features.library.cloudLibraryFilePickerContent
import com.nuvio.app.features.library.CloudLibraryRow
import com.nuvio.app.features.library.CloudLibraryToolbar
import com.nuvio.app.features.library.LibraryCalendarGlassPreview
import com.nuvio.app.features.library.LibraryLayoutMode
import com.nuvio.app.features.library.LibrarySavedControls
import com.nuvio.app.features.library.LibrarySavedSearchToggle
import com.nuvio.app.features.library.LibraryServerShelf
import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.LibrarySourceSwitch
import com.nuvio.app.features.library.LibraryWatchedFilter
import com.nuvio.app.features.library.libraryHasActiveSavedFilters
import com.nuvio.app.features.library.LibraryViewMode
import com.nuvio.app.features.library.libraryCloudHeaderScrimColorStops
import com.nuvio.app.features.library.libraryCloudPreviewViewportTopInset
import com.nuvio.app.features.library.libraryCloudToolbarBackgroundColor
import com.nuvio.app.features.library.libraryMeasuredHeight
import com.nuvio.app.features.library.serverLibraryContent
import com.nuvio.app.features.player.PlayerChapter
import com.nuvio.app.features.player.PlayerControlsShell
import com.nuvio.app.features.player.PlayerLayoutMetrics
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerResizeMode
import com.nuvio.app.features.servers.ServerConnection
import com.nuvio.app.features.servers.ServerLibrary
import com.nuvio.app.features.servers.ServerLibraryRef
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.servers.ServerFailure
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.ProviderFilterRow
import com.nuvio.app.features.streams.ResumeBanner
import com.nuvio.app.features.streams.StreamBadge
import com.nuvio.app.features.streams.StreamBadgePlacement
import com.nuvio.app.features.streams.StreamCard
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSearchField
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.action_play
import nuvio.composeapp.generated.resources.cloud_library_playable_file_count
import nuvio.composeapp.generated.resources.cloud_library_provider_all
import nuvio.composeapp.generated.resources.cloud_library_status_ready
import nuvio.composeapp.generated.resources.collections_editor_tmdb_genre_comedy
import nuvio.composeapp.generated.resources.community_membership_title
import nuvio.composeapp.generated.resources.compose_search_placeholder
import nuvio.composeapp.generated.resources.compose_player_more_actions
import nuvio.composeapp.generated.resources.library_calendar_open
import nuvio.composeapp.generated.resources.compose_settings_page_appearance
import nuvio.composeapp.generated.resources.compose_settings_root_appearance_description
import nuvio.composeapp.generated.resources.downloads_section_active
import nuvio.composeapp.generated.resources.downloads_section_downloaded
import nuvio.composeapp.generated.resources.downloads_show_active_queued
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_download_location
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_active_queued_hidden
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_active_queued_visible
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_download_location_hidden
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_download_location_visible
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_download_location_note
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_server_failure
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_server_restore
import nuvio.composeapp.generated.resources.library_title
import nuvio.composeapp.generated.resources.library_item_count_plural
import nuvio.composeapp.generated.resources.compose_nav_home
import nuvio.composeapp.generated.resources.compose_nav_search
import nuvio.composeapp.generated.resources.compose_nav_library
import nuvio.composeapp.generated.resources.compose_nav_profile
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.media_series
import nuvio.composeapp.generated.resources.profile_insights_stat_time
import nuvio.composeapp.generated.resources.settings_appearance_section_display
import nuvio.composeapp.generated.resources.settings_liquid_glass_custom_icon_color
import nuvio.composeapp.generated.resources.settings_liquid_glass_custom_icon_color_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_customize
import nuvio.composeapp.generated.resources.settings_liquid_glass_customize_action
import nuvio.composeapp.generated.resources.settings_liquid_glass_customize_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_done
import nuvio.composeapp.generated.resources.settings_liquid_glass_global_note
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_category_header
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_category_header_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_detail_page
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_detail_page_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_library
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_library_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_stream_picker
import nuvio.composeapp.generated.resources.settings_liquid_glass_group_stream_picker_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_ios_native_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_lens_requires_active_refraction
import nuvio.composeapp.generated.resources.settings_liquid_glass_lens_requires_rounded_corners
import nuvio.composeapp.generated.resources.settings_liquid_glass_library_background_choose
import nuvio.composeapp.generated.resources.settings_liquid_glass_library_background_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_library_background_error
import nuvio.composeapp.generated.resources.settings_liquid_glass_library_background_remove
import nuvio.composeapp.generated.resources.settings_liquid_glass_library_background_title
import nuvio.composeapp.generated.resources.settings_liquid_glass_link_effects
import nuvio.composeapp.generated.resources.settings_liquid_glass_link_effects_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_available_streams
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_direct_play
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_cast_crew
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_category_header
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_category_header_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_choose_source
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_detail_page
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_detail_page_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_layout
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_library
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_library_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_seasons_header
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_stream_picker
import nuvio.composeapp.generated.resources.settings_liquid_glass_preview_stream_picker_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_reset
import nuvio.composeapp.generated.resources.settings_liquid_glass_suggested
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_bottom_sheets
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_bottom_sheets_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_category_header_back_button
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_category_header_title
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_chips
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_content_cards
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_episode_go_to
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_episode_search
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_episode_sort
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_header
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_primary_action
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_trailer_menu
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_detail_trailer_selector
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_details
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_highlight_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_library
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_library_calendar
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_library_cloud_cards
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_library_cloud_filters
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_library_cloud_search
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_library_saved_sort_filter
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_library_saved_type_filter
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_material_header
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_player
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_search
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_settings
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_shadow_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_stream_filters
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_stream_results
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_stream_selection
import nuvio.composeapp.generated.resources.settings_liquid_glass_surface_vibrancy_description
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_blur_radius
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_chromatic_aberration
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_chromatic_aberration_description
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_corner_radius
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_depth_effect
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_depth_effect_description
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_highlight
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_material_clear
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_material_frosted
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_material_liquid
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_refraction_amount
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_refraction_height
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_shadow
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_tint_opacity
import nuvio.composeapp.generated.resources.settings_nav_bar_glass_vibrancy
import org.jetbrains.compose.resources.stringResource

@Composable
private fun LiquidGlassLibraryCloudBackdrop() {
    val platformContext = LocalPlatformContext.current
    val cloudBackgroundImageUri by remember {
        ThemeSettingsRepository.ensureLoaded()
        ThemeSettingsRepository.customLibraryCloudBackgroundImageUri
    }.collectAsStateWithLifecycle()
    val cloudBackgroundImageRevision by remember {
        ThemeSettingsRepository.customLibraryCloudBackgroundImageRevision
    }.collectAsStateWithLifecycle()
    val cloudBackgroundImageRequest = remember(
        cloudBackgroundImageUri,
        cloudBackgroundImageRevision,
        platformContext,
    ) {
        cloudBackgroundImageUri?.takeIf { isLocalBackgroundImageUri(it) }?.let { imageUri ->
            ImageRequest.Builder(platformContext)
                .data(imageUri)
                // Keep preview-sized decodes separate from the full-screen Library image cache entry.
                .memoryCacheKey("$imageUri#library-cloud-preview-$cloudBackgroundImageRevision")
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        }
    }

    // Cloud has its own backdrop: black by default, with only the selected custom image above it.
    // Keeping black underneath also prevents stale/failed image loads from revealing Saved artwork.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        cloudBackgroundImageRequest?.let { request ->
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

private val libraryStudioPosterStyles = liquidGlassSearchPreviewPosterRows.flatten()

private fun libraryStudioPosterStyle(item: MetaPreview): LiquidGlassSearchPreviewPoster {
    val styleIndex = (item.id.hashCode() and Int.MAX_VALUE) % libraryStudioPosterStyles.size
    return libraryStudioPosterStyles[styleIndex].copy(
        title = item.name.uppercase(),
        subtitle = item.releaseInfo.orEmpty(),
    )
}

@Composable
private fun LibraryStudioBlankPoster(
    item: MetaPreview,
    testTag: String? = null,
) {
    Column(
        modifier = Modifier.width(124.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LiquidGlassSearchPreviewPosterTile(
            poster = libraryStudioPosterStyle(item),
            modifier = Modifier
                .fillMaxWidth()
                .then(testTag?.let { Modifier.testTag(it) } ?: Modifier),
        )
        Text(
            text = item.name,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.nuvio.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.releaseInfo.orEmpty(),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.nuvio.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiquidGlassLibraryBlankPosterBackdrop(
    movieItems: List<MetaPreview>,
    seriesItems: List<MetaPreview>,
    baseBackground: Color,
    headerHeight: Dp,
) {
    Column(
        modifier = Modifier.fillMaxSize().background(baseBackground),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Box(modifier = Modifier.height(headerHeight + 8.dp))
        NuvioShelfSection(
            title = "Movies",
            entries = movieItems,
            headerHorizontalPadding = 16.dp,
            rowContentPadding = PaddingValues(horizontal = 12.dp),
            itemSpacing = 8.dp,
            contentSpacing = 8.dp,
            showAccent = false,
            itemCountLabel = stringResource(Res.string.library_item_count_plural, movieItems.size),
            key = { item -> item.id },
        ) { item ->
            LibraryStudioBlankPoster(item)
        }
        NuvioShelfSection(
            title = "Series",
            entries = seriesItems,
            headerHorizontalPadding = 16.dp,
            rowContentPadding = PaddingValues(horizontal = 12.dp),
            itemSpacing = 8.dp,
            contentSpacing = 8.dp,
            showAccent = false,
            itemCountLabel = stringResource(Res.string.library_item_count_plural, seriesItems.size),
            key = { item -> item.id },
        ) { item ->
            LibraryStudioBlankPoster(item)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LiquidGlassLibraryPreview(
    settings: LiquidGlassSurfacesSettings,
    selectedSurface: LiquidGlassSurface,
    onSelectSurface: (LiquidGlassSurface) -> Unit,
    modifier: Modifier = Modifier,
    availableHeight: Dp = Dp.Infinity,
) {
    val backdrop = rememberNuvioBackdrop()
    var selectedLibraryNavigationTab by rememberSaveable { mutableStateOf(2) }
    var viewModeName by rememberSaveable { mutableStateOf(LibraryViewMode.Saved.name) }
    val viewMode = remember(viewModeName) {
        runCatching { LibraryViewMode.valueOf(viewModeName) }.getOrDefault(LibraryViewMode.Saved)
    }
    var savedType by rememberSaveable { mutableStateOf<String?>(null) }
    var savedSort by rememberSaveable { mutableStateOf(LibrarySortOption.ADDED_DESC.name) }
    val savedLayoutMode = LibraryLayoutMode.HORIZONTAL
    var savedSectionKey by rememberSaveable { mutableStateOf("watchlist") }
    var savedGenre by rememberSaveable { mutableStateOf<String?>(null) }
    var savedYear by rememberSaveable { mutableStateOf<String?>(null) }
    var savedSearchQuery by rememberSaveable { mutableStateOf("") }
    var savedSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var savedWatchedFilterName by rememberSaveable { mutableStateOf(LibraryWatchedFilter.ALL.name) }
    val savedWatchedFilter = remember(savedWatchedFilterName) {
        runCatching { LibraryWatchedFilter.valueOf(savedWatchedFilterName) }.getOrDefault(LibraryWatchedFilter.ALL)
    }

    var cloudProvider by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudTypeName by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudQuery by rememberSaveable { mutableStateOf("") }
    // Refresh is an in-preview animation, not a user selection. Do not persist its trigger
    // or progress across recreation, or a completed refresh can replay when the editor restores.
    var cloudRefreshGeneration by remember { mutableStateOf(0) }
    var cloudPreviewRefreshing by remember { mutableStateOf(false) }

    // Local properties in a composable's function body are visible only after their declaration.
    // Keep both refresh states above this effect; the keyed coroutine is cancelled on generation
    // changes and when the preview leaves composition.
    LaunchedEffect(cloudRefreshGeneration) {
        if (cloudRefreshGeneration > 0) {
            // The refresh callback sets the loading state synchronously so the
            // toolbar disables immediately; this effect only completes the preview.
            delay(420)
            cloudPreviewRefreshing = false
        }
    }
    var selectedCloudItemKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCloudFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var directPlayPreviewFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var showLibraryActionsMenu by rememberSaveable { mutableStateOf(false) }
    var showCalendarPreview by rememberSaveable(selectedSurface) {
        mutableStateOf(selectedSurface == LiquidGlassSurface.LIBRARY_CALENDAR)
    }
    var previewDownloadPaused by rememberSaveable { mutableStateOf(false) }
    var previewQueuedDownloadPaused by rememberSaveable { mutableStateOf(false) }
    var previewFolderLocationExpanded by rememberSaveable { mutableStateOf(false) }
    var previewActiveQueueVisible by rememberSaveable { mutableStateOf(true) }
    var previewServerFailureVisible by rememberSaveable { mutableStateOf(false) }


    val previewSavedItems = remember {
        listOf(
            MetaPreview("studio-saved-john-wick", "movie", "John Wick: Chapter 4", poster = null, releaseInfo = "2023", genres = listOf("Action", "Thriller")),
            MetaPreview("studio-saved-avatar-fire-and-ash", "movie", "Avatar: Fire and Ash", poster = null, releaseInfo = "2025", genres = listOf("Science Fiction", "Adventure")),
            MetaPreview("studio-saved-thunderbolts", "movie", "Thunderbolts*", poster = null, releaseInfo = "2025", genres = listOf("Action", "Adventure")),
            MetaPreview("studio-saved-dune-part-two", "movie", "Dune: Part Two", poster = null, releaseInfo = "2024", genres = listOf("Science Fiction", "Adventure")),
            MetaPreview("studio-saved-superman-and-lois", "series", "Superman & Lois", poster = null, releaseInfo = "2021–2024", genres = listOf("Action", "Drama")),
            MetaPreview("studio-saved-defenders", "series", "Marvel's The Defenders", poster = null, releaseInfo = "2017", genres = listOf("Action", "Drama")),
            MetaPreview("studio-saved-the-boys", "series", "The Boys", poster = null, releaseInfo = "2019–2026", genres = listOf("Action", "Drama")),
            MetaPreview("studio-saved-severance", "series", "Severance", poster = null, releaseInfo = "2022–2025", genres = listOf("Drama", "Science Fiction")),
            MetaPreview("studio-saved-silo", "series", "Silo", poster = null, releaseInfo = "2023", genres = listOf("Drama", "Science Fiction")),
            MetaPreview("studio-saved-foundation", "series", "Foundation", poster = null, releaseInfo = "2021", genres = listOf("Drama", "Science Fiction")),
        )
    }
    val previewSavedWatchedIds = remember {
        setOf("studio-saved-john-wick", "studio-saved-severance")
    }
    val previewDownloadedSection = remember {
        HomeCatalogSection(
            key = "studio-offline-movies",
            title = "Downloaded",
            subtitle = "Available offline",
            addonName = "Nuvio",
            target = CatalogTarget.Library(contentType = "movie", sectionType = "downloads"),
            items = listOf(
                MetaPreview("studio-offline-dune", "movie", "Dune: Part Two", poster = null),
                MetaPreview("studio-offline-arrival", "movie", "Arrival", poster = null),
                MetaPreview("studio-offline-matrix", "movie", "The Matrix", poster = null),
            ),
        )
    }
    val previewServerShelves = remember {
        val livingRoomConnection = ServerConnection(
            id = "studio-server-living-room",
            providerId = "jellyfin",
            name = "Living Room",
            address = "https://preview.invalid",
            remoteServerId = "studio-preview",
            remoteUserId = "studio-preview-user",
            userName = "Preview",
            credentialRef = "studio-preview-only",
        )
        val bedroomConnection = ServerConnection(
            id = "studio-server-bedroom",
            providerId = "jellyfin",
            name = "Bedroom",
            address = "https://preview.invalid",
            remoteServerId = "studio-preview",
            remoteUserId = "studio-preview-user",
            userName = "Preview",
            credentialRef = "studio-preview-only",
        )
        val livingRoomLibrary = ServerLibrary("movies", "Movies", ServerMediaKind.MOVIE)
        val bedroomLibrary = ServerLibrary("series", "TV Shows", ServerMediaKind.SERIES)
        listOf(
            LibraryServerShelf(
                ref = ServerLibraryRef(livingRoomConnection, livingRoomLibrary),
                section = HomeCatalogSection(
                    key = "studio-server-living-room-movies",
                    title = "Living Room · Movies",
                    subtitle = "Jellyfin",
                    addonName = "Jellyfin",
                    target = CatalogTarget.Server(livingRoomConnection.id, livingRoomLibrary.id, "movie"),
                    items = listOf(
                        MetaPreview("studio-server-blade-runner", "movie", "Blade Runner 2049", poster = null),
                        MetaPreview("studio-server-dune", "movie", "Dune", poster = null),
                        MetaPreview("studio-server-arrival", "movie", "Arrival", poster = null),
                    ),
                ),
            ),
            LibraryServerShelf(
                ref = ServerLibraryRef(bedroomConnection, bedroomLibrary),
                section = HomeCatalogSection(
                    key = "studio-server-bedroom-series",
                    title = "Bedroom · TV Shows",
                    subtitle = "Jellyfin",
                    addonName = "Jellyfin",
                    target = CatalogTarget.Server(bedroomConnection.id, bedroomLibrary.id, "series"),
                    items = listOf(
                        MetaPreview("studio-server-severance", "series", "Severance", poster = null),
                        MetaPreview("studio-server-silo", "series", "Silo", poster = null),
                        MetaPreview("studio-server-foundation", "series", "Foundation", poster = null),
                    ),
                ),
            ),
        )
    }

    val visibleServerPreviewShelves = remember(previewServerShelves, previewServerFailureVisible) {
        libraryStudioServerPreviewShelves(
            shelves = previewServerShelves,
            showUnavailableServer = previewServerFailureVisible,
        )
    }

    val cloudPreviewItems = remember {
        listOf(
            CloudLibraryItem(
                providerId = "preview:torrentio",
                providerName = "Torrentio",
                id = "studio-dune-part-two",
                type = CloudLibraryItemType.Torrent,
                name = "Dune: Part Two",
                status = "ready",
                sizeBytes = 18_400_000_000L,
                progressFraction = 1f,
                files = listOf(
                    CloudLibraryFile("studio-dune-main", "Dune.Part.Two.2024.2160p.HDR.mkv", 18_100_000_000L, "video/x-matroska"),
                    CloudLibraryFile("studio-dune-extra", "Dune.Part.Two.2024.1080p.mp4", 5_200_000_000L, "video/mp4"),
                ),
            ),
            CloudLibraryItem(
                providerId = "preview:comet",
                providerName = "Comet",
                id = "studio-severance-s2",
                type = CloudLibraryItemType.Usenet,
                name = "Severance · Season 2",
                status = "ready",
                sizeBytes = 8_100_000_000L,
                progressFraction = 1f,
                files = listOf(CloudLibraryFile("studio-severance-episode", "Severance.S02E01.1080p.mkv", 1_300_000_000L, "video/x-matroska")),
            ),
            CloudLibraryItem(
                providerId = "preview:torrentio",
                providerName = "Torrentio",
                id = "studio-foundation",
                type = CloudLibraryItemType.WebDownload,
                name = "Foundation · Episode 5",
                status = "ready",
                sizeBytes = 2_400_000_000L,
                progressFraction = 1f,
                files = listOf(CloudLibraryFile("studio-foundation-episode", "Foundation.S03E05.1080p.mkv", 2_400_000_000L, "video/x-matroska")),
            ),
            CloudLibraryItem(
                providerId = "preview:comet",
                providerName = "Comet",
                id = "studio-one-piece",
                type = CloudLibraryItemType.File,
                name = "One Piece · Latest episode",
                status = "ready",
                sizeBytes = 1_100_000_000L,
                progressFraction = 1f,
                files = listOf(CloudLibraryFile("studio-one-piece-episode", "One.Piece.Latest.Episode.1080p.mp4", 1_100_000_000L, "video/mp4")),
            ),
        )
    }
    val visibleCloudPreviewItems = remember(cloudPreviewItems, cloudQuery, cloudProvider, cloudTypeName) {
        cloudPreviewItems.filter { item ->
            (cloudQuery.isBlank() ||
                item.name.contains(cloudQuery, ignoreCase = true) ||
                item.files.any { file -> file.name.contains(cloudQuery, ignoreCase = true) }) &&
                (cloudProvider.isNullOrBlank() || item.providerId == cloudProvider) &&
                (cloudTypeName.isNullOrBlank() || item.type.name == cloudTypeName)
        }
    }
    val selectedCloudPreviewItem = visibleCloudPreviewItems.firstOrNull { it.stableKey == selectedCloudItemKey }
    val previewSelectableSurfaces = libraryStudioSelectableSurfaces(
        mode = viewMode,
        calendarVisible = showCalendarPreview,
        cloudToolbarVisible = selectedCloudPreviewItem == null,
    )
    LaunchedEffect(viewMode, selectedSurface, previewSelectableSurfaces) {
        val visibleSelection = libraryStudioResolvedPreviewSurface(
            mode = viewMode,
            selectedSurface = selectedSurface,
            selectableSurfaces = previewSelectableSurfaces,
        )
        if (visibleSelection != selectedSurface) onSelectSurface(visibleSelection)
    }
    val selectPreviewSurface: (LiquidGlassSurface) -> Unit = { surface ->
        if (surface in previewSelectableSurfaces) onSelectSurface(surface)
    }
    val previewDownloadCards = remember(previewDownloadPaused, previewQueuedDownloadPaused) {
        listOf(
            ActiveDownloadCard(
                title = "Dune: Part Two",
                poster = null,
                isShow = false,
                contentId = "studio-preview-download",
                status = if (previewDownloadPaused) DownloadStatus.Paused else DownloadStatus.Downloading,
                progressFraction = 0.68f,
                segmentProgresses = listOf(0.68f),
                totalEpisodeCount = 1,
            ),
            ActiveDownloadCard(
                title = "Severance · Season 2",
                poster = null,
                isShow = true,
                contentId = "studio-preview-queued-series",
                status = if (previewQueuedDownloadPaused) DownloadStatus.Paused else DownloadStatus.Queued,
                progressFraction = 0f,
                segmentProgresses = listOf(0f, 0f, 0f),
                totalEpisodeCount = 3,
            ),
            ActiveDownloadCard(
                title = "Arrival",
                poster = null,
                isShow = false,
                contentId = "studio-preview-failed-movie",
                status = DownloadStatus.Failed,
                progressFraction = 0f,
                segmentProgresses = listOf(0f),
                totalEpisodeCount = 1,
            ),
        )
    }
    val libraryRecipe = remember(settings) {
        liquidGlassSurfaceRecipe(LiquidGlassSurface.LIBRARY, settings.forSurface(LiquidGlassSurface.LIBRARY))
    }
    val cloudSearchRecipe = remember(settings) {
        liquidGlassSurfaceRecipe(
            LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
            settings.forSurface(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH),
        )
    }
    val savedSearchGlassRecipe = remember(settings) {
        liquidGlassSurfaceRecipe(
            LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER,
            settings.forSurface(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER),
        )
    }
    val savedSortOption = remember(savedSort) {
        runCatching { LibrarySortOption.valueOf(savedSort) }
            .getOrDefault(LibrarySortOption.ADDED_DESC)
    }
    val visiblePreviewSavedItems = remember(previewSavedItems, savedSearchQuery, savedSortOption) {
        val query = savedSearchQuery.trim()
        val filtered = previewSavedItems.filter { item ->
            query.isBlank() || item.name.contains(query, ignoreCase = true)
        }
        when (savedSortOption) {
            LibrarySortOption.ADDED_ASC -> filtered.reversed()
            LibrarySortOption.RATING_DESC -> filtered.sortedByDescending { it.imdbRating?.toDoubleOrNull() }
            LibrarySortOption.TITLE_ASC -> filtered.sortedBy { it.name.lowercase() }
            LibrarySortOption.TITLE_DESC -> filtered.sortedByDescending { it.name.lowercase() }
            LibrarySortOption.RELEASED_ASC -> filtered.sortedBy { it.releaseInfo.orEmpty().take(4) }
            LibrarySortOption.RELEASED_DESC -> filtered.sortedByDescending { it.releaseInfo.orEmpty().take(4) }
            LibrarySortOption.DEFAULT, LibrarySortOption.ADDED_DESC -> filtered
        }
    }
    val previewSavedMovieItems = remember(visiblePreviewSavedItems) {
        visiblePreviewSavedItems.filter { it.type == "movie" }
    }
    val previewSavedSeriesItems = remember(visiblePreviewSavedItems) {
        visiblePreviewSavedItems.filter { it.type == "series" }
    }
    val previewSavedProjection = remember(
        previewSavedItems,
        savedSectionKey,
        savedType,
        savedGenre,
        savedYear,
        savedSearchQuery,
        savedWatchedFilter,
        previewSavedWatchedIds,
        savedSortOption,
    ) {
        buildLibraryStudioSavedProjection(
            items = previewSavedItems,
            selectedSectionKey = savedSectionKey,
            selectedType = savedType,
            sortOption = savedSortOption,
            selectedGenre = savedGenre,
            selectedYear = savedYear,
            watchedFilter = savedWatchedFilter,
            watchedIds = previewSavedWatchedIds,
            searchQuery = savedSearchQuery,
        )
    }
    val rendererAvailable = isLiquidGlassAvailable()
    val baseBackground = MaterialTheme.colorScheme.background
    var measuredHeaderHeightPx by remember(viewMode) { mutableStateOf(0) }
    val density = LocalDensity.current
    val headerHeight = libraryMeasuredHeight(
        measuredHeightPx = measuredHeaderHeightPx,
        density = density.density,
        fallback = when (viewMode) {
            LibraryViewMode.Cloud -> 132.dp
            LibraryViewMode.Saved -> 176.dp
            LibraryViewMode.Downloaded, LibraryViewMode.Servers -> 104.dp
        },
    )

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(liquidGlassLibraryStudioPreviewHeight(maxWidth, availableHeight))
                .clip(RoundedCornerShape(14.dp)),
        ) {
        // Capture the same blank poster shelves that appear in the preview; the glass lens samples this layer.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nuvioBackdropSource(backdrop),
        ) {
            when {
                viewMode == LibraryViewMode.Cloud -> LiquidGlassLibraryCloudBackdrop()
                libraryStudioUsesPosterBackdrop(viewMode) -> LiquidGlassLibraryBlankPosterBackdrop(
                    movieItems = previewSavedMovieItems,
                    seriesItems = previewSavedSeriesItems,
                    baseBackground = baseBackground,
                    headerHeight = headerHeight,
                )
                else -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(baseBackground),
                )
            }
        }

        // Keep Cloud filters, search and the blank icon cards in one scroll container, matching production.
        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides backdrop,
            LocalLiquidGlassPreviewSettings provides settings,
        ) {
            if (viewMode == LibraryViewMode.Cloud) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = libraryCloudPreviewViewportTopInset(viewMode, headerHeight))
                        .testTag("library_cloud_preview_results"),
                    contentPadding = PaddingValues(bottom = 104.dp, start = 8.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.nuvio.spacing.listGap),
                ) {
                    if (selectedCloudPreviewItem == null) {
                        stickyHeader(key = "library-cloud-preview-controls") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(libraryCloudToolbarBackgroundColor(artworkBackgroundActive = viewMode == LibraryViewMode.Cloud)),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val allProvidersLabel = stringResource(Res.string.cloud_library_provider_all)
                                val providerOptions = remember(allProvidersLabel) {
                                    listOf(
                                        NuvioDropdownOption("", allProvidersLabel),
                                        NuvioDropdownOption("preview:torrentio", "Torrentio"),
                                        NuvioDropdownOption("preview:comet", "Comet"),
                                    )
                                }
                                CloudLibraryToolbar(
                                    uiState = CloudLibraryUiState(
                                        isLoaded = true,
                                        isEnabled = true,
                                        isRefreshing = cloudPreviewRefreshing,
                                    ),
                                    selectedProviderId = cloudProvider,
                                    selectedType = cloudTypeName
                                        ?.let { name -> CloudLibraryItemType.entries.firstOrNull { it.name == name } },
                                    availableTypes = CloudLibraryItemType.entries,
                                    onProviderSelected = {
                                        cloudProvider = it
                                        selectedCloudItemKey = null
                                        selectedCloudFileName = null
                                        directPlayPreviewFileName = null
                                    },
                                    onTypeSelected = {
                                        cloudTypeName = it?.name
                                        selectedCloudItemKey = null
                                        selectedCloudFileName = null
                                        directPlayPreviewFileName = null
                                    },
                                    onRefresh = {
                                        selectedCloudItemKey = null
                                        selectedCloudFileName = null
                                        directPlayPreviewFileName = null
                                        cloudPreviewRefreshing = true
                                        cloudRefreshGeneration++
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    previewGlass = true,
                                    selectedPreviewSurface = selectedSurface,
                                    onPreviewSurfaceSelected = selectPreviewSurface,
                                    previewProviderOptions = providerOptions,
                                    showClearFilters = cloudProvider != null ||
                                        cloudTypeName != null ||
                                        cloudQuery.isNotBlank(),
                                    onClearFilters = {
                                        cloudProvider = null
                                        cloudTypeName = null
                                        cloudQuery = ""
                                        selectedCloudItemKey = null
                                        selectedCloudFileName = null
                                        directPlayPreviewFileName = null
                                    },
                                )
    
                                val cloudSearchShape = liquidGlassShape(
                                    surface = LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                    defaultShape = RoundedCornerShape(12.dp),
                                    preview = true,
                                )
                                val cloudSearchGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
                                    surface = LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                    preview = true,
                                    platformSupported = rendererAvailable,
                                )
                                val nativeCloudSearchEnabled = isNativeLiquidGlassControlsAvailable() &&
                                    selectedSurface == LiquidGlassSurface.LIBRARY_CLOUD_SEARCH &&
                                    isLiquidGlassSurfaceEffectivelyEnabled(
                                        LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                        preview = true,
                                        platformSupported = true,
                                    )
                                CloudLibrarySearchField(
                                    query = cloudQuery,
                                    onQueryChange = {
                                        cloudQuery = it
                                        selectedCloudItemKey = null
                                        selectedCloudFileName = null
                                        directPlayPreviewFileName = null
                                    },
                                    nativeGlassEnabled = nativeCloudSearchEnabled,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 8.dp)
                                        .then(
                                            if (cloudSearchGlassEnabled && !nativeCloudSearchEnabled) {
                                                Modifier.liquidGlassForSurface(
                                                    surface = LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                                    shape = cloudSearchShape,
                                                    tint = MaterialTheme.colorScheme.surface.copy(alpha = cloudSearchRecipe.tintOpacity),
                                                    fallback = MaterialTheme.nuvio.colors.surfaceCard,
                                                    blurRadius = cloudSearchRecipe.blurRadiusDp.dp,
                                                    refractionHeight = cloudSearchRecipe.refractionHeightDp.dp,
                                                    refractionAmount = cloudSearchRecipe.refractionAmountDp.dp,
                                                    preview = true,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    transparentContainer = cloudSearchGlassEnabled,
                                    shape = cloudSearchShape,
                                    showOutline = shouldDrawNuvioInputFieldOutline(
                                        glassSurfaceEnabled = cloudSearchGlassEnabled,
                                        glassRimCanRender = cloudSearchGlassEnabled && isLiquidGlassBackdropReady(backdrop),
                                    ),
                                    onGlassSurfaceInteracted = {
                                        selectPreviewSurface(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH)
                                    },
                                )
                            }
                        }
    
                    }
                    if (selectedCloudPreviewItem == null) {
                        items(
                            items = visibleCloudPreviewItems,
                            key = { item -> item.stableKey },
                        ) { item ->
                            CloudLibraryRow(
                                item = item,
                                onClick = {
                                    val playableFiles = item.playableFiles
                                    when {
                                        playableFiles.size == 1 -> {
                                            selectedCloudItemKey = null
                                            selectedCloudFileName = null
                                            directPlayPreviewFileName = playableFiles.single().name
                                        }
                                        playableFiles.size > 1 -> {
                                            selectedCloudItemKey = item.stableKey
                                            selectedCloudFileName = null
                                            directPlayPreviewFileName = null
                                        }
                                        else -> {
                                            selectedCloudItemKey = null
                                            selectedCloudFileName = null
                                            directPlayPreviewFileName = null
                                        }
                                    }
                                },
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                        directPlayPreviewFileName?.let { fileName ->
                            item(key = "studio-cloud-direct-play-preview") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.nuvio.colors.textSecondary,
                                    )
                                    Text(
                                        text = stringResource(
                                            Res.string.settings_liquid_glass_preview_direct_play,
                                            fileName,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.nuvio.colors.textSecondary,
                                    )
                                }
                            }
                        }
                    } else {
                        cloudLibraryFilePickerContent(
                            cloudItem = selectedCloudPreviewItem,
                            keyPrefix = "studio-cloud-picker-${selectedCloudPreviewItem.stableKey}",
                            onBack = {
                                selectedCloudItemKey = null
                                selectedCloudFileName = null
                                        directPlayPreviewFileName = null
                            },
                            onFileSelected = { file ->
                                selectedCloudFileName = file.name
                            },
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        selectedCloudFileName?.let { fileName ->
                            item(key = "studio-cloud-file-selected") {
                                Text(
                                    text = fileName,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.nuvio.colors.textSecondary,
                                )
                            }
                        }
                    }
                }
            } else if (viewMode == LibraryViewMode.Saved) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = headerHeight + 8.dp)
                        .testTag("library_studio_saved_shelves"),
                    contentPadding = PaddingValues(bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    item(key = "library-studio-saved-movies") {
                        NuvioShelfSection(
                            title = "Movies",
                            entries = previewSavedMovieItems,
                            headerHorizontalPadding = 16.dp,
                            rowContentPadding = PaddingValues(horizontal = 12.dp),
                            itemSpacing = 8.dp,
                            contentSpacing = 8.dp,
                            showAccent = false,
                            itemCountLabel = stringResource(Res.string.library_item_count_plural, previewSavedMovieItems.size),
                            key = { item -> item.id },
                            rowModifier = Modifier.testTag("library_studio_saved_movies_row"),
                        ) { item ->
                            LibraryStudioBlankPoster(
                                item,
                                testTag = "library_studio_blank_poster_${item.id}",
                            )
                        }
                    }
                    item(key = "library-studio-saved-series") {
                        NuvioShelfSection(
                            title = "Series",
                            entries = previewSavedSeriesItems,
                            headerHorizontalPadding = 16.dp,
                            rowContentPadding = PaddingValues(horizontal = 12.dp),
                            itemSpacing = 8.dp,
                            contentSpacing = 8.dp,
                            showAccent = false,
                            itemCountLabel = stringResource(Res.string.library_item_count_plural, previewSavedSeriesItems.size),
                            key = { item -> item.id },
                            rowModifier = Modifier.testTag("library_studio_saved_series_row"),
                        ) { item ->
                            LibraryStudioBlankPoster(
                                item,
                                testTag = "library_studio_blank_poster_${item.id}",
                            )
                        }
                    }
                }
            } else if (viewMode == LibraryViewMode.Downloaded) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(top = headerHeight + 8.dp),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (previewFolderLocationExpanded) {
                        item(key = "studio-download-location-preview") {
                            Text(
                                text = stringResource(Res.string.settings_liquid_glass_preview_download_location_note),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (previewActiveQueueVisible) {
                    item(key = "studio-download-active-heading") {
                        Text(
                            text = stringResource(Res.string.downloads_section_active),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.nuvio.colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    item(key = "studio-download-active-card") {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            previewDownloadCards.forEach { card ->
                                ActiveDownloadPosterCard(
                                    item = card,
                                    posterPattern = "",
                                    onClick = {},
                                    onTogglePause = when (card.contentId) {
                                        "studio-preview-download" -> {
                                            { previewDownloadPaused = !previewDownloadPaused }
                                        }
                                        "studio-preview-queued-series" -> {
                                            { previewQueuedDownloadPaused = !previewQueuedDownloadPaused }
                                        }
                                        else -> null
                                    },
                                )
                            }
                        }
                    }
                    }
                    item(key = "studio-download-completed-row") {
                        HomeCatalogRowSection(section = previewDownloadedSection, sectionPadding = 8.dp, onPosterClick = {})
                    }
                }
            } else if (viewMode == LibraryViewMode.Servers) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(top = headerHeight + 8.dp),
                    contentPadding = PaddingValues(bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    serverLibraryContent(
                        shelves = visibleServerPreviewShelves,
                        watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(),
                        onCatalogClick = {},
                        onPosterClick = {},
                        onPosterLongClick = {},
                        onRetry = { previewServerFailureVisible = false },
                    )
                }
            }

            // The poster-backed surface scrolls behind a separate fixed Library header, like Search.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeight + 8.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        if (viewMode == LibraryViewMode.Cloud) {
                            Brush.verticalGradient(
                                colorStops = libraryCloudHeaderScrimColorStops().toTypedArray(),
                            )
                        } else {
                            Brush.verticalGradient(
                                listOf(
                                    baseBackground.copy(alpha = 0.28f),
                                    baseBackground.copy(alpha = 0.12f),
                                    Color.Transparent,
                                ),
                            )
                        },
                    ),
            )

            Column(
                modifier = Modifier
                    .onSizeChanged { size ->
                        if (measuredHeaderHeightPx != size.height) {
                            measuredHeaderHeightPx = size.height
                        }
                    }
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.library_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.nuvio.colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    when (viewMode) {
                        LibraryViewMode.Saved -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LibrarySavedSearchToggle(
                                    isExpanded = savedSearchExpanded,
                                    query = savedSearchQuery,
                                    onExpandedChange = { savedSearchExpanded = it },
                                    onCancelSearch = {
                                        savedSearchQuery = ""
                                        savedSearchExpanded = false
                                    },
                                )
                                Box {
                                    IconButton(
                                        onClick = { showLibraryActionsMenu = true },
                                        modifier = Modifier.size(48.dp).testTag("library_studio_saved_more_actions"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = stringResource(Res.string.compose_player_more_actions),
                                            tint = MaterialTheme.nuvio.colors.textMuted,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showLibraryActionsMenu,
                                        onDismissRequest = { showLibraryActionsMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(Res.string.library_calendar_open)) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.CalendarMonth,
                                                    contentDescription = null,
                                                )
                                            },
                                            onClick = {
                                                showLibraryActionsMenu = false
                                                showCalendarPreview = true
                                            },
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        viewModeName = LibraryViewMode.Downloaded.name
                                        selectedCloudItemKey = null
                                        onSelectSurface(LiquidGlassSurface.LIBRARY)
                                    },
                                    modifier = Modifier.size(48.dp).testTag("library_studio_downloads_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = stringResource(Res.string.compose_settings_root_downloads_title),
                                        tint = liquidGlassIconTint(
                                            LiquidGlassSurface.LIBRARY,
                                            MaterialTheme.nuvio.colors.textMuted,
                                        ),
                                    )
                                }
                            }
                        }
                        LibraryViewMode.Downloaded -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val downloadLocationLabel = stringResource(
                                    Res.string.settings_liquid_glass_preview_download_location,
                                )
                                val downloadLocationStateDescription = stringResource(
                                    if (previewFolderLocationExpanded) {
                                        Res.string.settings_liquid_glass_preview_download_location_visible
                                    } else {
                                        Res.string.settings_liquid_glass_preview_download_location_hidden
                                    },
                                )
                                IconButton(
                                    onClick = { previewFolderLocationExpanded = !previewFolderLocationExpanded },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("library_studio_download_location_toggle")
                                        .semantics {
                                            stateDescription = downloadLocationStateDescription
                                            if (previewFolderLocationExpanded) {
                                                collapse(label = downloadLocationLabel) {
                                                    previewFolderLocationExpanded = false
                                                    true
                                                }
                                            } else {
                                                expand(label = downloadLocationLabel) {
                                                    previewFolderLocationExpanded = true
                                                    true
                                                }
                                            }
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = downloadLocationLabel,
                                        tint = MaterialTheme.nuvio.colors.textMuted,
                                    )
                                }
                                Box {
                                    IconButton(
                                        onClick = { showLibraryActionsMenu = true },
                                        modifier = Modifier.size(48.dp).testTag("library_studio_downloaded_more_actions"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = stringResource(Res.string.compose_player_more_actions),
                                            tint = MaterialTheme.nuvio.colors.textMuted,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showLibraryActionsMenu,
                                        onDismissRequest = { showLibraryActionsMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(stringResource(Res.string.downloads_show_active_queued))
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Schedule, contentDescription = null)
                                            },
                                            onClick = {
                                                showLibraryActionsMenu = false
                                                previewActiveQueueVisible = !previewActiveQueueVisible
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        LibraryViewMode.Servers -> {
                            TextButton(
                                onClick = { previewServerFailureVisible = !previewServerFailureVisible },
                            ) {
                                Text(
                                    stringResource(
                                        if (previewServerFailureVisible) {
                                            Res.string.settings_liquid_glass_preview_server_restore
                                        } else {
                                            Res.string.settings_liquid_glass_preview_server_failure
                                        },
                                    ),
                                )
                            }
                        }
                        LibraryViewMode.Cloud -> Unit
                    }
                }

                val sourceSwitchShape = liquidGlassShape(
                    surface = LiquidGlassSurface.LIBRARY,
                    defaultShape = RoundedCornerShape(50.dp),
                    preview = true,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                ) {
                    LibrarySourceSwitch(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (selectedSurface == LiquidGlassSurface.LIBRARY) {
                                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, sourceSwitchShape)
                                } else {
                                    Modifier
                                },
                            ),
                        selectedMode = viewMode,
                        showServers = false,
                        onModeSelected = { viewModeName = it.name },
                        onPreviewModeSelected = { mode ->
                            // Returning to a Library destination always restores its list/toolbar
                            // state, including when Cloud is tapped again from its file picker.
                            selectedCloudItemKey = null
                            selectedCloudFileName = null
                            directPlayPreviewFileName = null
                            viewModeName = mode.name
                            onSelectSurface(libraryStudioPrimarySurface(mode))
                        },
                    )
                }

                if (viewMode == LibraryViewMode.Saved) {
                    val savedSortGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
                        surface = LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER,
                        preview = true,
                        platformSupported = rendererAvailable,
                    )
                    LiquidGlassTextContrastScope(
                        enabled = savedSortGlassEnabled,
                    ) {
                    LibrarySavedControls(
                        layoutMode = savedLayoutMode,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = savedSortOption,
                        verticalProjection = previewSavedProjection,
                        searchQuery = savedSearchQuery,
                        onSearchQueryChange = { savedSearchQuery = it },
                        searchExpanded = savedSearchExpanded,
                        watchedFilter = savedWatchedFilter,
                        onSectionSelected = { savedSectionKey = it },
                        onTypeSelected = { savedType = it },
                        onGenreSelected = { savedGenre = it },
                        onYearSelected = { savedYear = it },
                        onWatchedFilterSelected = { savedWatchedFilterName = it.name },
                        onSortSelected = { savedSort = it.name },
                        showClearFilters = libraryHasActiveSavedFilters(
                            selectedSectionKey = savedSectionKey,
                            selectedType = savedType,
                            selectedGenre = savedGenre,
                            selectedYear = savedYear,
                            watchedFilter = savedWatchedFilter,
                            searchQuery = savedSearchQuery,
                        ),
                        onClearFilters = {
                            savedSectionKey = "watchlist"
                            savedType = null
                            savedGenre = null
                            savedYear = null
                            savedWatchedFilterName = LibraryWatchedFilter.ALL.name
                            savedSearchQuery = ""
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .padding(top = 8.dp, bottom = 14.dp),
                        sortGlassSurface = LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER,
                        searchGlassRecipe = savedSearchGlassRecipe,
                        searchGlassEnabled = savedSortGlassEnabled,
                        previewGlass = true,
                        selectedPreviewSurface = selectedSurface,
                        onPreviewSurfaceSelected = selectPreviewSurface,
                    )
                    }
                }
            }
            val previewBottomNavigationItems = listOf(
                FloatingNavigationItem(
                    label = stringResource(Res.string.compose_nav_home),
                    selected = selectedLibraryNavigationTab == 0,
                    onClick = { selectedLibraryNavigationTab = 0 },
                    icon = Icons.Default.Home,
                    testTag = "library_preview_navigation_home",
                ),
                FloatingNavigationItem(
                    label = stringResource(Res.string.compose_nav_search),
                    selected = selectedLibraryNavigationTab == 1,
                    onClick = { selectedLibraryNavigationTab = 1 },
                    icon = Icons.Rounded.Search,
                    testTag = "library_preview_navigation_search",
                ),
                FloatingNavigationItem(
                    label = stringResource(Res.string.compose_nav_library),
                    selected = selectedLibraryNavigationTab == 2,
                    onClick = { selectedLibraryNavigationTab = 2 },
                    icon = Icons.Rounded.VideoLibrary,
                    testTag = "library_preview_navigation_library",
                ),
                FloatingNavigationItem(
                    label = stringResource(Res.string.compose_nav_profile),
                    selected = selectedLibraryNavigationTab == 3,
                    onClick = { selectedLibraryNavigationTab = 3 },
                    icon = Icons.Default.Person,
                    testTag = "library_preview_navigation_profile",
                ),
            )
            FloatingNavigationBar(
                items = previewBottomNavigationItems,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp)
                    .testTag("library_studio_bottom_navigation"),
                backdrop = backdrop,
                contentPadding = PaddingValues(vertical = 12.dp),
                previewGlass = true,
            )

            if (showCalendarPreview) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.44f))
                        .clickable { showCalendarPreview = false },
                    contentAlignment = Alignment.Center,
                ) {
                    LibraryCalendarGlassPreview(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .height(300.dp),
                        selectedPreview = selectedSurface == LiquidGlassSurface.LIBRARY_CALENDAR,
                        onSelect = { selectPreviewSurface(LiquidGlassSurface.LIBRARY_CALENDAR) },
                        onDismissPreview = { showCalendarPreview = false },
                    )
                }
            }
        }
        }
    }
}
