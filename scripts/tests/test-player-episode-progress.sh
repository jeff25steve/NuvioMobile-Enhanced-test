#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
player="$root/composeApp/src/commonMain/kotlin/com/nuvio/app/features/player"

# The modal host runs on playback updates even when no episode list is composed.
if grep -Fq 'byVideoIdForContent(' "$player/PlayerScreenRuntimeUi.kt" "$player/PlayerScreenModalHosts.kt"; then
    echo 'FAIL: The player scans watch history outside the episode list.' >&2
    exit 1
fi

# Keep the map in the list composition throughout the panel exit transition.
# Both the title and the history snapshot must invalidate it.
awk '
    /private fun EpisodesListPanelContent\(/ { inList = 1 }
    inList && /^}/ { inList = 0 }
    inList && /remember\(watchProgressUiState.entries, parentMetaId\)/ { keyed = 1 }
    inList && keyed && /watchProgressUiState.byVideoIdForContent\(parentMetaId\)/ { found = 1 }
    END { exit !found }
' "$player/PlayerEpisodesPanel.kt" || {
    echo 'FAIL: The episode list must remember its progress by entries and parent ID.' >&2
    exit 1
}
echo 'PASS: Episode progress is scoped to the composed episode list.'
