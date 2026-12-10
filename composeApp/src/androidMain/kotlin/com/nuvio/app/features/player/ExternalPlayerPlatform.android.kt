package com.nuvio.app.features.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.external_player_android_system
import org.jetbrains.compose.resources.getString
import java.io.File
import java.net.URI
import java.util.Locale

private const val AndroidSystemPlayerId = "android_system"
private const val AndroidPackagePlayerPrefix = "pkg:"
private data class VideoProbe(val uri: String, val mimeType: String)
private val VideoProbes = listOf(
    VideoProbe("https://example.com/video.mp4", "video/*"),
    VideoProbe("http://example.com/video.mp4", "video/*"),
    VideoProbe("content://media/external/video/media/1", "video/*"),
    VideoProbe("rtsp://example.com/video", "video/*"),
    VideoProbe("https://example.com/video.m3u8", "application/x-mpegurl"),
    VideoProbe("http://example.com/video.m3u8", "application/x-mpegurl"),
    VideoProbe("https://example.com/video.m3u8", "application/vnd.apple.mpegurl"),
    VideoProbe("http://example.com/video.m3u8", "application/vnd.apple.mpegurl"),
    VideoProbe("https://example.com/video.mpd", "application/dash+xml"),
    VideoProbe("http://example.com/video.mpd", "application/dash+xml"),
)

internal actual object ExternalPlayerPlatform {
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual fun defaultPlayerId(): String? = AndroidSystemPlayerId

    actual fun availablePlayers(): List<ExternalPlayerApp> {
        val systemDefault = ExternalPlayerApp(
            AndroidSystemPlayerId,
            runBlocking { getString(Res.string.external_player_android_system) },
        )
        val context = appContext ?: return listOf(systemDefault)
        return listOf(systemDefault) + installedVideoPlayers(context)
    }

    private fun installedVideoPlayers(context: Context): List<ExternalPlayerApp> {
        val packageManager = context.packageManager
        val candidates = VideoProbes.flatMap { probe ->
            val probeIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(probe.uri), probe.mimeType)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            runCatching { packageManager.queryVideoActivities(probeIntent) }
                .getOrDefault(emptyList())
                .mapNotNull { info ->
                    val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
                    val label = runCatching { info.loadLabel(packageManager).toString() }.getOrNull()
                    VideoPlayerCandidate(packageName, label)
                }
        }
        return externalPlayerApps(context.packageName, candidates)
    }

    private fun PackageManager.queryVideoActivities(intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }

    private fun Intent.targetPlayer(context: Context, playerId: String?): Intent? {
        val selectedId = playerId ?: return this
        if (selectedId == AndroidSystemPlayerId) return this
        if (!selectedId.startsWith(AndroidPackagePlayerPrefix)) return null
        val packageName = externalPlayerPackageName(selectedId) ?: return null
        val targeted = Intent(this).setPackage(packageName)
        val candidates = buildList {
            add(targeted)
            externalPlayerAlternateMimeType(targeted.type)?.let { alternateMimeType ->
                add(Intent(targeted).setDataAndType(targeted.data, alternateMimeType).setPackage(packageName))
            }
        }
        return candidates.firstOrNull { candidate ->
            runCatching { context.packageManager.queryVideoActivities(candidate).isNotEmpty() }
                .getOrDefault(false)
        }
    }

    actual fun open(
        request: ExternalPlayerPlaybackRequest,
        playerId: String?,
    ): ExternalPlayerOpenResult {
        val context = appContext ?: return ExternalPlayerOpenResult.Failed
        val uri = request.sourceUrl.toExternalPlaybackUri(context)
            ?: return ExternalPlayerOpenResult.Failed
        val intent = buildExternalPlayerIntent(context, request, uri).targetPlayer(context, playerId)
            ?: return ExternalPlayerOpenResult.NoPlayerAvailable
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            ExternalPlayerOpenResult.Opened
        } catch (_: ActivityNotFoundException) {
            ExternalPlayerOpenResult.NoPlayerAvailable
        } catch (_: Throwable) {
            ExternalPlayerOpenResult.Failed
        }
    }

    actual fun buildIntent(
        request: ExternalPlayerPlaybackRequest,
        playerId: String?,
    ): ExternalPlayerIntentResult {
        val context = appContext ?: return ExternalPlayerIntentResult.Failed
        val uri = request.sourceUrl.toExternalPlaybackUri(context)
            ?: return ExternalPlayerIntentResult.Failed
        val intent = buildExternalPlayerIntent(context, request, uri).targetPlayer(context, playerId)
            ?: return ExternalPlayerIntentResult.Failed
        return ExternalPlayerIntentResult.Success(intent)
    }

    private fun buildExternalPlayerIntent(
        context: Context,
        request: ExternalPlayerPlaybackRequest,
        uri: Uri,
    ): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, externalVideoMimeType(request.sourceUrl))
        addCategory(Intent.CATEGORY_DEFAULT)
        if (uri.scheme.equals("content", ignoreCase = true)) {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        // Title extras
        val displayTitle = request.buildPlayerTitle(includeEpisodeTitle = true)
        putExtra(Intent.EXTRA_TITLE, displayTitle)
        putExtra("title", displayTitle)
        putExtra("forcename", displayTitle) // Vimu Player

        // Resume position extras
        if (request.resumePositionMs > 0L) {
            putExtra("position", request.resumePositionMs.toInt())   // MX Player / Just Player / mpv
            putExtra("startfrom", request.resumePositionMs.toInt()) // Vimu Player
            putExtra("forceresume", true)                           // Vimu: enable resume for network streams
            putExtra("from_start", false)                           // VLC: don't force start from beginning
        }

        // Request that the player returns result with position/duration.
        // Required by MX Player; harmless for other players.
        putExtra("return_result", true)

        // Episode/movie skip segments; the receiving player controls their handling.
        // Players that don't understand this extra simply ignore it.
        request.skipSegmentsJson?.let { putExtra("skip_segments", it) }

        // Headers
        if (request.sourceHeaders.isNotEmpty()) {
            val headerArray = request.sourceHeaders.entries
                .map { "${it.key}: ${it.value}" }
                .toTypedArray()
            putExtra("headers", headerArray)
        }

        // Subtitle extras
        val subtitles = request.subtitles
        if (!subtitles.isNullOrEmpty()) {
            val subtitleUris = subtitles.map { Uri.parse(it.url) }.toTypedArray()
            val subtitleNames = subtitles.map { it.name }.toTypedArray()
            val subtitleFilenames = subtitles.map { "${it.lang}_${it.name}.srt" }.toTypedArray()

            // Grant read permission for content:// URIs via ClipData.
            // FLAG_GRANT_READ_URI_PERMISSION only covers intent.data, not extras.
            // Adding all subtitle URIs to ClipData ensures the receiving player
            // gets read access to all of them.
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val clipData = android.content.ClipData(
                "subtitles",
                arrayOf("application/x-subrip", "text/vtt"),
                android.content.ClipData.Item(subtitleUris.first())
            )
            subtitleUris.drop(1).forEach { subtitleUri ->
                clipData.addItem(android.content.ClipData.Item(subtitleUri))
            }
            setClipData(clipData)

            // MX Player / mpv-android / Nova
            putExtra("subs", subtitleUris)
            putExtra("subs.name", subtitleNames)
            putExtra("subs.filename", subtitleFilenames)
            putExtra("subs.enable", arrayOf(subtitleUris.first()))

            // Just Player
            putExtra("subtitle_uri", subtitleUris)
            putExtra("subtitle_name", subtitleNames)

            // VLC (single subtitle — use first one)
            putExtra("subtitles_location", subtitleUris.first())

            // Vimu Player
            putExtra("forcedsrt", subtitles.first().url)
        }
    }

    private fun String.toExternalPlaybackUri(context: Context): Uri? {
        val trimmed = trim()
        if (trimmed.isBlank()) return null
        if (!trimmed.startsWith("file:", ignoreCase = true)) {
            return Uri.parse(trimmed)
        }

        val localFile = runCatching { File(URI(trimmed)) }.getOrNull() ?: return Uri.parse(trimmed)
        return runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                localFile,
            )
        }.getOrNull()
    }
}


