<p align="center">
  <img src="docs/brand/potify-app-icon.svg" width="128" height="128" alt="Potify app logo" />
</p>

<h1 align="center">Potify</h1>

<p align="center">
  <strong>A Classic-UI Spotify music player for Android, Android TV, and Wear OS.</strong><br/>
  Use your Spotify account (default) or choose offline/extension-only playback (<code>No account</code>).
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/github/license/amorish/Potify" alt="License: GPL-3.0" /></a>
  <a href="https://github.com/amorish/Potify/releases/latest"><img src="https://img.shields.io/github/v/release/amorish/Potify?label=release" alt="Latest Release" /></a>
</p>

<p align="center">
  <a href="https://github.com/amorish/Potify/releases/latest"><b>⬇ Download latest — ARM64 (ARMv8) &amp; 32-bit (ARMv7) APKs</b></a>
</p>

Potify is a GPL-3.0 community fork based on [Revera](https://github.com/caruno-git/Revera), [Orpheon](https://github.com/kota-zo/Orpheon), and [Myspoti](https://github.com/kota-zo/myspoti). Original authorship and GPL-3.0 notices are retained.

Download releases from [GitHub Releases](https://github.com/amorish/Potify/releases/latest) and report issues in [GitHub Issues](https://github.com/amorish/Potify/issues).

## Why Potify

### ⬇️ Offline downloads, through extensions
Potify has no download source of its own. Install a **download-source extension** (Settings, Extensions) and you can download a song, an album, a playlist, or all your Liked Songs, and listen with no connection. The extension decides where the files come from and in which formats (FLAC, M4A, or MP3); Potify keeps them encrypted on your phone (or exports visible copies to `Download/Potify`), refuses files that do not match the song's duration, and keeps downloaded playlists in sync with Spotify.

### ✨ Built around Classic UI & Spotify
Your Home, Search, Library, playlists, podcasts, Spotify Connect, and Android Auto, plus **word-by-word lyrics**, **Apple Animated Artwork**, **song meanings from Genius**, and optional **future-only two-way Liked Music sync** with YouTube Music — focused on Classic UI without the Immersive UI shell or YouTube Music playback UI.

## What is it?

Potify is an Android music app that signs into Spotify using Spotify's own login page and drives the official Spotify Web Player inside a hidden WebView with your phone's DRM (`No account` mode can be picked in Settings → Accounts for purely local/extension playback). A free Spotify account is enough. Your streams are reported to Spotify as in a browser.

## Get started

1. Download the APK matching your device (`ARMv8` for 64-bit, `ARMv7` for 32-bit, or `universal` / `TV`) from [GitHub Releases](https://github.com/amorish/Potify/releases/latest) and install it (Android 10 or later).
2. Sign in with Spotify (default) or choose **No account** if you only want local files and extensions.
3. Pick your audio quality and permissions, and you are in.

Check for updates directly inside **Settings → About**, or track `https://github.com/amorish/Potify` in Obtainium.

## What you get

**Listening & Navigation**
- Spotify-style **Home**, **Search**, and **Your Library** with a slide-out **profile sidebar drawer** (`Listening stats`, `Recents`, `Your Updates`, `Friends Activity`, `Settings and privacy`, and `Listen Together`), account avatar initials before image load, artist-header shelves (`More like {artist}`), and tinted spotlight playlist cards with preview, save, and play actions.
- Shuffle (Spotify's or Potify's fair shuffle), Smart Shuffle, draggable queue, repeat (all, song, once), crossfade, sleep timer, and responsive play/pause coalescing.
- For extension, downloaded, and device songs: 10-band **equalizer** with presets, playback speed, skip silence, and **Stats for nerds** (codec, sample rate, bit depth, bitrate, output).
- Podcasts and audiobooks with speed control and ±15 s skips.
- Spotify Connect, Jam, Bluetooth metadata, lock screen controls, notification, widget, Wear OS companion, and Android Auto.

**Lyrics, Artwork & Visuals**
- Smooth 60 fps vsync lyrics timing with a Settings switcher between **Classic (Spotify)** and **Apple Music (`am-lyrics`)** animations, continuous word-by-word sweep, translation, and **Genius song meanings**.
- Broad lyrics source resolution across **Spotify**, **AMLL TTML DB**, **BetterLyrics**, **Unison**, **LyricsPlus / YouLyPlus**, **lrc.red (BiniLyrics)**, **SimpMusic**, **KuGou**, **LRCLIB**, **Megalobiz**, **NetEase**, and **Genius** (plus extensions).
- **Album cover animation** options in Appearance settings (**Off**, **Subtle motion**, and **Apple Animated Artwork** with automatic motion fallback), full-bleed Canvas toggle, custom themes, and wallpaper backdrop support.

**Your playlists & Offline**
- Filter **Liked Songs** by music type, create and edit playlists (name, description, cover, public/private/collaborative), search & scroll-paginate editable playlists in **Add to Playlist**, and **Add songs** from Spotify search.
- Optional **future-only two-way Liked Music sync (Spotify & YouTube Music)** in Library Settings (baseline snapshot on enable, tag-stripped `±10 s` official-audio matching, and permanent unlike suppression).
- Share any item as a scannable **Spotify Code** or link.
- Private encrypted downloads or visible files in `Download/Potify` (backwards-compatible with `Download/Revera`, `Download/Orpheon`, and `Music/Orpheon`), plus local device audio files.

**Extensions**
- Sandboxed third-party scripts for lyrics sources, audio/download sources, Home sections, and menu entries, with explicit permission review before install or updates.

## For developers

The Android project is in `base/`. Main modules:

- **`:api`**: Plain Kotlin models and interfaces (player, search, catalog, library, playlists, home, podcasts, users, lyrics, devices, Jam).
- **`:api-spotify`**: Implements `:api` against Spotify's Web Player and HTTP APIs.
- **`:api-web`**: Shared page bridge and playback state helpers.
- **`:host-android`**: Hosts the hidden Spotify WebView, media session / playback service, Android Auto browsing, diagnostic logs, and covers.
- **`:host-cdp`**: Runs `:api-spotify` on desktop Chrome via CDP for automated testing.
- **`:engine` / `:engine-android` / `:audio-transport-rust`**: Native/Media3 playback and Rust ARM64 CDN audio transport.
- **`:extensions` / `:extensions-cli`**: Sandboxed extension runtime and desktop test CLI.
- **`:app`**: Jetpack Compose Classic UI.

Requirements: JDK 17+ and Android SDK (`compileSdk 37`). On Windows, keep `org.gradle.configuration-cache.parallel=false` in `base/gradle.properties` (already set) or pass `--no-configuration-cache`.

```bash
cd base
./gradlew assembleDebug --no-configuration-cache
./gradlew testDebugUnitTest --no-configuration-cache
```

## Questions & Disclaimer

- **Is it safe for my account?** Potify uses Spotify's own login page and official Web Player; Spotify Connect ad muting is included. Blocking ads may violate Spotify's Terms of Use; use at your own risk.
- **No DRM circumvention**: Offline downloads come solely from user-installed extensions, never from Spotify DRM streams.
- **Privacy**: Streams and Spotify actions go to Spotify; lyrics/meanings go to the configured public lyrics sources/Genius; Live Radio searches Radio Browser. Nothing is sent to the developer.

Not affiliated with or endorsed by Spotify. Spotify is a trademark of Spotify AB.

## Credits

- [Revera](https://github.com/caruno-git/Revera) (GPL-3.0) — upstream fork base (Spotify login/connection/sync, embedded lyrics/covers, Rust audio transport, playback improvements).
- [Orpheon](https://github.com/kota-zo/Orpheon) & [Myspoti](https://github.com/kota-zo/myspoti) (GPL-3.0) — original upstream projects.
- [Spotui](https://github.com/Spotui/Spotui) / [Metrolist](https://github.com/MetrolistGroup/Metrolist) (GPL-3.0), [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0), [Reorderable](https://github.com/Calvin-LL/Reorderable) (Apache-2.0), [Beat This!](https://github.com/CPJKU/beat_this) (MIT), [BitChord](https://github.com/kushagrasinghx/BitChord) (GPL-3.0-or-later, local equalizer & lyric components), [Apple Music TV](https://github.com/JObersi10/apple-music-tv) (GPL-3.0, Android TV UI).

Full notices: [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## License

GPL-3.0. If you distribute or derive work from this code, you must credit **Myspoti** (https://github.com/kota-zo/myspoti), **Orpheon**, **Revera**, and **Potify**, preserve all copyright and license notices, and publish your complete source under GPL-3.0. See [`LICENSE`](LICENSE) and [`AGENTS.md`](AGENTS.md).
