# Bug audit

This audit covers the navigation/player refactor against `origin/main` and the
regressions reported from the latest debug APK.

## Fixed

### Fullscreen live-channel switching recreated the player

- **Description:** Switching live channels in fullscreen could tear down and
  recreate the detail/player route, causing a flicker and risking a growing
  back stack.
- **Cause:** Channel switching resolved a new request through the normal
  `startPlayback` path, which released the current `ExoPlayer`; fullscreen was
  also rendered through the detail route.
- **Fix:** Keep `PlayerRoute` stable, render the fullscreen player directly, and
  replace the media item on the existing `ExoPlayer` for same-source live
  zapping. Added coverage for the player-reuse decision.
- **Status:** fixed

### Fullscreen was not edge-to-edge

- **Description:** A wallpaper strip could remain visible at the edge and
  fullscreen controls applied system-bar/cutout padding.
- **Cause:** The fullscreen detail root retained the themed background and the
  player controls used `displayCutoutPadding()`/`navigationBarsPadding()`.
- **Fix:** Use a black fullscreen route, explicitly hide system bars with
  transient-bar behavior, keep cutout layout enabled, and restore bars and
  portrait orientation on exit.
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
required for provider/device-specific behavior.
