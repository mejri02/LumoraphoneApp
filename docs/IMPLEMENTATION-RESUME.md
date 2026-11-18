# Lumore implementation resume

## Current state

- Repository: `/root/me/repo`, branch: `improvements`.
- Current work: Phase 7a, Navigation Compose with typed serializable routes and screen separation.
- Latest pushed commit: `2335f22` (`Fix Kotlin compile errors from modernization`).
- Latest CI run: [44348305826](https://github.com/mejri02/LumoraphoneApp/actions/runs/44348305826), green; `assembleDebug` and `testDebugUnitTest` passed.
- Phase 2 localization was skipped at the user's request. Do not add the Arabic/French translations or language-selection work unless asked.
- Never push to `main`. For Phase 7, each sub-step is its own reviewed commit/push/green CI cycle.

## Completed work

- Phases 1, 3, 4, 5, 6, and 8 are implemented in prior commits.
- Phase 1 compile fixes are included in `2335f22` and verified by the latest green CI run.
- `legacy/` and `tv-app-source/` are archived under `archive/`.

## Current sub-step: Phase 7a

### Last CI status

- Most recent run before these Phase 7a edits: [44348305826](https://github.com/mejri02/LumoraphoneApp/actions/runs/44348305826), green.
- Phase 7a edits are not yet pushed, so they have no CI result yet.

### Done locally, pending CI

- Added typed kotlinx-serialization routes and a `NavHost` for Home, Catalog(kind), Category, Detail(itemKey), Player, Search, Favorites, Settings sections, Downloads, Playlist Editor, and Source Editor(sourceId).
- Routed catalog/category/item opening, offline playback, settings, downloads, and playlist editor through navigation callbacks.
- Kept concrete route types at Navigation call sites to avoid runtime serializer lookup as `Any`; offline detail routes retain enough information to reopen a downloaded item after restoration.
- Preserved category PIN gating on normal entry and re-checks it when an adult-category route is restored.
- Kept details beneath Player routes, pop-to-mini-player behavior, PiP controls, and source credentials out of route arguments.
- Moved navigation, Settings, source editor, TV link UI, and item actions out of `MainActivity.kt` into screen-oriented files.
- Added Phase 7a navigation/PIN/miniplayer/PiP checks to `docs/MANUAL_QA.md`.
- Reviewed current screens and callbacks in `MainActivity`, `AppVM`, catalog/home/category UI, Detail, Downloads, Settings and source editor.
- Confirmed `navigation-compose:2.9.7` and the Kotlin serialization plugin are already configured.

### Next

- Finish reviewing the complete Phase 7a diff, run `git diff --check`, then commit and push once to `improvements`.
- Wait for the resulting CI run and inspect any failure. Do not begin Phase 7b until Phase 7a is green and the user authorizes proceeding.

## Local verification limitation

- Use only `ANDROID_HOME=/root/android-sdk` and `ANDROID_SDK_ROOT=/root/android-sdk`.
- Local `ANDROID_HOME=/root/android-sdk ANDROID_SDK_ROOT=/root/android-sdk ./gradlew assembleDebug testDebugUnitTest` was attempted again for Phase 7a. It failed at `:app:processDebugResources`: the SDK's AAPT2 binary is x86-64 and cannot start on this `aarch64` host; no local compile or unit-test pass is claimed.
- Do not claim a local Android build/test pass unless a new attempt actually succeeds.
