# MetroSuite for Android 4.2.2 Tablets

A complete Metro / Windows Phone 8 / Windows 8 inspired Android 4.2.2 (API 17) tablet app suite built on the `metro-suite` branch without touching MetroTrain.

All 13 apps share:
- **Zanfardino Sans Light** typography (`ZanfardinoSans-Light.ttf`)
- **20 Windows Phone 8 / Metro accent colour schemes** + **Dark / Light** background themes
- **Cross-app theme sync** (`com.metrosuite.ACTION_THEME_CHANGED`)
- Pure **Android 4.2.2 (API 17)** compilation (`android-17/android.jar`, Dalvik DEX `035`, APK Signature Scheme v1 JAR signing)
- Crisp Canvas-drawn Metro icons (`MetroGlyphView`) — zero missing Unicode squares on Android 4.2.2
- Explicit **TLSv1.2** HTTPS socket support (`MetroHttp`) for modern APIs on Android 4.2.2

## Included APKs (`releases/`)

1. **`MetroLauncher.apk`** — Portrait Windows Phone 8 Start Screen & App List + Landscape Windows 8 Desktop (customizable Taskbar with pin/unpin/reorder, Start Screen overlay, Canvas-drawn Charms Bar & Desktop shortcuts, instant All Apps refresh on new installs, optional Xposed/XHalo floating-window launch flag) + Android 4.2.2 Message Hub (Toast-filtered notifications + inline SMS & **direct inline MetroGram Telegram replies**)
2. **`MetroKeyboard.apk`** / **`MetroKeyboard-en.apk`** (~2.5 MB slim) — Forked AOSP Android 4.2.2 `LatinIME` with NDK-compiled `libjni_metroime.so` (`armeabi-v7a` + `x86`), fixed `com.metrosuite.keyboard` resource package crash, and flat WP8/Metro theming
3. **`MetroLockScreen.apk`** — Portrait WP8 & Landscape Windows 8 Lock Screen override with **Now Playing metadata (Song/Artist/Album) & Pause/Rewind/Fast-Forward controls above the clock** that work with **any** music app (registers as the system remote-control display like the stock 4.x keyguard; media keys go to whichever app owns the media buttons) and clear automatically when the player stops or is force-closed, **Fullscreen Album Art toggle**, custom wallpaper, slide-up curtain, Metro PIN, and Alphanumeric Password
4. **`MetroCalculator.apk`** — Forked AOSP 4.2.2 Calculator (`arity-2.1.2.jar`) with WP8 Standard Portrait & Windows 8 Scientific Landscape layouts + calculation history & memory
5. **`MetroMedia.apk`** (~3.6 MB) — Metro Music & Video (**music first**: WP8 collection pivot `artists | albums | songs | playlists | genres` with album art, drill-down, create / rename / delete playlists, add to playlist, play next / add to now playing, full-screen **Now Playing** screen with shuffle / repeat / seek / up-next queue, background `MusicService` with notification controls, audio focus, headset-unplug pause, and a `RemoteControlClient` for lock screens, Bluetooth and headset buttons) + **Canada & USA FAST IPTV** (featuring **CityNews 24/7** Toronto/Vancouver/Calgary/Edmonton, CBC News Network, CPAC, Weather Network, ABC News Live, CBS News 24/7, Bloomberg, AccuWeather, live `iptv-org` M3U refresh & custom URLs) + **bundled native FFmpeg 4.4.5 (`libmetroffmpeg.so`, `armeabi-v7a` + `x86`)** for **MKV H.265 (HEVC) & H.264** playback + Lock Screen Now Playing broadcast & control integration
6. **`MetroPhotos.apk`** — Metro Gallery / Photos Hub (WP8 Pivot & Windows 8 horizontal album tiles, EXIF rotation, async `LruCache` thumbnails, pinch-to-zoom viewer, wallpaper, share, delete)
7. **`MetroContacts.apk`** — Metro People / Contacts Hub (**me card** via `ContactsContract.Profile`, add / **edit** / star / delete contacts, WP8 A–Z Jump Grid, Landscape two-pane Contact Card, 1-tap Call/SMS/Email/Star)
8. **`MetroFiles.apk`** — ES File Explorer-style Metro file manager: home screen with storage usage bars, library categories (images / music / videos / documents / apps / archives / downloads / recent), multiple window tabs with breadcrumbs, list or grid view with thumbnails (photos, video frames, APK icons, album art), multi-select copy / cut / paste / share / zip / rename / properties with progress, **recycle bin**, recursive search, bookmarks, show hidden files, built-in **Note Editor**, **App Manager** (APK backup / restore / uninstall), Wi-Fi **remote access FTP server** for PCs, and a file picker for other apps; Windows 8 Explorer navigation pane in landscape
9. **`MetroClock.apk`** — Metro Clock & Alarms (Alarms with lock-screen wake ring + snooze/dismiss + boot restore, World Clock, Countdown Timer, Stopwatch with Laps)
10. **`MetroNotes.apk`** — Metro Notes (WP8 Portrait list/editor + Windows 8 Landscape two-pane live editor, interactive checklists, pin to top, 20-colour note tags, search, `.txt` export, share)
11. **`MetroMaps.apk`** — Open-source Metro Maps (OpenStreetMap & Carto Dark/Light tiles matching Metro theme, **offline regional downloads** + download current view, Offline-Only mode, Nominatim search, **OSRM turn-by-turn navigation** with spoken TTS guidance)
12. **`MetroAI.apk`** — Metro AI Harness with top Metro pivot tabs (`chat` | `code` | `limits`), supporting **ChatGPT Plus**, **Claude Pro**, and **Gemini** subscription harness/OAuth tokens & API keys over TLS 1.2, **5-hour rolling & 7-day weekly usage limit tracking** per service, text/image/video generation, gallery image upload for editing, save generated images to gallery, **GitHub repository & file selector** in the `code` tab, and **direct app/APK download buttons** from model replies
13. **`MetroGram.apk`** (`armeabi-v7a`, ~8.2 MB) / **`MetroGram-x86.apk`** (`x86`, ~8.7 MB) — Lightweight Path B Metro Telegram client powered by **TDLib 1.8.71 (`libtdjson.so` + statically linked OpenSSL + UTF-8-safe `libmetrotd.so` JNI bridge)**, zero Google Play Services, WP8 Portrait Pivot (`chats` | `groups` | `channels` | `contacts`) + Windows 8 Landscape two-pane split view, **scannable QR Code login** & phone/2FA login, photo send/save, background keep-alive, and **direct inline replies inside Metro Launcher's Message Hub**

