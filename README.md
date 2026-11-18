<p align="center">
  <img src="docs/icon.png" alt="Lumore app icon" width="120">
</p>

# Lumore

**A modern IPTV player for Android and Android TV.**
Designed & developed by **Mejri02**.

Lumore gives you a fast, good-looking interface for your own IPTV service — live TV, movies and
series from Xtream Codes, a Stalker portal or an M3U/M3U8 playlist. Lumore does not provide, host
or distribute any channels, movies or subscriptions.

## What is new in 1.12.0

- **Adaptive navigation** - wide windows use a navigation rail, and focusable catalog cards have a visible TV focus treatment.
- **Improved browsing** - collapsible category search, pull-to-refresh, recently opened categories, loading skeletons, retryable errors and illustrated empty states.
- **Accessibility and text scaling** - stronger content descriptions and tab semantics, a shared typography scale, and larger touch targets.
- **Player gestures** - double-tap seeking, temporary 2× speed, brightness/volume swipes and an in-player live channel list. Existing D-pad and media-key controls remain.
- **Appearance** - adjustable wallpaper dimming; this preference is included in new backups.
- **Crash privacy** - the crash log stays local unless you explicitly choose Share crash report in Settings.
- **Build maintenance** - Kotlin 2.x, Coil 3, CI/static analysis, a hand-curated baseline profile, and legacy phone/TV sources archived under `archive/`.

Arabic/French translations, per-app language selection and RTL support were explicitly deferred.

## What is new in 1.11.0

- **Safer PIN** - the adult PIN is stored hashed (PBKDF2), no longer in clear text, and 5 wrong tries in a row lock the prompt (30 s, doubling up to 1 h). Old PINs are upgraded automatically.
- **Saved passwords can no longer be wiped** - if the Android Keystore fails to decrypt a password once, it is kept as it was instead of being overwritten with an empty one on the next save.
- **Encrypted backups** - Export backup can ask for a password (PBKDF2 + AES-256-GCM). Restoring an encrypted file asks for it. Plain backups still work.
- **TV link hardening** - the phone's link server now stops when the last TV is unpaired, limits parallel connections, enforces a total request deadline and header limit. The Samsung TV protocol is unchanged; cast waits up to 8 s for the TV to answer (was 4 s).
- **Downloads** - a foreground service keeps downloads running when the app is in the background; permanent errors (403, 404, full disk) fail at once instead of retrying 8 times; a mismatched partial file restarts from zero.
- **Media controls** - a media session gives lock-screen, headset and Bluetooth controls and a proper media notification.
- **Self-signed certificates** - optional Settings > Security switch for providers with a self-signed HTTPS certificate. The Stalker relay is never affected.
- **Network safety** - text replies are capped at 32 MB; `file:` playlists can only be read from the app's own imported-playlist folder; deleting a source deletes its imported playlist file.
- **Release builds** - R8 shrinking and resource shrinking, Gradle wrapper included, and a clear warning for local builds without a release key.
- **Repo** - added LICENSE, PRIVACY.md and CHANGELOG.md, more unit tests (PIN, backup crypto, URL/MAC helpers), and the old web app archived outside the Android module.

## What is new in 1.10.0

- **Programme guide** - Xtream live channels show the current programme in the player and a Guide button with the full schedule.
- **Catch-up** - programmes the provider archives show a history icon in the guide; tap one to watch it from the start.
- **M3U file import** - add a playlist from a file on the phone, not only from a URL.
- **Account details** - Settings now also shows connections used / allowed, trial flag and creation date for Xtream accounts.
- **Remote and keyboard keys** - with controls hidden, D-pad left/right seeks, up/down zaps channels, centre shows the controls; media, channel and fast-forward keys work anywhere in the player.
- **Samsung TV cast** is unchanged. Casting a catch-up programme sends it to the TV as a normal video.

## What is new in 1.9.1

- **Live playback** - a stalled live stream now really reconnects (the old reconnect did nothing), resumes at the
  live edge, and no longer jumps to another stream format or a lower-quality channel after one network blip.
  Live streams get a larger buffer and a 20 s network timeout, and Wi-Fi stays awake while playing.
  Resuming a paused live channel jumps back to live.
