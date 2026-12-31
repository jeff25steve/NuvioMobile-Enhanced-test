# Contributing

Thanks for helping improve Nuvio.

## Strict rules - read before opening anything

These rules are enforced strictly. Issues and PRs that do not follow them will be closed without review.

---

## What PRs are for

Pull requests are accepted only when they fit one of these categories:

- Reproducible bug fixes for documented issues
- UI glitch fixes for visible bugs or regressions, with before/after proof
- Behavior bug fixes that restore expected behavior without changing product direction
- Small maintenance work that does not change UI, UX, behavior, dependencies, architecture, or public contracts
- Small documentation fixes that improve accuracy
- Translation/localization updates
- Owner-approved atomic integration cohorts, only under the controlled exception below

Pull requests are not accepted for:

- New major features
- Product direction changes
- UX/UI redesigns
- Cosmetic-only UI changes
- "Minor polish" changes to colors, spacing, typography, icons, copy, layout, animations, or visual style
- Behavior changes that are not tied to a reproducible bug or approved feature request
- Refactors without a clear maintenance need
- Dependency additions or architecture changes without prior approval

Translation PRs are allowed, as long as they stay focused on translation/localization work and do not bundle unrelated feature or UI changes.

---

## UI changes

Do not open a pull request for a UI change just because it looks better, cleaner, more modern, or more consistent to you.

UI PRs are accepted only when they fix a specific, documented glitch or bug, such as:

- Broken layout
- Overlapping or clipped text
- Unreadable content
- Incorrect visual state
- Navigation, gesture, or focus glitches
- A visible regression from a previous version
- A crash, blank screen, or unusable screen caused by UI code

Every UI PR must include:

- A linked bug issue
- A short explanation of the exact glitch being fixed
- Before and after screenshots or a short video
- The smallest possible change that fixes the glitch

Cosmetic-only UI PRs will be closed, even if the change is small.

---

## Behavior changes

Behavior includes, but is not limited to, playback, stream/source selection, resume state, watched state, search, sync, settings defaults, navigation, gestures, error handling, caching, networking, storage, downloads, offline behavior, and account-related flows.

Do not open a PR that changes behavior unless one of these is true:

- It fixes a linked, reproducible bug or regression and restores the intended behavior.
- It links an approved feature request where a maintainer explicitly approved implementation.

Behavior PRs must explain:

- The old behavior
- The broken or unwanted behavior
- The new behavior
- How the behavior was tested

Minor behavior tweaks are still behavior changes. They need the same issue link or approval.

---

## Large PRs and large changes

**Any large PR or change that is not a simple bug fix must be discussed and approved via a feature request issue first.**

1. Open a **Feature Request** issue describing the change.
2. Wait for explicit maintainer approval on that issue.
3. Link the approved issue in your PR description.

PRs that introduce large changes without a linked, approved feature request **will not be reviewed at all** and will be closed immediately. No exceptions.

This applies to UI changes, behavior changes, new features, architecture changes, dependency additions, large refactors, migrations, and changes that affect product direction.

Approval means a maintainer has clearly said the implementation is approved. A feature request being open, popular, or labeled `enhancement` is not approval.

---

### Maintainer approval when GitHub Issues are unavailable

If GitHub Issues are disabled or unavailable in a fork, a repository owner or maintainer may explicitly approve a focused behavior change directly in the working conversation or PR review. Record that approval in the PR's **Issue or approval** section using:

`Maintainer approval: Approved by the repository owner/maintainer for [specific scope].`

This exception does not waive the scope, testing, UI evidence, or other contribution requirements. Large or directional changes still require explicit maintainer approval before implementation, and the approval must be recorded in the PR description.

---

## Where to ask questions

- Use **Issues** for bugs, feature requests, setup help, and general support.

---

## Bug reports (rules)

To keep issues fixable, bug reports should include:

- A short, specific issue title that describes the bug
- App version (release version or commit hash)
- Platform (Android / iOS / Desktop) + device model + OS version
- Install method (release build / TestFlight / CI / built from source)
- Steps to reproduce (exact steps)
- Expected vs actual behavior
- Frequency (always/sometimes/once)

