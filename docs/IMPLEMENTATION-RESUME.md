# Lumore implementation resume

## Current state

- Repository: `/root/me/repo`, branch: `improvements`.
- Current work: Phase 7e, DataStore/kotlinx-serialization persistence migration.
- Latest pushed commit: `9b1148d` (`Migrate Store persistence to DataStore`).
- Latest CI run: [44494183346](https://github.com/mejri02/LumoraphoneApp/actions/runs/44494183346), failed at Kotlin compilation because kotlinx-serialization 1.13 exposes `Json.encodeToString`/`decodeFromString` as members rather than the removed top-level imports. The import-only fix is in the working tree.
- Latest debug APK run: [44494183606](https://github.com/mejri02/LumoraphoneApp/actions/runs/44494183606), failed at the same compile error.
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

## Completed sub-step: Phase 7c

### Done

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

### Verification

- The player regression batch is implemented and compiled in CI: route synchronization and key-based live stepping, vertical-only brightness/volume gestures, tap/double-tap/long-press handling, indicator auto-hide, and fullscreen exit-to-portrait.
- Existing test-source ktlint findings remain covered by the non-blocking static-analysis job and are not part of the normal build gate.

## Completed sub-step: Phase 7d

### Verification

- Added Room catalog entities for items, FTS search, snapshot timestamps, indexed source/kind/group/normalized-name queries, category counts, and Paging 3 sources.
- Added `RoomCatalogStorage` behind the existing `CatalogStorage` interface so current AppVM behavior remains unchanged while reads/writes move to Room.
- Added the one-version TSV migration path: copy old TSV data to `catalog-fallback`, import it into Room, then remove the primary TSV files only after successful import.
- Kept TSV fallback reads/writes when Room is empty or unavailable, and added Robolectric/in-memory Room tests for round trips, category counts, and FTS search.
- Added the matching `androidx.room:room-paging:2.8.5` dependency required by Room’s Paging source generation.
- CI run [44453782526](https://github.com/mejri02/LumoraphoneApp/actions/runs/44453782526) passed the Android build and JVM tests.

### Status

- Complete. Catalog category grids and global search use `CatalogPaging` when a valid Room snapshot is available. The existing AppVM list path remains the fallback for legacy storage, custom playlist filtering/renames, adult-lock filtering, and category text search.

## Current sub-step: Phase 7e

### Done

- Added typed kotlinx-serialization models for sources, favorites, progress, viewed items, downloads, settings, recent searches, per-source lists, and playlist customization.
- Replaced Store’s JSONObject/SharedPreferences reads and writes with a Preferences DataStore document while keeping the existing synchronous Store API stable for AppVM, services, TV Link, and backup code.
- Added a verified one-time migration from the old `lumora` SharedPreferences file. Old keys are cleared only after a DataStore read-back equality check.
- Preserved Vault ciphertext and the `undecryptable` password/MAC safeguard; backup JSON and encrypted backup handling remain unchanged.
- Added a separate one-version fallback snapshot so the app can continue reading migrated data if the DataStore is empty or cannot open.
- Added Robolectric/JVM migration fixtures and serialization round-trip tests.

### Half done

- The implementation is complete locally. The first CI verification found and is fixing an import compatibility error; local Android compilation remains blocked by the host’s x86-64 AAPT2 binary.

### Next

- Commit the import fix once, push only to `improvements`, wait for the build and debug APK workflows, then report the result. Start no further phase until this CI verification is green.

## Local verification limitation

- Use only `ANDROID_HOME=/root/android-sdk` and `ANDROID_SDK_ROOT=/root/android-sdk`.
- Local `ANDROID_HOME=/root/android-sdk ANDROID_SDK_ROOT=/root/android-sdk ./gradlew :app:kspDebugKotlin` was attempted for Phase 7b. It also stopped at `:app:processDebugResources`: the SDK's AAPT2 binary is x86-64 and cannot start on this `aarch64` host; no local compile or unit-test pass is claimed.
- Do not claim a local Android build/test pass unless a new attempt actually succeeds.
- Local verification for the current 7c changes: Android unit tests could not run because AAPT2 in `/root/android-sdk` is x86-64 while this host is AArch64. `:app:detekt` and `:app:runKtlintCheckOverMainSourceSet` were rerun successfully; the existing test-source ktlint task reports pre-existing style findings.
- Latest local verification: `detekt` and main-source ktlint completed successfully. The local `:app:testDebugUnitTest` attempt could not reach Kotlin source compilation because AAPT2 failed on this AArch64 host. GitHub CI is the compiler for the current Paging UI changes.
