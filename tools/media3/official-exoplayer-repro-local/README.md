# Independent official ExoPlayer publication reproducibility

This research does not install a runtime dependency. It tests whether the
qualified 1.11.1 retry-position correction can be rebuilt from source after
the temporary qualification artifact expires.

The oracle is the actual complete Maven publication from successful
qualification run 52221380922, artifact 18019469578 (exact source
8c6678b657ede1e7883fc164ef73ed483c7796c3). The AAR, POM, Gradle module
metadata and source JAR each have a fixed SHA-256. The script starts from
a clean exact checkout, checks the production/test source and patch
preimages, applies the reviewed toolchain and retry patch, disables
restored build outputs and independently publishes only to a disposable
local directory. No previous candidate is downloaded by the workflow.

A mismatch is a failed reproducibility result, not a permission to loosen
the oracle. The previous qualification (10,098 official ExoPlayer host
cases, both actual app debug APKs) remains separate. Minified qualification
and a reviewed default dependency/bootstrap integration are still required.
No production credentials, runtime values, signing keys, remote Maven
publication, default repository change, or device-performance claim.

The supported Gradle Actions cache-disabled and wrapper-validation inputs
are documented in the [official setup-gradle guidance](https://github.com/gradle/actions/blob/main/docs/setup-gradle.md).
