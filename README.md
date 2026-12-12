<div align="center">
  <img src="docs/images/logo.png" alt="Sphaira Browser Logo" width="112" />
  <h1>Sphaira Browser</h1>
  <p><strong>Ultra-lightweight, ad-free, censorship-resistant Android browser with native Filger Media Grabber.</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026--35)-059669?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/APK%20Size-2.9%20MB-007AFF?style=flat-square" alt="Release APK Size 2.9 MB" />
    <img src="https://img.shields.io/badge/Kotlin-2.1-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.1" />
    <img src="https://img.shields.io/badge/AdBlock-Shield%20Engine%20v2-10B981?style=flat-square" alt="Shield Engine v2" />
    <img src="https://img.shields.io/badge/Filger-API%20v1%20Native-2563EB?style=flat-square" alt="Filger Native" />
  </p>

  <p>
    <a href="https://github.com/selonsow/sphaira/releases/latest"><strong>Download Latest APK</strong></a>
    ·
    <a href="#key-features">Features</a>
    ·
    <a href="#screenshots">Screenshots</a>
    ·
    <a href="#architecture">Architecture</a>
    ·
    <a href="#build-from-source">Build from Source</a>
  </p>
</div>

---

## Overview

**Sphaira** combines **iPhone Safari-inspired ergonomics & fluidity**, the **aggressive ad/tracker/privacy protection of Brave & uBlock Origin**, built-in **DNS-over-HTTPS (DoH) & HTTP/SOCKS5 proxy tunneling**, and a **100% native [Filger](https://github.com/furansugg/filger) Media Grabber** — all packed into a **2.9 MB** R8-minified APK with zero telemetry, zero Play Services, and zero bloat.

---

## Key Features

### Brave + uBlock Origin Grade Shields (Engine v2)
- **Lock-Free Reversed-Label `DomainTrie` + Token-Indexed Wildcard Engine** — O(k) domain matching and linear-time wildcard `*` / separator `^` filtering across 150,000+ rules with sub-millisecond latency.
- **Dual-Layer Request Blocking** — Native `shouldInterceptRequest` (HTTP `403` 0-byte blocking + selective Google IMA3 video ad stub) paired with a synchronous `document_start` `fetch` (`mode: "no-cors"`), `XHR`, and `sendBeacon` abort guard (`ERR_BLOCKED_BY_CLIENT` parity).
- **Pre-Enabled & Auto-Syncing Filter Lists** — Offline core pack (650+ rules & 160+ cosmetic rules) plus automatic background updates for **AdGuard Mobile**, **AdGuard Tracking Protection**, **EasyList**, **EasyPrivacy**, **uBlock Origin Filters**, **ABPindo (Indonesia)**, **Peter Lowe's List**, and **OISD Small**, plus custom URL subscriptions.
- **Anti-Adblock, Popunder & YouTube Mobile Scriptlets** — Neutralizes `blockAdBlock`/`fuckAdBlock`, kills click-hijack popunders & transparent overlays, strips YouTube Mobile (`m.youtube.com`) `adPlacements`/`playerAds`, and collapses ad slots via early cosmetic CSS (`:has()` supported).
- **Per-Site Controls & Standard / Aggressive Modes** — Toggle Shields, ads, popups, HTTPS-Only, JavaScript, or switch between **Standard** and **Aggressive** heuristics per site.

### Strict Privacy & Incognito Lock
- **Isolated Incognito Multi-Profile** — Uses AndroidX WebKit `ProfileStore` isolation and wipes cookies/storage/cache automatically when the last Incognito tab closes.
- **Biometric / PIN Incognito Lock** — Auto-locks open Incognito tabs when leaving Sphaira, protected by `BiometricPrompt` (Fingerprint / Face / Device Credential) with a salted SHA-256 fallback PIN.
- **Recent Apps Protection & Solid Private Lock** — Applies `FLAG_SECURE` + `setRecentsScreenshotEnabled(false)` (Android 13+) and hides the browser behind a **100% solid opaque lock cover** (zero content bleed) while keeping Private tab counts hidden in the switcher.
- **Hardened Privacy Defaults** — HTTPS-Only upgrade, tracking query stripping (`utm_*`, `fbclid`, `gclid`, etc.), 3rd-party cookie blocking, `Sec-GPC: 1` header, WebRTC IP leak guard, anti-fingerprinting noise, and optional clear-data-on-exit.

### Network Freedom (Zero External VPN Needed)
- **Built-in RFC 8484 DNS-over-HTTPS (DoH)** — Pure-Kotlin DNS wire codec with hardcoded bootstrap IPs (Cloudflare `1.1.1.1`, AdGuard DNS, Quad9, Mullvad, Google, or Custom DoH URL) so ISP DNS is never touched.
- **HTTP & SOCKS5 Proxy Support** — Full RFC 1928/1929 SOCKS5 with remote domain resolution (`ATYP=0x03`) for Tor / Orbot (`127.0.0.1:9050`) and authenticated upstream proxies via a loopback-only `LocalProxyServer` + WebKit `ProxyController`.
- **DoH/Proxy-Aware Download Manager** — Downloads directly via `OkHttp` into `MediaStore.Downloads/Sphaira` without leaking DNS through Android's system `DownloadManager`.

### Native Filger Media Grabber (`furansugg/filger` API v1)
- **Dual-Layer Stream & Subtitle Sniffer** — Passively captures HLS (`.m3u8`), DASH (`.mpd`), direct video/audio, and subtitles (`.vtt`, `.srt`, `.ass`) while filtering noisy `.ts`/`.m4s` segments and storyboards.
- **Manifest Quality & Codec Inspector** — Extracts resolution, FPS, video/audio codecs, duration, and estimated size right inside the bottom sheet.
- **Full Server Control** — 3-tab UI (`Grabber` / `Queue` / `Settings`), 3 Quick-Connect formats (`filger-connect:<base64>`, JSON, `url|flg_token`), remote mount & subfolder browser (`/api/v1/fs/tree`), Server Probe (`/api/v1/downloads/probe`), `Send Page (yt-dlp)`, auto-paired subtitles, and live 2s queue polling with Pause/Resume/Retry/Cancel/Delete.

### Safari-Inspired Fluid UI, Visual Tab Groups & Power-User Tools
- **Authentic iPhone Safari Bottom Bar & Gestures** — Full-width floating address bar (`🛡️ · 🔒 domain · ↻`) above the 5-icon Safari toolbar (`‹ · › · ↑ · 📖 · ⧉`), with **swipe left/right** to switch tabs, **swipe up** to open Tab Overview, **scroll auto-collapse** into a slim domain strip, **pull-to-refresh** at the top of pages, and **zero overlap** with site bottom navigation bars.
- **Visual Tab Groups & Live Webpage Previews** — Full-screen 2-column Tab Overview featuring live webpage thumbnails, **swipe-to-close**, **2×2 Tab Group folder cards**, a floating **Tab Group Grid Modal**, and an integrated bottom **circular-favicon group strip** (`^ · ◯× · +`) — plus **system Back** automatically closing child tabs opened from links and returning to the parent tab.
- **Real Site Icons on Home Start Page** — Built-in crisp brand vectors for default Favorites paired with a privacy-respecting local `FaviconManager` that fetches & caches `apple-touch-icon` / favicons directly from visited/added origins (zero third-party proxy leakage).
- **100% Custom iOS Alerts, Action Sheets & Instant Theme Switching** — Borderless iOS-styled dialogs, sheets, and switches with instant **OLED Dark ↔ Alabaster Light ↔ System** switching without closing or reloading open tabs.
- **6-Language Per-App Localization** — Automatically follows device language (Android 8–15) with manual switching in Settings across **English**, **Bahasa Indonesia**, **日本語**, **简体中文**, and **Español**.
- **True Desktop Mode** — Combines `document_start` `1280px` desktop viewport override, native Chromium Client Hints (`Sec-CH-UA-Mobile: ?0`, `Windows`), automatic `m.*` → desktop URL normalization, and cache-bypass reload.
- **Power-User Suite** — Interactive **Element Picker** (permanent SQLite cosmetic rules), **Userscript Manager** (`==UserScript==`), **Reader Mode**, **Force Dark Web**, **Find in Page**, and **Default Browser (`ACTION_VIEW`)** support.

---

## Screenshots

| Core Experience (OLED Dark) | Filger Grabber, Tabs & Freedom | Light, Incognito & Lock Screen |
| :---: | :---: | :---: |
| ![Core UI](docs/images/preview_core.png) | ![Filger & Settings](docs/images/preview_filger.png) | ![Themes & Incognito Lock](docs/images/preview_themes.png) |

---

## Architecture

```text
app/src/main/java/com/sphaira/browser/
├── SphairaApp.kt                 # Dependency wiring, TabManager lifecycle, theme, background filter sync
├── browser/                      # Hardened WebView factory, Desktop Mode, clients, TabManager, ShieldJsBridge
├── data/                         # Raw SQLiteOpenHelper, FaviconManager, AppLanguageManager, Prefs, IncognitoLockManager
├── features/                     # UserscriptEngine, DoH/Proxy-aware DownloadController
├── filger/                       # Filger REST API v1 client, MediaClassifier, HLS/DASH ManifestParser, QuickConnect
├── network/                      # RFC 8484 DnsWireCodec, DohResolver, LocalProxyServer, HTTP/SOCKS5 connectors
├── shield/                       # Lock-free ShieldEngine v2, DomainTrie, FilterRuleParser, ShieldSurrogates, Updater
└── ui/                           # MainActivity, SphairaDialog, TabGroupDialog, SafariTabGroupsSheet, BottomSheets, Activities
```

**Design Principles:**
- **Zero Bloat**: Android Views + ViewBinding + Material 3 + raw `SQLiteOpenHelper` + `OkHttp` + `AndroidX WebKit`. No Room, no Hilt, no Firebase, no Play Services, no analytics.
- **System WebView Engine**: Keeps APK size at **~2.9 MB** while inheriting Chromium security updates directly from the OS.

---

## Build from Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`platforms;android-35`, `build-tools;35.0.0`)

### Build & Test Commands

```bash
# Run all JVM unit tests (32 tests across 12 suites)
./gradlew testDebugUnitTest

# Build Debug APK
./gradlew assembleDebug

# Build R8-minified Release APK
./gradlew assembleRelease
```

### Release Signing (Optional)
Create a `keystore.properties` file in the project root (ignored by git):

```properties
storeFile=keystore/your-release.jks
storePassword=your_store_password
keyAlias=your_alias
keyPassword=your_key_password
```

---

## License

This project is open source and available under the [MIT License](LICENSE).
