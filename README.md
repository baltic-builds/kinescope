# Kinescope

[![Build and Publish Signed Release](https://github.com/baltic-builds/kinescope/actions/workflows/build-release.yml/badge.svg)](https://github.com/baltic-builds/kinescope/actions/workflows/build-release.yml)
![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1.0-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material3-4285F4?logo=jetpackcompose&logoColor=white)
![minSdk](https://img.shields.io/badge/minSdk-29-blue)
![targetSdk](https://img.shields.io/badge/targetSdk-35-blue)
![Distribution](https://img.shields.io/badge/distribution-personal%20sideload-lightgrey)

A personal Android app for downloading individual YouTube videos and Instagram Reels before travel and watching them offline later. Kinescope is sideload-only: no Google Play requirement, no Kinescope backend and no required paid service.

**Status (patch 39):** builds succeed locally and on GitHub Actions, and downloads, the ByeDPI bypass and Instagram Reels are confirmed on the user's device. What is still unconfirmed on a phone, and the known limits, are listed in `ROADMAP.md`.

## Product flow

- **Home:** the YouTube bypass dashboard (one switch with a heartbeat line under it: a green pulse while the bypass carries traffic, a red flat line when the connection is lost; an automatic-strategy switch; the "Watch YouTube" button) and, below it, a panel of hints about how the strategies work. Choosing a strategy by hand is the last section of Settings.
- **Queue:** the downloads, with pause, resume and stop.
- **+ (Add):** downloads the YouTube video or Instagram Reel link in the clipboard at once, at the default quality; with no link it opens a screen to paste or type one, choose the quality and enqueue.
- **Library:** the finished downloads.
- **Settings:** default quality, storage folder, yt-dlp updater and optional local YouTube and Instagram web sessions.
- **Diagnostics:** five rapid taps on the Settings navbar icon opens the private log journal.
- **Localization:** English is the default; Russian devices automatically use `values-ru`.

Accepted jobs are persisted before the foreground service is dispatched. If Android kills the process, a non-terminal job returns as explicit `INTERRUPTED` and can be resumed instead of disappearing from the UI. Pause keeps partial fragments, Resume reuses them, and Stop removes the job workspace.

## YouTube reliability model

Kinescope never implements its own YouTube extractor or anti-bot bypass. Every download remains inside `yt-dlp` through `youtubedl-android`.

For YouTube verification / 403 / 429 failures the app uses a bounded recovery chain: current session -> nightly yt-dlp refresh -> supported yt-dlp client/network fallbacks. Optional YouTube cookies can be captured in an app-private WebView session and supplied to yt-dlp. If YouTube still refuses the request, the job is parked as resumable Pause instead of being retried forever.

This is failure recovery, not a guarantee that YouTube will accept every IP/session. See `ROADMAP.md` for the remaining real-device verification and upstream compatibility limitations.

## Instagram Reels

Paste or share an `instagram.com/reel/...` link (or the `/share/reel/...` link the Instagram app's "Copy link" often gives). Everything still goes through `yt-dlp`; Kinescope writes no Instagram extraction code.

Instagram no longer serves most Reels to anonymous downloaders, so Settings has an **Instagram account** row: sign in on the real Instagram page inside the app and Kinescope hands the resulting cookies to yt-dlp. Use a spare account, not your main one; Instagram may rate-limit or lock accounts used for automated downloading. The password is never seen or stored, the cookies stay in app-private storage, and signing out deletes them. A Reel that needs a login waits as a resumable Pause and continues after sign-in.

Reels are saved as H.264 so they play on the phone (a VP9 file can play as sound with a black picture). Not supported: profiles, stories, highlights and playlists. See `ROADMAP.md` for what is still unverified on a device.

## Storage and privacy

Finished files are committed through `MediaStore.Downloads` only after the copy succeeds; the private source is retained until `IS_PENDING` is cleared successfully. Library queries include both the current Kinescope download folder and historical folders previously configured by the user.

Cookies, logs and the durable job journal remain in app-private storage. Android backup is disabled. Diagnostic logging redacts URLs, YouTube and Instagram cookie values and private app paths before writing to the rotating local journal or Logcat.

## Tech stack

| | |
|---|---|
| Language | Kotlin `2.1.0` |
| UI | Jetpack Compose + Material3, Compose BOM `2024.11.00` |
| Extraction | `youtubedl-android 0.18.1` -> `yt-dlp` + bundled ffmpeg/ffprobe |
| Concurrency | Kotlin coroutines + one serialized download worker |
| Build | Gradle `8.10.2`, AGP `8.7.2`, JDK 21 |
| Android | `minSdk 29`, `compileSdk 35`, `targetSdk 35` |
| ABI | `arm64-v8a` only |
| Distribution | Signed APK through GitHub Releases |

Third-party dependency/licensing inventory: `THIRD_PARTY_NOTICES.md`.

## Network bypass

Kinescope bundles the MIT `hufrea/byedpi` engine. The app checks the strategies by itself: after an install or an update each connection class (Wi-Fi, mobile data) is checked once, until 5 strategies work and at least 3 of them work perfectly; twice a day, when you first switch the bypass on, two random strategies are re-checked, and a failing one sinks to the bottom of its list (`STRATEGY_ROUTER.md`). In Settings -> ByeDPI, **Test strategies** runs the same check by hand; only a strategy that passes every probe can be enabled. The regular download switch routes yt-dlp through the local SOCKS5 engine.

The Home **ByeDPI** action adds a second, deliberately narrow path for the official YouTube app: Android `VpnService` captures only `com.google.android.youtube`, `hev-socks5-tunnel` converts that TUN traffic to SOCKS5, and the existing ByeDPI engine opens the network connections. No remote VPN server is used, other apps are not captured, and the public IP is not hidden. Once active, open YouTube, choose a video, **Share -> Kinescope**, and download. Kinescope automatically starts its separate short-lived `:dpi` engine with the same verified strategy while the YouTube `:dpi_vpn` session stays active.

The first start shows Android's standard VPN-consent dialog. Stop the session from Settings or its foreground notification. Building still requires the Android NDK; the repository also vendors an arm64 `hev-socks5-tunnel` library built from its pinned MIT upstream tag.

## Building in Codespaces

There is no Android Studio/emulator requirement. Development and verification are headless.

1. Open a GitHub Codespace on the repo.
2. If the post-create setup did not finish, run `bash .devcontainer/setup.sh`. The Android command-line tools package is pinned by URL + SHA-256; the script also installs platform/build tools and pins Gradle to a compatible local JDK without committing machine-specific paths.
3. Run the normal local verification gate:

```bash
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
```

A plain `assembleDebug` is still useful for a quick compile, but patch delivery should use the full gate above.

## Signed releases

The only GitHub Actions build workflow is `.github/workflows/build-release.yml`, triggered manually. It:

1. validates the requested version and signing secrets;
2. runs unit tests + Android lint as its own step (a failure attaches the reports as the `build-reports` artifact);
3. builds the signed release APK;
4. verifies APK signature, zip alignment, application ID, version name and arm64-only native payload;
5. prints the signing certificate fingerprint in the run summary;
6. uploads an Actions artifact backup;
7. creates a versioned GitHub Release containing the APK.

There is deliberately one workflow and one APK for phones, tablets and Android TV: the layout is chosen at run
time, so there is nothing to build twice.

See `RELEASE.md` for signing-key setup and the exact release process.

## Devices

The same APK adapts to the screen it runs on: phones (bottom navigation, one column), tablets and landscape windows
(a navigation rail and two panes) and Android TV / set-top boxes (D-pad focus, large text, overscan margins).
Settings -> Interface can override the automatic choice. Patches 40-42 (the file split, the tablet and TV
layouts and their audit) are not yet confirmed on a device; see `ROADMAP.md`.

## Windows version

`windows/` holds a Windows 10 / 11 (x64) app with the same features (download, queue, library, DPI bypass and strategy router, "Watch YouTube"): a standalone Compose Desktop build, separate from the Android build, that reuses the phone app's core through a small Android shim.
It runs without administrator rights: the bypass engine is `ciadpi.exe` (ByeDPI for Windows) on a local port, "Watch YouTube" opens a browser window that uses it as its proxy, and downloads run `yt-dlp.exe` with ffmpeg and a JavaScript runtime. See `WINDOWS.md` (layout, feature table, signing and SmartScreen, verification gates).

- Tests: `./gradlew -p windows test` (the phone app's applicable tests plus the Windows ones).
- Release: the manual workflow `build-windows-release.yml` (tag `windows-v<version>`) publishes a portable ZIP, `SHA256SUMS.txt` and `install-windows.ps1`; the MSI is optional. Install with `windows/scripts/install-windows.ps1`, which also removes the "downloaded from the internet" mark.
- Status: written and tested in a sandbox, not yet confirmed on a Windows machine. The build is not signed by a certificate Windows trusts (none is free for a private repository); `WINDOWS.md` explains the options.

## Documentation map

- **`CLAUDE.md`** — non-negotiable project/product constraints and the user decision log.
- **`AGENTS.md`** — coding-agent workflow, verification and patch-delivery rules.
- **`HANDOFF.md`** — the current state, architecture and file map in one page; read this first when resuming work.
- **`ROADMAP.md`** — only what is still open: device verification gates, technical debt, out of scope. The former lowercase audit roadmap has been consumed and remains deleted.
- **`CHANGELOG.md`** — cumulative patch history and rationale (the place for "how did this get here").
- **`CJM.md`** — customer journey behind reliability priorities.
- **`design.md`** — current visual tokens, typography, navigation and icon rules.
- **`STRATEGY_ROUTER.md`** — how strategies are rated per connection (Wi-Fi / mobile data), chosen and replaced; read before changing anything in `DpiStrategyStore.kt`, `StrategyRouter.kt` or the tunnel's switching.
- **`WINDOWS.md`** — the Windows app: layout, how the phone core is shared, feature table, build, signing / SmartScreen / antivirus, verification gates.
- **`RELEASE.md`** — release signing and CI publishing.
- **`THIRD_PARTY_NOTICES.md`** — dependency/licensing inventory for release review.

## Scope boundaries

- No Play Store distribution.
- No required backend or cross-device sync.
- No custom YouTube extraction, signature deciphering, BotGuard or PO-token implementation.
- No automatic playlist expansion; the active product flow deliberately queues individual videos.
- Built for one person's private use, not as a public downloader product.
