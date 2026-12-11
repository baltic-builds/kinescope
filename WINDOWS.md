# Kinescope for Windows

A Windows 10 / Windows 11 (x64) version of Kinescope: the same personal, sideload-only tool for downloading YouTube videos and
Instagram Reels at home for offline viewing, with the same DPI bypass and the same strategy router. No Microsoft Store, no
backend, no paid service. Kotlin + Compose Multiplatform (Desktop, Material 3); extraction is yt-dlp's (`yt-dlp.exe`), never ours.

This file is the one place that describes the Windows build. The phone app is described in `HANDOFF.md`; nothing here changes it.

## Layout and how code is shared

The Windows app is a **separate Gradle build** in `windows/` (its own `settings.gradle.kts`). `./gradlew assembleDebug` at the
repository root never looks at it, so a Windows problem cannot break the phone build. Run it with the root wrapper:
`./gradlew -p windows <task>`.

The router, ledger, strategy search, ranking, parsers, probes and queue model are NOT copied by hand. At build time Gradle copies an
explicit allow-list of files from `app/src/main/java/com/kinescope/app` (`windows/shared-sources.txt`) and the phone app's unit tests that
apply (`windows/shared-tests.txt`), unchanged, into `windows/build/generated/shared`. The phone app's `strings.xml` (EN + RU) and the bundled
strategy list are copied the same way, so both apps speak with one voice and rank with one rulebook.

Those files were written against Android. They compile on the desktop because `windows/src/main/kotlin` provides:

- **A small Android shim** (`android/content/Context`, `SharedPreferences`, `res/Resources`, `res/AssetManager`, `util/AtomicFile`, `util/Log`, `net/Uri`,
  `os/Build`, `annotation/SuppressLint`). It is not a general Context: only what the shared files call exists, so a shared file that
  starts needing more fails to compile here instead of misbehaving. `DesktopContext` implements it on `%LOCALAPPDATA%\Kinescope`.
- **Desktop versions of the platform-bound types, in the same package and with the same names** (`com.kinescope.app`): `DpiEngine`
  (runs `ciadpi.exe` as a child process), `NetworkState`, `NetClassWatcher`, `BypassVpnController`, `DownloadJobStore`, `QualityPresets`, `R`.
- **The desktop app itself** in `com.kinescope.desktop`: `core/` (downloads, bypass, tools, settings), `platform/`, `ui/`.

Rule for editing shared files: change them in `app/` as usual. If a change makes a listed file need an Android-only API, the Windows
build fails at `compileKotlin` with an unresolved reference; either keep the file portable or take it off `shared-sources.txt` and give
the desktop its own version. Both builds must stay green.

## Features: phone to Windows

| Phone feature | On Windows | Status |
|---|---|---|
| Strategy search, ranking, router, ledger, memory (shared code) | The same code | implemented in patch 68 (core), driven by patch 70 |
| ByeDPI engine in a service process (JNI) | `ciadpi.exe` child process on a free `127.0.0.1` port, same gates | implemented in patch 68 |
| Downloads through yt-dlp (youtubedl-android) | `yt-dlp.exe` child process, same options, recovery profiles, watchdog | implemented in patch 69, not confirmed on a Windows machine |
| Queue, pause, resume, stop, per-row format | Same rules, one worker | implemented in patch 69, not confirmed on a Windows machine |
| Job journal, INTERRUPTED recovery | Same file format | implemented in patch 68 |
| Library (MediaStore) | The download folder (`Videos\Kinescope`) | implemented in patch 69, not confirmed on a Windows machine |
| YouTube-only VPN tunnel + "Watch YouTube" | The engine on a fixed local port + a dedicated browser window that uses it as its proxy; nothing else on the PC is touched | implemented in patch 70, not confirmed on a Windows machine |
| Tunnel self-healing | A health probe every 20 s; two failures switch to the next strategy on the same port | implemented in patch 70, not confirmed on a Windows machine |
| Background strategy upkeep every 30 days | Strategy list + yt-dlp refresh in the background | implemented in patch 70, not confirmed on a Windows machine |
| Home dashboard, heartbeat, hints | Compose Desktop screens | implemented in patch 71, not confirmed on a Windows machine |
| Home: round power button, status under it, service chip, refresh, strategy card with the automatic and start-with-Windows switches | `PowerButton.kt`, `HomeScreen.kt`, `powerTap` / `powerLook` | implemented in patch 90, not compiled by Gradle, not confirmed on a Windows machine |
| Lighter drawing for older computers: no endless animations, stepping busy signs, Simple graphics switch (fewer effects, software renderer after a restart) | `Fluent.kt` (`FluentBusyRing`, `FluentProgress`, `fluentTween`, `FluentReveal`), `GraphicsMode.kt` | implemented in patch 94, not compiled by Gradle, not measured, not confirmed on a Windows machine |
| Queue / Library / Settings / Logs | Compose Desktop screens | implemented in patch 71, not confirmed on a Windows machine |
| Foreground-service notifications | System tray icon + toast notifications; closing the window keeps it running in the tray | implemented in patch 71, not confirmed on a Windows machine |
| Phone and tablet layouts | A resizable window: navigation rail when wide, bottom bar when narrow | implemented in patch 71, not confirmed on a Windows machine |
| WebView sign-in (age-restricted YouTube, Instagram) | yt-dlp `--cookies-from-browser` (Edge, Firefox, Chrome, Brave) or a cookies.txt file | implemented in patch 71, not confirmed on a Windows machine |
| EN / RU interface | The same strings | implemented in patch 68 |
| Signed release APK, GitHub Release | Portable ZIP (the main artifact) + checksums + install script, MSI only on request, GitHub Release `windows-v<version>` | implemented in patch 72, not confirmed on a Windows machine |
| Power-saving prompt, Android TV layout, location permission, Wi-Fi name | Not applicable on Windows | n/a |
| Wi-Fi versus mobile-data strategy groups | One class (everything counts as `WIFI`): a plain JVM cannot tell a metered connection | adapted |