- **Removed** - the automatic lower-quality failover and its setting, and the LibVLC player (RTMP/UDP/RTP/MMS
  streams now show an "unsupported" message). The app is much smaller.
- **Player** - audio focus and headphone-unplug handling were added.
- **Playlist headers** - `url|User-Agent=...&Referer=...` entries now send those headers when playing and
  downloading (before they were thrown away, so such channels failed with 403).
- **Background playback** - a media-playback foreground service keeps video/audio alive when the screen locks
  or the app is minimized. Android 13+ asks once for the notification permission.
- **Passwords** - saved account passwords and MAC addresses are encrypted with an Android Keystore key.
  Backups are unchanged (still plain JSON, keep them private).

## What is new in 1.9.0

- **Four new themes** - Lumore AMOLED (true black), Lumore Ocean (teal glass), Lumore Sunset (warm widescreen)
  and Lumore Rose (light blush glass). There are now 17 themes. Existing theme numbers are unchanged, so saved
  themes and backups keep working.
- **Theme polish** - every theme now has its own secondary accent, a matching corner style for dialogs, chips
  and fields, a tagline, and a richer preview in Settings. Hard-coded greys that were unreadable on the light
  themes now follow the theme.
- **Fixes** - switching or deleting the active source no longer leaves a stream playing with no screen; the
  Neon "Favorites" button opens Favorites; the video-size setting can no longer hang; the Add source dialog
  scrolls on small screens; the TV link server only listens while a TV is paired; progress is no longer
  rewritten while paused.
- **More fixes** - a provider sending a rating of "NaN" could crash saving a favorite; Settings re-queried the
  provider every time a source row scrolled into view; downloads of different M3U titles from one server could
  overwrite each other (file names now include a hash of the item id); the TV link server leaked a socket each
  time the port was busy; the VLC player resumed after a manual pause and showed the stream URL (with the
  account password) when there was no title.
- **TV app fixes** - the programme-guide parser could freeze the TV on large guides and never refreshed after its
  first load; M3U titles containing quotes (Rock "n" Roll) lost their name; `#EXTGRP` groups were ignored; a
  failed storage write (full disk) silently lost sources and settings, and an older write could overwrite a newer
  one; the version string now matches `config.xml`.
- **Cleanup** - removed the unused sharpen effect and its media3-effect dependency, the unused VIBRATE
  permission, the duplicated downloads list and empty Subtitles section in Settings, and leftover Capacitor
  and old web files that nothing used.

## What is new in 1.8.2

- Advanced decoder selection with per-category hardware/software preferences.
- Playlist customization to hide categories, rename channels, and combine favorites across sources.
- Removed the TV Guide from the Android app.

## What is new in 1.8.3

- Large catalog filtering, grouping, and poster ordering run off the UI thread to keep browsing responsive.
- Category search is debounced and cancels obsolete filtering work.
- Poster grids select only the visible top results instead of sorting and copying the entire catalog.

## Highlights in 1.8.1

- **Animated launch screen** — the Lumore mark, word mark and the "Developed by Mejri02" credit
  on a dark stage, with a soft breathing glow.
- **Four completely different interface families** — Classic (the original look), plus brand-new
  **Cinema**, **Glass** and **Neon** home screens with their own navigation, cards and artwork.
- **Three new themes** — Lumore Aurora (soft light glass), Lumore Cinema (warm widescreen) and
  Lumore Neon (dark dashboard) — alongside the 3 base themes and 7 photo themes, for **13 themes**
  in total. Existing themes are unchanged.
- **Sleep timer** in the player (15 min – 2 h) with a live countdown.
- **Video scaling** — Fit / Zoom / Stretch, remembered between sessions.
- **Recent searches** and a faster indexed search across live, movies and series.
- **Stalker portal support** (MAC-based portals) (LibVLC fallback has since been removed)
  that ExoPlayer cannot open.
- **Brand refresh** — Lumore word mark, branded About screen with the Mejri02 credit, launcher name.
- **Stability work** — safer M3U parsing, atomic catalog cache, reusable HTTP clients, clearer
  player errors, confirmation dialogs for destructive actions, and many theme/contrast fixes.

