# Feasibility Report: Metro-Themed Telegram X Client for Android 4.2.2 (API 17)

## Executive Verdict

**Feasible — YES**, with an important architectural choice between two distinct paths:

| Dimension | Path A: Fork & Metro-Theme Upstream Telegram X (`legacy` flavor) | Path B: Custom Lightweight Metro Client on TDLib (`libtdjni.so`) |
|---|---|---|
| **Android 4.2.2 (API 17) Support** | **Yes** — upstream `TGX-Android/Telegram-X` explicitly maintains `MIN_SDK_VERSION = 16` via its `legacy` flavor (`onlyLegacy`) | **Yes** — upstream `tdlib/td` (`1.8.71`) defaults `ANDROID_API_LEVEL=16` in `example/android/build-tdlib.sh` |
| **Feature Parity** | ~100% (Secret chats, voice/video calls via `tgcalls`, animated stickers/TGS, stories, channels, folders, media editor) | Core messaging first (chats, groups, channels, media, voice notes, notifications); calls & stickers require extra work |
| **Metro / WP8 + Win8 Authenticity** | **Medium–High** via theme engine + font injection (flat tiles, 20 WP8 accents, Zanfardino Sans Light); true WP8 Pivot / Win8 Split-Pane layout requires deep UI surgery | **100% Authentic** — native WP8 Portrait Pivot + Windows 8 Landscape 2-pane desktop layout + direct Metro Launcher Message Hub integration |
| **4.2.2 Tablet Performance (512 MB–1 GB RAM)** | **Heavy** — Multidex Dalvik cold start, large native footprint (TDLib + FFmpeg + libvpx + tlottie + WebRTC + LevelDB) | **Fast & Lightweight** — Single/small DEX, pure API 17 Framework Views, only `libtdjni.so` + OpenSSL |
| **Build Complexity** | **Very High** — AGP 9.5.3, Kotlin 2.4.21, JDK 25, Rust toolchain, `ndk_legacy` (NDK r23c), FFmpeg, libvpx, OpenSSL, TDLib, 8 GB Gradle heap | **Moderate** — NDK r23c + CMake cross-compile of OpenSSL + TDLib (`armeabi-v7a`) + clean Android 4.2.2 Java UI |
| **Effort Estimate** | **1–2 weeks** (color/font Metro skin + GMS stripping) to **6+ weeks** (full WP8/Win8 layout overhaul) | **3–5 weeks** for a complete daily-driver Metro messaging client |

---

## 1. Upstream Technical Audit (Verified Against Current Repositories)

Direct inspection of `TGX-Android/Telegram-X` and `tdlib/td` confirms why Android 4.2.2 remains viable today—and where the real bottlenecks live.