internal data class VideoPlayerCandidate(val packageName: String, val label: String?)

internal fun externalPlayerApps(
    ownPackage: String,
    candidates: Iterable<VideoPlayerCandidate>,
): List<ExternalPlayerApp> {
    val byPackage = linkedMapOf<String, ExternalPlayerApp>()
    candidates.forEach { candidate ->
        val packageName = candidate.packageName.trim()
        if (packageName.isBlank() || packageName == ownPackage) return@forEach
        val label = candidate.label?.trim()?.takeIf(String::isNotBlank) ?: packageName
        byPackage.putIfAbsent(packageName, ExternalPlayerApp(AndroidPackagePlayerPrefix + packageName, label))
    }
    return byPackage.values.sortedWith(
        compareBy<ExternalPlayerApp> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id },
    )
}

internal fun externalPlayerPackageName(playerId: String?): String? {
    val packageName = playerId?.takeIf { it.startsWith(AndroidPackagePlayerPrefix) }
        ?.removePrefix(AndroidPackagePlayerPrefix)?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return packageName.takeIf { it.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")) }
}

internal fun externalPlayerAlternateMimeType(mimeType: String?): String? = when (mimeType) {
    "application/x-mpegurl" -> "application/vnd.apple.mpegurl"
    "application/vnd.apple.mpegurl" -> "application/x-mpegurl"
    else -> null
}

internal fun externalVideoMimeType(url: String): String {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return when {
        path.endsWith(".m3u8") -> "application/x-mpegurl"
        path.endsWith(".mpd") -> "application/dash+xml"
        path.endsWith(".mkv") -> "video/x-matroska"
        path.endsWith(".webm") -> "video/webm"
        path.endsWith(".avi") -> "video/x-msvideo"
        path.endsWith(".mov") -> "video/quicktime"
        else -> "video/*"
    }
}
