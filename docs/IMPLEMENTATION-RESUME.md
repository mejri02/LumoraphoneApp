# Lumora implementation resume

## Current state

- Repository: `/root/me/repo`
- Branch: `improvements`
- Phases 1, 3, 4, 5, 6, 7a–7e, and 8 are complete.
- Phase 2 localization/language selection was intentionally skipped at the
  user's request.
- `legacy/` and `tv-app-source/` are archived under `archive/`.
- The debug APK is published in the GitHub Release `debug` after successful
  debug workflow runs.

## Current bug-fix batch

### Done

- Kept the fullscreen player route stable while live channels are changed.
- Reused the existing ExoPlayer for same-source live zapping by replacing its
  media item instead of releasing/recreating the player.
- Made fullscreen black and edge-to-edge, with system bars restored on exit.
- Reworked video gestures so taps, double-taps, long-press, and vertical
  brightness/volume drags do not interfere with each other.
- Updated the vertical indicator layout and touch-slop behavior.
- Renamed visible branding from Lumore to Lumora.
- Added `docs/BUGS.md` and focused JVM coverage for live-player reuse logic.

### Half done

- The code changes are complete locally, but this batch still needs the local
  static-analysis/compile attempts, one reviewed commit, one push to
  `improvements`, a green CI run, and a fresh debug APK release.
- Device-only behavior still needs the manual checks in `docs/MANUAL_QA.md`.

### Next

1. Run detekt, ktlint, and `:app:compileDebugKotlin` with
   `ANDROID_HOME=/root/android-sdk`.
2. Fix any compile/static-analysis errors without changing unrelated behavior.
3. Review the complete diff, commit once, push once to `improvements`, and wait
   for the build job and debug APK workflow.
4. Confirm `Lumora-debug.apk` is present in the `debug` GitHub Release.

## Known local limitation

The local Android SDK is fixed at `/root/android-sdk`. Its AAPT2 executable is
x86-64 while this host is AArch64, so a local Android resource/Kotlin build may
fail before source compilation. Do not claim local Android compilation passed
unless a new attempt actually succeeds; GitHub Actions remains the compiler.
