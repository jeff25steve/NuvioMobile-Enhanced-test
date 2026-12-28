# Exact historical same-PR APK source reuse — hosted result

**Research only. No required check, current APK, runtime configuration, cache or production route is changed.**

The final isolated historical proof at [run 52237706971](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/52237706971), job 161539772448, exact research commit `667d679c004e0921da210ea592851503a74cc8d8`, completed successfully in 22 seconds. Seven grouped regression tests passed, including denial of empty live run association and negative historical closed-PR records. The actual proof script ran in 3.916 seconds. Its uploaded proof artifact 18026463149 was 1,359 bytes; GitHub recorded SHA-256 `73eec926443fd49a03d631758a4093a92ff62002b32e8443d78259e3b230a714`.

## Historical counterfactual, #815 only

- Original head `f7c4e6edc8c30b9a9aa1e63dfbe124269eb44a51`, corrected head `76dca9bbd9314481e1aee16c072e3eab17aa955e`, exact common base `bca2d325b1e9378bf5532cca2e186c50e4bdcdbc`. Exact tested synthetic commits `9a893abba3c09b8505293acd0062f23ab1ea12ac` and `075a1cba8542a980fe93598116274155398e9f1c`.
- Actual Git diff was one modified ordinary host-test source: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/details/components/AddonRelatedRailVisualTest.kt`. No production-source change. Actual original APK/provenance checks succeeded, whereas original host failed the fixture.
- Original APK job 161518937210 (run 52231080501) lasted 934 seconds; actual repeated corrected APK job 161525809880 (run 52233258152) lasted 914 seconds. Corrected fresh strict host job 161525798783 lasted 636 seconds. Fresh host evidence contained 6,569 Compose cases, 14 existing skips, no failures or errors, 5 build logic tests, 2 actual visual fixture tests and 4 PNGs. The proof verified the raw corrected host ZIP and 2,094 diagnostic file checksums.
- Counterfactual upper bound on the observed whole critical path was 279 seconds (4m39s) before proof/setup overhead. Avoided repeated runner work would be 914 seconds, not 914 seconds of wall time. This does not predict routine Full-only savings or live production timing.
- Original versus corrected APK sizes were equal but SHA-256 hashes differed; the proof does not claim byte identity, causes of hash differences, current live runtime properties, current signing identity or a new release artifact. No APK bytes were downloaded or rebuilt by this proof.

## Negative evidence and guardrails

During the historical PR, nested run pull-request metadata advanced to its newer head; after merging, the original and corrected association lists disappeared. The first isolated run 52236893451 correctly failed closed. The final historical fixture verifies the actual merged PR metadata only when the old list is exactly empty, with explicit historical-only marker, final head/base/repository/ref and exact merged commit `8eaf7a41cbe68ab23ddd400ae600a162d522f9f5`. **Live eligibility does not use this fallback.** No production skip exists.

Any future live qualification must independently prove exact current fresh host/contract/visual gates, source equivalence, original artifact identity and retention, and safe fallback when evidence is uncertain. Distinguish source-only qualification from runtime configuration freshness: unchanged code cannot imply unchanged live discovery, credential-derived properties or signer inputs. Never relabel an old APK as current, publish a raw secret-derived hash, or claim a release has been verified solely by this result. A new APK remains necessary when current runtime/configuration/release validation is required.

The original research recipe and all negative fixtures remain in the exact proof commit above. This result note uses a separate path so documenting completed evidence does not trigger a repeat research run.
