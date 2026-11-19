# Lumora implementation resume

## Current state

- Repository: `/root/me/repo`
- Branch: `improvements`
- Phases 1, 3, 4, 5, 6, 7a–7e, and 8 are complete.
- Phase 2 localization/language selection was intentionally skipped at the
  user's request.
- `legacy/` and `tv-app-source/` are archived under `archive/`.
- The signed release APK is published in the GitHub Release `latest` after the
  signed-release workflow completes on `improvements`.

## Current bug-fix batch

### Done

- Moved Store initialization off the main thread and exposed `Store.ready`; the splash now waits
  for DataStore/fallback/legacy selection before creating AppVM.
- Preserved the DataStore → SharedPreferences fallback → legacy chain without deleting old keys;
  regular writes are asynchronous and lifecycle stop performs the blocking flush.
- Applied the patched inset/orientation/catalog changes from `LumoraphoneApp-patched.zip`.
- Audited status-bar ownership for downloads, settings, playlist editor, and detail headers; each
  non-base screen applies the top inset once.
- Added JVM coverage for migration source ordering and orientation request deduplication.
- Kept the fullscreen player route stable while live channels are changed.
- Reused the existing ExoPlayer for same-source live zapping by replacing its
  media item instead of releasing/recreating the player.
- Kept the `PlayerPane`/`PlayerView` at one stable composition position while
  switching between phone, tablet, and fullscreen layouts.
- Made fullscreen black and edge-to-edge, with system bars restored on exit.
- Reworked video gestures so taps, double-taps, long-press, and vertical
  brightness/volume drags do not interfere with each other.
- Updated the vertical indicator layout and touch-slop behavior.
- Renamed visible branding from Lumore to Lumora.
- Added `docs/BUGS.md` and focused JVM coverage for live-player reuse logic.

### Half done

- The code changes are complete locally, but this batch still needs one reviewed
  commit, one push to `improvements`, a green CI run, and a fresh signed APK
  release.
- The prescribed local `compileDebugKotlin -x processDebugResources` attempt
  reached KSP but was blocked because the skipped resource task did not produce
  `processDebugResources/R.jar`; GitHub Actions remains the compiler.
- Device-only behavior still needs the manual checks in `docs/MANUAL_QA.md`.

### Next

1. Review the complete diff and source compile changes without changing
   unrelated behavior.
2. Commit once, push once to `improvements`, and wait for the build job and
   signed APK workflow.
3. Confirm `Lumora-latest.apk` is present in the `latest` GitHub Release and
   passes `apksigner verify`.
4. Open a pull request from `improvements` to `main`, wait for required checks,
   and merge it only after the final review.

## Known local limitation

The local Android SDK is fixed at `/root/android-sdk`. Its AAPT2 executable is
x86-64 while this host is AArch64, so a local Android resource/Kotlin build may
fail before source compilation. Do not claim local Android compilation passed
unless a new attempt actually succeeds; GitHub Actions remains the compiler.
