# Official ExoPlayer progressive retry-position integration

This preparation adapter recreates the previously qualified exact official
Media3 1.11.1 core from AndroidX commit
8c6678b657ede1e7883fc164ef73ed483c7796c3, applying the canonical production copies (byte-identical to the independently
qualified research record at migration) of the functional and attribution patches for upstream
9cd61d9914c16657bde0396a60b285b16e0ca67f. The local Maven coordinate is selected exclusively by production settings
alongside the separately qualified UI coordinate. Other Media3 modules retain
normal Maven resolution. The production patch copies are kept separate from
the historical research gate, which is not an artifact dependency. The integration candidate requires the Android
qualification gates before release.

The user-visible goal is correct byte-position retry after a transient I/O
failure during progressive seeking. It is not a startup/scrubbing speed
claim. Earlier actual source test and minified Android qualification were
#765, #807, #813 and attribution-only #818. #818's exact source publication
took 2m23s cold; a verified cache restores all four immutable files without
compiler work. Existing patched UI comes from a distinct custom source
family and cannot share its compilation invocation. No Maven binaries or
opaque patches are tracked here; no expiring artifact is required.

## Preparation and proof

Run `bash tools/media3/prepare-patched-exoplayer-for-app-build.sh`. A cold
miss needs existing JDK 21, SDK platform 36/build-tools 36.0.0, internet
access to pinned public upstream source and Gradle dependencies. The pinned
official source, exact input patches, wrapper distribution digest, source
file preimages and all four publication hashes are checked. Cold source
builds disable task-output cache. The existing public dependency cache can
still be reused. The mirror is scoped to the source Gradle invocation;
if an identical init script already exists it is reused, and no global
Gradle init script is created or overwritten. `--verify-only` checks the local exact publication.
`--admit-transport ROOT` accepts only an exact transported publication
under the given Maven root and fails for incorrect bytes or layout.
`--qualify-source EVIDENCE` performs a clean source-family test and
publication check; the evidence directory must be outside the app tree.
The composite action is optional and requires the caller's toolchain; it
restores only the exact content-addressed public cache and saves only when
explicitly enabled on trusted main pushes. Invalid caches cannot be copied;
invalid present local/transported publications fail closed.

Run `python3 tools/media3/official-exoplayer/test-verify-publication.py`,
`python3 tools/media3/official-exoplayer/test-verify-source-tests.py` ,
`python3 tools/media3/official-exoplayer/test-prepare-contract.py` and
`bash tools/media3/official-exoplayer/test-verify-attribution.sh`.
Use the included Gradle init script to check actual consumer runtime bytes
after integration, not source metadata alone.

## Consumer and qualification gates

The Android host regression, PR Full/Store, legacy startup runner, normal
startup capture/R8 matrix, custom AAR app consumer and mobile release
all verify the exact publication before Gradle. Local run-mobile and
desktop startup scripts require the verified publication before executing
Gradle; see the Android build runbook for direct local commands.

Trusted main's host producer saves public qualified bytes early and
publishes an exact same-run transport only after its fresh host gate.
Downstream successful or partial transport is strictly checked; missing
payload may use exact cache or pinned source reproduction. The existing
UI cache and producer stay separate. Source execution fails before cloning
if any release/application Base64 credential input is nonempty, and does
not inherit GitHub token or global Git credential configuration. No previous-run artifact or app
secret is required.

The official Google Maven 1.11.1 POM is byte-identical to the qualified
publication. The module JSON is structurally identical after excluding
variant file hashes/sizes and the build-tool version (9.1.0 → 9.6.1).
The AAR entry inventory is unchanged, only classes.jar differs, and the
core AAR has no JNI entries. The metadata oracle verifies unchanged
dependency semantics; the Android runtime gate records all actual Media3
coordinates and requires the exact separately patched UI artifact.

The narrow PR `qualify-official-exoplayer-runtime.yml` requires a fresh
official-source suite and exact publication, normal production resolved
AAR hashes for Full/Store debug, capture and minified classes (and Full
release classpath), optimised Full/Store APKs, exact license and notice,
signing, ABI, alignment, mapping, manifest and baseline profile checks.
Existing host/Full/Store validations remain required. Actual release
build dispatch is not required for this source proof and must not be
triggered merely for research. Physical-device playback and performance
claims remain separate gates. The workflow retains evidence but does
not upload new binaries or request release credentials.