## Build and run

```
./gradlew -p windows test              # shared tests + Windows tests
./gradlew -p windows run               # needs the tools, see below
./gradlew -p windows -PappVersionName=1.0.0 packageMsi createDistributable
```

The programs the app runs live in `%LOCALAPPDATA%\Kinescope\tools`: `yt-dlp.exe`, `qjs.exe` (the JavaScript runtime YouTube needs; passed with
`--js-runtimes quickjs:<path>`), `ffmpeg.exe` + `ffprobe.exe` + DLLs, `ciadpi.exe`. The installer carries a copy of each and the app seeds the folder at
start (`Tools.seed`); `yt-dlp.exe` is only copied when missing so a newer one it updated itself is never replaced. To run from sources, put the five
programs in `windows/build/bundled-tools/common` (the release workflow does exactly that) or straight into the tools folder.

`ciadpi.exe` is built from the vendored, unmodified ByeDPI sources plus upstream's two Windows-only files (`windows/native/win_service.c/.h`, same commit,
MIT): `windows/native/build-ciadpi.sh <output-dir>` (mingw-w64 gcc). It needs no administrator rights and no driver (ByeDPI on Windows uses Winsock only).

Release: Actions -> "Build and Publish Windows Release" (manual), same style as the Android one. See the workflow header for the steps.

## Where things are on disk

