package com.nuvio.app.features.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Local device preference, never part of the synchronized metadata settings payload. */
internal fun episodeSpoilerPreferenceKey(row: MetadataProfileRowKey): String? {
    val index = row.profileIndex ?: return null
    val account = row.userId?.takeIf { it.isNotBlank() && it.length <= 256 } ?: return null
    val record = row.recordId?.takeIf { it.isNotBlank() && it.length <= 256 } ?: return null
    if (index < 1) return null
    return "episode_spoiler_text_v1:${account.length}:$account:${record.length}:$record:$index"
}

internal class EpisodeSpoilerAccess(
    private val current: () -> Boolean,
    private val enabled: Boolean,
    private val write: ((Boolean) -> Unit)?,
) {
    // A retired UI lease must never reveal an old owner's text while Compose catches up.
    fun hideTextNow(): Boolean = enabled || !current()
    val editable: Boolean get() = write != null && current()

    fun setEnabled(value: Boolean) {
        if (editable) write?.invoke(value)
    }
}

internal object EpisodeSpoilerSettingsRepository {
    private val revision = MutableStateFlow(0L)

    fun captureCurrent(): EpisodeSpoilerAccess {
        val owner = captureMetadataAccessOwner()
            ?: return EpisodeSpoilerAccess({ false }, true, null)
        val capturedRevision = revision.value
        val current = { revision.value == capturedRevision && owner.isCurrent() }
        val key = owner.readIfCurrent {
            episodeSpoilerPreferenceKey(metadataProfileRowKey(ProfileRepository.state.value.activeProfile))
        }
        if (key == null) return EpisodeSpoilerAccess(current, false, null)
        val enabled = MetaScreenSettingsStorage.loadEpisodeSpoilerText(key)
            ?: return EpisodeSpoilerAccess({ false }, true, null)
        if (!current()) return EpisodeSpoilerAccess({ false }, true, null)
        return EpisodeSpoilerAccess(current, enabled) { value ->
            // The exact immutable account/record key cannot target a replacement profile.
            // No storage work is performed while account/profile locks are held.
            if (current()) {
                MetaScreenSettingsStorage.saveEpisodeSpoilerText(key, value)
                revision.update { it + 1L }
            }
        }
    }

    fun resetCurrent() = captureCurrent().setEnabled(false)

    @Composable
    fun rememberCurrent(ownerEpoch: Long? = null): EpisodeSpoilerAccess {
        val observedRevision by revision.collectAsStateWithLifecycle()
        var ownerChanges by remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) {
            metadataOwnershipChanges().collect { ownerChanges++ }
        }
        return remember(observedRevision, ownerChanges, ownerEpoch) { captureCurrent() }
    }
}
