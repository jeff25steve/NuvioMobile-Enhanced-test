#!/bin/sh
set -eu

REPO_ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
EXPECTED_SOURCE_COMMIT="7286492527b8db7116f56abe836cba62002e3029"
EXPECTED_UI_SHA256="95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab"
EXPECTED_UI_GIT_BLOB="6ca522abe745785ef62b6a06793ff1af87399c35"
OUTPUT="$REPO_ROOT/tools/media3/repository/androidx/media3/media3-ui/1.11.1"
AAR="$OUTPUT/media3-ui-1.11.1.aar"
TEMP_ROOT="$(mktemp -d)"
SOURCE_ROOT="$TEMP_ROOT/media3-source"

cleanup() {
    rm -rf "$TEMP_ROOT"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

verify_aar() {
    [ -s "$1" ] || fail "Patched Media3 UI AAR is missing or empty: $1"
    actual_sha256="$(sha256sum "$1" | awk '{ print $1 }')"
    [ "$actual_sha256" = "$EXPECTED_UI_SHA256" ] \
        || fail "Patched Media3 UI SHA-256 mismatch: expected $EXPECTED_UI_SHA256, found $actual_sha256"
    actual_blob="$(git -C "$REPO_ROOT" hash-object "$1")"
    [ "$actual_blob" = "$EXPECTED_UI_GIT_BLOB" ] \
        || fail "Patched Media3 UI Git blob mismatch: expected $EXPECTED_UI_GIT_BLOB, found $actual_blob"
}

# Avoid a source checkout/build when the exact, already-qualified artifact exists.
if [ -s "$AAR" ]; then
    verify_aar "$AAR"
    printf 'PASS: exact patched Media3 UI 1.11.1 artifact already prepared.\n'
    exit 0
fi

# Use the same reviewed Maven Central mirror as the native Media3 qualification
# jobs so source bootstrap does not depend on direct Central availability.
GRADLE_USER_HOME_DIR="${GRADLE_USER_HOME:-$HOME/.gradle}"
INIT_DIR="$GRADLE_USER_HOME_DIR/init.d"
mkdir -p "$INIT_DIR"
install -m 0644 "$REPO_ROOT/.github/gradle/maven-central-mirror.init.gradle" \
    "$INIT_DIR/00-maven-central-mirror.init.gradle"

# The cache is a transport only. Treat it as untrusted, independently of the key.
if [ -n "${MEDIA3_UI_CACHE_FILE:-}" ] && [ -f "$MEDIA3_UI_CACHE_FILE" ]; then
    if (verify_aar "$MEDIA3_UI_CACHE_FILE"); then
        install -m 0644 "$MEDIA3_UI_CACHE_FILE" "$AAR"
        verify_aar "$AAR"
        printf 'PASS: verified cached Media3 UI AAR.\n'
        exit 0
    fi
    printf 'Warning: ignoring invalid cache and rebuilding pinned Media3 UI.\n' >&2
fi

for command_name in git java sha256sum awk grep; do
    command -v "$command_name" >/dev/null 2>&1 || fail "Required command is missing: $command_name"
done
[ -s "$REPO_ROOT/tools/media3/apply-patches.sh" ] || fail "Media3 source patch applier is missing."
[ -s "$REPO_ROOT/tools/media3/resolve-aar-output-dir.sh" ] || fail "Media3 AAR output resolver is missing."
[ -s "$REPO_ROOT/tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.pom" ] \
    || fail "Patched Media3 UI Maven metadata is missing."
java_major="$(java -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p')"
[ "$java_major" = "21" ] || fail "Building the pinned Media3 source requires JDK 21; found ${java_major:-unknown}."
[ -d "${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/nonexistent}}/platforms/android-36" ] \
    || fail "Android SDK platform 36 is required to build the pinned Media3 UI module."

printf 'Checking out pinned Media3 source %s...\n' "$EXPECTED_SOURCE_COMMIT"
# GitHub-hosted runners can lose the filtered/promisor connection while fetching
# or materializing the pinned tree. Retry the complete checkout, always from a
# clean temporary directory and always against the same immutable commit.
checkout_attempt=1
while [ "$checkout_attempt" -le 3 ]; do
    rm -rf "$SOURCE_ROOT"
    if git clone --filter=blob:none --no-checkout https://github.com/moneytoo/media.git "$SOURCE_ROOT" \
        && git -C "$SOURCE_ROOT" fetch --depth 1 origin "$EXPECTED_SOURCE_COMMIT" \
        && git -C "$SOURCE_ROOT" checkout --detach "$EXPECTED_SOURCE_COMMIT" \
        && [ "$(git -C "$SOURCE_ROOT" rev-parse HEAD)" = "$EXPECTED_SOURCE_COMMIT" ]; then
        break
    fi
    if [ "$checkout_attempt" -eq 3 ]; then
        fail "Could not materialize pinned Media3 source $EXPECTED_SOURCE_COMMIT after 3 attempts."
    fi
    printf 'Pinned Media3 checkout attempt %s failed; retrying the same commit.\n' "$checkout_attempt" >&2
    checkout_attempt=$((checkout_attempt + 1))
    sleep 10
done
grep -Eq '^releaseVersion = "1\.11\.1"$' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 checkout is not version 1.11.1."

# This applies the ordered, reviewed 1.11.1 patch set, including patch 0030
# (the upstream BidiUtils RTL-locale/span fix), without changing Maven versions.
sh "$REPO_ROOT/tools/media3/apply-patches.sh" "$SOURCE_ROOT"

(
    cd "$SOURCE_ROOT"
    ./gradlew --no-daemon --stacktrace --max-workers=2 :lib-ui:bundleReleaseAar
)

AAR_DIR="$(sh "$REPO_ROOT/tools/media3/resolve-aar-output-dir.sh" "$SOURCE_ROOT" ui)"
find "$AAR_DIR" -maxdepth 1 -type f -name '*-release.aar' -print > "$TEMP_ROOT/ui-aars.txt"
count="$(awk 'END { print NR + 0 }' "$TEMP_ROOT/ui-aars.txt")"
[ "$count" -eq 1 ] || fail "Expected exactly one Media3 UI release AAR; found $count."
SOURCE_AAR="$(sed -n '1p' "$TEMP_ROOT/ui-aars.txt")"
mkdir -p "$OUTPUT"
cp "$SOURCE_AAR" "$AAR"
verify_aar "$AAR"
printf 'PASS: built and installed the provenance-verified patched Media3 UI 1.11.1 AAR.\n'
