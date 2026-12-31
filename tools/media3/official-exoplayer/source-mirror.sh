#!/bin/bash
# Called only by the pinned official ExoPlayer source preparation script.
# Use its independently verified mirror in this invocation (not a write into
# the application/user Gradle home). Reuse an existing byte-identical init
# script if the caller already provides one, avoiding duplicate hooks.
official_source_mirror_args() {
    local mirror="$1" gradle_home="$2" candidate
    SOURCE_MIRROR_ARGS=(--init-script "$mirror")
    for candidate in "$gradle_home/init.gradle" "$gradle_home/init.gradle.kts" \
        "$gradle_home"/init.d/*.gradle "$gradle_home"/init.d/*.gradle.kts; do
        if [[ -f "$candidate" ]] && cmp -s "$candidate" "$mirror"; then
            SOURCE_MIRROR_ARGS=()
            return 0
        fi
    done
}
