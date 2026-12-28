package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_ios_hardware_decoder_off
import nuvio.composeapp.generated.resources.player_ios_preset_compatibility_desc
import nuvio.composeapp.generated.resources.player_ios_preset_compatibility_label
import nuvio.composeapp.generated.resources.player_ios_preset_custom_desc
import nuvio.composeapp.generated.resources.player_ios_preset_custom_label
import nuvio.composeapp.generated.resources.player_ios_preset_native_edr_desc
import nuvio.composeapp.generated.resources.player_ios_preset_native_edr_label
import nuvio.composeapp.generated.resources.player_ios_preset_sdr_tone_mapped_desc
import nuvio.composeapp.generated.resources.player_ios_preset_sdr_tone_mapped_label
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

data class PlayerLaunch(
    val profileId: Int,
    val title: String,
    val sourceUrl: String,
    val sourceAudioUrl: String? = null,
    val sourceHeaders: Map<String, String> = emptyMap(),
    val sourceResponseHeaders: Map<String, String> = emptyMap(),
    val externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle> = emptyList(),
    val streamType: String? = null,
    /** Channel-specific DRM configuration; never persisted in the URL or shared global registry. */
    val playbackDrm: PlaybackDrm? = null,
    val logo: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val episodeThumbnail: String? = null,
    val streamTitle: String,
    val streamSubtitle: String? = null,
    val bingeGroup: String? = null,
    val pauseDescription: String? = null,
    val providerName: String,
    val providerAddonId: String? = null,
    val contentType: String? = null,
    val videoId: String? = null,
    val parentMetaId: String,
    val parentMetaType: String,
    val torrentInfoHash: String? = null,
    val torrentFileIdx: Int? = null,
    val torrentFilename: String? = null,
    val torrentTrackers: List<String> = emptyList(),
    val initialPositionMs: Long = 0L,
    val initialProgressFraction: Float? = null,
    val contentLanguage: String? = null,
    val subtitleExtras: SubtitleRequestExtras? = null,
    val sourceFilename: String? = null,
    val stream: com.nuvio.app.features.streams.StreamItem? = null,
    /** The source was taken from the reuse-last-link cache, not picked fresh from add-ons. */
    val sourceFromLinkCache: Boolean = false,
    /** The source was picked by auto source selection (or reused from the link cache). */
    val sourceAutoSelected: Boolean = false,
)

internal class PlayerLaunchWithDiskCacheOwner(
    val launch: PlayerLaunch,
    val diskCacheOwner: PlayerDiskCacheOwner?,
) {
    override fun toString(): String = "PlayerLaunchWithDiskCacheOwner"
}

object PlayerLaunchStore {
    /**
     * Hard cap on the launches kept in memory. A launch carries the whole playback payload
     * (headers, subtitles, stream metadata), so only the most recent ones are retained.
     */
    private const val MAX_LAUNCHES = 8

    /**
     * How long a launch stays readable after the player screen went away. A configuration
     * change disposes and recreates the composition and the player re-reads its launch from
     * the store, so the payload has to outlive the disposal by a small margin.
     */
    private const val EXITED_LAUNCH_GRACE_MS = 30_000L

    private val exitClock = TimeSource.Monotonic

    private val lock = SynchronizedObject()
    private var nextLaunchId = 1L
    private val launches = mutableMapOf<Long, LaunchEntry>()

    private data class LaunchEntry(
        val launch: PlayerLaunch,
        val diskCacheOwner: PlayerDiskCacheOwner?,
        /** Set once the player screen for this launch is gone. */
        val exitedAt: TimeMark? = null,
    )

    // Callers without an exact source-navigation owner still play normally,
    // but must not infer an account/profile for persistent disk reuse.
    fun put(launch: PlayerLaunch): Long = putWithDiskCacheOwner(launch, null)

    internal fun putWithDiskCacheOwner(launch: PlayerLaunch, owner: PlayerDiskCacheOwner?): Long = synchronized(lock) {
        val launchId = nextLaunchId++
        launches[launchId] = LaunchEntry(launch, owner?.takeIf { it.profileId == launch.profileId })
        prune()
        launchId
    }

    private fun reclaim(launchId: Long): LaunchEntry? {
        prune()
        val entry = launches[launchId] ?: return null
        if (entry.exitedAt != null) {
            // The player came back (configuration change): reclaim the launch.
            launches[launchId] = entry.copy(exitedAt = null)
        }
        return entry
    }

