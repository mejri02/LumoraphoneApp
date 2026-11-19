# Changelog

## 1.12.0
- Updated Kotlin/Compose, Media3, Coil and AndroidX build dependencies; added non-release CI build, test and static-analysis checks.
- Added adaptive navigation, TV focus styling, category search/refresh, pinned recent categories, loading placeholders and illustrated empty states.
- Added shared typography, WCAG contrast checks, wallpaper dimming and more accessibility semantics.
- Added player gestures, a live-channel picker and temporary VOD speed boost without changing existing key controls.
- Added explicit user-initiated crash-log sharing and archived legacy web/TV source trees outside the Android module.
- Arabic/French localization and RTL support were explicitly deferred.

## 1.11.0
- Adult PIN stored as a salted hash; lockout after 5 wrong tries; old PINs upgraded.
- Fixed: a failed Keystore decryption could overwrite a saved password with an empty one.
- Optional password-encrypted backups (PBKDF2 + AES-256-GCM); restore detects encrypted files.
- TV link server: stops when no TV is paired, connection cap, request deadline and header limit, thread-safe message ids. Protocol unchanged. Cast waits up to 8 s for the TV.
- Downloads: foreground service, no retries on permanent errors, restart on mismatched partial file.
- Media session (lock screen, headset, Bluetooth controls) and media-style notification.
- Optional "Accept self-signed certificates" setting (Stalker relay always strict).
- 32 MB cap on text replies; `file:` playlists limited to the app's imported-playlist folder; imported playlist deleted with its source.
- R8 + resource shrinking, Gradle wrapper, debug-key warning for unsigned release builds.
- Added LICENSE, PRIVACY.md, CHANGELOG.md, more unit tests; old web app moved to `legacy/phone-web-app`.

## 1.10.0
Programme guide and catch-up, M3U file import, account details, remote/keyboard keys.

## 1.9.x and earlier
See the "What is new" sections in README.md.
