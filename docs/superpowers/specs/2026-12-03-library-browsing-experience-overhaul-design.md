# Nuvio: Best-in-Class Personal Media Workspace — Expanded Product Design

**Date:** 3 December 2026  
**Target:** `main-build-testing`  
**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`  
**Starting implementation baseline:** `c086c7a819c5ec714e925e9f952cb0b8b88bd86d`

## Product ambition

Nuvio should not try to win by having the most toggles, the most glass, the most rows, or the longest feature list. It should become the most dependable and coherent place to manage and enjoy personal streaming media across sources.

The experience should consistently answer five questions:

1. **Is this the title I mean?** — identity, edition and source provenance are clear.
2. **Where can I play it?** — local, server, cloud and configured provider availability are distinguished honestly.
3. **Where did I leave off?** — progress is consistent across Home, Library, details, episodes and offline sessions.
4. **Why am I seeing this?** — shelves, recommendations and smart views have understandable reasons and controls.
5. **Will I keep my place if something fails?** — navigation, cached content, selections and pending work survive refresh, offline periods and profile changes.

This is a product-quality ambition, not a claim that the current branch lacks every underlying capability. Every proposed differentiator below must first be tested against the target branch and its actual callers.

## Competitive research: what to learn, not copy

Research completed 3 December 2026 across current Findroid, Streamyfin, Stremio, Seerr, Emby and Plex releases, official Apple and Android guidance, and original issue/forum discussions.

Evidence worth learning from:

- **Streamyfin 0.55.0 (1 October 2026):** native player experiences across iOS and Android, offline subtitles for transcoded downloads, and extensive watch-state reliability work. Its 0.55.2 (16 October) notes include fixes for offline changes and account integration state. This demonstrates that cross-surface progress and account state are continuing reliability problems, not solved by adding a download button.
- **Stremio Tech Update #85 (23 September 2026):** mobile detail previews use a bottom sheet, page transitions and touch responses were improved, and resume overlays can be dismissed. This is a useful reference for mobile detail continuity and visible interaction feedback.
- **Findroid issue #1310 (17 October 2026):** a downloaded item remained stuck loading offline. This is a concrete cold-offline-launch scenario worth testing, not proof that Nuvio has the same defect.
- **Jellyfin 12.0 (7 September 2026):** playlist and collection data moved toward row-level storage so counts, pagination and single-item edits avoid loading/re-writing whole collections. This is a useful scale principle: collection operations should remain bounded as libraries grow.
- **Plex's 2025 mobile redesign and release notes:** favorites, centralized personal libraries, a library hub, better grid scrolling, downloaded playback-position sync and offline progress sync are now expected product-quality areas. Do not copy its navigation or assume its reported bugs remain current.
- **Apple HIG and Android/Compose guidance:** preserve content legibility, treat Liquid Glass as a functional navigation/control layer, use adaptive layouts driven by available space, and include semantics, focus and accessibility preferences in the interaction contract.

Sources:
- [Streamyfin releases](https://github.com/streamyfin/streamyfin/releases)
- [Stremio Tech Update #85](https://blog.stremio.com/stremio-tech-update-85-stremio-desktop-and-stremio-web-update/)
- [Findroid offline issue #1310](https://github.com/jarnedemeulemeester/findroid/issues/1310)
- [Jellyfin 12.0 release](https://jellyfin.org/posts/jellyfin-release-12.0/)
- [Plex mobile release thread](https://forums.plex.tv/t/plex-for-mobile-tvs-android-mobile-ios-android-tv-tvos-fire-tv/909610)
- [Apple Materials HIG](https://developer.apple.com/design/human-interface-guidelines/materials.md)
- [Apple Liquid Glass adoption](https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass)
- [Android adaptive navigation](https://developer.android.com/develop/ui/compose/layouts/adaptive/build-adaptive-navigation)
- [Compose accessibility semantics](https://developer.android.com/develop/ui/compose/accessibility/semantics)

### Evidence boundary

An Exa competitive benchmark also surfaced a public Nuvio Enhanced proxy repository under a different owner and branch. Its code and release ancestry could not be tied to this user's `jeff25steve/NuvioMobile-Enhanced-test/main-build-testing` branch. **No findings from that proxy are treated as verified capabilities or gaps in this target.** The target baseline above is based on direct GitHub inspection of the requested repository. The public proxy may inform questions to investigate, but it must never be used to claim that a target feature exists or is missing.

## Ranked product differentiators

These are candidate product contracts, not approved feature tickets. Value, complexity and risk are qualitative. Before implementation, audit the exact target branch for existing equivalents, partial foundations and invariants.

| Priority | Differentiator | User value | Complexity | Risk | Required proof before coding |
|---|---|---:|---:|---:|---|
| P0 | Trustworthy source availability and provenance | Very high | Medium | Medium | Map existing provider/source states and cached metadata |
| P0 | Profile-safe state and navigation continuity | Very high | Medium–high | High | Trace all profile-scoped repositories, caches, async jobs and navigation owners |
| P0 | Consistent watch progress and resume decisions | Very high | High | High | Audit existing progress authority, sync, offline writes and episode identity |
| P0 | Local-first access to already-downloaded content | Very high | Medium–high | Medium | Cold-launch offline scenarios against existing download metadata and details |
| P1 | One title with multiple reversible source references | High | High | High | Verify identity model, external IDs, edition handling and source-specific actions |
| P1 | Progressive, non-jumping discovery | High | Medium | Medium | Trace request ordering, paging, deduplication, stable keys and focus |
| P1 | Context-preserving journeys through details, people and episodes | High | Medium | Low–medium | Trace typed route arguments and current back-stack restoration |
| P1 | Task-oriented smart views built on existing predicates | High | Medium | Medium | Confirm current filter/progress/download predicates and avoid a duplicate collection model |
| P2 | Explainable personalization with a strict clutter budget | Medium | Medium | Medium | Validate user value and ability to disable/reset without losing core navigation |
| P2 | Adaptive list-detail and supporting-pane experiences | High on large screens | High | Medium | Audit current layout constraints and platform host/navigation ownership |

### P0 — Trustworthy source availability and provenance

A title must not be presented as playable merely because it exists in a catalogue, nor unavailable merely because a provider timed out. Distinguish:
- known playable locally;
- known present on a configured server/cloud source;
- available from a configured streaming/add-on source;
- last known available, now unverified;
- source unreachable or authentication required;
- not checked;
- requestable but not currently playable.

Show the source identity and freshness of the information at the point where it affects the user's decision. Use cached knowledge and intent-driven checks; do not fan out expensive requests for every poster. Never expose credentials, signed playback URLs or private filenames in diagnostics.

**Acceptance:** a timeout is never rendered as confirmed unavailability; deleting one source reference does not erase another; a catalogue result is not described as playable until a valid source is known; the selected source is visible before playback; changing source cannot silently change edition or episode.

### P0 — Profile-safe state and navigation continuity

Profile switching must behave as one atomic context change across Library, progress, tracking integrations, cached recommendations, pending writes, selected source and navigation state. Async work must remain attached to its originating profile and be cancelled or safely completed without leaking into the newly active profile.

**Acceptance:** switch A → B while A has delayed provider, progress and membership work; none appears in B or uses B's credentials. Returning to A restores A's own pending state. Cache keys include profile and source identity. Logout/account removal clears the correct private state. Active-player ownership during a profile switch is explicit and tested.

### P0 — Consistent watch progress and resume decisions

One coherent progress contract should drive Home Continue Watching, Library, detail primary action, episode cards and downloads. It must distinguish Resume, Next episode, Start again, completed and explicit watched/unwatched decisions.

Do not apply naive last-write-wins or maximum-position-wins rules: clocks drift, sessions race and intentional restart is valid. Establish source authority, profile, content/episode/edition identity, session/revision, idempotency and offline reconciliation rules before changing behavior.

**Acceptance:** online → offline viewing → process death → reconnect converges consistently across all surfaces; stale responses cannot resurrect completed progress; intentional restart is not overwritten by an old higher position; repeated updates are idempotent; removing a title from Continue Watching does not delete the title or mark an entire series watched.

### P0 — Local-first access to already-downloaded content

A previously downloaded item should remain identifiable, navigable and playable when metadata or authentication services are temporarily unreachable, within the app's existing download/DRM/provider rights. Cached detail metadata should be sufficient to identify the local file and its episode/season context. Remote-only actions should explain their limitation without blocking local actions.

This does not authorize downloading arbitrary streams or bypassing provider restrictions.

**Acceptance:** cold launch offline after process death can locate and play an existing supported download; one unreachable metadata provider does not blank unrelated content; cached content appears before remote refresh completes; retry does not discard selection or scroll state; offline never masquerades as an empty library.

### P1 — One title with multiple reversible source references

Where evidence is strong, present a single understandable title with its Saved, Downloaded, Cloud, Server or provider references. Preserve each source's original IDs, membership, file, edition and actions. Explain why references are grouped and provide a reversible correction path. Ambiguous same-title/year matches must not silently merge; distinct cuts and movie/series collisions remain separate.

Implement this as a presentation/identity-resolution layer over existing repositories, not a destructive rewrite of provider IDs or a new universal storage key without a migration design.

**Acceptance:** a fixture with one movie in Saved, one server and one download shows one title with three inspectable references; remakes, editions and type collisions stay separate; disconnecting one source preserves the others; split/merge correction survives restart and is profile-scoped.

### P1 — Progressive, non-jumping discovery

The first useful catalogue/provider results should become interactive without waiting for the slowest provider. Late results must not reorder the item under the user's finger or keyboard focus. Preserve card geometry, stable keys, paging boundaries and already loaded results through a failed later page. Keep provider ranking deterministic within a bounded user-visible policy.

**Acceptance:** with provider delays of 200 ms, 2 s and timeout, early results are usable immediately; later arrivals do not move the focused item; page 3 retry preserves pages 1–2; duplicate boundary items are removed without reordering established items; loading placeholders use final card geometry.

### P1 — Context-preserving detail journeys

Moving from a title to a person, filmography, related title, season or episode should preserve the origin, route arguments and prior scroll/filter context. Returning should restore the exact originating collection and meaningful anchor. On wider windows, related context may be shown in a supporting pane if the current architecture supports it.

This is not a request for another recommendations rail or duplicate episode search.

**Acceptance:** a multi-step detail journey followed by Back restores each previous selection and anchor; deep-linked episodes reveal their parent show/season; process recreation restores routes from stable IDs; unavailable related content does not destroy the origin context.

### P1 — Task-oriented smart views

Offer a small number of high-value views only where existing data supports them, for example Downloaded and unfinished, New episodes from saved shows, or Saved and playable. Views must have inspectable rules, stable results, and explicit pin/hide/reset controls. Build on existing filters and repository predicates; do not create a parallel list/collection engine.

**Acceptance:** results update after relevant download/progress changes without restart; unknown provider state is not falsely treated as false; destructive actions state whether they affect a list, local download or external provider; every gesture has an accessible alternative.

### P2 — Explainable personalization

Personalization should help users reach a chosen title faster, not create an endless feed. Every personalized shelf should have an understandable reason, dismissal, undo and reset. The ordinary Library and Search remain fully useful when personalization is disabled. New sources must not automatically create more top-level navigation destinations.

**Acceptance:** each personalized section explains its reason; hiding persists per profile; reset restores documented defaults; no personalization action silently requests media, downloads or mutates provider state. Measure task completion and successful play starts, not time spent in the app.

### P2 — Adaptive large-screen continuity

Adapt the same task and state from compact to medium/expanded windows: navigation can become a rail/sidebar, a catalogue can become list-detail, and detail content can use a supporting pane when appropriate. Resizing must not reset playback, selected title, query, filters, scroll or route history. Do not equate tablet support with simply adding more poster columns.

**Acceptance:** resizing, split-screen and folding preserve context; collapsing a detail pane produces a logical Back path; large text and keyboard focus remain usable; TalkBack and VoiceOver announce state and actions without decorative image noise; reduced motion/transparency and contrast settings remain legible over artwork.

## What must not be built merely to look competitive

- Automatic fuzzy deduplication that overwrites provider IDs or progress.
- Universal last-write-wins progress synchronization.
- An AI-first interface, endless smart-home feed or recommendation engine without proof it reduces time to a chosen title.
- Glass on every card, excessive blur, autoplay sound or motion-only feedback.
- Silent provider switching, bulk external writes, automatic requests or speculative prefetch downloads.
- Cross-device handoff or a new sync backend before local correctness and account/privacy ownership are established.
- A navigation/repository rewrite without a failing target-branch contract and migration plan.
- A new filter/search surface where the target already has one.

## Engineering and platform constraints

- The target branch baseline was directly inspected at `c086c7a`. The branch advanced to `2056f87` for the first design document; implementation work must re-check the live branch SHA before every batch.
- The target version baseline previously read from `gradle/libs.versions.toml`: Kotlin `2.4.10`, Compose Multiplatform `1.13.0-beta01`, kotlinx.coroutines `1.10.2`. Resolve exact pinned APIs with Context7 before implementation. Do not infer the target's versions from a public fork.
- Shared product rules and identity/state belong in common code where supported; platform-specific navigation chrome and system integration must not create competing navigation owners.
- Apple Liquid Glass remains a navigation/control-layer decision, not a content-card mandate. Preserve user-configurable Liquid Glass behavior and accessible fallbacks.
- Android adaptive layout follows available window size; semantics, focus, touch targets, IME behavior and reduced-motion/contrast behavior are acceptance criteria, not final polish.
- English-only effort. No French translation/localization work.
- No builds, benchmarks, Gradle tests or CI until separately authorized.

## Delivery strategy

Do not turn this whole ambition into one oversized implementation commit or one risky rewrite. Split it into independently testable workstreams after the target-branch audit:

1. **Browse continuity foundation:** context keys, stable anchors, detail/back restoration, profile isolation.
2. **Source truth and local resilience:** source availability states, cached detail/download behavior, independent shelf lifecycle and scoped retry.
3. **Progress correctness:** cross-surface progress model, offline mutation/reconciliation, resume decisions.
4. **Identity and source presentation:** reversible title grouping, editions, source provenance and collision safety.
5. **Discovery and task views:** progressive result stability, smart views and contextual actions.
6. **Adaptive and accessible experience:** compact/expanded layouts, keyboard/focus, screen readers and platform polish.

Each workstream requires a separate target-source audit, design acceptance criteria, exact-version Context7 checks, Exa evidence where architectural decisions are involved, pure regression tests, focused implementation commits and a fresh review. Keep changes substantial by completing a coherent user journey, not by bundling unrelated files merely to make a commit large.

## First implementation gate

Before code changes, produce a target-branch evidence matrix with columns:
- user-visible contract;
- current implementation and exact file/call site;
- existing tests and untested cases;
- observed failure or evidence gap;
- proposed change;
- risk and rollback boundary.

Only items that fail a concrete contract or have a clearly documented usability gap become implementation tasks. The user-facing branch remains the source of truth; proxy repositories and competitor apps are references only.
