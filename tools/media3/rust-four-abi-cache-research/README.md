# Routine Full Rust exact-task-cache research

Measured ten recent normal successful source-change Full shared-runner jobs
(52234689663, 52234683900, 52233258152, 52231080501, 52230927205,
52230450247, 52230142773, 52227982140, 52227980954, 52227240077).
All ten had the same native Git tree 084e1982616fbb474a00fe30c221b3de3f468dd7
and androidApp/build.gradle.kts blob 3ddd3c13dafda9ae22d68c1a72138c2d277643bc.
All compiled four Rust release ABIs in Full (Cargo download/tool cache hits);
Store task was UP-TO-DATE. Actual summed Cargo times 1721.99 seconds
(28m42s), mean 172.2, median 173.79, range 134.89–208.99 seconds.
A one-time producer at the mean gives a *compute* opportunity of about
25m50s across ten equivalent requests before fingerprint/transfer cost.
Full Kotlin compilation overlapped Rust; direct critical-path bound is
0–209s in the observed example, not a measured per-build wall saving.

Current CargoNdkBuild already supports Gradle task caching, with sources,
Cargo lock, configuration/environment/compiler versions, crate, minimum
SDK, ABI list and NDK version. Main benchmark output is arm64-only;
ordinary Full debug is four ABIs. The key therefore differs and PRs
cannot write cache state. Installed NDK/compiler/linker/sysroot bytes
are not fully captured by version strings. This isolated proof adds
one research-only Gradle input property: measured exact full installed
NDK and active Rust sysroot bytes, modes and symlink topology, actual
Cargo/Rust/cargo-ndk/rustup executable fingerprints, tool versions,
SDK metadata and standard hosted image/OS/toolchain boundary. Reject
unknown custom config/compiler flags or out-of-tree toolchain symlinks.
Existing task inputs/actions remain unchanged. No raw environment
values or application keys are printed or imported.

Two relocated fresh worktrees and independent empty Gradle homes, no
Cargo target or dependency/transform/build state transfer. Existing
nonsecret host runtime fixture only; no signing or runtime secrets.
Cold producer executes the actual single four-ABI buildRust task.
Only its exact stored Gradle cache key archive containing precisely
four known byte-equal public JNI .so outputs and origin metadata is
admitted to an isolated local consumer cache. Reject path traversal,
links, extras, cache key drift, non-native executable/class output,
missing JNI API, wrong ELF class/machine/type/endian or PT_LOAD
alignment/congruence. Gradle recomputes the complete task key, safe
miss executes fresh; actual hit and exact raw outputs then require
an independent direct cold native build with no build cache and no
restored Cargo target, all four raw binaries byte-identical.
Rehash toolchain after; record actual bytes/time and task timings.
No cache archives/binaries uploaded or promoted; evidence only.

Only a successful bounded proof can justify later trusted main cache
producer design on exact source/toolchain change or miss, with existing
PR read-only policy and actual cross-job hit proof. No source rebuild
should be added to ordinary warm main/PR paths. Current simulation
does not qualify application APKs: production integration must still
build real Full/Store multi-ABI APKs with exact post-strip library bytes,
normal signer/provenance, ZIP/ELF alignment, required Android host and
functionality checks. A controlled paired genuine Full build is needed
for actual wall/CPU-contention impact rather than aggregate Rust time.
The branch is research-only, not intended for merge.