### 1.1 Telegram X (`TGX-Android/Telegram-X`)
From `buildSrc/src/main/kotlin/Config.kt` and `gradle/libs.versions.toml`:
- **Minimum SDK**: `Config.MIN_SDK_VERSION = 16` (Android 4.1 Jelly Bean; `MIN_SDK_VERSION_HUAWEI = 17`). Android 4.2.2 (API 17) is natively covered.
- **Dedicated `# legacy` Dependency Tier**: Telegram X pins legacy AndroidX/OkHttp/Play Services versions specifically to preserve API 16–18 compatibility:
  - `okhttp-legacy = "4.12.1"` (OkHttp 5.x requires API 21+)
  - `androidx-core-legacy = "1.12.0"` (1.13.0+ requires API 19+)
  - `androidx-activity-legacy = "1.8.2"` (1.9.0+ requires API 19+)
  - `androidx-media-legacy = "1.2.1"` (1.3.0+ requires API 19+)
  - `androidx-recyclerview-legacy = "1.3.2"` and `androidx-constraintlayout-legacy = "2.1.4"`
  - `androidx-multidex = "2.0.1"` (mandatory for Dalvik's 65,536 method limit on Android 4.2.2)
  - `firebase-messaging-legacy = "22.0.0"` (23.0.0+ requires API 19+)
- **Heavy Native & Toolchain Stack**:
  - Uses `JAVA_VERSION = JavaVersion.VERSION_25`, AGP `9.5.3`, Kotlin `2.4.21`, and `org.gradle.jvmargs=-Xmx8G`.
  - Requires **two** NDK tracks (`legacyNdkVersion` for API 16–20, typically NDK r23c `23.2.8568313`, and `primaryNdkVersion` for newer ABIs) plus a **Rust toolchain** (`version.rust`) for `tlottie`.
  - Compiles native libraries: `TDLib` (MTProto 2.0 + bundled OpenSSL), `FFmpeg` (`avcodec`, `avformat`, `avfilter`, `avutil`, `swscale`, `swresample`), `libvpx`, `tlottie`, `LevelDB`, and `tgcalls` / WebRTC.

### 1.2 TDLib (`tdlib/td` v1.8.71)
From `CMakeLists.txt` and `example/android/build-tdlib.sh`:
- **Android API 16+ Native Support**: `ANDROID_API_LEVEL=${6:-16}` using `ANDROID_NDK_VERSION=${2:-23.2.8568313}` and `ANDROID_STL=c++_static`.
- **Self-Contained TLS & Cryptography**: TDLib statically links its own modern **OpenSSL** (1.1.1 / 3.x) inside `libtdjni.so`. This completely sidesteps Android 4.2.2's broken/outdated system OpenSSL (TLS 1.0/1.1) and expired root certificates (`ISRG Root X1` / Let's Encrypt) when talking to Telegram's MTProto 2.0 servers!
- **Java JNI Bindings**: Generates `org.drinkless.tdlib.Client` and `org.drinkless.tdlib.TdApi` directly, compatible with pure Java on Android 4.2.2 (only needing `androidx.annotation` or stripped annotations).

---

## 2. Key Technical Challenges on Android 4.2.2 Tablets

1. **TLS / HTTPS Outside MTProto (Link Previews, WebViews, Updates)**
   - TDLib's MTProto connections work reliably on 4.2.2 because OpenSSL is bundled natively.
   - However, Android 4.2.2's stock `WebView` and `SSLSocketFactory` lack TLS 1.2 enabled by default and lack modern Let's Encrypt root CAs. Any in-app browser / Instant View / OAuth / reCAPTCHA flow must either route through TDLib's internal HTTP/InstantView APIs or bundle Conscrypt / OkHttp 4.12 with a custom `TrustManager`.

2. **Google Play Services / FCM Push Notifications**
   - Many Android 4.2.2 tablets either have outdated Google Play Services (which no longer register with modern FCM) or no GMS at all.
   - **Solution**: Run a persistent foreground TDLib background socket service (similar to Telegram FOSS / UnifiedPush / direct MTProto keep-alive with `AlarmManager` wakeups) so messages arrive reliably on 4.2.2 without Firebase Cloud Messaging, AND broadcast new message summaries directly to **Metro Launcher's Message Hub**!

3. **Dalvik Memory & Multidex Constraints (API 17)**
   - Android 4.2.2 runs Dalvik (not ART) with strict per-app heap limits (often 48 MB–128 MB on 2013 tablets) and LinearAlloc limits during secondary DEX loading.
   - Full Telegram X (`armeabi-v7a` only) requires ProGuard/R8 shrinking (`minifyEnabled true`) and ABI splitting (`armeabi-v7a` single-ABI APK) to keep DEX count and install size reasonable.

4. **Authentication Requirements (Telegram API ID / Hash + SMS/reCAPTCHA)**
   - Compiling any Telegram client requires registering an `api_id` and `api_hash` at `https://my.telegram.org`.
   - Telegram increasingly requires **Firebase/Play Integrity or reCAPTCHA** for *new* SMS login codes on unofficial builds; existing Telegram accounts can log in reliably via **in-app Telegram login code** (sent to another logged-in Telegram session) or **QR Code login** (`TdApi.RequestQrCodeAuthentication`), which works smoothly on Android 4.2.2!

