# Privacy

Lumore is an IPTV **player**. It does not provide channels, movies or subscriptions.

## What the app stores (on your device only)
- Your sources (URL, username, password / MAC address). Passwords and MAC addresses are encrypted with an Android Keystore key.
- Favorites, watch progress, view counts, settings, downloaded files and cached channel lists.
- The adult PIN, stored as a salted PBKDF2 hash.
- A `crash.log` in the app's private folder with the last crash stack trace. It is not sent automatically. It leaves the device only if you choose **Share crash report** in Settings and then select a sharing destination.

## What the app sends over the network
- **Your IPTV provider** (Xtream / M3U / Stalker portal): requests for catalogs, streams and programme guides, using the credentials you entered. Xtream accounts send username and password in the request URL, as the Xtream protocol requires.
- **Stalker portals only:** requests go through a small relay (a Cloudflare Worker) because Android cannot reliably send the portal's Cookie header through some reverse proxies. The relay therefore receives the portal URL, your MAC address and the portal token for each request. You can set your own relay per source. Xtream and M3U sources never use the relay.
- **Your own TV** (Samsung TV app) on the local network, only after you pair it. Cast and "send source to TV" messages (which can contain a source's credentials) travel over plain HTTP on your Wi-Fi.

## What the app does not do
No analytics, no ads, no accounts, no cloud sync, no tracking, and no new data collection in
version 1.12.0. Crash-log sharing is initiated by you; Lumora does not choose or contact a recipient.

## Backups
Backup files contain your source passwords. Use the password option when exporting, and keep the file private.

## Content
You must supply your own legal IPTV subscription and content. The developer does not host, provide or endorse any streams.
