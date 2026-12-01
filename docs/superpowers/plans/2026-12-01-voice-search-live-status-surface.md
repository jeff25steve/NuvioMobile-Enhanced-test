# Voice Search Live Status Surface Implementation Plan

> **For agentic workers:** Follow the project's Superpowers engineering rules. Implement this as one cohesive change and one commit.

**Goal:** Give live voice-search feedback a clear animated status card without replacing the existing waveform or changing recognition behavior.

**Architecture:** Keep voice-search state derivation in MainTabsDestination. Replace the plain label with a stateless card that receives message and visual-state flags. Preserve native navigation feedback and all speech/search services.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Material3 1.13.0-rc01.

**Spec:** docs/superpowers/specs/2026-12-01-voice-search-live-status-surface-design.md

## Global Constraints
- Do not change speech recognition, title matching, provider lookup, or result selection.
- Do not add dependencies or persistent settings.
- Do not replace the waveform in FloatingNavigationBar.
- Do not run builds, tests, benchmarks, or CI without explicit authorization.

## Review Focus
- Bottom-positioned floating navigation retains sufficient content clearance for the taller card.
- Top-positioned navigation keeps the status card out of the system status-bar region.
- Error feedback does not show a misleading loading spinner.
- Listening uses a microphone affordance; preparation/search phases use progress.
- Native tab-bar feedback behavior remains unchanged.

---

### Task 1: Upgrade the floating-navigation voice-search status

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt

- [x] Derive listening, busy, and transient-error presentation flags from existing voice-search state.
- [x] Replace the plain status label with a width-bounded Material3 card and phase-aware icon/progress affordance.
- [x] Animate card entry and exit.
- [x] Increase bottom overlay clearance while the status surface is active.
- [ ] Verify on Android and iOS when builds/device testing are authorized.