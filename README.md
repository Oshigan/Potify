

<p align="center">
  <img src="docs/brand/app-icons_versions/app_logo_github.png" width="124" height="124" alt="Potify logo" />
</p>

<h1 align="center">Potify</h1>

<p align="center">
  <strong>A modern, Classic-UI Spotify music client for Android, Android TV, and Wear OS.</strong>
</p>

<p align="center">
  <a href="https://github.com/amorish/Potify/releases/latest"><img src="https://raw.githubusercontent.com/rubenpgrady/get-it-on-github/refs/heads/main/get-it-on-github.png" height="54" alt="Get it on GitHub" /></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2Famorish%2FPotify"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/refs/heads/main/assets/graphics/badge_obtainium.png" height="54" alt="Get it on Obtainium" /></a>
  <a href="https://buymeacoffee.com/amorish"><img src="docs/brand/bmc-button.png" height="54" alt="Buy Me a Coffee" /></a>
</p>

<p align="center">
  <a href="https://github.com/amorish/Potify/releases"><img src="https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Famorish%2FPotify%2Fbadges%2Fdownloads.json&style=flat-square" alt="Total Downloads" /></a>
  <a href="https://github.com/amorish/Potify/releases/latest"><img src="https://img.shields.io/github/v/release/amorish/Potify?style=flat-square&color=1ED760&label=Release" alt="Latest Release" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/amorish/Potify?style=flat-square" alt="License: GPL-3.0" /></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
</p>

<p align="center">
  <img src="docs/brand/banner_github_potify.png" width="100%" alt="Potify Banner" />
  <img src="docs/brand/banner_2.jpg" width="100%" alt="Potify Banner 2" />
  <img src="docs/brand/banner_3.jpg" width="100%" alt="Potify Banner 3" />
</p>


---

## Features

- **Familiar Spotify Interface** — Home shelves, Recents, Search categories, customizable Library views (list, grid, compact) with replaying animated folder covers and a **Pins** shelf, playlists, **Room** (Listen Together), and Connect playback.
- **Clips (Beta)** — Full-screen vertical discovery feed cycling **Canvas**, **Video**, boxless **Lyrics**, **Apple animated covers**, and **Cover**, with best-part previews, daily rotating taste mixes (**For your taste**, **You may know**, **Trending**, **Deep cuts**, **Explore**), duplicate/variant filtering, Like/Play/Share/More actions, optional tab & visual-priority settings, and listening time counted toward **On this phone** minutes without cluttering Recents.
- **Podcasts & Free Audiobooks** — Dedicated show, episode, and audiobook pages, a podcast player with short-paragraph read-along captions, playback speed, and sleep timer, plus a **Free / Free + Paid** audiobook setting (powered by LibriVox).
- **Live Radio** — Browse and search radio-browser.info with region (including India) and genre filters, swipe-down search, reorderable favorites, HTTP stream support, and stream quality inspection.
- **Cached Songs & Offline Downloads** — Automatic **Cached** folder with dynamic/Auto limit and oldest-first eviction, fast Cache-to-Downloads promotion with partial HTTP Range resume, greyed non-tappable unplayable rows in offline **Liked Songs**, smooth progress badges, bottom-up menus, sorting, and swipe-down search.
- **Lyrics, Animated Covers & Share Cards** — Word-synced lyrics with **Spotify** and **Apple Music** animations, inline **Genius** toggle, smooth backing-vocal timing, background-derived shading, **Apple animated covers** on album and player pages, dynamic quote cards, and shareable **Song** and **Listening Stats** story cards.
- **Listening Stats & History Import** — **On Spotify** rankings with Top 5 previews alongside **On this phone** online/offline tracking with animated bar charts and Spotify JSON history import.
- **Audio Controls & Customization** — Curve **Equalizer**, **AutoMix** and Crossfade, long-press pinned `2×3` menu actions, fill-style navbar tap animations, unified `#1F1F1F` sheets/menus, themes, image/video wallpapers, and searchable **Settings** with jump-to highlight.
- **Smart Data Saver & Offline Screen** — Automatic mobile **Data Saver** that blocks streaming, Canvas, music videos, animated album covers, lossless downloads, and uncached covers on metered data, plus a redesigned offline/error screen featuring a smooth flickering **Potify** wave-signal logo with **Try again** and **Go to Your Downloads**.
- **Two-Way Liked Music Sync** — Sync newly liked and removed tracks cleanly between Spotify and YouTube Music, including in the background, with YouTube Music account profile display and an unmatched-tracks viewer.
- **Extensible & Self-Updating** — Install extensions for audio sources, downloads, and lyrics with auto-update control, inline translation, bundled audio defaults (**Lossless FLAC**, **Melzo**, **Qobuz**), formatted GitHub-style Markdown update notes, automatic **same-version hotfix detection**, and **No account** mode for local files.
- **Custom Icons & Adaptive Widget** — Switch launcher icons (including **Christmas**, **Spoty**, **OG**, and more) in Appearance settings and resize the Now Playing home-screen widget across 4 layouts.
- **Every Form Factor** — Built for phones, tablets, Android Auto, Android TV, and Wear OS.

## Star History

<a href="https://star-history.com/#amorish/Potify&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=amorish/Potify&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=amorish/Potify&type=Date" />
    <img alt="Star History Chart" src="https://api.star-history.com/svg?repos=amorish/Potify&type=Date" />
  </picture>
</a>

## Download & Setup

1. Grab the latest APK matching your device (`arm64`, `arm32`, `universal`, or `TV`) from [GitHub Releases](https://github.com/amorish/Potify/releases/latest), or track this repository in **Obtainium**.
2. Install on **Android 10+** and sign in with your Spotify account (or choose **No account** for offline/extension playback).
3. In-app updates can also be checked anytime inside **Settings -> About**.

## Building

Requires **JDK 17+** and **Android SDK**. The Android project lives in `base/`:

```bash
cd base
./gradlew assembleDebug --no-configuration-cache
./gradlew testDebugUnitTest --no-configuration-cache
```

## Disclaimer & Credits

- Not affiliated with or endorsed by Spotify or YouTube. Blocking ads may violate service Terms of Use; use at your own risk.
- Offline downloads are powered strictly by user-installed extensions, not Spotify DRM streams.
- Based on [Revera](https://github.com/caruno-git/Revera), [Orpheon](https://github.com/kota-zo/Orpheon), and [Myspoti](https://github.com/kota-zo/myspoti) (GPL-3.0). See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) and [`LICENSE`](LICENSE).
