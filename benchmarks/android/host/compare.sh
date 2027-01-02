#!/usr/bin/env bash
# Two versions of actual application code, identical fixtures and Android host dependencies.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
: "${HOST_CLASSPATH:?Set HOST_CLASSPATH to the Android host test runtime classpath}"
: "${JAVA_HOME:?Set JAVA_HOME to JDK 27}"
main=${APP_CLASSES:-$PWD/composeApp/build/classes/kotlin/android/main}
[[ -d $main ]] || { echo "Missing compiled Android classes at $main" >&2; exit 1; }
base=$(git rev-parse --verify "${1:-21f34a6a9d9be5e102b95da1f94ff800f2863a2b}^{commit}")
dir=benchmarks/android/host
src=composeApp/src/commonMain/kotlin/com/nuvio/app/features
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1
libs=(
    "$cache"/org.jetbrains.kotlin/{kotlin-compiler-embeddable,kotlin-build-tools-api,kotlin-daemon-embeddable,kotlin-stdlib}/2.5.0/*/*.jar
    "$cache"/org.jetbrains.kotlin/kotlin-reflect/1.6.10/*/*.jar
    "$cache"/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.0/*/*.jar
    "$cache"/org.jetbrains/annotations/13.0/*/*.jar
)
plugins=("$cache"/org.jetbrains.kotlin/kotlin-{compose,serialization}-compiler-plugin-embeddable/2.5.0/*/*.jar)
compiler=$(IFS=:; echo "${libs[*]}")
files=(
    audiosync/{SpeechTimeline,Fft,SileroVad}.kt
    library/LibraryReleaseCalendar{,Fetch,Progress,Targets}.kt
    streams/{SmartStreamQuality,SmartStreamLanguages,StreamBadgeRules,StreamModels}.kt
    watched/WatchedModels.kt watching/application/WatchingState.kt
    watching/domain/{WatchingModels,WatchingPolicies,SeriesContinuity}.kt
    watchprogress/WatchProgress{Rules,Models,Identity}.kt
)
arms=("$tmp/A.jar" "$tmp/B.jar")
if [[ ${3:-} == --reverse && ${2:-} == --journeys && $# == 3 ]]; then
    arms=("$tmp/B.jar" "$tmp/A.jar")
elif (( $# > 2 )); then
    echo "Expected compare.sh BASE [--journeys [--reverse]]" >&2
    exit 2
fi
workload=Workloads.kt
mode=()
if [[ ${2:-} == --journeys ]]; then
    files=(
        home/HomeNextUpHistory.kt
        streams/{SmartStreamQuality,SmartStreamLanguages,SmartStreamRanking,StreamModels}.kt
        watched/WatchedModels.kt watching/application/WatchingState.kt
        watching/domain/{WatchingModels,WatchingPolicies,SeriesContinuity}.kt
        watchprogress/WatchProgress{Rules,Models,Identity,SourceProjection,MetadataProjection,SnapshotProjection}.kt
    )
    workload=HomeJourney.kt
    mode=(-Dnuvio.journeys=true)
elif [[ -n ${2:-} ]]; then
    echo "Expected compare.sh BASE [--journeys [--reverse]]" >&2
    exit 2
fi
cp="$main:$HOST_CLASSPATH"
for arm in A B; do
    mkdir "$tmp/$arm"
    for file in "${files[@]}"; do
        if [[ $arm == A ]]; then
            git show "$base:$src/$file" > "$tmp/$arm/${file##*/}"
        else
            cp "$src/$file" "$tmp/$arm/"
        fi
    done
    if [[ $workload == HomeJourney.kt ]]; then
        cp "$dir/PickerJourney.kt" "$tmp/$arm/"
        if grep -q 'class SmartPickerCache' "$tmp/$arm/SmartStreamRanking.kt"; then
            cp "$dir/CurrentPicker.kt" "$tmp/$arm/"
        else
            cp "$dir/BeforePicker.kt" "$tmp/$arm/"
        fi
        # These APIs can land independently in the integration branch.
        if grep -q 'fun forEpisodeMapping(' "$tmp/$arm/HomeNextUpHistory.kt"; then
            cp "$dir/CurrentMapping.kt" "$tmp/$arm/"
        else
            cp "$dir/BeforeMapping.kt" "$tmp/$arm/"
        fi
        if grep -q 'fun readWatchProgress(' "$tmp/$arm/WatchProgressSourceProjection.kt"; then
            cp "$dir/CurrentHome.kt" "$tmp/$arm/"
        else
            cp "$dir/BeforeHome.kt" "$tmp/$arm/"
        fi
    elif ! grep -q 'fun LibraryReleaseCalendarCacheState.withSeriesProgress(' "$tmp/$arm/LibraryReleaseCalendarProgress.kt"; then
        cp "$dir/BeforeCalendar.kt" "$tmp/$arm/"
    fi
    "$JAVA_HOME/bin/java" --enable-native-access=ALL-UNNAMED --sun-misc-unsafe-memory-access=allow \
        -XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1 -Xmx1500m -cp "$compiler" \
        org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 11 \
        "-Xfriend-paths=$main" "-Xplugin=${plugins[0]}" "-Xplugin=${plugins[1]}" \
        -classpath "$cp" -d "$tmp/$arm.jar" "$tmp/$arm"/*.kt "$dir/$workload" >&2
done
"$JAVA_HOME/bin/javac" -d "$tmp" "$dir/PairedHost.java"
"$JAVA_HOME/bin/java" -Xms512m -Xmx1g -XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1 -Xbatch \
    "${mode[@]}" -cp "$tmp:$cp" PairedHost "${arms[@]}"
