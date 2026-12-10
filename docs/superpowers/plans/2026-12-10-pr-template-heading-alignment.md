# Align PR Template Screenshot Heading with Validator

**Goal:** Ensure the repository's provided PR template passes the required-section check when contributors use it unchanged.

**Implementation:**
- Rename the template heading from `Screenshots / Video (UI changes only)` to the exact required section name `Screenshots / Video`.
- Keep the existing explanatory comment describing when screenshots are required.

**Verification:**
- Run the PR template validation workflow against a PR using the updated template heading.
- No application code, UI, behavior, dependencies, or architecture are changed.