## Features

**Sources**
- M3U / M3U8 playlists by URL, Xtream Codes accounts, and Stalker portals (MAC address).
- Multiple sources with one active account at a time.
- Human-readable login errors: wrong password, expired account, DNS failure, timeout, SSL.

**Browsing and watching**
- Live TV, Movies and Series with category browsing, category search and favorites.
- Continue watching with progress bars and resume.
- Series episodes with saved positions, auto-play of the next episode and per-episode downloads.
- Playback speed (0.75×–2×) with a saved default; automatic stream recovery (3 attempts).
- LibVLC fallback was removed; RTMP/UDP/RTP/MMS streams now show an "unsupported" message.
- Subtitles: load your own `.srt`/`.vtt`, detect the format, and nudge the timing ±500 ms.
- Picture-in-picture, gesture seek, double-tap to skip, and a channel zapper for live TV.

**Downloads**
- Offline movies and episodes with pause/resume and HTTP Range support.
- Optional Wi-Fi-only downloads, progress in the top bar and a dedicated Downloads screen.

**Personalization**
- 3 base themes + 7 photo themes + 7 themed layouts = **17 themes**.
- Accent colour, poster size (compact/normal/large) and sort order (count / A–Z, plus
  latest/oldest/rating/name inside categories).
- Favorites and continue-watching stored **per source**, so accounts never mix.

**5. Advanced performance and technical customization**
- Smart decoder selection with automatic codec fallback, plus per-category hardware/software decoder preference.
- Playlist editor: hide categories, rename channels and optionally combine favorites from multiple sources.

**Parental controls**
- Adult categories can be locked behind a 4-digit PIN (stored hashed, with a lockout after repeated wrong tries).

**Cast to Samsung TV**
- Pair with the Lumore TV app on a Samsung Tizen TV over the same Wi-Fi network.
- Casting works only with the Samsung Tizen app, not other TV brands or Android TV.

**Data**
- JSON backup/restore of sources, favorites, progress, history and settings, with optional password encryption.
- Wallpaper dimming and user-initiated crash-log sharing.
- Clear progress, favorites, search history or cached catalogs separately.
- Everything stays on the device; no analytics, no accounts, no cloud.

## Apps in this repository

| Component | Platform |
|---|---|
| Android / Android TV app | Android 7.0 (API 24) and newer |
| Samsung TV app | Tizen 5.0 and newer |
| Legacy phone web app and source TV app (`archive/`) | Archived, not Android build inputs |

## Build

Requirements: JDK 17–21, Android SDK, Android Studio.

```bash
# From the repository root (the Gradle wrapper is included)
./gradlew :app:assembleDebug
./gradlew testDebugUnitTest
# or open the folder in Android Studio and press Run
```

The Android module uses:

- Android Gradle Plugin 8.12.0, Gradle 8.13
- Kotlin 2.4.21 with the Kotlin Compose compiler plugin
- `compileSdk` / `targetSdk` 36, `minSdk` 24
- Jetpack Compose (BOM 2026.09.00), Media3/ExoPlayer 1.11.1, OkHttp 4.x, Coil 3

Release signing is driven by environment variables for local builds. The GitHub main-branch release
workflow requires a real keystore and refuses to sign a CI release with the Android debug key:

```bash
export KEYSTORE_FILE=/path/to/release.p12
export KEYSTORE_PASSWORD=...
export KEY_ALIAS=...
./gradlew :app:assembleRelease
```

## Privacy

Lumore only talks to the IPTV server you configure (and, for Stalker portals, its
relay). No telemetry, no ads, no third-party analytics. Playlists and credentials stay in the
app's private storage. See [PRIVACY.md](PRIVACY.md) for details, including what the Stalker relay sees.

## License

[MIT](LICENSE) - change this file if you want different terms.

## Credits

- App, theme system and interface: **Mejri02**
- Built with Jetpack Compose, Media3/ExoPlayer, OkHttp, Coil, ZXing..

## Disclaimer

Lumore is a player only. You must supply your own legal IPTV subscription and content. The
developer does not host, provide or endorse any streams.
