# TMDB App Credential Reliability Plan

**Goal:** Ensure Android builds that are intended to ship the rich metadata feature always receive the shared Nuvio TMDB application credential, so users do not need personal keys.

**Architecture:** Keep the existing TMDB v3-key and v4-read-token request support. Prefer the dedicated `TMDB_API_KEY` Actions secret when present, while retaining `TMDB_API_KEY` from the existing encoded `NUVIO_LOCAL_PROPERTIES_BASE64` bundle as a fallback. Fail Android debug/release artifact workflows early when neither source is configured; never print the credential.

**Files:** Update the Gradle generated-config input precedence; add a small shell validator and shell regression tests; wire the validator into Full Debug, Play Store Debug, Android release and the reusable Android host test workflow.

**Verification:** Run the credential validator tests, confirm the workflow YAML and Gradle edits, and inspect current-head Android host/build workflow results. iOS status is not a gate.