    fun get(launchId: Long): PlayerLaunch? = synchronized(lock) { reclaim(launchId)?.launch }

    internal fun getWithDiskCacheOwner(launchId: Long): PlayerLaunchWithDiskCacheOwner? = synchronized(lock) {
        reclaim(launchId)?.let { PlayerLaunchWithDiskCacheOwner(it.launch, it.diskCacheOwner) }
    }

    fun update(launchId: Long, transform: (PlayerLaunch) -> PlayerLaunch) {
        val entry = synchronized(lock) { launches[launchId] } ?: return
        // The caller's transform must not acquire other runtime/auth locks while
        // holding the store lock. Commit only against the exact captured entry.
        val updated = transform(entry.launch)
        synchronized(lock) {
            if (launches[launchId] === entry) {
                launches[launchId] = entry.copy(
                    launch = updated,
                    diskCacheOwner = entry.diskCacheOwner?.takeIf { it.profileId == updated.profileId },
                )
            }
        }
    }

    fun remove(launchId: Long) {
        synchronized(lock) { launches.remove(launchId) }
    }

    fun clear() = synchronized(lock) {
        // Outgoing runtime callbacks can still carry an old ID after account cleanup.
        // Never let one mutate or remove a new launch in this process.
        launches.clear()
    }

    /**
     * Called when the player screen goes away: the launch is dropped as soon as the restore
     * window expires, so leaving the player does not keep the payload alive for the session.
     */
    fun markExited(launchId: Long) = synchronized(lock) {
        val entry = launches[launchId] ?: return@synchronized
        launches[launchId] = entry.copy(exitedAt = exitClock.markNow())
    }

    /** Number of launches currently held by the store. */
    internal val size: Int get() = synchronized(lock) { launches.size }

    private fun prune() {
        val expired = launches.entries
            .filter { (_, entry) ->
                val exitedAt = entry.exitedAt
                exitedAt != null && exitedAt.elapsedNow() >= EXITED_LAUNCH_GRACE_MS.milliseconds
            }
            .map { it.key }
        expired.forEach { launches.remove(it) }

        while (launches.size > MAX_LAUNCHES) {
            // Prefer dropping launches whose player already exited, oldest first.
            val victim = launches.entries
                .filter { it.value.exitedAt != null }
                .minByOrNull { it.key }
                ?: launches.entries.minByOrNull { it.key }
                ?: break
            launches.remove(victim.key)
        }
    }
}

enum class PlayerResizeMode {
    Fit,
    Fill,
    Zoom,
}

enum class AndroidPlaybackEngine(
    val label: String,
) {
    Auto("Auto"),
    ExoPlayer("ExoPlayer"),
    Libmpv("libmpv"),
}

enum class AndroidLibmpvVideoOutput(
    val mpvValue: String,
    val label: String,
    val description: String,
) {
    GpuNext(
        mpvValue = "gpu-next",
        label = "GPU next",
        description = "Modern GPU renderer with shader scaling. Android MPV tone-maps HDR to SDR; prefer ExoPlayer for native HDR output when supported.",
    ),
    Gpu(
        mpvValue = "gpu",
        label = "GPU",
        description = "Compatibility GPU renderer for devices that have issues with GPU next. Android MPV tone-maps HDR to SDR; prefer ExoPlayer for native HDR output when supported.",
    ),
}

internal fun mpvFilmGrainMode(videoOutput: AndroidLibmpvVideoOutput): String =
    when (videoOutput) {
        // libplacebo >= 7.387.0 fixes the Android OpenGL ES AV1 grain-coordinate bug.
        // Let mpv use gpu-next's film-grain capability instead of forcing CPU synthesis.
        AndroidLibmpvVideoOutput.GpuNext -> "auto"
        // The legacy gpu VO does not advertise GPU film-grain synthesis.
        AndroidLibmpvVideoOutput.Gpu -> "cpu"
    }

