# Fork notes

**Potify** (`amorish/Potify`) is a modified GPL-3.0 fork based on [Revera](https://github.com/caruno-git/Revera), [Orpheon](https://github.com/kota-zo/Orpheon), and [Myspoti](https://github.com/kota-zo/myspoti), keeping all upstream copyright and GPL-3.0 license notices (`LICENSE`, `AGENTS.md`, `THIRD_PARTY_NOTICES.md`).

Modifications in Potify:

- Rebranded package and app identity to **Potify** (`app.potify.dev`, downloads saved in `Download/Potify` with backwards-compatible reading of `Download/Revera`, `Download/Orpheon`, and `Music/Orpheon`; in-app updates via GitHub Releases `amorish/Potify`).
- Removed YouTube Music account support and web playback; kept Orpheon/Revera's account mode selector with **Spotify** as the default and `"No account"` (`none`) as the offline/local option.
- Removed the Immersive UI look; kept the **Classic UI** only (while preserving Classic themes, wallpaper backdrop, and full-bleed Canvas toggle in the player).
- Removed Revera's custom badge server (`cta`/badge lookups), Forgejo updater overrides, and Discord community links/announcer workflow.
- Retains Revera's Spotify Web Player authentication/connection/sync, embedded download metadata/lyrics, Rust ARM64 CDN audio transport (`orpheon-audio-transport`), lyrics badge, and Android TV / Wear OS support.
- Includes targeted playback error, audio/UI lag, and build fixes.

Upstream license (GPL-3.0) and credits to Myspoti, Orpheon, and Revera are preserved unchanged.
