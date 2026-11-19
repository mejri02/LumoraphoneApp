# Bug audit

This audit covers the navigation/player refactor against `origin/main` and the
regressions reported from the latest test build.

## Fixed

### Store startup blocked the main thread

- **Description:** Cold start synchronously waited for DataStore and synchronous persistence before
  the first screen could be composed.
- **Cause:** `Store.init()` and `persistNow()` used `runBlocking`; MainActivity also initialized
  the Store after the activity had already been created.
- **Fix:** Store initialization now starts from `Application.onCreate` and performs DataStore,
  fallback, and legacy selection on an IO scope. `Store.ready` is exposed as a `StateFlow`, and
  the splash remains visible until readiness before the Hilt ViewModel is created. Normal writes
  are queued; the activity performs a blocking flush only on stop. The DataStore → fallback →
  legacy chain is preserved and legacy preferences are never deleted.
- **Status:** fixed

### Detail and utility screens applied the status-bar inset twice

- **Description:** Portrait detail/player layouts could show an extra gap above the player or
  header content.
- **Cause:** Scaffold supplied the top inset while detail and utility screens also applied their
  own status-bar padding.
- **Fix:** Non-base destinations use Scaffold horizontal/bottom insets only. Detail, downloads,
  settings, and playlist-editor screens each own their status-bar padding exactly once; the
  detail player/header uses the same rule in portrait, tablet, and fullscreen layouts.
- **Status:** fixed

### Fullscreen live-channel switching recreated the player

- **Description:** Switching live channels in fullscreen could tear down and
  recreate the detail/player route, causing a flicker and risking a growing
  back stack.
- **Cause:** Channel switching used to synchronize a new `DetailRoute` by
  popping and navigating. Fullscreen also moved the `PlayerPane` between
  different composition branches, which disposed the Android `PlayerView`.
- **Fix:** Keep the detail route stable, update the current item in the
  compatibility VM, replace the media item on the existing `ExoPlayer` for
  same-source live zapping, and keep the `PlayerPane` at one stable composition
  position. Added coverage for the player-reuse decision.
- **Status:** fixed

### Fullscreen was not edge-to-edge

- **Description:** A wallpaper strip could remain visible at the edge and
  fullscreen controls applied system-bar/cutout padding.
- **Cause:** The fullscreen detail root retained the themed background and the
  player controls used system-bar/cutout padding.
- **Fix:** Use a black fullscreen route with zero scaffold insets, explicitly
  hide system bars with transient-bar behavior, keep cutout layout enabled,
  and restore bars, window background, and portrait orientation on exit.
- **Status:** fixed

### Fullscreen rotation reattached the video surface

- **Description:** Entering fullscreen, leaving fullscreen, or rotating the
  device could briefly detach and reattach the video surface.
- **Cause:** The player view was conditionally moved between the tablet
  list-detail layout and the fullscreen layout.
- **Fix:** Keep one `PlayerPane`/`AndroidView` node and change only its wrapper
  bounds; the existing ExoPlayer remains attached while the window changes
  orientation.
- **Status:** fixed

### Brightness/volume gestures triggered on ordinary taps

- **Description:** Taps on the video could show a gesture indicator and prevent
  normal control interaction.
- **Cause:** The custom pointer loop classified small touch jitter as a vertical
  gesture and owned the full video layer.
- **Fix:** Use tap/double-tap/long-press recognition separately from a
  touch-slop-aware vertical drag detector. Horizontal movement does not invoke
  either indicator, and indicators have no pointer/click handlers.
- **Status:** fixed

### Gesture indicators were horizontal

- **Description:** Brightness and volume feedback was shown as a horizontal bar.
- **Cause:** The old feedback layout did not encode the intended edge-aligned
  vertical control.
- **Fix:** Keep the indicator as a vertical edge column whose fill grows upward;
  brightness is on the left and volume is on the right.
- **Status:** fixed

### Branding mismatch

- **Description:** Several visible strings and documents still called the app
  “Lumore”.
- **Cause:** The application label had been renamed without updating all
  user-visible brand text.
- **Fix:** Updated visible strings, theme names/taglines, home/splash text,
  documentation, privacy text, and build metadata to “Lumora”. The package and
  application ID remain `com.lumora.player`.
- **Status:** fixed

### Duplicate paused-download branch

- **Description:** The detail download action contained a redundant paused-state
  branch.
- **Cause:** A refactor left the same condition duplicated.
- **Fix:** Removed the unreachable duplicate branch.
- **Status:** fixed

## Not fixed / requires manual verification

### Orientation, cutout, PiP, and back-stack device checks

- **Description:** The orientation helper and stable player composition are covered by source review
  and JVM tests, but physical rotation, sensor landscape-left/right, cutout rendering, PiP, and
  Android TV focus still require an Android device or emulator.
- **Status:** manual verification required

### Device-only playback and layout checks

- **Description:** ExoPlayer surface behavior across physical rotation,
  cutouts, PiP, audio focus, background playback, provider reconnects, and
  Android TV focus cannot be proven on the JVM.
- **Cause:** CI runs JVM tests only and the local ARM host cannot execute the
  SDK's x86-64 AAPT2 binary.
- **Fix:** Added the required checks to `docs/MANUAL_QA.md`; no behavior was
  removed to make the build pass.
- **Status:** not fixed (manual verification required)

## Audit result

No additional deterministic regressions were identified in the reviewed
navigation, catalog, settings, source, download, storage, backup, PIN, and
player-controller code beyond the items above. The manual checklist remains
required for provider/device-specific behavior, including both landscape
directions, cutouts, PiP, and rotation while buffering.