enum class AndroidLibmpvScalingFilter(
    val mpvValue: String?,
    val label: String,
    val description: String,
) {
    Default(
        mpvValue = null,
        label = "Default",
        description = "Follow the selected render-quality profile.",
    ),
    Bilinear(
        mpvValue = "bilinear",
        label = "Bilinear",
        description = "Fastest and lightest, with a softer image.",
    ),
    Mitchell(
        mpvValue = "mitchell",
        label = "Mitchell",
        description = "Balanced reconstruction with restrained ringing.",
    ),
    Spline36(
        mpvValue = "spline36",
        label = "Spline36",
        description = "Detailed reconstruction with a natural balance.",
    ),
    Lanczos(
        mpvValue = "lanczos",
        label = "Lanczos",
        description = "Detailed scaling with moderate GPU cost.",
    ),
    EwaLanczos(
        mpvValue = "ewa_lanczos",
        label = "EWA Lanczos",
        description = "High-quality polar scaling with higher GPU cost.",
    ),
    EwaLanczosSharp(
        mpvValue = "ewa_lanczossharp",
        label = "EWA Lanczos Sharp",
        description = "Sharper detail; may emphasize ringing on some content.",
    ),
    Hermite(
        mpvValue = "hermite",
        label = "Hermite",
        description = "Fast downscaling; can look softer or blockier when upscaling.",
    ),
    CatmullRom(
        mpvValue = "catmull_rom",
        label = "Catmull-Rom",
        description = "Sharper cubic scaling that can produce ringing.",
    ),
}

internal fun mpvScalingOptionValues(
    quality: AndroidLibmpvRenderQuality,
    upscaler: AndroidLibmpvScalingFilter,
    downscaler: AndroidLibmpvScalingFilter,
    chromaScaler: AndroidLibmpvScalingFilter,
): Map<String, String> {
    val profileUpscaler = when (quality) {
        AndroidLibmpvRenderQuality.Balanced -> "lanczos"
        AndroidLibmpvRenderQuality.HighQuality -> "ewa_lanczossharp"
        AndroidLibmpvRenderQuality.Performance -> "bilinear"
    }
    val profileDownscaler = when (quality) {
        AndroidLibmpvRenderQuality.Balanced,
        AndroidLibmpvRenderQuality.HighQuality -> "hermite"
        AndroidLibmpvRenderQuality.Performance -> "bilinear"
    }
    val scale = upscaler.mpvValue ?: profileUpscaler
    val downscale = downscaler.mpvValue ?: profileDownscaler
    val chroma = chromaScaler.mpvValue ?: scale
    return mapOf(
        "scale" to scale,
        "dscale" to downscale,
        "cscale" to chroma,
    )
}

enum class AndroidLibmpvRenderQuality(
    val profileName: String?,
    val label: String,
    val description: String,
) {
    Balanced(
        profileName = null,
        label = "Balanced",
        description = "Use mpv's built-in quality and performance defaults. Recommended for most devices.",
    ),
    HighQuality(
        profileName = "high-quality",
        label = "High quality",
        description = "Use EWA Lanczos sharp scaling and stronger HDR tone-mapping analysis. May increase GPU load or alias on some mobile GPUs.",
    ),
    Performance(
        profileName = "fast",
        label = "Performance",
        description = "Use bilinear scaling and reduced GPU work for lower-powered devices.",
    ),
}

internal data class MpvRenderProfileAction(
    val profileName: String,
    val restore: Boolean,
)

internal fun mpvRenderProfileTransition(
    current: AndroidLibmpvRenderQuality,
    next: AndroidLibmpvRenderQuality,
): List<MpvRenderProfileAction> {
    if (current == next) return emptyList()
    return buildList {
        current.profileName?.let { add(MpvRenderProfileAction(profileName = it, restore = true)) }
        next.profileName?.let { add(MpvRenderProfileAction(profileName = it, restore = false)) }
    }
}

enum class IosVideoOutputPreset(
    val label: String,
    val description: String,
) {
    NativeEdr(
        label = "Native EDR",
        description = "Best for HDR-capable iPhones and iPads.",
    ),
    SdrToneMapped(
        label = "SDR tone mapped",
        description = "More predictable whites and blacks on SDR-style output.",
    ),
    Compatibility(
        label = "Compatibility",
        description = "Closest to the older iOS MPV behavior.",
    ),
    Custom(
        label = "Custom",
        description = "Use your advanced values below.",
    ),
}

enum class IosToneMappingMode(
    val mpvValue: String,
    val label: String,
) {
    Auto("auto", "Auto"),
    Bt2390("bt.2390", "BT.2390"),
    Mobius("mobius", "Mobius"),
    Reinhard("reinhard", "Reinhard"),
    Hable("hable", "Hable"),
    Gamma("gamma", "Gamma"),
    Clip("clip", "Clip"),
}

