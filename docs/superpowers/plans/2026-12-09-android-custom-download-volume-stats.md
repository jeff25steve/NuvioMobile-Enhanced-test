# Android Custom Download Volume Storage Stats

**Goal:** Show capacity/free-space information for the volume containing a user-selected Android download folder instead of returning zero for every custom location.

**Implementation:**
- Keep app-private `filesDir` stats for the default download location.
- Resolve only Storage Access Framework tree URIs from Android's ExternalStorageProvider.
- Extract and validate the volume ID before constructing any filesystem path.
- Require the selected volume to be mounted (read-write or read-only); use `StorageVolume.getDirectory()` on API 30+ and a best-effort `/storage/<UUID>` fallback on API 24-29.
- Return unavailable stats for custom document providers whose backing volume cannot be safely determined.

**Verification:**
- Add pure JVM tests for primary, removable-volume and malformed document IDs.
- Run Android host regression tests, startup benchmark contract and full Debug APK CI.
- Review actual CI logs before merging.
