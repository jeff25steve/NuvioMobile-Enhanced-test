# Android External Video Player Selection

## Intent
Allow Android viewers to select an installed external video player instead of being limited to Android's implicit system resolver. Keep the existing system-default option and preserve the current playback extras, headers, subtitles, and resume behavior.

## Goals
- Discover only apps that advertise ACTION_VIEW support for relevant video URI/MIME signatures.
- Avoid QUERY_ALL_PACKAGES; use narrow manifest <queries> declarations.
- Show a stable, deduplicated, alphabetically sorted list and exclude Nuvio itself.
- Target the selected package explicitly. If it is unavailable or cannot handle the requested intent, report no player rather than silently launching a different app.
- Preserve the system-default player option and all existing external-playback payload behavior.

## Non-goals
- Change playback protocol, subtitle/header extras, or resume semantics.
- Add a runtime dependency.
- Change iOS player selection.
- Enumerate every installed application or request broad package visibility.

## Approaches
1. QUERY_ALL_PACKAGES: rejected because it exposes the entire installed-app inventory and is unnecessary for this use case.
2. Narrow intent-signature queries: recommended. Declare ACTION_VIEW queries for the URI schemes and video MIME types the app actually emits, then query matching activities.
3. Always use the system resolver: rejected because it does not persist the viewer's preferred app.

## Constraints and decisions
- Preserve the existing Android platform implementation and app settings architecture.
- Use API 33 ResolveInfoFlags overload with the legacy int overload below API 33.
- Keep package visibility scoped to HTTPS, HTTP, content, and RTSP video handlers, plus both canonical and legacy HLS MIME types and DASH for HTTP(S).
- Use lowercase MIME types because Android intent-filter MIME matching is case-sensitive. Prefer the IANA HLS MIME type and retry the legacy Android/player alias only within the selected package.
- A saved package selection must not silently degrade to another installed app when it cannot handle the current URI.

## Verification
- Unit coverage for package candidate filtering, deduplication, sorting, invalid IDs, and MIME type normalization.
- Android host regression suite and full Debug APK CI.
- Physical-device validation remains useful for checking third-party player intent compatibility; CI cannot prove each installed player's proprietary extras behavior.
