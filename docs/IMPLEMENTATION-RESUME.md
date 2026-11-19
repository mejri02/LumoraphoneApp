# Lumore implementation resume

## Current state

- Repository: `/root/me/repo`, branch: `improvements`.
- Current work: Phase 7d, Room-backed catalog storage and Paging migration.
- Latest pushed commit: `0e30749` (`Fix player gesture compile errors`).
- Latest CI run: [44448122644](https://github.com/mejri02/LumoraphoneApp/actions/runs/44448122644), failed at Kotlin compilation because `Cache.readFile` lacked an explicit return and `CatalogPaging` lacked the Flow `map` import. Both fixes are in the working tree and must be verified by the next push.
- Latest debug APK run: [44448122696](https://github.com/mejri02/LumoraphoneApp/actions/runs/44448122696), failed at the same Kotlin compilation errors.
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

## Current sub-step: Phase 7d

### Done locally, pending CI

- Added Room catalog entities for items, FTS search, snapshot timestamps, indexed source/kind/group/normalized-name queries, category counts, and Paging 3 sources.
- Added `RoomCatalogStorage` behind the existing `CatalogStorage` interface so current AppVM behavior remains unchanged while reads/writes move to Room.
- Added the one-version TSV migration path: copy old TSV data to `catalog-fallback`, import it into Room, then remove the primary TSV files only after successful import.
- Kept TSV fallback reads/writes when Room is empty or unavailable, and added Robolectric/in-memory Room tests for round trips, category counts, and FTS search.
- Added the matching `androidx.room:room-paging:2.8.5` dependency required by Room’s Paging source generation.

### Half done

- Catalog grids and search still consume the existing AppVM list state; the next 7d commit must wire `CatalogPaging` into those screens without changing hidden-category, renamed-channel, adult-lock, or protocol behavior.

### Next

- Run CI for the Room storage commit. If green, integrate Paging into catalog/search UI and add the migration/fallback verification before closing 7d. Do not start 7e until 7d is complete.

## Local verification limitation

- Use only `ANDROID_HOME=/root/android-sdk` and `ANDROID_SDK_ROOT=/root/android-sdk`.
- Local `ANDROID_HOME=/root/android-sdk ANDROID_SDK_ROOT=/root/android-sdk ./gradlew :app:kspDebugKotlin` was attempted for Phase 7b. It also stopped at `:app:processDebugResources`: the SDK's AAPT2 binary is x86-64 and cannot start on this `aarch64` host; no local compile or unit-test pass is claimed.
- Do not claim a local Android build/test pass unless a new attempt actually succeeds.
- Local verification for the current 7c changes: Android unit tests could not run because AAPT2 in `/root/android-sdk` is x86-64 while this host is AArch64. `:app:detekt` and `:app:runKtlintCheckOverMainSourceSet` were rerun successfully; the existing test-source ktlint task reports pre-existing style findings.
- Latest local verification: `detekt` completed with zero findings. The local `:app:compileDebugKotlin` attempt could not reach Kotlin source compilation because AAPT2 failed on this AArch64 host. GitHub CI identified the source errors above; the fixes are pending CI verification.
