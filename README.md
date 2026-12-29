# SPW Emby

**English** | [繁體中文](README.zh-TW.md) | [简体中文](README.zh-CN.md)

Integrate your **Emby** music server directly into **Salt Player for Windows (SPW)** as a native music library source. Sync tracks, albums, artists (including Emby artist portraits), playlists, and smart playlists straight into SPW's native views—complete with lossless playback (WASAPI / ASIO / Direct), full-resolution artwork, lyrics plugin collaboration, and two-way sync.

Built with reference to [Mystery00/spw-navidrome-plugin](https://github.com/Mystery00/spw-navidrome-plugin) and [FUFUTPR/spw-netease-plugin](https://github.com/FUFUTPR/spw-netease-plugin). See [Third-Party Notices](THIRD_PARTY.md) for details.

## Features

- **Native SPW Library Integration**
  - Sync all or selected Emby music libraries—tracks (with audio quality metadata, genre, year, disc/track numbers), albums, artists (with Emby artist portraits), and audio playlists—directly into SPW's native database so you can browse Emby just like local music.
  - Strict local isolation via virtual URIs (`https://spw-emby.local/...`): local audio files, local playlists, and manually edited artist avatars are never modified. Includes one-click imported library cleanup and automatic cleanup on uninstall.
  - Native Coil3 artwork bridge with persistent disk caching displays album artwork and artist portraits across SPW's native Songs, Albums, Artists, Playlists, and Now Playing views (supporting Emby image inheritance and track-cover fallback).
- **Favorites, Recently Added & Two-Way Sync**
  - Sync Emby favorite tracks as a native **Emby Favorites** playlist; adding or removing tracks syncs Emby favorites both ways.
  - Optional **Emby Recently Added** read-only smart playlist (latest 50 tracks by date added).
  - Two-way sync writes playlist additions/removals and favorite toggles back to Emby, plus supports manual or automatic pushing of new SPW playlists containing Emby tracks.
- **Lossless Direct Playback & Session Reporting**
  - Streams on demand through a local `127.0.0.1` loopback proxy (`static=true`, HTTP `Range`, 512 MiB audio cache + 256 MiB artwork cache with live disk usage visibility) and reports playback state (`Sessions/Playing`, `Progress`, `Stopped`) to Emby.
- **Lyrics & Lyrics Plugin Collaboration**
  - Supports both external `.lrc` files and embedded lyrics on Emby 4.8–4.10+ via SPW's official `PlaybackExtensionPoint.onAfterLoadLyrics`.
  - Returns `null` when Emby has no lyrics, and includes a dedicated toggle to disable Emby lyrics completely when you prefer SPW or third-party lyrics/beautification plugins.
- **Instant Tri-Lingual UI & Flexible Sync Controls**
  - Automatically follows SPW's language setting with zero-restart instant switching across **English**, **繁體中文 (台灣)**, and **简体中文**.
  - Sync Console with startup auto-sync, optional scheduled background incremental sync (Off / 30 min / 60 min), cache usage & cleanup, and a **Quick Browse** mode for on-the-fly search and listening.
- **Encrypted Credential Storage**
  - Stores only a Windows DPAPI-encrypted Emby session token (`AccessToken`) for the current Windows user—plaintext passwords are never saved.

## Compatibility

- **Salt Player for Windows**: `1.20.0` / `1.21.0` (verified on SPW 1.20.0 and 1.21.0)
- **Emby Server**: `4.8` / `4.9` / `4.10+` (supports HTTPS, reverse-proxy subpaths such as `/emby`, and opt-in LAN HTTP)

## Installation & Usage

1. Obtain the plugin from [Steam Workshop](https://steamcommunity.com/sharedfiles/filedetails/?id=3858933112) or download the latest `.spmod` package from [GitHub Releases](https://github.com/Ryanrrt/spw-emby-plugin/releases).
2. In SPW, open **Settings → Workshop → Mod Manager**, import/enable **SPW Emby**, grant the **"Modify app behavior and UI" (`class-transform`)** permission, and restart SPW.
3. Open **Emby** from the left sidebar, enter your Emby server URL, username, and password, and click **Connect & Save**.
4. Click **Sync to SPW Library** (or let startup auto-sync run), then browse and play directly in SPW's native **Songs**, **Albums**, **Artists**, and **Playlists** views.

## Build from Source

```powershell
# Full build against a local SPW installation (runs all tests, real host ABI, Coil3/Room bridge & DPAPI checks, and packages .spmod)
.\build.ps1

# Run pure-Java core, i18n, sync engine, and protocol regression tests only
.\build.ps1 -TestOnly

# Standalone build without a local SPW installation
.\build.ps1 -Standalone
```

## License

Released under the [MIT License](LICENSE). This is an unofficial third-party plugin and is not affiliated with Salt Player or Emby.
