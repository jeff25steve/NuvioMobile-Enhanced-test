# Android distribution qualification scope

Regular Android delivery is Full. The Store flavor is retained, including all
Gradle tasks, release and signing behavior; it is qualified on demand instead of
being rebuilt for each ordinary source PR and integration push.

## Routine checks

- The trusted PR classifier continues to run Full debug, fresh host regression
  and startup benchmark contracts for ordinary common/Android Kotlin and resource
  changes on main-build-testing. Store-only source changes remain explicit Store
  qualification, with fresh shared host/contracts. Shared manifests, native,
  packaging/build graph, unrecognized inputs and explicit profile changes retain
  their existing broader qualification. Other target branches are unchanged.
- The integration push builds both Full nonMinifiedRelease capture and Full
  benchmarkRelease R8 app/test pairs after fresh preflight and host regression.
  Same-run AAR verification, R8 mapping, packaged Baseline Profile, signer,
  package/ABI, SHA-256 and exact source provenance checks remain in place.
- An ordinary integration artifact is named
  `nuvio-android-startup-profile-full-<commit>`. A test-only push may reuse the
  existing exact previous Full proof only if its two Full build jobs, fresh host
  producer, scope selection, upload and unexpired artifact are independently
  verified. The older unnamed-scope bundle contract still requires all four jobs.

## Explicit Play Store qualification

The repository default branch is enhanced. It does not contain the new benchmark
workflow filename; GitHub requires the workflow_dispatch entrypoint to exist on
the default branch. The existing PR Full Debug Build workflow does exist there.
Select main-build-testing in that workflow and run the default on-demand Play
Store qualification (no new input required). When the branch-specific inputs are
shown/accepted, choose `playstore`, `full`, `both`, or `debug` (the existing
manual debug qualification behavior). The reusable startup/profile workflow
checks the target branch and performs one complete signing cohort for the
requested distribution(s). No Store APK, signing cohort or profile is borrowed
from another run. Direct dispatch of the startup/profile workflow becomes usable
if it is available on the default branch.

The supported GitHub CLI equivalent for the default-known entrypoint is
`gh workflow run pr-full-debug-build.yml --ref main-build-testing`.
Explicit input where supported:
`gh workflow run pr-full-debug-build.yml --ref main-build-testing -f benchmark_scope=both`.
The actual hosted dispatch and selected artifact must be verified before claiming
on-demand deployment is qualified. Do not treat a skipped Store check as proof
that Store was built.

All phone APKs for a single run remain in one bundle and use the exact same
temporary certificate. The manifest declares distribution_scope and only the
variants that were actually built. Keep the bundle together and use commands
for an included flavor only.

## Measured opportunity (before implementation)

- Push 52233601142: Full capture 510 s, Full R8 677 s, Store capture 599 s,
  Store R8 624 s, fresh host 539 s, preflight 47 s, bundle 37 s.
  Eliminating the two routine Store legs removes 1223 runner-seconds (20m23s,
  40.3% of the 3033 aggregate observed job seconds) from this run's workload.
  The critical Full R8 leg was already slower, so no wall-time saving is
  established by this particular replay.
- Ordinary shared PR runs 52226840714, 52230927205, 52233258152 had sequential
  Play Store build/upload spans of 225, 213 and 273 seconds respectively,
  potential critical-path reductions of 3m45s, 3m33s and 4m33s in those observed
  dependency graphs. These are replay bounds, not measurements of deployed code.

GitHub's documented dispatch rules:
https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_dispatch
https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow
