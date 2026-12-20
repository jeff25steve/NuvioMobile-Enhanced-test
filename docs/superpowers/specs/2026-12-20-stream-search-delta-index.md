# Incremental stream-search index and result reuse

**Status:** Implemented on an isolated branch; exact-head CI and independent review remain required.
**Target:** `main-build-testing`
**Scope:** Existing common stream search cache only.

## Evidence and hypothesis

The existing `StreamSearchIndex` prepares normalized searchable text for every stream in every group. `StreamSearchIndexCache` reuses that work only while the *outer* `List<AddonStreamGroup>` is the same instance.

During stream discovery, `StreamsRepository.publishAddonGroup` creates a new ordered outer group list each time one provider completes, while retaining the unchanged provider-group objects. If the user has entered a search query, each progressive completion currently invalidates the entire index and rebuilds normalized search text for every stream again. The same completion also causes the same query to be applied across all groups again.

The existing PR #214 optimization avoids rebuilding searchable text on each query keystroke for one stable list snapshot, and PR #388 avoids invoking the same prepared search result twice in one layout. Neither retains search work between *progressive provider snapshots*.

**Hypothesis:** Index and filter work can be reconciled per provider group. For each new snapshot, only groups whose search-relevant stream list changed need normalized text rebuilt; when the query is unchanged, only those same groups need filtering again. Existing group ordering and current provider state still produce a new ordered result list.

## Required invariants

- Preserve case-insensitive, all-terms matching across exactly the existing searchable fields.
- Preserve group order, stream order, empty/loading groups, errors, and current group metadata.
- Preserve same-list/same-query result identity reuse.
- Preserve blank-query passthrough and release all index/filter caches when search is blank or disabled.
- Reuse an indexed stream list only when the exact immutable source stream-list instance is unchanged.
- Reuse a filtered result only when both the query and indexed stream-list instance are unchanged.
- Index and filter only new/changed groups when a progressive source snapshot arrives with the same query.
- Keep duplicate add-on IDs safe by adding a stable occurrence ordinal within the current ordered list; a mismatched stream-list reference must always rebuild, never reuse stale content.
- Drop cache entries for removed groups so old provider/stream data is not retained.
- No changes to stream loading, ranking, provider selection, autoplay, playback, persistent state, public APIs, or dependencies.

## Validation

- Common tests cover incremental append, a single provider's stream-list replacement, metadata-only group changes, duplicate add-on IDs, ordering, query changes, blank-search cache reset, and same-snapshot cache identity.
- Android host regression CI must compile and execute the exact PR head.
- Device profiling is required before claiming lower search latency, reduced jank or a measurable responsiveness improvement.
