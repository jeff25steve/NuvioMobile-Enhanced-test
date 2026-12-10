# Limit Full Debug APK CI to Android-Relevant Changes

**Goal:** Avoid spending a full Android build on documentation-only, translation-only, or unrelated repository changes.

**Implementation:**
- Add a pull-request path filter to the Full Debug APK workflow.
- Include Android app sources, shared `commonMain` and Android `androidMain` sources/resources, module/root Gradle build logic, native Android dependencies, build scripts, packaged assets/configuration, and the workflow itself. Exclude iOS-only and test-only source sets.
- Preserve the existing branch filters, workflow_dispatch behavior, and build steps.

**Verification:**
- Confirm the workflow YAML parses in CI.
- Open a docs-only PR and verify it receives the PR template check without starting Full Debug APK packaging.
- Confirm app/build-source PRs still trigger Full Debug APK validation.
