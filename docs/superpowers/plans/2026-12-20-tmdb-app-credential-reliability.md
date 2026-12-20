# TMDB App Credential Reliability Plan

**Goal:** Ensure Android builds that ship rich metadata have a working shared Nuvio TMDB application credential, so users do not need personal keys.

**Architecture:** Keep existing TMDB v3 API-key and v4 read-token support. Prefer the dedicated `TMDB_API_KEY` Actions secret while retaining the existing `NUVIO_LOCAL_PROPERTIES_BASE64` property bundle as a fallback. Android artifact workflows fail early when neither source is configured and verify the credential against TMDB's lightweight `/3/configuration` endpoint before building. The value is masked and never printed.

**Files:** Update the Gradle generated-config input precedence; add a shell credential validator and shell regression tests; wire authenticated validation into Full Debug, Play Store Debug and Android release workflows.

**Verification:** Test environment-secret and local-property inputs, v3 and v4 authentication modes, blank/missing credentials and rejected credentials. Then inspect current-head Android host tests and APK builds. iOS status is not a gate.
