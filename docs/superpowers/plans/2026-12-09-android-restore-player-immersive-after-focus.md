# Restore Android Player Immersive Mode After Window Focus Returns

**Goal:** Keep the player in immersive mode after a temporary system dialog or another window takes focus and then returns focus to the player.

**Implementation:**
- Keep the existing initial system-bar hide and transient-swipe behavior.
- Register a `ViewTreeObserver.OnWindowFocusChangeListener` on the player window's decor view.
- Re-hide system bars only when that window regains focus.
- Remove the listener and restore the previous system-bar behavior when the composable leaves composition.
- Guard listener removal with `ViewTreeObserver.isAlive` to avoid lifecycle exceptions.

**Verification:**
- Add a Robolectric Compose host test that simulates focus loss, system-bar reveal, focus regain and composable disposal.
- Assert both status and navigation bars are hidden after focus regain and remain visible after disposal.
- Run Android host regression tests, startup benchmark contract and full Debug APK CI.
