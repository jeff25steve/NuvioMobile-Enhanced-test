# Official Media3 ExoPlayer retry qualification

This is an isolated research path, not a production dependency override.

The normal app consumes the aligned official Maven ExoPlayer core. Only
Media3 UI has an existing local repository override. Changing the separate
custom seven-AAR source family does not deliver a core fix to this path.

This experiment uses the exact official 1.11.1 source commit
`8c6678b657ede1e7883fc164ef73ed483c7796c3`, not the moving release branch
or the custom Just Player fork. The patch adapts the two upstream regression
tests to the pinned source's existing helpers and preserves all three
functional hunks from AndroidX
[9cd61d99](https://github.com/androidx/media/commit/9cd61d9914c16657bde0396a60b285b16e0ca67f)
([issue #3440](https://github.com/androidx/media/issues/3440)).
The affected official and custom source/test preimages are identical.
The existing reviewed Gradle-wrapper/toolchain patch is applied only to the
disposable source checkout for its checksum and build compatibility.

The dedicated workflow:

1. Confirms the two exact byte-position assertions fail on the original
   implementation before applying the production correction.
2. Runs the full ExoPlayer host module and publishes only the patched
   official-source AAR into a temporary local Maven repository.
3. Compares its public/protected JVM API, class inventory, non-code payload,
   Maven dependencies, variant metadata and bytecode/provenance to the
   official published 1.11.1 artifact. Unexpected differences stop the run.
4. Transfers the exact local artifact and metadata only within the same
   workflow. A temporary init script forces just this ExoPlayer module from
   that repository, while leaving the default app settings and other Media3
   repositories untouched. Both actual Android runtime graphs must resolve
   the exact candidate SHA-256; host regression, debug builds, APK signatures
   and native alignment must qualify with synthetic runtime configuration.

No remote Maven publication, live account credentials, release signing or
default app dependency change is performed. A green experiment is not
permission to publish an app or claim a device playback win. Permanent
integration requires a separate reviewed reproducible artifact/bootstrap and
actual minified APK/device qualification. The existing custom Media3 source
patch inventory, UI/decoder assets and production gates are unchanged.