## Changelog

### 1.2.0
- **Launcher:** app icons no longer draw outside their tiles in All Apps / taskbar (each view now gets its own icon drawable rendered from a per-app bitmap at the launcher's high-res icon density).
- **Files 2.0:** rebuilt as an ES File Explorer-style manager (see above). Cloning a FOSS app was considered: Amaze File Manager is the closest match, but its last Android 4.x-compatible release (v3.8.4) is Kotlin/AndroidX/Gradle and GPL-3, so the features were built natively into Metro Files instead.

### 1.1.0
- **Keyboard:** removed the grey bars beside the suggestion strip on tablets (AOSP's sw600dp/sw768dp padding views now use the Metro strip colour).
- **Music & Videos:** music is the first tab; new artists / albums / songs / playlists / genres collection, playlist management, Now Playing screen, and background playback service.
- **Calculator:** the backspace key (U+232B, missing from every Android 4.2.2 font) is now drawn on a canvas.
- **Photos:** the library loads off the UI thread (it used to block for seconds on every launch/resume with large libraries); thumbnails decode newest-request-first; the viewer no longer passes huge path lists through the binder, opens `content://` images, and no longer crashes on undecodable files.
- **People:** added the **me** card (set up / view / edit your profile) and contact editing; avatars load asynchronously.
- **Lock screen:** media controls work with third-party players and disappear when the player stops or is force-closed; the override service restarts by itself after an app update.
- **Suite-wide:** apps no longer pop the keyboard open on launch; remaining symbols that depend on the CJK fallback font (arrows, stars) are drawn or replaced with text.
- `build_all.sh` accepts app names to build a subset, e.g. `./build_all.sh MetroMedia MetroPhotos`.

## Reports
- [`docs/TELEGRAM_X_4.2.2_FEASIBILITY.md`](docs/TELEGRAM_X_4.2.2_FEASIBILITY.md) — Technical feasibility report for a Metro-themed Telegram X client on Android 4.2.2.