`%LOCALAPPDATA%\Kinescope\` -> `data\` (journal, preference files, logs), `cache\jobs\<id>\` (partial downloads), `tools\`, `browser\<name>\` (the profile of the
"Watch YouTube" window). Finished files go to the folder chosen in Settings (default `Videos\Kinescope`).

## Honest notes

- **Signing, SmartScreen and antivirus:** see the section below. Short version: use the portable ZIP with `windows/scripts/install-windows.ps1`.
- **Fewer health signals than the phone.** The phone counts the bytes the YouTube app moves through the tunnel; on Windows the browser talks to the engine directly,
  so the route is judged by active probes (every 20 s) and the strategy memory only.
- **Cookies.** yt-dlp cannot always read Chrome's cookies on current Windows (app-bound encryption); Firefox and a cookies.txt file are the reliable choices.
- **ffmpeg is the GPL build** from yt-dlp's FFmpeg-Builds; see `THIRD_PARTY_NOTICES.md`.

## Signing, SmartScreen and antivirus

**Why Windows warns.** SmartScreen judges files that carry the "Mark of the Web" (a hidden tag a browser adds to downloads) and that have no reputation yet. A new, unsigned program has none.

**What a certificate can and cannot do.** Since the June 2023 CA/Browser Forum rules, publicly trusted code-signing keys must live on hardware, so a certificate file you could put in CI is only possible for one you issue yourself.
A self-signed certificate is trusted only on the PCs where you imported it; it gives other people nothing. The one free route that Windows respects is the SignPath Foundation program: it needs a **public** repository with an
OSI-approved license, builds in GitHub Actions, two-factor login, at least one earlier release, and an application that is approved by hand (reports say one to two weeks). The publisher then shows as "SignPath Foundation". Even a
signed new program can need time to build reputation. This project is a private personal tool, so it does not qualify today; if you make it public, apply at https://signpath.org/apply.html and the workflow's signing step is the
place to swap in their action. Note that `yt-dlp.exe` and ffmpeg are not signed by us (yt-dlp's is unsigned), so signing our files does not change how those are treated.

**What the build does instead (zero cost):**
1. **Portable ZIP + `windows/scripts/install-windows.ps1`.** The script unpacks the ZIP to `%LOCALAPPDATA%\Kinescope\app`, checks an optional SHA-256 (`SHA256SUMS.txt` is in every release), removes the Mark of the Web from
   every file and adds a Start Menu shortcut. A file without the mark is not judged by SmartScreen. This is the practical fix for a tool you run on your own PCs. (Downloading with `Invoke-WebRequest` or `curl.exe` also leaves no mark;
   for a private repository fetch the ZIP with `gh release download` and pass it with `-Zip`.)
2. **Your own signature, optional.** `windows/scripts/make-signing-cert.ps1` creates a self-signed code-signing certificate, trusts it on this PC and prints the two GitHub secrets (`WINDOWS_SIGN_PFX_BASE64`,
   `WINDOWS_SIGN_PFX_PASSWORD`). With them the release workflow signs `ciadpi.exe`, `Kinescope.exe` (and the MSI if built) and time-stamps them. On other PCs run `trust-signing-cert.ps1 -Cer kinescope-signing.cer`. Keep the `.pfx` private.
3. **A binary that describes itself.** `ciadpi.exe` is compiled in the workflow from the pinned, vendored source, with version information and an `asInvoker` manifest, no packer and no obfuscation (a bare, packed executable is what
   heuristics distrust most). Every release carries SHA-256 checksums.
4. **If Defender still quarantines `ciadpi.exe`:** first send the file to Microsoft as a false positive (https://www.microsoft.com/wdsi/filesubmission); as a last resort run `windows/scripts/defender-exclusion.ps1` in an
   administrator PowerShell to exclude that one folder on your own PC (`-Remove` undoes it).

**What nothing here can promise.** That no antivirus product will ever flag `ciadpi.exe` (tools that touch the first packets of a connection look like evasion tools to heuristics), or that SmartScreen stays quiet for someone who
downloads the ZIP in a browser and double-clicks without the script. On Windows 11, **Smart App Control** in enforcement mode can block unknown unsigned apps outright; it cannot be turned back on once turned off
(Windows Security -> App and browser control). If your work PC has it on, test the app there before a trip, and keep a plan B.

## Patches of this program

| Patch | Content |
|---|---|
| 68 | Standalone `windows/` build, Android shim, shared core (allow-lists), engine host (`DpiEngine`), job journal, strings, tests |
| 69 | Tools manager, yt-dlp runner, queue worker, library, settings |
| 70 | Strategy check, YouTube route with self-healing, browser launcher, 30-day upkeep |
| 71 | Compose screens, tray, start with Windows, single instance |
| 72 | Release workflow, third-party notices |
| 73 | Portable-first release, install script, optional signing, engine metadata, Defender helper |
| 74 | CI fix: `sha256sum` backslash prefix on the Windows runner, pipe-free smoke test, path handling |
| 75 | Documentation of the whole program |
| 76 | CI fix: the portable ZIP was written to the wrong place (`7z` got a POSIX path), relative output dir, signtool paths, release step hardening |
| 77 | Android only: Yandex DNS default, DNS tip, "by ephedrine" title (no Windows change: the Windows route resolves names through the proxy) |
| 78 | Strategies tab in Logs with the good/bad list and the full report, both copyable (shared `StrategyShare`) |
| 79 | Phone update policy on Windows (`LaunchUpdatePolicy`, `RandomCheck` shared); automatic update on first launch and on a new network; Home Refresh = phone refresh |
| 80 | Browsers (Chromium and Firefox families, default browser detection), no automatic window, proxy address on Home, Stop button, cookies.txt picker hidden |
| 81 | Phone theme and shapes, television icon (`.ico`, tray, shortcut), drawn navigation icons, zoom 70-130% |
| 82 | Compile fixes: missing import in `Main.kt`, visibility of `DesktopLaunchUpdate.reason` |
| 83 | Fluent / Windows 11 interface: one H1 and status row, one action per state, one toggle, solid buttons, focus ring, outline icons, flat rail, cards on a 4px grid, friendly failure screen, strategy card, accordion; same components on every tab |
| 87 | Window first (tools copied in the background), `crash.log` / `startup.log`, a second launch shows the running window, workflow smoke test, `Kinescope-debug.bat` |
| 88 | Whole bundled strategy list at once (a stored list of an older build is dropped), update after every new version, one `ok`/`fail` strategy record reset per version |
| 90 | Home as a dashboard: the big round power button (both apps), status under it, service chip, strategy card with switches |
| 91 | Router v2, part 1: Beta posterior rating (preset and family as prior), adaptive quarantine, history that survives a version |
| 94 | Lighter interface: no endless animations, stepping busy signs, throttled queue list, Simple graphics switch |

## Verification gates (open)

Nothing on this list is confirmed until it has been run on a real Windows 10 and a Windows 11 machine:
1. The release workflow runs green and the MSI installs per-user without a prompt for administrator rights.
2. First launch: the quick strategy check runs and finds at least one strategy on the restricted network; the log shows it.
3. A YouTube link downloads through the bypass and plays in the default player; the file is in `Videos\Kinescope`.
4. "Watch YouTube" opens a browser window that loads YouTube; closing the app leaves no `ciadpi.exe` behind.
5. Pause, resume, stop and "format" on a queue row; closing the window keeps a download running from the tray.
6. Age-restricted video and an Instagram Reel with a signed-in browser's cookies.
7. Upgrade install over an older MSI keeps settings, journal and the strategy memory.
