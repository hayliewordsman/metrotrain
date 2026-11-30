# MetroSuite for Android 4.2.2 Tablets

A complete Metro / Windows Phone 8 / Windows 8 inspired Android 4.2.2 (API 17) tablet app suite built on the `metro-suite` branch without touching MetroTrain.

All 8 apps share:
- **Zanfardino Sans Light** typography (`ZanfardinoSans-Light.ttf`)
- **20 Windows Phone 8 / Metro accent colour schemes** + **Dark / Light** background themes
- **Cross-app theme sync** (`com.metrosuite.ACTION_THEME_CHANGED`)
- Pure **Android 4.2.2 (API 17)** compilation (`android-17/android.jar`, Dalvik DEX `035`, APK Signature Scheme v1 JAR signing)

## Included APKs (`releases/`)

1. **`MetroLauncher.apk`** — Portrait Windows Phone 8 Start Screen & App List + Landscape Windows 8 Desktop (Taskbar, Start Screen overlay, Charms Bar) + Android 4.2.2 Message Hub (`AccessibilityService` notifications + inline SMS reply)
2. **`MetroKeyboard.apk`** / **`MetroKeyboard-en.apk`** (2.5 MB slim) — Forked AOSP Android 4.2.2 `LatinIME` with NDK-compiled `libjni_metroime.so` (`armeabi-v7a` + `x86`) and flat WP8/Metro theming
3. **`MetroLockScreen.apk`** — Portrait WP8 & Landscape Windows 8 Lock Screen override with custom photo, slide-up curtain, Metro PIN, and Alphanumeric Password
4. **`MetroCalculator.apk`** — Forked AOSP 4.2.2 Calculator (`arity-2.1.2.jar`) with WP8 Standard Portrait & Windows 8 Scientific Landscape layouts + calculation history & memory
5. **`MetroMedia.apk`** (3.6 MB) — Metro Music & Video + **Canada & USA FAST IPTV** (featuring **CityNews 24/7** Toronto/Vancouver/Calgary/Edmonton, CBC News Network, CPAC, Weather Network, ABC News Live, CBS News 24/7, Bloomberg, AccuWeather, live `iptv-org` M3U refresh & custom URLs) + **bundled native FFmpeg 4.4.5 (`libmetroffmpeg.so`, `armeabi-v7a` + `x86`)** for **MKV H.265 (HEVC) & H.264** playback, codec probing, and lossless `.mkv` remuxing
6. **`MetroPhotos.apk`** — Metro Gallery / Photos Hub (WP8 Pivot & Windows 8 horizontal album tiles, EXIF rotation, async `LruCache` thumbnails, pinch-to-zoom viewer, wallpaper, share, delete)
7. **`MetroContacts.apk`** — Metro People / Contacts Hub (`ContactsContract` CRUD, WP8 A–Z Jump Grid, Landscape two-pane Contact Card, 1-tap Call/SMS/Email/Star)
8. **`MetroFiles.apk`** — Metro File Explorer (WP8 Files Portrait + Windows 8 Explorer Landscape with Quick Access sidebar, Copy/Cut/Paste, Rename, New Folder, ZIP/Unzip, Share, Properties)

## Reports
- [`docs/TELEGRAM_X_4.2.2_FEASIBILITY.md`](docs/TELEGRAM_X_4.2.2_FEASIBILITY.md) — Technical feasibility report for a Metro-themed Telegram X client on Android 4.2.2.