5. **Metro / WP8 + Windows 8 Visual Transformation**
   - **Under Path A (Telegram X fork)**:
     - *Phase 1 (Low risk, fast)*: Inject `ZanfardinoSans-Light.ttf` into Telegram X's `Fonts.java`, flatten corner radii (`0dp` message bubbles, flat square avatars, sharp-edged FAB/action bar), wire Telegram X's `ThemeManager` to expose the exact **20 WP8 accent colours + Dark/Light** themes from `MetroTheme`, and subscribe to `com.metrosuite.ACTION_THEME_CHANGED`.
     - *Phase 2 (High effort)*: Telegram X's navigation architecture (`ViewController` / `NavigationController` / `DrawerController`) is custom-drawn and tightly coupled to Material-era gestures. Rebuilding it into a true WP8 Pivot (portrait) + Windows 8 two-pane tablet split view (landscape) touches dozens of core controllers.
   - **Under Path B (Custom TDLib Metro Client)**:
     - Built from day one with **Portrait = WP8 Pivot** (`chats` | `groups` | `channels` | `contacts`) and **Landscape = Windows 8 Master-Detail Split View** (left chat list + right conversation pane + bottom Metro app bar).
     - Shares `MetroTheme` and `MetroFonts` (`ZanfardinoSans-Light.ttf`) directly with `MetroLauncher`, `MetroKeyboard`, and `MetroLockScreen`.
     - Exposes a direct `BroadcastReceiver` / `ContentProvider` hook so **Metro Launcher's Message Hub** can even **send inline Telegram replies directly** without opening the full app!

---

## 3. Recommended Strategy

### Best Practical Recommendation: **Two-Stage Approach (or Path B First)**

1. **If you want 100% Telegram features (calls, secret chats, stickers, channels, media) quickly**:
   - Fork `TGX-Android/Telegram-X`, build the **`onlyLegacy` (`armeabi-v7a`)** flavor with NDK `23.2.8568313` + Rust + JDK 25, strip Play Services / Firebase dependencies in favor of a foreground TDLib keep-alive service, inject **Zanfardino Sans Light** into `Fonts.java`, flatten bubble/card radii to `0dp`, and add the **20 WP8 Metro colour schemes** + `ACTION_THEME_CHANGED` sync receiver.
2. **If you want the cleanest, fastest, most authentic Windows Phone 8 / Windows 8 experience on an Android 4.2.2 tablet (Recommended for MetroSuite)**:
   - Build **`MetroGram`**, a purpose-built lightweight **TDLib (`libtdjni.so`)** client targeting `minSdkVersion 17` (`armeabi-v7a` + `x86`) with zero AndroidX/GMS bloat:
     - Portrait: Authentic WP8 Messaging/People Hub pivot in Zanfardino Sans Light.
     - Landscape: Windows 8 two-pane split-view messaging app.
     - Login via Telegram Code + QR Code login (bypassing Play Integrity SMS restrictions).
     - Direct inline-reply integration with `MetroLauncher`'s Message Hub!

---

## 4. Concrete Next-Step Build Checklist (If Proceeding Later)

- [ ] Obtain personal Telegram `api_id` and `api_hash` from `my.telegram.org`.
- [ ] Install NDK `23.2.8568313` (last NDK supporting `android-16`/`android-17`) and CMake `3.22.1`.
- [ ] Cross-compile OpenSSL + `tdlib/td` (`v1.8.71`) for `armeabi-v7a` (and optionally `x86`) with `-DANDROID_PLATFORM=android-17 -DANDROID_STL=c++_static`.
- [ ] Verify APK v1 JAR signature (`--min-sdk-version 17 --v1-signing-enabled true`) and DEX `035` compatibility on target Android 4.2.2 hardware.
