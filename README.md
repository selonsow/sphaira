<div align="center">
  <img src="docs/images/logo.png" alt="Sphaira Browser Logo" width="112" />
  <h1>Sphaira Browser</h1>
  <p><strong>Ultra-lightweight, Safari-inspired, ad-free &amp; censorship-resistant Android browser with Visual Tab Groups and native Filger Media Grabber.</strong></p>

  <p>
    <a href="https://github.com/selonsow/sphaira/releases/tag/v2.0.0"><img src="https://img.shields.io/badge/Version-v2.0.0-007AFF?style=flat-square" alt="Version 2.0.0" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026--35)-34C759?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/APK%20Size-2.9%20MB-1C1C1E?style=flat-square" alt="Release APK Size 2.9 MB" />
    <img src="https://img.shields.io/badge/Languages-6%20Locales-5856D6?style=flat-square" alt="6 Languages" />
    <img src="https://img.shields.io/badge/AdBlock-Shield%20Engine%20v2-30D158?style=flat-square" alt="Shield Engine v2" />
    <img src="https://img.shields.io/badge/Filger-API%20v1%20Native-0A84FF?style=flat-square" alt="Filger Native" />
  </p>

  <p>
    <a href="https://github.com/selonsow/sphaira/releases/latest"><strong>Download Latest APK (v2.0.0)</strong></a>
    ·
    <a href="#screenshots">Screenshots</a>
    ·
    <a href="#key-features">Features</a>
    ·
    <a href="#gestures--navigation">Gestures</a>
    ·
    <a href="#architecture">Architecture</a>
    ·
    <a href="#build-from-source">Build from Source</a>
  </p>
</div>

---

## Overview