Do not leave the title as just `[Bug]:` or another generic placeholder.

Logs are optional for most issues, but they are **required** for crash / force-close reports.

### How to capture logs (optional)

**Android:**

```sh
adb logcat -d | tail -n 300
```

**iOS:**

Attach a crash log from Xcode Organizer or Console.app, or reproduce while connected to Xcode and copy the relevant log output.

**Desktop:**

Copy the relevant terminal/console output from around the time the issue occurred.

---

## Feature requests (rules)

Please include:

- The problem you are solving (use case)
- Your proposed solution
- Alternatives considered (if any)

Opening a feature request does **not** mean a pull request will be accepted for it. If the feature affects product scope, UX direction, or adds a significant new surface area, do not start implementation unless a maintainer explicitly approves it first.

**Large changes require an approved feature request before any PR is submitted.** See the [Large PRs and large changes](#large-prs-and-large-changes) section above.

---

## Controlled atomic integration cohorts (this development fork only)

The repository owner has explicitly approved a controlled integration option for
`main-build-testing`. This is an integration task, not a way to turn an ordinary
implementation PR into a collection of unrelated changes. Each implementation
still has its own focused branch, PR, approval, independent review, appropriate
regression proof, and UI evidence. Keep those original branches and PR records.

A coordinator may propose one atomic cohort from **two to four** independently
reviewed, same-repository, open implementation PRs targeting
`main-build-testing`. The initial pilot accepts only disjoint ordinary Kotlin
source/test additions or modifications (regular non-executable files) under
commonMain, androidMain, androidFull, commonTest or androidHostTest, at most 20
paths per origin and 40 combined. The trusted planner must require only ordinary
Full Debug, host and startup-contract lanes; an applicable Play Store, profile
or Media3 source lane is outside this pilot and stays on an individual PR. Do not mix
build/dependency/workflow/policy changes, binaries, deletes, renames, file-mode
changes, overlapping paths, or nested cohorts. Each origin's preimage must
still be exact on the current integration base. Do not edit an origin branch,
copy stale status checks, waive failures, or defer a serious urgent fix just
to fill a group. If an origin changes or the main base advances, abandon the
stale cohort or recreate and requalify it; never rewrite origin history.

Before proposing a cohort, record the independent review for each frozen
origin head in a neutral repository-owner comment on that origin PR:

```text
Nuvio integration origin review: <exact 40-hex origin head> CLEAR
Reviewer: <independent reviewer identifier>
Evidence: <focused test / review evidence and relevant links>
```

Record only non-sensitive evidence; the independent reviewer cannot be the
implementation author. The checker verifies the owner's exact comment and
head binding, not the quality or independence of the review itself: the
coordinator remains responsible for verifying both. An origin may remain a
draft while its independent implementation review is completed, but a cohort
must be ready and independently qualified before integration. Origin-local
proof does not replace the combined native gates.

Create a new coordinator-owned branch named `dot/integration-cohort/<name>`
with one commit whose sole parent is the exact current `main-build-testing`
commit. Its tree must be
exactly current main plus the origin changes, without any additional files.
The final two lines of that commit message must be:

```text
Nuvio-Integration-Cohort-v1
{"base":"<current commit SHA>","tree":"<combined Git tree SHA>","origins":[{"number":123,"base":"<origin merge-base SHA>","head":"<origin head SHA>","review_comment":456,"review_sha256":"<SHA-256 of exact UTF-8 comment body>"},{"number":124,"base":"<origin merge-base SHA>","head":"<origin head SHA>","review_comment":457,"review_sha256":"<SHA-256 of exact UTF-8 comment body>"}]}
```

Use real hexadecimal object IDs and positive numeric GitHub IDs, not the
placeholders. In the PR body select only **Atomic integration cohort**, cite
the explicit recorded owner approval, link every origin PR and review, list
the exact current base/head/tree and all expected new test identities, and
replace the ordinary Policy check boxes with these exact boxes:

- [ ] I have read and understood `CONTRIBUTING.md`.
- [ ] Each origin is one focused independently reviewed implementation PR.
- [ ] This cohort contains only exact approved origin changes.
- [ ] Every ordinary required validation lane remains required.
- [ ] All origin scope, security, UI evidence, and testing requirements remain in force.
- [ ] The original branches and PR records will be retained.
- [ ] I will promote only the exact current-base tested combined tree under strict branch protection.
- [ ] I listed the testing performed below.

Check a box only when it is true. This is the only exception to the ordinary
one-problem implementation PR rule. It does not waive any individual-origin
scope, approval, security, privacy, testing, UI evidence, delivery, or review
requirement.

The read-only admission checker runs in a dedicated clean job from the exact
trusted event base, with no candidate checkout, scripts, or candidate-job
outputs. It
derives the origin changes from Git objects, verifies frozen heads and review
evidence, recomputes the combined tree without checking out the origins,
compares the exact synthetic merge tree, and checks that the current trusted
validation planner's combined scope covers every origin's required lane.
This is source admission, not a test result. GitHub's regular pull_request
workflow definition is still candidate merge YAML, and an Actions app/context
name does not authenticate that definition against adversarial edits. This
pilot is for the same-repository owner-reviewed coordinator, not untrusted
contributor automation. Before scheduling qualification, independently verify
that the entire proposed tree contains only the approved origin changes and
that the workflow, template, checker and planner are unchanged. At promotion
verify the exact workflow identity and actual dedicated admission job/step
ran successfully, with the trusted base policy blob identities and source
proof in its output; never accept a skipped check or status name alone. No
privileged pull_request_target workflow, external check publisher, or direct
ref update is a substitute.

The ordinary Android host
regression, Full APK, startup contracts, and every other applicable lane
must actually pass on the combined base/head/merge. Check the raw native
results: all prior required cases remain, every origin's new identity
executes successfully without skip, and applicable visual/variant/provenance
requirements are satisfied.

Before cohort promotion, the server must enforce pull requests and strict
current-base required status checks sourced from GitHub Actions for the
ordinary template, dedicated cohort admission, Full Debug, host and
startup-contract jobs, in an active
repository ruleset with no bypass actors. The read-only checker fails closed
if strict settings or absence of bypass cannot be verified. Do not change
branch protection as part of a cohort or this checker. If current settings
are unprotected or unavailable, cohort promotion is on hold; ordinary focused
PRs continue under existing rules. A last-minute branch SHA read alone is
not an atomic base guard in the GitHub merge API.

The coordinator must still independently recheck branch protection, exact
current main, origin open status/heads/review comment digests, complete raw
ordinary checks, dedicated admission step, unchanged workflow identity and
merge tree immediately before using the normal PR squash-merge operation without
bypass. Keep main held during cohort qualification; if anything changes,
requalify. Verify the resulting main tree is exactly the tested cohort tree
and all normal post-merge Android Full R8/native/profile/provenance gates
complete. Only then close the original PRs with explicit links to the
cohort and its evidence as superseded, never as independently merged.
Do not delete origin branches automatically.

---

## Before opening a PR

Please make sure your PR is all of the following:

- Allowed by this policy
- Small in scope and focused on one problem, except an explicitly approved controlled integration cohort above
- Clearly aligned with the current direction of the project
- Not cosmetic-only
- Not changing behavior unless it fixes a linked bug or has explicit approval
- Not changing UI unless it fixes a linked glitch/bug and includes visual proof
- Not bundling refactors, cleanups, or drive-by changes with a bug fix
- Tested manually and/or automatically in a way that matches the risk
- Linked to an approved feature request issue if large, directional, or non-trivial

PRs will be closed without review if they:

- Are cosmetic-only UI changes
- Change behavior without a linked bug or approved feature request
- Change UI without screenshots/video
- Bundle unrelated changes outside the exact controlled cohort exception above
- Leave the PR template incomplete
- Add dependencies, architecture changes, or broad refactors without approval

Review time is reserved for bugs, regressions, stability, translations, documentation accuracy, and approved work.

---

## One issue per problem

Please open separate issues for separate bugs/features. It makes tracking, fixing, and closing issues much faster.
