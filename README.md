<div align="center">
  <img src="docs/images/logo.png" alt="Sphaira Browser Logo" width="112" />
  <h1>Sphaira Browser</h1>
  <p><strong>Ultra-lightweight, ad-free, censorship-resistant Android browser with native Filger Media Grabber.</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026--35)-059669?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/APK%20Size-2.7%20MB-047857?style=flat-square" alt="Release APK Size 2.7 MB" />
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

**Sphaira** combines the **instant cold-start & minimalist ergonomics of Via Browser**, the **aggressive ad/tracker/privacy protection of Brave & uBlock Origin**, built-in **DNS-over-HTTPS (DoH) & HTTP/SOCKS5 proxy tunneling**, and a **100% native [Filger](https://github.com/furansugg/filger) Media Grabber** — all packed into a **2.7 MB** R8-minified APK with zero telemetry, zero Play Services, and zero bloat.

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
- **Recent Apps Protection & Blur** — Applies `FLAG_SECURE` + `setRecentsScreenshotEnabled(false)` (Android 13+) and a frosted `RenderEffect` blur overlay (Android 12+) so private tabs never leak in Recents or screenshots.
- **Hardened Privacy Defaults** — HTTPS-Only upgrade, tracking query stripping (`utm_*`, `fbclid`, `gclid`, etc.), 3rd-party cookie blocking, `Sec-GPC: 1` header, WebRTC IP leak guard, anti-fingerprinting noise, and optional clear-data-on-exit.

### Network Freedom (Zero External VPN Needed)
- **Built-in RFC 8484 DNS-over-HTTPS (DoH)** — Pure-Kotlin DNS wire codec with hardcoded bootstrap IPs (Cloudflare `1.1.1.1`, AdGuard DNS, Quad9, Mullvad, Google, or Custom DoH URL) so ISP DNS is never touched.
- **HTTP & SOCKS5 Proxy Support** — Full RFC 1928/1929 SOCKS5 with remote domain resolution (`ATYP=0x03`) for Tor / Orbot (`127.0.0.1:9050`) and authenticated upstream proxies via a loopback-only `LocalProxyServer` + WebKit `ProxyController`.
- **DoH/Proxy-Aware Download Manager** — Downloads directly via `OkHttp` into `MediaStore.Downloads/Sphaira` without leaking DNS through Android's system `DownloadManager`.

### Native Filger Media Grabber (`furansugg/filger` API v1)
- **Dual-Layer Stream & Subtitle Sniffer** — Passively captures HLS (`.m3u8`), DASH (`.mpd`), direct video/audio, and subtitles (`.vtt`, `.srt`, `.ass`) while filtering noisy `.ts`/`.m4s` segments and storyboards.
- **Manifest Quality & Codec Inspector** — Extracts resolution, FPS, video/audio codecs, duration, and estimated size right inside the bottom sheet.
- **Full Server Control** — 3-tab UI (`Grabber` / `Queue` / `Settings`), 3 Quick-Connect formats (`filger-connect:<base64>`, JSON, `url|flg_token`), remote mount & subfolder browser (`/api/v1/fs/tree`), Server Probe (`/api/v1/downloads/probe`), `Send Page (yt-dlp)`, auto-paired subtitles, and live 2s queue polling with Pause/Resume/Retry/Cancel/Delete.

### Via-Style Minimalist UI & Power-User Tools
- **Ergonomic Bottom Omnibox & Compact Nav Strip** — Designed for one-handed use with **Inter** typography, OLED Dark (default), Clean Light, and Violet Incognito themes, plus full Android 15 edge-to-edge safe-area support.
- **Interactive Element Picker** — Tap any page element, step up to `Parent ↑`, and hide it permanently into SQLite cosmetic rules.
- **Userscript Manager** (`==UserScript==` metadata parser + `@match`/`@exclude`), **Reader Mode**, **Force Dark Web**, **Desktop Mode**, **Find in Page**, and **Default Browser (`ACTION_VIEW`)** support.

---

## Screenshots

| Core Experience (OLED Dark) | Filger Grabber, Tabs & Freedom | Light, Incognito & Lock Screen |
| :---: | :---: | :---: |
| ![Core UI](docs/images/preview_core.png) | ![Filger & Settings](docs/images/preview_filger.png) | ![Themes & Incognito Lock](docs/images/preview_themes.png) |

---

## Architecture

```text
app/src/main/java/com/sphaira/browser/
├── SphairaApp.kt                 # Dependency wiring, theme, background filter sync
├── browser/                      # Hardened WebView factory, clients, TabManager, ShieldJsBridge
├── data/                         # Raw SQLiteOpenHelper (zero Room bloat), Prefs, PrivacyCleaner, IncognitoLockManager
├── features/                     # UserscriptEngine, DoH/Proxy-aware DownloadController
├── filger/                       # Filger REST API v1 client, MediaClassifier, HLS/DASH ManifestParser, QuickConnect
├── network/                      # RFC 8484 DnsWireCodec, DohResolver, LocalProxyServer, HTTP/SOCKS5 connectors
├── shield/                       # Lock-free ShieldEngine v2, DomainTrie, FilterRuleParser, ShieldSurrogates, Updater
└── ui/                           # MainActivity, WindowInsetsHelper, 4 BottomSheets, 6 Secondary Activities
```

**Design Principles:**
- **Zero Bloat**: Android Views + ViewBinding + Material 3 + raw `SQLiteOpenHelper` + `OkHttp` + `AndroidX WebKit`. No Room, no Hilt, no Firebase, no Play Services, no analytics.
- **System WebView Engine**: Keeps APK size at **~2.7 MB** while inheriting Chromium security updates directly from the OS.

---

## Build from Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`platforms;android-35`, `build-tools;35.0.0`)

### Build & Test Commands

```bash
# Run all JVM unit tests (23 tests across 9 suites)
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
