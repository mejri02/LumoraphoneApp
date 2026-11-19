# Lumore implementation resume

## Current state

- Repository: `/root/me/repo`, branch: `improvements`.
- Current work: Phase 7c, repository/controller boundaries around the existing AppVM.
- Latest pushed commit: `1f5f5ac` (`Add debug APK release workflow`); the debug workflow is now also configured to run on pushes to `improvements` because GitHub only exposes manual workflow dispatch after the workflow exists on the default branch.
- Latest CI run: [44435712427](https://github.com/mejri02/LumoraphoneApp/actions/runs/44435712427), green; `assembleDebug` and `testDebugUnitTest` passed.
- Phase 2 localization was skipped at the user's request. Do not add the Arabic/French translations or language-selection work unless asked.
- Never push to `main`. For Phase 7, each sub-step is its own reviewed commit/push/green CI cycle.

## Completed work

- Phases 1, 3, 4, 5, 6, and 8 are implemented in prior commits.
- Phase 1 compile fixes are included in `2335f22` and verified by the latest green CI run.
- `legacy/` and `tv-app-source/` are archived under `archive/`.
- Added a manual `.github/workflows/debug-apk.yml` workflow that publishes the debug APK to the `debug` GitHub Release, avoiding Actions artifact storage.

## Completed sub-step: Phase 7a

### Last CI status

- Phase 7a final verification: [44369103994](https://github.com/mejri02/LumoraphoneApp/actions/runs/44369103994), green.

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

## Completed sub-step: Phase 7b

### Done locally, pending CI

- Added `@HiltAndroidApp` to `LumoraApp` while retaining the existing Coil singleton image loader.
- Moved safe process initialization of `Store`, `CatalogCache`, and `TvLink` into `LumoraApp.onCreate`; the existing activity initialization remains idempotent.
- Added `AppModule` bindings for the existing `Net` OkHttp client, `Store`, `CatalogCache`, and `TvLink` singletons.
- Annotated `MainActivity`, `PlaybackService`, and `DownloadService` with `@AndroidEntryPoint`.
- Annotated `AppVM` with `@HiltViewModel` without changing its constructor signature or behavior.
- CI found Hilt 2.58's bundled metadata reader stopped at Kotlin metadata 2.3; added the official Kotlin 2.4 metadata KSP override (`kotlin-metadata-jvm:2.4.0`).

## Current sub-step: Phase 7c

### Done locally, pending CI

- Added injectable `SettingsRepository`, `SourcesRepository`, `CatalogRepository`, `LibraryRepository`, `DownloadsRepository`, `PlayerController`, and `ParentalControl` boundaries.
- Added legacy adapters so the existing SharedPreferences, TSV cache, Media3 service, download, TV-link, PIN, backup, and protocol behavior keep using their current formats and implementations.
- AppVM now composes the repositories for settings, PIN, source selection, catalog cache identity/staleness/network fetches, library persistence, download persistence/transfer jobs, and Media3 session/service hookup.
- Added `AppUiState` as a StateFlow seam combining repository state while retaining the existing compatibility properties used by current Compose screens.
- Added JVM tests using Turbine, MockK, and coroutines-test for the new repository/controller contracts.
- Moved the resumable download engine, Wi-Fi policy, progress state, retry logic, file cleanup, and Media3 live reconnect helpers out of AppVM.
- Moved sleep-timer scheduling and cancellation into `PlayerController`; AppVM retains the compatibility facade and existing user messages/state.
- Moved Media3 player construction, adaptive decoder selection, friendly playback-error mapping, and delayed reconnect scheduling into `PlayerController`.
- Moved the live stall watchdog and its retry budget into `PlayerController`; AppVM still owns the user-facing state callbacks.
- Moved playback retry budgeting, transient-error retry policy, and final error selection into `PlayerController`; AppVM now supplies only UI state callbacks.
- Fixed the Detekt 2.0 CLI input separator and removed the obsolete Detekt 1.x `build.maxIssues` config key; local Detekt and main-source ktlint checks pass.

### Half done

- Only player listener state wiring and the AppVM stream-reopen compatibility callbacks remain in AppVM; the Media3 construction, recovery, retry, error, and watchdog logic now live in `PlayerController`.
- Existing test-source ktlint findings remain covered by the non-blocking static-analysis job and are not part of the normal build gate.

### Next

- Main-source ktlint and Detekt pass for the current player extraction. The debug-release workflow is ready and will publish `Lumora-debug.apk` to the `debug` GitHub Release on the next push to `improvements`; the Android compile/unit test cannot run locally because AAPT2 is x86-64 on this AArch64 host.
- After CI is green, dispatch `Build Debug APK`, verify the `debug` GitHub Release asset, then finish the small player-listener compatibility wrapper, close 7c, and begin 7d Room/Paging.

## Local verification limitation

- Use only `ANDROID_HOME=/root/android-sdk` and `ANDROID_SDK_ROOT=/root/android-sdk`.
- Local `ANDROID_HOME=/root/android-sdk ANDROID_SDK_ROOT=/root/android-sdk ./gradlew :app:kspDebugKotlin` was attempted for Phase 7b. It also stopped at `:app:processDebugResources`: the SDK's AAPT2 binary is x86-64 and cannot start on this `aarch64` host; no local compile or unit-test pass is claimed.
- Do not claim a local Android build/test pass unless a new attempt actually succeeds.
- Local verification for the current 7c changes: Android unit tests could not run because AAPT2 in `/root/android-sdk` is x86-64 while this host is AArch64. `:app:detekt` and `:app:runKtlintCheckOverMainSourceSet` were rerun successfully; the existing test-source ktlint task reports pre-existing style findings.
