# Manual QA checklist

Automated CI runs JVM unit tests only. Complete the device/emulator checks below before release.

## Device and layout coverage

- [ ] Phone portrait: launch, switch Home/Catalog/Favorites/Search, open category/detail, Settings, Downloads.
- [ ] Phone landscape: browse and play; enter/exit player fullscreen; confirm system bars and cutouts behave.
- [ ] Fullscreen live zapping: switch several channels from the list and with
  next/previous/up/down while in fullscreen; confirm the picture does not
  flicker, exit fullscreen does not grow the back stack, and the player stays
  active.
- [ ] Fullscreen edge-to-edge: test portrait and both landscape directions;
  confirm no wallpaper strip, status/navigation inset, or cutout crop is
  visible and Fit/Zoom/Stretch each keeps its selected resize behavior.
- [ ] Rotate during playback and buffering, then use the fullscreen button;
  confirm the video surface is not recreated, orientation changes promptly, and
  controls remain responsive.
- [ ] Tablet/foldable: resize across compact/medium/expanded widths; verify navigation rail, list-detail player layout, rotation and fold/unfold.
- [ ] TV device or emulator: confirm leanback launcher entry, TV-style navigation, focus scale/ring, no clipping and no accidental touch-only dead ends.
- [ ] D-pad focus checklist:
  - [ ] From Home, press Right/Down repeatedly; each focusable card/button has a clearly visible focus ring and scale.
  - [ ] Navigate the Home stats and verify Channels, Movies and Series each open the matching Catalog kind.
  - [ ] Open Catalog; navigate kind tabs, category search, refresh, category rows and poster cards using only D-pad/Select/Back.
  - [ ] Open a poster, return, and verify focus returns to the previously focused item.
  - [ ] Open the live player; verify up/down zapping, channel list, and all remote/media keys.
  - [ ] Open dialogs and Settings; verify focus enters, moves predictably, and returns to the invoking control.
- [ ] Set Android display font size to 200%; inspect every screen, dialogs, theme picker, settings and player controls for clipped text.
- [ ] Select each of the 17 themes; verify text contrast, selected labels, images, wallpaper scrim and navigation surfaces.
- [ ] Adjust Appearance > Background dimming from 0% to 80%; confirm wallpaper-only surfaces respond and the setting survives restart and backup restore.
- [ ] Arabic/RTL UI coverage: **not applicable to this update**; Arabic/French localization and RTL were explicitly skipped.

## Playback and data safety

- [ ] Navigation: switch Home/Catalog/Favorites/Search, open a category, poster details, Settings, Downloads and source editor; verify system/app Back returns to the prior screen and restored tab/category state is retained.
- [ ] Open an adult category with a PIN configured; verify the PIN gate still blocks the category until the correct PIN is entered.
- [ ] Start playback from Home, Catalog, Search, Favorites and Downloads; verify minimizing returns to the invoking screen, the mini-player reopens the detail/player route, and closing playback returns to the same screen.
- [ ] Enter fullscreen from a detail page; verify Back exits fullscreen to details, then Back minimizes playback; verify PiP entry/actions/exit preserve the navigation destination.
- [ ] Live TV: verify channel-list overlay switches within the current category; verify up/down zapping still works.
- [ ] VOD: double-tap left/right seeks 10 seconds and displays a visible indicator; long-press temporarily uses 2× speed and restores the prior speed.
- [ ] Gesture controls: left-half vertical swipe changes brightness; right-half swipe changes volume; indicators appear and controls remain usable.
- [ ] Verify every existing D-pad, media, channel and fast-forward/rewind key handler.
- [ ] Verify PiP entry, pause/resume/close actions, Back from fullscreen, and minimize/restore behavior.
- [ ] Verify background playback with screen locked and with the app backgrounded.
- [ ] Download a movie/episode over Wi-Fi and cellular; pause/resume, retry, play offline and delete.
- [ ] Verify Xtream, Stalker, M3U, Samsung TV-link/cast, adult-category PIN gate, self-signed certificate switch and encrypted backup behavior remain unchanged.
- [ ] Restore a backup created by version 1.11.0; verify sources, credentials, favorites, progress, PIN and theme.
- [ ] Open Settings > About; share the crash log only via the explicit Share crash report action and confirm it is not sent automatically.

## Upgrade test (required)

- [ ] Install version **1.11.0** on a test device.
- [ ] Add a source and confirm its password/MAC is saved; add favorites and create playback progress.
- [ ] Set a PIN and select a non-default theme; export a backup as an extra precaution.
- [ ] Install the new build over 1.11.0 without uninstalling or clearing app data.
- [ ] Confirm sources, passwords/MACs, favorites, progress, PIN, theme and playlist customization survived.
- [ ] Confirm old backup restore and playback from the upgraded source still work.
