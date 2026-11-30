# MetroSuite for Android 4.2.2 Tablets

A Metro / Windows Phone 8 / Windows 8 inspired Android 4.2.2 (API 17) tablet suite built on a separate `metro-suite` branch without modifying MetroTrain.

All three apps share:
- **Zanfardino Sans Light** typography (`ZanfardinoSans-Light.ttf`)
- **20 Windows Phone 8 / Metro accent colour schemes** + **Dark / Light** background themes
- **Cross-app theme sync** (`com.metrosuite.ACTION_THEME_CHANGED`)
- Pure **Android 4.2.2 (API 17)** compilation (`android-17/android.jar`, DEX `035`, APK Signature Scheme v1 JAR signing)

## Included Deliverables

### 1. Metro Launcher (`releases/MetroLauncher.apk`)
- **Portrait (Windows Phone 8)**:
  - Vertical scrolling 4-column Live Tile grid (`Small 1x1`, `Medium 2x2`, `Wide 4x2`)
  - Live Clock/Date/Battery tile & Live Messaging Hub tile with unread counter + preview snippet
  - Long-press tiles to resize, reorder, customize per-tile accent colour, or unpin
  - Horizontal swipe (or circular WP8 `→` arrow) to the **WP8 App List** with search, accent letter squares, and the iconic **4-column A–Z Jump Grid** overlay
- **Landscape (Windows 8 Desktop)**:
  - Windows 8 Desktop workspace with customizable geometric Metro wallpaper, solid colour, or Gallery photo
  - Desktop shortcut columns + bottom-docked **Windows 8 Taskbar** (4-pane Start button, pinned quick-launch icons, live Message Hub unread badge, Wi-Fi/Battery/Clock/Date System Tray)
  - Full-screen **Windows 8 Start Screen** overlay (horizontal scrolling tile groups + horizontal All Apps view)
  - Slide-in right-edge **Windows 8 Charms Bar** (Search, Messages, Start, Theme, Settings)
- **Built-in Message Hub (Android 4.2.2 Compatible)**:
  - Captures app notifications on API 17 using an `AccessibilityService` (`TYPE_NOTIFICATION_STATE_CHANGED`, inflating `RemoteViews` to extract titles/bodies and preserving `PendingIntent`s & Jelly Bean action buttons)
  - Native SMS conversation threads with **direct inline SMS reply** (`SmsManager`) and quick-reply launcher for third-party apps

### 2. Metro Keyboard (`releases/MetroKeyboard.apk`)
- Genuine fork of **AOSP Android 4.2.2 `LatinIME`** (`android-4.2.2_r1`) under standalone package `com.metrosuite.keyboard` (installs cleanly alongside stock LatinIME)
- Includes freshly NDK-compiled native dictionary engine (`libjni_metroime.so` for both `armeabi-v7a` and `x86`) and uncompressed `.dict` dictionaries
- Flat `0dp`-radius Windows Phone 8 / Metro keys, WP8 Dark/Light palettes, all 20 accent colours for key presses / shift lock / action key bar / key preview popup / suggestion highlights, and **Zanfardino Sans Light** keycaps

### 3. Metro Lock Screen (`releases/MetroLockScreen.apk`)
- Persistent foreground lock service (`DISABLE_KEYGUARD` + `ACTION_SCREEN_OFF` + phone-call awareness) overriding the default Android 4.2.2 slide lock screen
- **Portrait (WP8 Lock Screen)** and **Landscape (Windows 8 Lock & Sign-In Screen)**
- Custom **Lock Screen Photo** support from Gallery, built-in Metro geometric artwork, or solid accent
- Real-time **slide-up curtain gesture** with three unlock modes:
  - Slide Up only
  - **Metro PIN** (4–12 digits, flat WP8/Win8 keypad, salted SHA-256)
  - **Alphanumeric Password** (salted SHA-256, works seamlessly with Metro Keyboard)

### 4. Telegram X on Android 4.2.2 Feasibility Report
- See [`docs/TELEGRAM_X_4.2.2_FEASIBILITY.md`](docs/TELEGRAM_X_4.2.2_FEASIBILITY.md)

## Rebuilding All APKs

```bash
chmod +x build_all.sh
./build_all.sh
```