**Sphaira v2.0** pairs the **fluid, one-handed ergonomics of iPhone Safari** with **Brave + uBlock Origin grade ad & tracker blocking**, **Visual Tab Groups**, built-in **DNS-over-HTTPS (DoH) & HTTP/SOCKS5 proxy tunneling**, **True Desktop Mode**, **6-language localization**, and a **100% native [Filger](https://github.com/furansugg/filger) Media Grabber** — all inside a **2.9 MB** R8-minified APK with zero telemetry, zero Play Services, and zero bloat.

---

## Screenshots

### Core Experience (Start Page · Active Web + Circular Tab Group Strip · Safari Action Sheet)
![Core UI](docs/images/preview_core.png)

### Visual Tab Groups & Media Grabber (2×2 Folder Overview · Floating Group Modal · Filger Grabber)
![Tab Groups & Filger](docs/images/preview_filger.png)

### Themes, Freedom & Privacy (Alabaster Light · iOS Settings & 6 Languages · Solid Private Lock)
![Themes & Settings](docs/images/preview_themes.png)

---

## Key Features

### Safari-Inspired Fluid UI & Zero-Clutter Ergonomics
- **Authentic iPhone Safari Bottom Dock** — Full-width floating address bar (`🛡️ · 🔒 domain · ↻`) stacked cleanly above the 5-icon Safari toolbar (`‹ · › · ↑ · 📖 · ⧉`), with the WebView positioned strictly above the dock so sticky site bottom bars (YouTube, social apps, e-commerce) are never covered.
- **Real Site Icons on Home Favorites** — Crisp built-in brand vector icons for default Favorites paired with a privacy-respecting local `FaviconManager` that fetches & caches `apple-touch-icon` / favicons directly from visited and added origins (zero third-party proxy leakage, zero monogram text boxes).
- **100% Custom iOS Alerts & Bottom Action Sheets** — Replaces every stock Android `AlertDialog` and picker with smooth animated, borderless iOS-style alerts, bottom action sheets, and iOS Green switches with zero LED dot clutter.
- **Instant Theme Switching (Zero Tab Loss)** — Switch seamlessly between **OLED Dark**, **Alabaster Light**, and **System Default** without restarting the app or losing open tabs, Tab Groups, or scroll positions.

### Visual Tab Groups & Live Webpage Previews
- **2-Column Full-Screen Tab Overview** — Displays full-bleed live webpage thumbnails (`RGB_565`) with floating `×` close buttons, real favicons + titles below each card, and smooth **swipe left/right to close**.
- **2×2 Tab Group Folder Cards** — Grouped tabs appear directly in the main Tab Overview grid as rounded 2×2 preview folder cards (up to 4 live mini thumbnails + `+N` overflow badge), alongside regular single tabs.
- **Floating Tab Group Grid Modal** — Tap any 2×2 folder card or the **`^`** chevron on the bottom group strip to open a floating modal showing all tabs in that group, with inline **Rename**, **`+` Add Tab**, **Swipe-to-Close**, **Ungroup**, and **Close Group**.
- **Integrated Circular-Favicon Strip** — While browsing inside a Tab Group, a sleek strip sits neatly inside the Safari dock (`^` · circular site favicons with iOS Blue active ring & corner `×` badge · `+`) and auto-hides smoothly with the dock on scroll.
- **Smart Child-Tab Back Navigation** — Pressing the Android system **Back** gesture/button on a tab opened from a link (`target="_blank"`, `Open in New Tab`, or external intent) automatically closes that child tab and returns directly to the parent tab.

### Brave + uBlock Origin Grade Shields (Engine v2)
- **Lock-Free Reversed-Label `DomainTrie` + Token-Indexed Wildcard Engine** — O(k) domain matching and linear-time wildcard `*` / separator `^` filtering across 150,000+ rules with sub-millisecond latency.
- **Dual-Layer Request Blocking** — Native `shouldInterceptRequest` (HTTP `403` 0-byte blocking + selective Google IMA3 video ad stub) paired with a synchronous `document_start` `fetch` (`mode: "no-cors"`), `XHR`, and `sendBeacon` abort guard (`ERR_BLOCKED_BY_CLIENT` parity).
- **Pre-Enabled & Auto-Syncing Filter Lists** — Offline core pack (650+ rules & 160+ cosmetic rules) plus automatic background updates for **AdGuard Mobile**, **AdGuard Tracking Protection**, **EasyList**, **EasyPrivacy**, **uBlock Origin Filters**, **ABPindo (Indonesia)**, **Peter Lowe's List**, and **OISD Small**, plus custom URL subscriptions.
- **Anti-Adblock, Popunder & YouTube Mobile Scriptlets** — Neutralizes `blockAdBlock`/`fuckAdBlock`, blocks click-hijack popunders & transparent overlays, strips YouTube Mobile (`m.youtube.com`) `adPlacements`/`playerAds`, and collapses ad slots via early cosmetic CSS (`:has()` supported).
- **Per-Site Controls & Standard / Aggressive Modes** — Toggle Shields, ads, popups, HTTPS-Only, JavaScript, or switch between **Standard** and **Aggressive** heuristics per site.

### Hardened Privacy & Solid Private Lock
- **Isolated Private Multi-Profile** — Uses AndroidX WebKit `ProfileStore` isolation and wipes cookies/storage/cache automatically when the last Private tab closes.
- **100% Solid Opaque Biometric / PIN Lock** — Auto-locks open Private tabs when leaving Sphaira behind a **completely solid opaque `#000000` cover** (zero blur peeking through) protected by `BiometricPrompt` (Fingerprint / Face / Device Credential) with salted SHA-256 fallback PIN.
- **Discreet Private Switcher & Recent Apps Guard** — Private tab switcher shows **icon only** (never exposes the number of open Private tabs) and enforces `FLAG_SECURE` + `setRecentsScreenshotEnabled(false)` (Android 13+).
- **Privacy-First Defaults** — HTTPS-Only upgrade, tracking query stripping (`utm_*`, `fbclid`, `gclid`, etc.), 3rd-party cookie blocking, `Sec-GPC: 1` header, WebRTC IP leak guard, anti-fingerprinting noise, and optional clear-data-on-exit.

### Network Freedom (Zero External VPN Needed)
- **Built-in RFC 8484 DNS-over-HTTPS (DoH)** — Pure-Kotlin DNS wire codec with hardcoded bootstrap IPs (Cloudflare `1.1.1.1`, AdGuard DNS, Quad9, Mullvad, Google, or Custom DoH URL) so ISP DNS is never touched.
- **HTTP & SOCKS5 Proxy Support** — Full RFC 1928/1929 SOCKS5 with remote domain resolution (`ATYP=0x03`) for Tor / Orbot (`127.0.0.1:9050`) and authenticated upstream proxies via a dedicated loopback `LocalProxyServer` (`127.0.0.1`) + WebKit `ProxyController`.
- **DoH/Proxy-Aware Download Manager** — Downloads directly via `OkHttp` into `MediaStore.Downloads/Sphaira` without leaking DNS through Android's system `DownloadManager`.

### Native Filger Media Grabber (`furansugg/filger` API v1)
- **Dual-Layer Stream & Subtitle Sniffer** — Passively captures HLS (`.m3u8`), DASH (`.mpd`), direct video/audio, and subtitles (`.vtt`, `.srt`, `.ass`) while filtering noisy `.ts`/`.m4s` segments and storyboards.
- **Manifest Quality & Codec Inspector** — Extracts resolution, FPS, video/audio codecs, duration, and estimated size right inside the bottom sheet.
- **Full Server Control** — 3-tab IME-aware UI (`Grabber` / `Queue` / `Server`), 3 Quick-Connect formats (`filger-connect:<base64>`, JSON, `url|flg_token`), remote mount & subfolder browser (`/api/v1/fs/tree`), Server Probe (`/api/v1/downloads/probe`), `Send Page (yt-dlp)`, auto-paired subtitles, and live 2s queue polling with Pause/Resume/Retry/Cancel/Delete.

### True Desktop Mode, 6 Languages & Power-User Tools
- **True Desktop Mode** — Injects a `document_start` `1280px` responsive viewport override (protected by `MutationObserver`), sends native Chromium Client Hints (`Sec-CH-UA-Mobile: ?0`, `Windows`) via `UserAgentMetadata`, automatically upgrades `m.youtube.com` / `*.m.wikipedia.org` / `m.*` URLs to desktop equivalents, and bypasses stale mobile HTTP cache on toggle.
- **6-Language Per-App Localization** — Defaults to **Device Language** (Android 8–15 via `AppCompatDelegate.setApplicationLocales` + `locales_config.xml`) with manual in-app switching across **English**, **Bahasa Indonesia**, **日本語**, **简体中文**, and **Español**.
- **Power-User Suite** — Interactive **Element Picker** (permanent SQLite cosmetic rules), **Userscript Manager** (`==UserScript==` `@match`/`@exclude`), **Reader Mode**, **Force Dark Web**, **Find in Page**, **Fullscreen Video Support**, and **Default Browser (`ACTION_VIEW`)**.

---

## Gestures & Navigation

| Gesture / Trigger | Action |
| :--- | :--- |
| **Swipe Left / Right** on Address Bar | Switch to adjacent tab (within active Tab Group or space) |
| **Swipe Up** on Address Bar | Open Full-Screen Tab Overview |
| **Pull Down** at top of webpage (`scrollY == 0`) | Pull-to-Refresh current page |
| **Scroll Down / Up** on webpage | Auto-collapse Safari dock to slim domain bar / restore full dock |
| **Tap `^`** on Bottom Tab Group Strip | Open Floating Tab Group Grid Modal |
| **Swipe Left / Right** on Tab Card | Close tab immediately |
| **Long-Press Link** on webpage | Open in New Tab in Group · New Tab · Private · Copy · Download · Filger |
| **Long-Press Tab Card** in Tab Overview | Move to Tab Group · Remove from Group · Close Tab |
| **Long-Press `‹` or `📖`** in Bottom Toolbar | Open History directly |
| **Long-Press `⧉`** in Bottom Toolbar | Instantly open a New Tab in current space |
| **Android System Back** on a link-opened child tab | Close child tab and return straight to parent tab |

---

## Architecture

```text
app/src/main/
├── assets/
│   ├── filters/                  # Offline core ad & anti-adblock rules + cosmetic filters
│   └── js/                       # privacy_shield, shield_scriptlets, desktop_mode, media_sniffer, element_picker, reader_mode
└── java/com/sphaira/browser/
    ├── SphairaApp.kt             # Dependency wiring, process-scoped TabManager, theme, background filter sync
    ├── browser/                  # Hardened WebView factory (MutableContextWrapper + Client Hints), clients, TabManager, UrlUtils, ShieldJsBridge
    ├── data/                     # Raw SQLiteOpenHelper, FaviconManager, AppLanguageManager, Prefs, PrivacyCleaner, IncognitoLockManager
    ├── features/                 # UserscriptEngine, DoH/Proxy-aware DownloadController
    ├── filger/                   # Filger REST API v1 client, MediaClassifier, HLS/DASH ManifestParser, QuickConnect
    ├── network/                  # RFC 8484 DnsWireCodec, DohResolver, LocalProxyServer, HTTP/SOCKS5 connectors
    ├── shield/                   # Lock-free ShieldEngine v2, DomainTrie, FilterRuleParser, ShieldSurrogates, Updater
    └── ui/                       # MainActivity, SphairaDialog, TabGroupDialog, SafariTabGroupsSheet, FloatingSheetHelper, IosMotion, Sheets & Activities
```

**Design Principles:**
- **Zero Bloat**: Android Views + ViewBinding + Material 3 + raw `SQLiteOpenHelper` + `OkHttp` + `AndroidX WebKit`. No Room, no Hilt, no Firebase, no Play Services, no analytics.
- **System WebView Engine**: Keeps the signed release APK at **2.9 MB** while inheriting Chromium security updates directly from the OS.

---

## Build from Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`platforms;android-35`, `build-tools;35.0.0`)

### Build & Test Commands

```bash
# Run all JVM unit tests (32 tests across 12 suites)
./gradlew testDebugUnitTest

# Run Android Lint verification
./gradlew lintDebug

# Build Debug APK
./gradlew assembleDebug

# Build R8-minified Release APK
./gradlew assembleRelease
```

### Release Signing (Optional)
Create a `keystore.properties` file in the project root (gitignored):

```properties
storeFile=keystore/your-release.jks
storePassword=your_store_password
keyAlias=your_alias
keyPassword=your_key_password
```

---

## License

This project is open source and available under the [MIT License](LICENSE).
