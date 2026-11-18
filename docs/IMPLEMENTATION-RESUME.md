# Lumore implementation resume

## Current state

- Repository: `/root/me/repo`, branch: `improvements`.
- Current work is an integration/verification pass over locally edited items from Phases 1, 3, 4, 5, 6, and 8. The working tree is not yet committed or pushed.
- Android SDK is available only at `/root/android-sdk`; use that exact path for both `ANDROID_HOME` and `ANDROID_SDK_ROOT`. API 36 and Build Tools 36.0.0 are present there.
- Phase 2 language/localization work is intentionally skipped per the user's instruction. Do not add Arabic/French translations, locale selection, or RTL changes unless asked.
- Phase 7 has not started. Do not begin Phase 7 until CI is green and the user says `continue`.

## Done locally (not yet CI-verified)

- **Phase 1:** Kotlin/Compose/KSP and requested dependency updates; Coil 3 shared ImageLoader; Timber; hand-curated baseline profile; crash-log sharing through FileProvider; manifest/network security changes; CI workflow and release signing/lint workflow changes.
- **Phase 3:** Shared typography, theme contrast test, wallpaper dimming, grouped Settings/insets, and edge-to-edge work.
- **Phase 4:** Catalog search/pull-to-refresh/recent category, loading/error/empty states, Home stat navigation, animations, and accessibility semantics.
- **Phase 5:** Player gestures, live channel overlay, and back behavior.
- **Phase 6:** Adaptive layouts/navigation, TV focus treatment/restoration, and D-pad QA checklist.
- **Phase 8:** Version 1.12.0, README/CHANGELOG/PRIVACY/manual QA updates, and moving `legacy/` and `tv-app-source/` into `archive/`.

## Partial / outstanding

- **Phase 1:** Build verification is underway. Kotlin 2.4 rejected the old `kotlinOptions` DSL; migrated to `compilerOptions`. Hilt 2.60.1 required AGP 9; downgraded to Hilt 2.58 to retain AGP 8.12. CI lint/detekt/ktlint run in an independent, non-blocking PR/manual job. Release workflow retains only `testDebugUnitTest` before signing. Dependency metadata checks found newer Compose/Coil artifacts require API 37, so Compose BOM is 2026.06.00 and Coil is 3.5.0. First Android assemble reached resources and failed on string apostrophe escaping and non-positional format placeholders; those strings have now been corrected and need a rerun.
- **Phase 2:** Skipped by explicit user request; no translation or language-selection work is planned.
- **Phases 3–6 and 8:** Changes are uncommitted and require CI verification and manual device/TV checks.
- **Phase 7:** Not started.
- No pull request has been opened.

## Verification / CI

- Local Android SDK: `/root/android-sdk` has API 36 and Build Tools 36.0.0. The SDK's `aapt2` is x86-64 but this execution environment is AArch64; the local build cannot start the AAPT2 daemon. Do not hardcode the workstation SDK path in Gradle properties; CI should use its runner SDK normally.
- Previous GitHub Actions run: [44206108276](https://github.com/mejri02/LumoraphoneApp/actions/runs/44206108276), **failed** on lint. Its diagnostics included PiP API-level and Media3 opt-in lint findings. It predates the current local changes and workflow update.
- Latest workflow changes add branch-specific concurrency cancellation and Gradle caching, run assemble/unit tests on pushes to `improvements`, and place lint/detekt/ktlint in a separate PR/manual job.
- Previous local build failure: fixed three Android string apostrophe escapes and converted two mixed placeholders to positional formats; `mergeDebugResources` now passes. The subsequent build fails when this AArch64 environment tries to launch the x86-64 SDK AAPT2 binary.
- A local `detekt`/`ktlintCheck` attempt timed out before producing results; no static-analysis pass is claimed.
- Next verification: finish source/XML/diff review, commit and push once to `improvements`, then wait for CI's x86-64 build job and inspect its result. Fix any failures together and push again only after review.

## Immediate next steps

1. Use the SDK only at `/root/android-sdk`; local AAPT2 execution is blocked by the x86-64 vs AArch64 host mismatch.
2. Finish source/XML/diff review and available checks; avoid additional UI-detail work.
3. Commit the reviewed work and push once to `improvements`; use GitHub Actions for the build result.
3. Wait for CI; inspect concise failure output if it fails. Do not start Phase 7 until CI is green and the user explicitly says `continue`.
4. After CI is green, report phase status and manual QA still required, then wait for the user's next instruction before Phase 7.
