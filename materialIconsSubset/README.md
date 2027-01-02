# Exact Material icon source subset (qualification)

The original JetBrains Material Icons Extended 1.7.3 archive is pinned with SHA-256. Its selected common Kotlin source files were compared byte-for-byte with AndroidX Material Icons Extended 1.7.6, the Android artifact actually resolved by the original dependency. Original packages, Kotlin property names, vector paths, RTL mirroring, lazy caches and Apache License 2.0 notices are retained unchanged. See [Android Developers' Material icon guidance](https://developer.android.com/develop/ui/compose/resources#icons).

The cacheable source task uses a small explicit manifest, not the application source graph, so unrelated app edits do not invalidate this module's compilation. To add an icon, verify the upstream Android and multiplatform source parity and add the source path and SHA-256 to `selected-icons.txt`. Unsupported acquisition, unknown path or hash mismatch stops qualification rather than silently changing icons. Do not select icons dynamically or add a wildcard dependency; requalify any source library version change.

Candidate defaults to the stable source module; `-Pnuvio.icon.subset=off` retains the exact original Extended dependency for differential validation. This candidate must not integrate until full minified APK, host, and independent review requirements pass.

The original AndroidX 1.7.6 AAR contains a public six-byte version marker in classes.jar; the selected source implementation preserves that byte-exact marker as an Android Java resource only while subset mode is enabled. The strict APK comparison never normalizes unknown META-INF differences.

Cold compiler qualification first screens the Full app compiler in both independent execution orders with exact class/metadata outputs and fresh daemon identity. This draft must remain unmerged until a meaningful controlled benefit is established and actual Full/Store minified APK, host, baseline profile and independent review requirements pass.
