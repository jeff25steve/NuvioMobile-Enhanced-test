package com.nuvio.app.navigation

import androidx.navigation3.runtime.NavKey
import com.nuvio.app.features.details.CreditSource
import com.nuvio.app.features.details.CreditRouteOwner
import com.nuvio.app.features.details.CreditRouteRestoreWitness
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
sealed interface AppRoute : NavKey {
    val title: String?
        get() = null

    val subtitle: String?
        get() = null

    /** Full-screen destinations such as the video player keep native navigation chrome hidden. */
    val hidesNavigationBar: Boolean
        get() = false

    /** Stable enough to apply Navigation 3 launchSingleTop semantics in SwiftUI. */
    val navigationIdentity: String
        get() = toString()

    /** Lets an explicitly cross-tab route select its native SwiftUI stack. */
    val preferredTabName: String?
        get() = null
}

@Serializable
sealed interface SettingsDestinationRoute : AppRoute {
    override val preferredTabName: String?
        get() = "Settings"
}

@Serializable
data object TabsRoute : AppRoute

@Serializable
data class DetailRoute(
    val type: String,
    val id: String,
    override val title: String? = null,
    val initialSeasonNumber: Int? = null,
    val initialEpisodeNumber: Int? = null,
    @Deprecated("Voice search now uses the standard details pipeline.")
    val localOnly: Boolean = false,
    val preferredMetaProviderKey: String? = null,
    /** Artwork shown immediately while the detail provider resolves full metadata. */
    val initialArtworkUrl: String? = null,
    /** Alternate preview artwork to try when the primary poster URL is unavailable. */
    val initialArtworkFallbackUrls: List<String> = emptyList(),
    /** Originating catalogue add-on; used only after resolved-ID metadata providers fail. */
    val catalogMetaProviderKey: String? = null,
) : AppRoute

@Serializable
data class PersonDetailRoute(
    val personId: Int,
    val personName: String,
    val personPhoto: String? = null,
    val castAvatarTransitionKey: String? = null,
    val preferCrew: Boolean = false,
    val creditSource: CreditSource? = null,
    @Transient val creditRouteOwner: CreditRouteOwner? = null,
    val creditRestoreWitness: CreditRouteRestoreWitness? = null,
) : AppRoute {
    override val title: String
        get() = personName
}

@Serializable
data class EntityBrowseRoute(
    val entityKind: String,
    val entityId: Int,
    val entityName: String,
    val sourceType: String = "tv",
    val creditSource: CreditSource? = null,
    @Transient val creditRouteOwner: CreditRouteOwner? = null,
    val creditRestoreWitness: CreditRouteRestoreWitness? = null,
) : AppRoute {
    override val title: String
        get() = entityName
}

/** A settings leaf promoted from the former in-screen page state machine. */
@Serializable
data class SettingsPageRoute(
    val pageName: String,
    override val title: String,
    val settingKey: String? = null,
) : SettingsDestinationRoute

@Serializable
data class HomescreenSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class CatalogsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class MetaScreenSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class ContinueWatchingSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class PartyRoute(
    val code: String = "",
    override val title: String = "",
) : SettingsDestinationRoute

@Serializable
data class DownloadsRoute(override val title: String = "") : AppRoute {
    override val preferredTabName: String
        get() = "Library"
}

/** Full-screen episode calendar, opened from the Library destination. */
@Serializable
data object CalendarRoute : AppRoute {
    override val preferredTabName: String
        get() = "Library"
}

@Serializable
data class DownloadsSettingsRoute(override val title: String = "") : SettingsDestinationRoute {
    override val preferredTabName: String?
        get() = null
}

@Serializable
data class DownloadShowRoute(
    val showId: String,
    override val title: String,
) : AppRoute

@Serializable
data class AddonsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class PluginsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class PluginProviderTestRoute(
    override val title: String = "",
    val scraperId: String? = null,
) : SettingsDestinationRoute

@Serializable
data class AccountSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class SupportersContributorsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class LicensesAttributionsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class WhatsNewSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class ProfileEditRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class CollectionsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class CollectionEditorRoute(
    val collectionId: String? = null,
    override val title: String = "",
) : AppRoute

@Serializable
data class CollectionEditorPageRoute(
    val collectionId: String? = null,
    val pageName: String,
    override val title: String,
) : AppRoute

@Serializable
data class FolderDetailRoute(
    val collectionId: String,
    val folderId: String,
    override val title: String = "",
) : AppRoute

@Serializable
data class StreamRoute(
    val launchId: Long,
    override val title: String = "",
) : AppRoute

@Serializable
data class CatalogRoute(
    val launchId: Long,
    override val title: String = "",
    override val subtitle: String? = null,
) : AppRoute

@Serializable
data class PlayerRoute(
    val launchId: Long,
    override val title: String = "",
) : AppRoute {
    override val hidesNavigationBar: Boolean
        get() = true
}