enum class IosTargetPrimaries(
    val mpvValue: String,
    val label: String,
) {
    Auto("auto", "Auto"),
    Bt709("bt.709", "BT.709"),
    DisplayP3("display-p3", "Display P3"),
    Bt2020("bt.2020", "BT.2020"),
}

enum class IosTargetTransfer(
    val mpvValue: String,
    val label: String,
) {
    Auto("auto", "Auto"),
    Srgb("srgb", "sRGB"),
    Bt1886("bt.1886", "BT.1886"),
    Gamma22("gamma2.2", "Gamma 2.2"),
    Gamma24("gamma2.4", "Gamma 2.4"),
    Pq("pq", "PQ"),
    Hlg("hlg", "HLG"),
}

enum class IosHardwareDecoderMode(
    val mpvValue: String,
    val label: String,
) {
    Auto("auto", "Auto"),
    VideoToolbox("videotoolbox", "VideoToolbox"),
    Off("no", "Off"),
}

enum class IosAudioOutputMode(
    val mpvValue: String,
    val label: String,
) {
    Auto("audiounit", "Auto"),
    AvFoundation("avfoundation", "AVFoundation"),
    AudioUnit("audiounit", "AudioUnit");

    companion object {
        val selectableEntries: List<IosAudioOutputMode> = listOf(Auto, AudioUnit)

        fun fromStoredName(name: String?): IosAudioOutputMode =
            name
                ?.let { runCatching { valueOf(it) }.getOrNull() }
                ?.takeUnless { it == AvFoundation }
                ?: Auto
    }
}

@Composable
fun IosVideoOutputPreset.localizedLabel(): String = when (this) {
    IosVideoOutputPreset.NativeEdr -> stringResource(Res.string.player_ios_preset_native_edr_label)
    IosVideoOutputPreset.SdrToneMapped -> stringResource(Res.string.player_ios_preset_sdr_tone_mapped_label)
    IosVideoOutputPreset.Compatibility -> stringResource(Res.string.player_ios_preset_compatibility_label)
    IosVideoOutputPreset.Custom -> stringResource(Res.string.player_ios_preset_custom_label)
}

@Composable
fun IosVideoOutputPreset.localizedDescription(): String = when (this) {
    IosVideoOutputPreset.NativeEdr -> stringResource(Res.string.player_ios_preset_native_edr_desc)
    IosVideoOutputPreset.SdrToneMapped -> stringResource(Res.string.player_ios_preset_sdr_tone_mapped_desc)
    IosVideoOutputPreset.Compatibility -> stringResource(Res.string.player_ios_preset_compatibility_desc)
    IosVideoOutputPreset.Custom -> stringResource(Res.string.player_ios_preset_custom_desc)
}

@Composable
fun IosHardwareDecoderMode.localizedLabel(): String = when (this) {
    IosHardwareDecoderMode.Off -> stringResource(Res.string.player_ios_hardware_decoder_off)
    else -> label
}

internal data class PlaybackKey(
    val sourceIdentity: String,
    val videoId: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val playbackEngine: AndroidPlaybackEngine? = null,
)

data class PlayerPlaybackSnapshot(
    val isLoading: Boolean = true,
    /** The engine is still opening the source and has not read its tracks yet. */
    val isOpening: Boolean = isLoading,
    val isPlaying: Boolean = false,
    val isEnded: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val mediaInfoJson: String = "{}",
    val chapters: List<PlayerChapter> = emptyList(),
    val castAvailable: Boolean = false,
    val castDeviceName: String? = null,
    val animeEnhancement: AnimeEnhancementStatus? = null,
    val discTitles: List<PlayerDiscTitle> = emptyList(),
    val activeDiscTitleIndex: Int = -1,
    val discExtraPlaying: Boolean = false,
    val discFeaturePositionMs: Long = 0L,
) {
    val itemPositionMs: Long
        get() = if (discExtraPlaying) discFeaturePositionMs else positionMs
}

data class PlayerDiscTitle(
    val name: String,
    val durationMs: Long,
    val clipCount: Int,
    val isFeature: Boolean,
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
)

data class AnimeEnhancementStatus(
    val lineSharpen: Boolean,
    val upscale: Boolean,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
)

data class PlayerNowPlayingInfo(
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
)
