# Handoff Snapshot

The current state of Kinescope for anyone (human or AI agent) resuming work. It is rewritten in place, not
appended to: per-patch history lives in `CHANGELOG.md`, open work in `ROADMAP.md`, process rules in `AGENTS.md`,
product constraints in `CLAUDE.md`. Where this file and the code disagree, the code wins; fix this file.

State as of patch 74 (2026-11-28). The phone app is unchanged since patch 67; patches 68-74 added a Windows 10 / 11 app in `windows/` (section "Windows app" below, `WINDOWS.md`). Patches 53-57 and the October 2026 v.3 fixes are described below and in `CHANGELOG.md`.

## What Kinescope is

A personal Android app (`com.kinescope.app`, Kotlin, Jetpack Compose Material3) for downloading single YouTube
videos and Instagram Reels at home so they can be watched offline during work trips to a network-restricted
region. Sideload-only: no Google Play, no backend, no required paid service. Every download goes through
`yt-dlp` via `youtubedl-android 0.18.1`; the app is a UI and orchestration layer and never contains its own
extraction logic. Videos are fetched at home on a normal residential connection; an optional bundled DPI-bypass
engine (ByeDPI) helps when the current network blocks YouTube.

## State

**Confirmed on the user's device:** builds succeed (local and GitHub Actions); install, share/paste, queue,
download, offline playback and background persistence; the DPI bypass (strategy search, ranking, download through
the bypass); the compact log and Copy report; Instagram Reels download and play (after patch 38).
**Implemented but not yet confirmed on a device:** patch 36 UX/lifecycle changes, the Instagram sign-in,
`/share/` resolution and error texts (patches 37-38), patch 39 (the strategy-search hold fix, the shared
sign-in screen, the cleanup), the file split of patch 40, and the tablet and TV layouts of patch 41 (audited and
hardened in patch 42), the build and packaging changes of patch 43, the tunnel traffic check of patch 44, the Home bypass dashboard of patch 45, the learned strategies with the
25-day upkeep of patch 46, the first implementation of the outside tablet/TV UI audit (patch 48), and the overflow
sweep with the TV-detection fix of patch 49, and the explicit app theme of patch 50 (no native action bar), and the Home dashboard sprint of patch 51 (named
strategies, the YouTube bypass switch, the app behind "Unblock YouTube", the power-saving prompt, the mandatory
first check), and the Home/Queue rework of patch 52 (one YouTube switch, the queue as a destination, the five-entry navigation whose `+`
downloads the clipboard link), and the strategy router of patch 53 (separate Wi-Fi and
mobile-data records, one rating from the test and real use, borrowing and switching with the connection; `STRATEGY_ROUTER.md`), and the
out-of-band October changes (the recovery path that does not accept a route that fails its health probe, the TUN closed at once on stop,
Home with one tunnel toggle, an automatic toggle and "Watch YouTube", manual choice at the bottom of Settings, the orange/gray
`KinescopeSwitch`; `CHANGELOG.md`), and patch 54 (the reachability verdict, the IPv4-only fallback, the on-demand search at tunnel start), and
patch 55 (checks that stop at 5 working / 3 perfect, one check per connection class and app version, the two-a-day random check, the
ranking with its frozen bottom 15, the heartbeat line, the hints panel, the theme tokens), and patch 56 (a stop is not a failure and a first transport
death is reconnected without blame, the random check also at app opening and while the tunnel stays up, the refresh button, the strategy groups card,
the two-pane Home on wide windows, dead code removed). The exact
checklist is `ROADMAP.md`; do not tick a box without the user's report.
**Patch 57 (not yet confirmed on a device):** the bypass is brought closer to ByeByeDPI, which works on the user's phone: a strategy is also judged by how many of YouTube's real
hosts (11 site names and 19 real video-server nodes) arrive in full through it (`cov=`, `edge=` in the report), and the YouTube tunnel is IPv4-only with no DNS server of its own
under a Private DNS host name. The exact checklist is `ROADMAP.md`.
**Patch 58 (not yet confirmed on a device):** automatic off on Home reveals the current class's five best manual strategies; automatic off while the tunnel runs pins the actual active line;
a failure-driven tunnel restart excludes the line that just failed even if every route is quarantined. The exact checklist is `ROADMAP.md`.
**Patch 60 (not yet confirmed on a device):** the tunnel retries a start that failed only because the connection was away or the engine was slow (about three minutes), cools down and reconnects after
every strategy was used up (1, 2, 5 minutes), cannot lose its monitor to one exception, handles a stop followed quickly by a start, no longer lets a leaked engine session block later starts, and resumes after Android
kills the app while the user wants it on (`TunnelLifecycle.kt`; the mechanism is `STRATEGY_ROUTER.md` section 7b). Found by reading the code; no stuck run was captured, so the first stuck run's report decides what is next.
**Patch 59 (not yet confirmed on a device):** the tunnel switches strategy about 7 s after the YouTube app starts waiting for an answer that does not come (`TunnelStall`, once-a-second bridge
counters; the old 10 s windows and 30 s probe stay as the slow net); switches are limited per chain (`RotationLimits`); two strategies lead the Wi-Fi group by default (`StrategyPriority`); strategy names are flowers.
The exact checklist is `ROADMAP.md`; the mechanism is `STRATEGY_ROUTER.md` section 7a.
**Patch 62 (not yet confirmed on a device):** a check of Home, the first-run check and the check after an update end at three good strategies (`SearchGoal.GOOD`: real traffic and a score of 80 or more); Settings -> Test strategies\nis a full scan (`DpiSearchService.startFull`, mode `full`, no goal); `StrategyLedger` / `DpiLedgerStore` keep a never-fading record per class and strategy (tests, scores, real successes and failures, stalls, time in use);\n`StrategyRank`, `DpiBypass.searchOrder` and `DpiStrategyStore.ensureSeeded` start from the best record; the Logs screen has a second section, Strategies (`StrategyReport`), with a Copy button. `STRATEGY_ROUTER.md` section 7d.\n**Patch 61 (not yet confirmed on a device):** the strategy that last carried the YouTube app's traffic (`DpiPrefs.provenLine`, 14 days) leads the chain after the pin, at the tunnel's start and after every re-order by rating

**Patch 67 (not yet confirmed):** `lint { warning += "CoarseFineLocation" }` in `app/build.gradle.kts`; lint kept reporting the check after patch 66 declared both location permissions, and the cause is open (`ROADMAP.md`, Technical debt, has the command that checks the merged manifest).

**Patch 65 (not yet confirmed):** fixes the two compile errors of patch 64 and removes the dead code it left (per-version class checks, the twice-a-day calendar, the first-check answer, the mandatory-check plumbing); see `CHANGELOG.md`.

**Patch 64 (not yet confirmed on a device):** one update rule (`LaunchUpdate.kt`: first launch, first launch on mobile data, a new Wi-Fi network; the same network never updates; the list, yt-dlp, then the refresh until three ways at 85+); the refresh buttons are never locked (`ForceRefresh.kt` pauses downloads, stops search and tunnel, refreshes, restores); the tunnel switch is replaced by a status bar below "Watch YouTube"; "Watch YouTube" stops a running quiet search before it starts the tunnel; a manual strategy choice rebuilds the running tunnel; queue formats (default chips + a button per row, a running job restarts in the new format); library players per kind (`LibraryPlayers.kt`); a DNS picker for the tunnel (`TunnelDnsSettings.kt`, Yandex is a preset); faster switching timings; yt-dlp and the list on a 30-day calendar; a browser chosen for "Watch YouTube" opens the final address. See `CHANGELOG.md` (Patch 64) and the ROADMAP gate.

**Patch 63 (not yet confirmed on a device):** the tunnel no longer restarts on a failed probe while the YouTube app is receiving data (`ProbeJudge`); checks and the tunnel connect by address when the phone's name lookup is dead (`DnsFallback`); a fresh install asks "Check all strategies?" (Check now = list update + full scan; Do not check = untested starting chains) instead of the mandatory first check; the log keeps 240 minutes (`LogRetention`, 3000 lines on screen, 1200 in the report); every launch logs what the router still knows (`upd kept`). Open: why the tunnel's engine failed to start for 40 s after a restart (the new `eng start failed ... why=` lines will say); downloads still resolve names in the engine. See `CHANGELOG.md` and the ROADMAP gate.
(before, `RandomCheck` re-ordered by rating alone and buried it behind strategies with stale synthetic test scores); the random check never tests or removes it; a stall and a failed start-up check are `StrategyOutcome.SOFT_BAD`
(0.4) and not a full failure; a stall on a strategy that proved itself in this run is ignored; the bundled list is upstream's of 2026-10-30. Found by reading the code and the report; `STRATEGY_ROUTER.md` section 7c.
**CI:** the release workflow was red at patch 42 (`AdaptiveLayoutTest` still referenced the removed
`WidthClass`). Patch 43 fixes it, pins the NDK/CMake, and restructures the workflow (validate, tests + lint,
then the signed build; reports uploaded on failure). It counts as green only after the user reports a run.
**Open outside the code:** the Play Protect "App blocked" dialog on install (`RELEASE.md`), and `youtubedl-android`
not yet being 16 KB page-size compatible (upstream).

## Windows app (patches 68-74)

**State: written and unit-tested in a sandbox, NOT confirmed on a Windows machine, and the Gradle build and the Compose screens have never been compiled by Gradle.** `WINDOWS.md` is the one document of this program (layout, feature table, build, signing,
gates); this section is the summary a new session needs.

**What it is.** A Windows 10 / 11 (x64) version of Kinescope in `windows/`: Kotlin + Compose Multiplatform Desktop (Material 3), same features where Windows allows. A **standalone Gradle build** (own `windows/settings.gradle.kts`, run as
`./gradlew -p windows <task>` with the root wrapper), so `./gradlew assembleDebug` at the root never sees it. Versions chosen without a build to prove them: Compose Multiplatform `1.9.3`, Kotlin `2.2.20`, `jvmToolchain(21)`,
`com.vaadin.external.google:android-json:0.0.20131108.vaadin1` (Android's own `org.json`; coordinate confirmed on Maven Central). If the first Gradle run fails on a plugin or version, fix `windows/build.gradle.kts` first.

**How the phone app's core is reused (do not break this).**
- Gradle `Sync` tasks copy, verbatim, the files named in `windows/shared-sources.txt` (41 sources from `app/src/main/java/com/kinescope/app`: router, ledger, strategy search, ranking, parsers, probes, queue model, `AppLog`, the strategy and result stores,
  `DpiBypass`) and `windows/shared-tests.txt` (55 of the phone app's unit tests, run from `app/`), plus the phone's `strings.xml` (EN + RU) and the bundled strategy list.
- A small **Android shim** in `windows/src/main/kotlin/android/` (`Context`, `SharedPreferences`, `res/Resources`, `res/AssetManager`, `util/AtomicFile`, `util/Log`, `net/Uri`, `os/Build`, `annotation/SuppressLint`) lets those files compile on a JVM. It is deliberately NOT a general
  Context; `DesktopContext` implements it on `%LOCALAPPDATA%\Kinescope`, `FileSharedPreferences` stores one JSON file per preference file.
- **Desktop versions of platform-bound types live in the same package and with the same names** (`com.kinescope.app`): `DpiEngine`, `NetworkState`, `NetClassWatcher`, `BypassVpnController`, `DownloadJobStore`, `QualityPresets`, `R`. Texts come from `StringTable`
  (reads the Android `strings.xml` files plus desktop-only `desktop-res/`), called as `Str("name", args)`; a unit test checks that every name the desktop code asks for exists.
- If a change in `app/` makes a listed file need an Android-only API, the Windows `compileKotlin` fails with an unresolved reference: keep the file portable or take it off the list and give the desktop its own version.

**Runtime design.**
- **Engine:** `ciadpi.exe` (ByeDPI for Windows: the vendored sources + upstream's `win_service.c/.h`, same commit, built by `windows/native/build-ciadpi.sh` with mingw, with version info and an `asInvoker` manifest) is a child process on a free `127.0.0.1` port; `DpiEngine`
  keeps the phone's two gates (one regular engine, one tunnel engine). No administrator rights, no driver.
- **Downloads:** `DownloadManager` (one worker, journal first, INTERRUPTED recovery, pause / resume / stop / per-row format) runs `yt-dlp.exe` through `YtDlpRunner` (same option set and client profiles as the phone, 90 s watchdog, `--proxy socks5h://127.0.0.1:<port>` through the
  first healthy strategy of the chain, direct as the last resort). YouTube needs a JavaScript runtime: `qjs.exe` (quickjs-ng) via `--js-runtimes quickjs:<path>`. Finished files move to the download folder (default `Videos\Kinescope`); the library is that folder.
- **Bypass for the browser ("Watch YouTube"):** `BypassManager` keeps one long-lived engine on a FIXED port and `BrowserLauncher` opens Edge / Chrome / Firefox in its own profile with that port as its SOCKS5 proxy (command line for Chromium, `user.js` for Firefox); nothing else on the PC
  is touched. A probe every 20 s; two failures in a row = weak evidence against the strategy in the shared memory and the engine restarts on the SAME port with the next strategy. Quick check = stop at three good strategies, full check = all; both through the shared `DpiBypass.search`.
  The strategy list and yt-dlp refresh every 30 days.
- **Tools:** `%LOCALAPPDATA%\Kinescope\tools` holds `yt-dlp.exe`, `qjs.exe`, `ffmpeg.exe`, `ffprobe.exe` (+ DLLs), `ciadpi.exe`; `Tools.seed` copies them from the installation's resources (`compose.application.resources.dir`), yt-dlp only when missing; `yt-dlp --update-to nightly` updates in place.
- **Shell:** Compose screens (Home with heartbeat, Queue, Library, Settings, Logs), navigation rail or bottom bar by window width, tray icon + toasts, close-to-tray, single instance (lock file), "start with Windows" (HKCU Run), sign-in through `--cookies-from-browser` or a cookies.txt (no WebView).
- **Adapted or missing on purpose:** one network class (a plain JVM cannot see a metered connection); no per-app traffic counters, so the route is judged by probes and the strategy memory only; no battery prompt, no TV layout.

**Distribution and CI.** `.github/workflows/build-windows-release.yml` (manual, `windows-latest`, tag `windows-v<version>`): validate input, MSYS2 mingw build of `ciadpi.exe`, download and verify yt-dlp (SHA2-256SUMS), qjs and ffmpeg (yt-dlp's GPL shared build), smoke test, optional signing,
Gradle tests with the real engine, `createDistributable`, portable ZIP + `SHA256SUMS.txt` + `install-windows.ps1`, GitHub Release. The MSI is opt-in (`build_msi`, needs WiX). **Portable first** because no free certificate that SmartScreen trusts exists for a private repository
(SignPath Foundation needs a public open-source repo and approval); `windows/scripts/install-windows.ps1` removes the Mark of the Web, which is what SmartScreen keys on. Optional self-signed signing: secrets `WINDOWS_SIGN_PFX_BASE64` / `WINDOWS_SIGN_PFX_PASSWORD`,
helpers `make-signing-cert.ps1`, `trust-signing-cert.ps1`; `defender-exclusion.ps1` is a last-resort helper for one folder. Windows 11 Smart App Control in enforcement mode can still block unknown apps outright. See `WINDOWS.md`, section "Signing, SmartScreen and antivirus".

**What was actually verified (sandbox, not Windows).** The shared files compile on a plain JVM with the shim; 376 tests passed (360 of the phone app's, 16 Windows-specific); a Linux build of the same engine sources carried a SOCKS5 round trip through `DpiEngine`; the queue ran a fake `yt-dlp` end to end;
`ciadpi.exe` cross-compiles with mingw and carries its metadata; the four PowerShell scripts parse with the real parser and `install-windows.ps1` ran on Linux PowerShell (checksum accepted and rejected); the workflow's bash steps were syntax-checked and its fetch and packaging steps run locally
(real downloads of yt-dlp, qjs and ffmpeg). **Never run or compiled:** the Gradle build, the Compose screens (`desktop/ui/`, `Main.kt`: syntax-checked only), the MSYS2 step on the real runner, `ciadpi.exe` on Windows (wine crashed inside the sandbox), the real yt-dlp against YouTube.

**CI history.** First real run (patch 73): the fetch step failed with "yt-dlp.exe checksum mismatch" where the two hashes differed by a leading backslash: on the Windows runner `RUNNER_TEMP` is `D:\a\_temp` and GNU `sha256sum` prefixes its line with a backslash when the file name contains one. Fixed in patch 74 (strip the prefix, `cygpath -u`);
reproduced and verified in the sandbox first. Second real run (46122618608): reached the packaging step (reported) and failed with `sha256sum: 'Kinescope-*': No such file or directory`: the step sets `MSYS_NO_PATHCONV=1`, so `7z` (a Windows program) got a POSIX path and the ZIP did not land in the release folder. Fixed in patch 76 (`cygpath -m` for 7z, ZIP verified at once, workspace-relative `dir` output for upload-artifact, Windows paths for signtool). Rule: in a bash step on the Windows runner, every path given to a Windows program must be a Windows (or mixed) path, and MSYS_NO_PATHCONV=1 removes the automatic conversion. Unproven from there on: send the log of the next failing step.

**Patches.** 68 foundation (build, shim, shared core, engine host, journal, strings, tests) - 69 downloads (tools, runner, queue, library, settings) - 70 bypass (check, route, browser launcher, upkeep) - 71 screens, tray, autostart - 72 release workflow and notices -
73 portable-first distribution, install script, optional signing, engine metadata - 74 CI checksum fix - 75 documentation. Rules that bit during this program: a patch that replaces a file shipped by an earlier patch of the same series needs a version chain (hash of the expected old version plus the hashes of later versions) or the series stops being idempotent;
a CI step can be reproduced locally by extracting its `run:` block and running it with a backslash-named `RUNNER_TEMP`.

**Sandbox toolchain for this work (it is not Gradle):** kotlinc 2.2.20 (GitHub releases), JUnit 4.13.2 + hamcrest and Android's `org.json` (`libandroid-json-org-java`) via `apt-get download` + `dpkg -x`, `gcc-mingw-w64-x86-64`, PowerShell for Linux (GitHub releases tarball). Maven Central is not reachable.
Run the shared tests from `app/` with `-Xfriend-paths` for the compiled main classes (the tests use `internal` members).

## Architecture in one page

- **Journal first.** `DownloadJobStore` (an `AtomicFile` JSON journal) is the source of truth across process
  death; a job is persisted before the foreground service is dispatched. `DownloadQueueBus` is only the live
  `StateFlow` projection for the UI. After process death a non-terminal job returns as `INTERRUPTED` and needs an
  explicit Resume; nothing restarts a transfer by itself. The site of a job is derived from its canonical URL
  (`StoredDownloadJob.mediaSource`), so the journal has no site field; the journal key is `mediaId` (the bare
  YouTube id, `ig:<shortcode>` or `igs:<token>`).
- **One worker.** `DownloadService` runs a single serialized worker with per-job workspaces; it owns the service lifecycle and the order of a job's steps, and delegates to `DownloadNotifier`, `JobLifecycle`, `RecoveryChain` -> `RouteLadder` -> `YtDlpRun`, and `DownloadPublisher` (each a `ContextWrapper` around the service). Pause keeps partial
  files, Resume reuses them, Stop deletes the workspace. `EngineController` is the one lock around yt-dlp/ffmpeg
  initialization, execution and self-update. Publication is two-phase through `MediaStorage` (`IS_PENDING`
  committed before the private source is deleted; the byte copy is verbatim, so a bad video was already bad when
  yt-dlp produced it). Queue lifecycle shown to the user: Queued, Preparing, Downloading, Finishing, Processing,
  Saving, then the file appears in Library (`CJM.md`, "Patch 36").
- **Links.** `MediaUrlParser` is the single entry point for typed, pasted and shared text; it delegates to the
  strict `YouTubeUrlParser` and `InstagramUrlParser` (exact host allowlists, canonical form, tracking parameters
  dropped, playlists/profiles/stories rejected). `InstagramShareResolver` follows only the HTTP redirect of
  `instagram.com/share/...` links (no body read, no cookie sent, every hop re-validated).
- **Recovery, YouTube.** A bounded chain: plain run, nightly yt-dlp refresh, web_safari over IPv4, android_vr
  logged out; failures that only a sign-in can fix park the job as a resumable Pause. The route ladder
  (`BypassRoutes`, `ChainPlanner`, `RouteScoreboard`) moves between verified bypass strategies and the direct route;
  `RunMonitor` judges a run from yt-dlp's own output and received bytes (stall, slow route).
- **Recovery, Instagram.** The plain run, then at most one retry after a nightly refresh, only when
  `DownloadErrorClassifier.isRecoverableInstagram` says it can help. A login-required Reel parks as PAUSED
  (`FailureKind.INSTAGRAM_LOGIN`) and signing in resumes it. Format: H.264 first (`InstagramFormats`), because
  yt-dlp ranks the VP9 DASH streams (the only labelled ones) above the unlabelled H.264 files and a VP9 MP4 can
  play as sound with a black picture. Output name `<uploader> - <id>`.
- **Sessions.** Optional signed-in WebView sessions for YouTube and Instagram. `WebSessionLoginScreen` (one screen,
  driven by a `WebSessionSite`) captures the WebView cookies; `CookieJarFile` writes the Netscape file yt-dlp reads
  with `--cookies`; `YouTubeAuth` / `InstagramAuth` own the files and flags. No password is seen or stored. YouTube
  uses a user agent without the `; wv` marker (Google rejects it); Instagram uses the stock one.
- **Bypass.** A vendored MIT ByeDPI C engine (`app/src/main/cpp/byedpi/`, unmodified) behind Kinescope's own JNI
  glue. Its C globals force one engine per process: `:dpi` (searches and downloads, one at a time) and `:dpi_vpn`
  (the YouTube-only `VpnService` tunnel through `hev-socks5-tunnel`). `DpiStrategyParser` is an allowlist (no listen
  address, file path or connect target); never weaken it. `DpiSearchService` runs the strategy search as a
  foreground service and steps aside while a download holds the engine (`DpiSearchController.holdForDownload` /
  `releaseDownload`, released in a `finally`). The tunnel also watches the YouTube app's own traffic through the
  bridge counters (`TunnelFlow`, patch 44): three 10 s windows in a row in which the app sends and almost nothing
  comes back switch the strategy, because the 30 s engine probe cannot see a failure between the app and the engine.
- **Diagnostics.** `AppLog` is a rotating private journal: one line, `key=value` tokens, under 220 characters, no
  URLs, no cookies; `DiagnosticSanitizer` redacts URLs, YouTube and Instagram cookie values and private paths;
  `DiagnosticReport` adds the header for Settings -> Copy report. Backup is disabled.
- **UI.** Home (bypass dashboard, its "Watch YouTube" button, banners, the hints panel), Queue (its own screen since patch 52), Add (`+` opens it only when
  the clipboard holds no link; a shared link lands there too), Library (its own screen since patch 51), Settings, Logs (Settings -> Diagnostics; five taps on the
  Settings icon still open it), sign-in screens. English default, Russian in `values-ru`; every string exists in both.
- **Adaptive layout (patch 41).** One APK for phones, tablets and Android TV. `AdaptiveRoot` classifies the window
  (`adaptiveSpecFor`, Material breakpoints 600/840dp) and provides `LocalAdaptive`; screens read it. Phone in
  portrait: bottom bar, one column. Medium/expanded windows (patch 48: never a compact-width one, however short): a
  navigation rail with labels and, when 700dp of content fits, two panes (Settings: general |
  bypass; since patch 52 Home is one centred column of at most 640dp). TV (device report or Settings -> Interface override): rail with labels, an edge margin of 0-5% of the
  window (a setting, default 5% = 48dp x 27dp on 960x540dp), text x1.15, a `FocusRing` around every control, no
  touch-only gestures. Heights of the controls the layout sizes itself are tokens (`controlHeightDp`, `headerHeightDp`)
  used as MINIMUMS: never give a button with text a fixed `height`, and put a group of buttons in a `FlowRow`, not a
  `Row`. The bottom bar and the rail are one component (`NavEntry`, `NavButton`, `GlassStrip` in `AppChrome.kt`). Automatic TV detection is the pure `looksLikeTelevision` (TV UI
  mode, leanback, or no touch screen unless the device is PC-type, patch 49). A new composable that can be focused must be wrapped in `FocusRing`; layout decisions go
  through `AdaptiveSpec`, not through ad-hoc `if (isTv)` checks. `AppFrame` is ONE structure for every layout
  (a Scaffold with empty bars in the rail layout, a Row, a Column, a single call of the screen content): a
  second branch around the content would rebuild every screen when a phone is rotated.
- **Home dashboard (patch 45, redrawn in patches 51, 52, 55 and 58).** The hero card on Home (`BypassDashboard`) shows the YouTube bypass
  with ONE tunnel switch, its strategy position and `TunnelTraffic.verdict`, then a **heartbeat line** (`HeartbeatLine`, `DashPulse`): green
  and pulsing for measured traffic, red and flat for a lost connection, muted and flat when off or starting. There is no speed and no stars.
  Under the tunnel row is the automatic switch. Patch 58 supersedes the October no-picker decision: automatic off pins the actual active tunnel
  line when known (otherwise the chain head) and reveals a drop-down with exactly five choices from `StrategyRank.manualChoices` for the current
  class, labelled by flower name and rating. The full paged expert list remains last in Settings. A Home or Settings pick writes the same per-class
  `DpiPrefs.pin`; automatic on lifts it. A manual pick applies at the next tunnel start; a later real failure still rotates away.
  Below the card: **Watch YouTube** (`onOpenApp`) and, after the banners, the **hints panel**. The queue is not on Home. `+` downloads a valid
  clipboard link or opens Add. The DOWNLOADS switch remains in Settings only. Preferences are snapshots invalidated by searches, tunnel state,
  active-line/router-event flows, connection class and local picks. The heartbeat respects the system animation setting (`design.md`, rule 6).
- **Strategy names (patch 51, flowers since patch 59) -- THE RULE.** Every strategy has a flower name from `R.array.strategy_flowers` (EN and RU, 100
  flowers, the 72 most popular first). A strategy takes the FIRST palette flower no other known strategy has, in the order strategies
  are first met (the Wi-Fi priority ones, built-ins, then the community list); the assignment is stored as a palette position (`DpiPrefs.nameBook`, `StrategyNames`) and never
  changes while the strategy stays in the list; a strategy that leaves the list (and is not in the chain or pinned) frees its
  flower; the palette is append-only (never reorder or remove, add at the end in both languages with equal counts; the unit test
  and lint check it); beyond the palette a number is added ("Rose 2"). Patch 59 renamed colours to flowers in place, once: positions did not move. Names are shown in Home's five-entry manual menu and the full Settings picker.
- **The strategy list mirrors its source (patch 51).** `DpiStrategyStore.candidates` = built-ins + (the downloaded community list
  if there is one, else the bundled snapshot), never both (`mergeStrategyLists`). Source today: 60 strategies; built-ins: 12.
- **First install and updates (patches 51 and 55).** `AppUpdate.onProcessStart` (in `YtOfflineApp`) compares the version code with the last
  seen one: a fresh install and an update are treated alike. yt-dlp is refreshed at once (`YtOfflineApp`); the community strategy list is
  refreshed once per app version and every 30 days by `AppUpdate.refreshStrategyListIfDue` (patch 64). Whether the STRATEGIES are tested is decided by the
  network (patch 64, `LaunchUpdate`): the first launch after an install, the first launch on mobile data, a launch on a Wi-Fi network (SSID) not seen
  before; on a network already updated on, nothing runs. That update is the list, yt-dlp, then the refresh (`DpiSearchService.startUpdate`: ways in random order until three
  are confirmed at 85 or more, `SearchGoal.REFRESH`), quiet; a download that starts meanwhile uses what is stored. Patch 65 removed the per-version class checks
  and the mandatory first check. A check ends at its goal or when the list runs out (patch 62: `SearchGoal.GOOD`, 3 strategies that work and score 80 or more; Settings -> Test
  strategies has no goal and tests the whole list). `MaintenanceSchedule` keeps the 30-day calendar of yt-dlp and the list.
- **The app behind "Unblock YouTube" (patch 51).** `Settings.getYoutubeApp` (default the official YouTube app) is opened by
  `YoutubeApps.open` and is the one app `BypassVpnService.buildAppTunnel` lets through; Settings lists the apps that open youtube.com
  links (manifest `<queries>`). A browser opens the YouTube site; its whole traffic goes through the tunnel while it runs.
- **Power saving (patch 51).** `BatteryOptimization`: the system exemption dialog (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, sideload-only), then
  the list of apps' settings, then the app's system page. A pop-up on the second launch (once) and a Settings section.
- **Learned strategies (patch 46).** `StrategyMemory` (pure) keeps, per strategy, faded sums of
  good and bad evidence: a finished download or a `tun proven` window counts 1.0 good, a failure while another route finished the job 1.0 bad (it weighs double in the score), and all
  evidence halves every week (patch 53: only real use is recorded here; what a search found is the test half of the rating). `DpiPrefs.promoteVerified` (success) and `DpiPrefs.quarantine` (failure) feed it,
  `DpiBypass.applySearchResults` adds the search's own findings, and `ChainPlanner.merge` / `promote` put the
  learned-good strategies into the chain and order the pool by score, so the fallbacks are in order of how well they
  have worked (the chain holds six). The record is one preference string per connection class (`DpiPrefs.learned`; patch 53).
  `DpiPrefs` makes the chain, quarantine and record changes take turns with one lock; the chain size is `ChainPlanner.MAX_CHAIN`.
  Patch 55 retired the 25-day quiet re-check of this patch (`MaintenanceSchedule.isDue`, `MODE_BACKGROUND`, the metered-network wait).

- **Strategy router (patch 53).** Full account: `STRATEGY_ROUTER.md`. Everything about a strategy is kept per connection class
  (`NetClass`: Wi-Fi/Ethernet, or mobile data and metered Wi-Fi): the verified chain, the pin, the proven strategy, the quarantine, the
  learned record and the last test results. The Wi-Fi class uses the pre-patch-53 preference keys (no migration); mobile has `_mobile`
  keys. `StrategyRating` blends the last test (fading, 14-day half-life) with real use (`StrategyMemory`) into one 0-100 rating; the
  order of every chain and of the class's whole ranking come from it. `StrategyRouter` decides the chain after a search, a success
  (`afterSuccess`: the winner leads), a failure (`afterFailure`: the loser moves down at once) and for a class with no chain (`seed`:
  it borrows the other class's, marked `seeded`, time 0). `NetClassWatcher` follows the default network; `BypassVpnService`
  reconnects on the new class's chain after the class has differed for four 500 ms ticks (`NetSwitch`), without counting it as a
  failure; `RouteLadder` and `RouteScoreboard` work per class. A search whose connection changed class is dropped
  (`DpiBypass.recordSearch`). Not confirmed on a device.
- **Strategy router, patches 54 and 55.** Full account: `STRATEGY_ROUTER.md`. (1) *Reach verdict* (`DpiBypass.reach`, `Reach`): a failure at the
  CONNECT stage with SOCKS reply 0x03/0x04 (`StageResult.isReachFault`) means the engine could not reach the host, which says nothing about the
  strategy; the same strategy is retried with the engine's `-X` (IPv4 only), a pass is remembered per class (`DpiPrefs.ipv4Only`, applied by
  `DpiEngine`), a second failure is NO_ROUTE (a message, a direct DNS/TCP line per IP family in the log, nothing stored or blamed). Results made
  only of such faults are not stored (`StrategyResult.connectFault`, `DpiBypass.withoutReachFaults`). (2) *Goal-bound searches*
  (`SearchGoal`: `STANDARD` 5 working + 3 perfect for the first check, the check after an update and Settings -> Test; `QUICK` 2 working for a
  tunnel that is starting and has nothing that works): `DpiBypass.search` walks `searchOrder`, the current chain and then `StrategyRank`
  order. (3) *Ranking* (`StrategyRank`, derived from ratings and test times, not stored): good evidence, never tested, did badly with the
  last failure at the very bottom; the last 15 of the ones that did badly and were tested less than 75 days ago are frozen and come last.
  (4) *The refresh* (`RandomCheckPolicy`, `RandomCheck`; patch 64/65): every candidate in random order, not the one in use, not frozen, until three are confirmed at 85 or more;
  a pass joins the chain by rating, a failure leaves it (`DpiPrefs.removeFromChain`) and sinks to the bottom of the ranking. Started by Home's button (`ForceRefresh`) and by the automatic
  update (`LaunchUpdate`); the twice-a-day calendar and the tunnel's own trigger no longer exist. Not confirmed on a device.

- **Recreation (patch 48).** `MainActivity` keeps `uiMode` out of `configChanges` on purpose (the system-bar icon colours
  are set once in `onCreate`), so a dark-mode or language change recreates the activity. The current screen, the typed
  link, the quality, the folder text and the strategy list's open state are `rememberSaveable`; the launching intent is
  handled only when `savedInstanceState == null`. State that should survive that goes in `rememberSaveable`, not `remember`.

## File map

All runtime Kotlin lives in `app/src/main/java/com/kinescope/app/`. `DocumentationTest` fails the unit-test run if
this list misses a source file; keep it complete.

Downloads and queue
- `DownloadService.kt` -- the foreground single-worker queue: Android service lifecycle, command handlers, worker thread, the order of one job's steps (`runJob`), the public companion API, Android 15 timeout.
- `JobLifecycle.kt` -- `JobLifecycle` (journal/queue transitions, honored Pause/Stop), `JobControls`, `ControlAction`, `ControlledStop`, `AlreadyHandledFailure`.
- `RecoveryChain.kt` -- `RecoveryChain` (the bounded attempt chain) and `RecoveryProfile`.
- `RouteLadder.kt` -- `RouteLadder` (bypass route ladder, wait for a strategy search).
- `YtDlpRun.kt` -- `YtDlpRun` (one yt-dlp execution with the stall/slow watchdog) and the `Bypass*Exception` types.
- `DownloadPublisher.kt` -- output selection and the two-phase MediaStore commit.
- `DownloadNotifier.kt` -- foreground and completion notifications.
- `DownloadErrors.kt` -- `friendlyDownloadError`, the user-facing failure text.
- `DownloadJobStore.kt` -- durable journal, process-death normalization, workspaces.
- `DownloadQueueBus.kt` -- live job/progress projection; `JobState`, `FailureKind`.
- `DownloadErrorClassifier.kt` -- pure classification of yt-dlp failures (YouTube and Instagram).
- `QualityPresets.kt` -- stable quality ids and bounded yt-dlp format selectors (H.264 + AAC first).
- `RunMonitor.kt` -- judges a running yt-dlp process (phase, speed, stall).
- `EngineController.kt`, `YtDlpUpdater.kt` -- the yt-dlp/ffmpeg lock; nightly update wrapper.
- `MediaStorage.kt` -- MediaStore publish/list/delete, MIME from the real output.
- `Settings.kt` -- SharedPreferences for quality, storage folder history, update timestamp, interface mode.
- `AppIntents.kt` -- notification tap target (brings the single-task activity to Home).
- `YtOfflineApp.kt` -- `Application`: journal recovery, engine readiness, update cadence, crash log (main process only).

Links and sites
- `MediaSource.kt` -- `MediaSource`, `StoredDownloadJob.mediaSource`, `InstagramFormats` (selector).
- `MediaUrlParser.kt`, `YouTubeUrlParser.kt`, `InstagramUrlParser.kt`, `InstagramShareResolver.kt` -- link handling.
- `CookieJarFile.kt`, `YouTubeAuth.kt`, `InstagramAuth.kt` -- cookie parsing/writing and the two sessions.
- `WebSessionLogin.kt` -- the shared WebView sign-in screen and the two `WebSessionSite` definitions.

UI
- `MainActivity.kt` -- the activity, `AppSection`, `KinescopeApp` (state, navigation, handlers).
- `AdaptiveLayout.kt` -- window classification (`AdaptiveSpec`, `adaptiveSpecFor`), TV detection, `InterfaceMode`, `LocalAdaptive`, `AdaptiveRoot`, `FocusRing`.
- `AppChrome.kt` -- `AppFrame` (top bar + bottom bar, or header + navigation rail; five destinations since patch 52: Home, Queue, `+`, Library, Settings), responsive column.
- `HomeScreen.kt` -- Home: the bypass dashboard slot, the banners (errors, sign-in), the strategy groups card and the hints panel; one column, or two panes (dashboard + banners | groups + hints) on a wide window since patch 56.
- `QueueScreen.kt` -- the download queue as its own screen (patch 52): the full list, Pause / Resume / Stop per row, the empty text; patch 64: the default-format chips at the top and a format button per row (`DownloadService.changeQuality`).
- `GraphicsMode.kt` (Windows) -- patch 94: "Simple graphics": picks the library's software renderer before the first window when asked, never over a value the person set; the interface helpers are in `Fluent.kt` and the pure rules in `FluentSpec.kt`.
- `OutageGuard.kt`, `DnsCompare.kt` -- patch 93: a check that finds almost nothing across many families records no failures and removes nothing from the chain; the `dns-cmp` log line compares the phone's lookup with a public resolver.
- `UpdateChain.kt` -- patch 92: the order after an install or an update (the list, then yt-dlp, then the check of every strategy; a failed step does not stop the chain); the full pool is `RandomCheckPolicy.fullPool`.
- `StrategyCluster.kt` -- patch 91: the family of a strategy line (leading method plus sni / auto / quic flags).
- `StrategyPosterior.kt` -- patch 91: the Beta posterior behind every rating (preset and family as prior, one half-life, evidence cap, lower quantile) and `QuarantinePolicy` (10 min, 30 min, 2 h, 6 h).
- `PowerCircle.kt` -- patch 90: the big round power button at the top of the Home card (one control, one meaning per state; `dashPower` in `BypassDashboardModel.kt` decides look and tap).
- `BypassDashboard.kt` -- the Home hero (patch 64: no tunnel switch; `TunnelStatusBar` below "Watch YouTube"): automatic-selection switch, network class, tunnel health/traffic, the router's last change, the refresh button, the conditional five-entry manual menu (patch 58) and "Watch YouTube".
- `StrategyGroups.kt`, `StrategyGroupsCard.kt` -- the pure model of the Wi-Fi / mobile group lines (`GroupState`, `RandomLast`) and the Home card that draws them (patch 56); `agoText` (relative time) lives in the card file.
- `LibraryScreen.kt` -- the library of finished downloads as its own screen (patch 51).
- `BypassDashboardModel.kt` -- pure rules of that card (`bypassDashboardModel`, `DashPulse`) and the shape of one heartbeat (`heartbeatSample`).
- `HeartbeatLine.kt` -- the heartbeat line under the YouTube switch (patch 55): Canvas drawing, driven by `withFrameNanos`, still when the system's animations are off.
- `HintsPanel.kt` -- the hints panel (patch 55; 80% opaque with a border since patch 56), at the bottom of Home's column or in its right-hand pane.
- `QueueAndLibrary.kt` -- the queue-job row (a Stop button on every device since patch 52), the library-file row and the library file actions.
- `QuickAddScreen.kt`, `SettingsScreen.kt`, `LogsScreen.kt` -- the Add, Settings and Logs screens.
- `BypassSettings.kt`, `StrategyPicker.kt` -- the bypass section of Settings and the manual strategy list.
- `YoutubeApps.kt`, `YoutubeAppSettings.kt` -- the app behind "Watch YouTube": the candidates, the choice, opening it; its Settings section (patch 51).
- `BatteryOptimization.kt` -- the power-saving exemption: intents, the pop-up rule, the dialog and the Settings section (patch 51).
- `StrategyNames.kt` -- the flower names of the strategies (pure rule + the name book) (patch 51, flowers in patch 59).
- `AppUpdate.kt` -- fresh install / update classification (patch 51) and the once-per-version community-list refresh (patch 55).
- `KinescopeSwitch.kt` -- shared Material 3 switch with explicit orange-on and gray-off tokens in both themes.
- `Theme.kt` -- Material3 tokens, Inter/Lora via the Google Fonts provider, shapes (`design.md`).

Network bypass
- `DpiNative.kt`, `DpiEngineService.kt`, `DpiEngine.kt` -- JNI binding, the `:dpi` host service, the bind/start/close client.
- `DpiStrategies.kt` -- allowlist parser and built-in strategies; `DpiStrategyStore.kt` -- bypass preferences (`DpiPrefs`: per connection class the verified chain, pin, quarantine and learned record; the shared upkeep calendar).
- `DpiSearch.kt`, `DpiSearchService.kt` -- the strategy search (`SearchGoal`, `StrategyResult.works` / `perfect` / `connectFault`) and its foreground service/controller (modes manual, initial, check, test, random; `RandomCheck` and `RandomReport`, patches 55-56); `DpiResultsStore.kt` -- last test results.
- `DpiBypass.kt` -- glue used by downloads and Settings (active chain, health check, `reach` verdict, `searchOrder`, applying results).
- `ChainPlanner.kt`, `BypassRoutes.kt`, `RouteScoreboard.kt` -- pure ordering rules for strategies and routes.
- `NetClass.kt`, `NetClassWatcher.kt` -- the connection class (Wi-Fi / mobile data), the rule for when the tunnel follows a change, and the flow that follows the default network (patch 53).
- `DnsFallback.kt` -- patch 63: `DnsWire` (a plain UDP DNS A query and its answer, pure) and `DnsFallback` (when the phone's name lookup is broken the checks connect through the engine by address; remembered addresses, then 1.1.1.1 / 8.8.8.8; a 10-minute mode); `connectToHost` in `NetworkCheck.kt` is the one place that chooses.
- `TunnelProbe.kt` -- patch 63: `ProbeJudge` (a failed engine probe yields to real traffic seen in the last 35 s and to a dead name lookup).
- `LogRetention.kt` -- patch 63: the 240-minute window of the log (`epoch-ms TAB text` lines, pruning rules).
- `LaunchUpdate.kt` -- patch 64: when the app updates itself: `NetworkKey` (hashed network names), `LaunchUpdatePolicy` (pure), `NetworkIdentity` (Wi-Fi name with the location permission, else gateway + subnet), `LaunchUpdate` (state + `plan`). `WifiNamePrompt.kt` -- the one-time question about the Wi-Fi name (replaces patch 63's first-launch question).
- `ForceRefresh.kt` -- patch 64: the never-locked refresh: pause downloads, stop search and tunnel, refresh (`RefreshKind.GOAL` / `FULL`), restore. `DownloadService` gained `ACTION_PAUSE_ALL` and `ACTION_CHANGE_QUALITY`; `BypassVpnService` gained `ACTION_REBUILD` and `yieldToSearch`.
- `LibraryPlayers.kt` -- patch 64: the app that opens a library file, per kind (video / audio), and its Settings section. `TunnelDnsSettings.kt` -- patch 64: the DNS picker of the tunnel (`TunnelDns` presets are in `PrivateDns.kt`).
- `StrategyLedger.kt`, `DpiLedgerStore.kt`, `StrategyReport.kt` -- the long strategy record (pure rules and their tests in `StrategyLedgerTest`; the preferences file `kinescope_dpi_ledger`) and the text of the Strategies section of the Logs screen (patch 62).\n- `RandomCheck.kt`, `LaunchUpdatePolicy.kt` -- the refresh of the strategies (random order, goal 85+) and the pure rule of when the app updates itself (patch 79; moved out of `DpiSearchService.kt` and `LaunchUpdate.kt`, shared with the Windows build).
- `StrategyShare.kt` -- the short good/bad list of the Strategies section of the Logs screen (patch 78; pure, `StrategyShareTest`; shared with the Windows build).
- (removed in patch 88) `StrategyVerdict.kt` -- the best/worst rule of the strategy report (patch 85; a Wilson lower bound over weighted attempts: `v=top` / `v=out`, the `#best` / `#worst` digest, the `tag=preset|excluded` marks; pure, `StrategyVerdictTest`; shared with the Windows build). `tools/strategy_cut.py` applies the same rule to many reports (STRATEGY_ROUTER.md 7g).
- `StrategyRating.kt`, `StrategyRouter.kt` -- the pure rating (last test + real use) and the router policy (the chain, `StrategyRank`, `RandomCheckPolicy`, `ClassCheckPolicy`); see `STRATEGY_ROUTER.md` (patches 53-55).
- `StrategyMemory.kt` -- pure record of which strategies really carried traffic (real outcomes only since patch 53; fading score, text form); `MaintenanceSchedule.kt` -- pure calendar of the yt-dlp update (25 days) and the day length the other calendars count in.
- `NetworkCheck.kt`, `NetworkState.kt` -- layered reachability probe through the engine; third-party VPN detection; the connection class (patch 53).
- `ProbeSites.kt`, `HttpBodyJudge.kt` -- patch 57: the real hosts a strategy is judged against (`SITE_HOSTS`, `VIDEO_EDGE_HOSTS`: hostnames only) and the pure rule that says a response arrived IN FULL (fixed length, chunked or read to the end; a body cut short is `TRUNCATED`); used by `NetworkCheck.coverageViaBypass`.
- `PrivateDns.kt`, `TunnelConfig.kt` -- patch 57: whether the phone has a Private DNS host name (the tunnel then adds no DNS server) and the pure text of the bridge's configuration (IPv4 only).
- `TunnelStartupPolicy.kt` -- checks verified route health before activation and only learns failed candidates after a successful fallback.
- `TunnelRecovery.kt` -- pure transport recovery (`TransportRecovery`), failure-restart candidate exclusion (`TunnelRotation`, patch 58), the limits on strategy switches (`RotationLimits`, patch 59) and the router event Home shows (`RouterEvent`).
- `BypassVpnService.kt` -- `BypassVpnController` and the YouTube-only `VpnService` (`:dpi_vpn`).
- `TunnelLifecycle.kt` -- patch 60: the pure rules that keep the tunnel up (`TunnelLifecycle.onStartRequest`, `StartRetry`, `MonitorErrors`, `ResumePolicy`) and `BypassResume`, the "the user wants the bypass on" flag that survives a kill of the app process.
- `TunnelStall.kt` -- patch 59: the seven-second rule, a pure judge of the YouTube app's traffic read once a second from the bridge counters (`TunnelStall.step`: an episode opens when the app sent and nothing came back, closes as working at 16 KB, is stalled at 7 s).
- `TunnelFlow.kt` -- pure judge of the YouTube app's traffic through the tunnel (idle / flowing / one-way, from the bridge counters) and the snapshot the dashboard reads (`TunnelTraffic`: verdict and place in the chain; no speed since patch 55).
- `app/src/main/java/hev/htproxy/TProxyService.java` -- JNI contract of the vendored `hev-socks5-tunnel`; `app/src/main/cpp/` -- ByeDPI sources, `dpi_jni.c`, `CMakeLists.txt`; `app/src/main/jniLibs/` -- the tunnel library with its license and provenance.

Diagnostics
- `AppLog.kt`, `LogFormat.kt`, `DiagnosticReport.kt`, `DiagnosticSanitizer.kt`.

Tests (`app/src/test/java/com/kinescope/app/`, pure JVM, run by `testDebugUnitTest`) cover link parsing, error
classification, the cookie file, the route and chain ordering, the run monitor, the log format, the strategy
parser/search/ranking/store, the network probe, the privacy redaction, the window classification and the Home dashboard model. Build and release: `.devcontainer/setup.sh`
(pinned Android command-line tools), `.github/workflows/build-release.yml` (the only CI, manual, signed release),
`RELEASE.md`.

## Facts verified against sources (do not re-derive)

- `youtubedl-android` 0.18.1 calls the progress callback for stdout lines only; yt-dlp's retry warnings and
  errors go to stderr. Its progress regex needs `ETA mm:ss`, otherwise progress and ETA stay -1. It adds
  `--js-runtimes quickjs:<path>` itself, so YouTube's JS challenge is solved on the device, CPU-bound and silent.
  `UpdateStatus` has the values `DONE` and `ALREADY_UP_TO_DATE` (read in the library's master source).
- The strategy engine keeps C globals, so each engine needs its own process; a search and a download conflict,
  which is why a background search yields to a download.
- Play Protect's "App blocked" dialog is documented only for internet-sideloaded apps that declare `RECEIVE_SMS`,
  `READ_SMS`, a notification listener or an accessibility service. Kinescope declares none and CI fails if that
  changes. Android developer verification is the other candidate (`RELEASE.md`).
- yt-dlp 2026.08.19 (Instagram): logged-in extraction reads the `sessionid` cookie and the media-info API and
  needs no impersonation; logged-out extraction wants curl_cffi, which `youtubedl-android` does not bundle (the
  only prebuilt bundle found is a paid fork). Its URL pattern excludes `/share/` and `/reels/audio/`. A dead
  session logs "account cookies are no longer valid" and then "empty media response". DASH video streams are
  labelled VP9; the progressive H.264 files have no codec label (yt-dlp issue 12394).
- `DpiBypass.activeChain` returns the verified chain when `DpiPrefs.isEnabled` is on OR the YouTube tunnel is active, so
  while the tunnel runs the downloads preference has no effect (Settings locks the switch then; the Home dashboard
  shows it on and locked). `RouteLadder` reads the chain once per attempt, so changing the preference never affects a
  download that is already running.
- Log format: `HH:mm:ss.d L tag message | err="..."`, legend in every report header. Tags: dl, byp, srch, vpn,
  job, eng, upd, auth, ui, lib, media. Keys: `j` job (8 hex), `p` yt-dlp profile, `src` site (`yt`/`ig`), `fmt`
  chosen format ids, `r` route (`s2/4` = strategy 2 of 4), `chk` live check, `hb` heartbeat, `end` run summary,
  `rotate` tunnel strategy switch. Patch 46 adds `tun proven`, the header tokens `learned=` and `search_age=`, and
  `#learn` lines (place in the chain, ok/bad weights, score). Patch 53 replaces `learned=` and `#learn` with `cls=`, `seeded=`, `rated=`, `#rate`
  and `#other` (`STRATEGY_ROUTER.md` section 9) and adds `net=` to the route, tunnel and ladder lines.

- Patch 54, read from the vendored ByeDPI source (`proxy.c`, `main.c`): `resolve()` calls `getaddrinfo` with `AF_UNSPEC` (or `AF_INET` when
  IPv6 is off) and `AI_ADDRCONFIG`, and copies only the FIRST address it returns; a failed lookup is reply 0x04 (`S_ER_HOST`); a connect error maps
  to 0x05 (refused), 0x04 (`EHOSTUNREACH`, `ETIMEDOUT`) or 0x03 (`ENETUNREACH`). `-X` / `--no-ipv6` sets `params.ipv6 = 0` (the option string is built
  from the option table, so it is accepted). The tunnel's `hev-socks5-tunnel` sends IP literals, so only by-name connects (the health check,
  yt-dlp's `socks5h`) go through that lookup.
- Patch 55, read from the androidx source (main): `lightColorScheme` / `darkColorScheme` take `surfaceContainerLowest` .. `surfaceContainerHighest`,
  `surfaceDim`, `surfaceBright`, `outlineVariant`, `inverseSurface`, `inverseOnSurface`, `inversePrimary` and the `secondary*` / `tertiary*` roles;
  material3 exposes `animation` as an api dependency and `foundation` (`Canvas`) with it, but the heartbeat uses only `withFrameNanos` from the
  runtime, so it does not depend on that.
- Patch 48, read from the androidx source (main): `FlowRow` is still `@ExperimentalLayoutApi` (opt in with
  `@OptIn(ExperimentalLayoutApi::class)`); `widthIn` uses `enforceIncoming`, so it must come BEFORE `fillMaxWidth`
  (after it the cap changes nothing); `Modifier.selectable(selected, enabled, role, onClick)`, `animateScrollBy`,
  `LazyListState.canScrollForward` / `canScrollBackward`, `layoutInfo.viewportSize`, `Key.DirectionDown`,
  `KeyEvent.key` / `.type` and `Modifier.onKeyEvent` exist with the shapes used. Put `onKeyEvent` BEFORE `focusable()`
  in the chain so it sees the keys of the focused node below it.
- Patch 50: an activity with no `android:theme` gets `Theme.DeviceDefault.Light.DarkActionBar` for a modern target SDK
  (a dark native action bar with the activity label); `Theme.DeviceDefault.Light.NoActionBar` exists in the framework.
  The app's theme is `Theme.Kinescope` (`res/values/themes.xml`); its window colour must equal the Compose background
  (`ThemeResourcesTest`). A new activity needs no theme of its own: the application theme applies.
- Patch 56, read from a device report and the code: a stop the user asks for leaves no `tun end` line (`logTunnelTotals` runs only when no stop was requested)
  yet the monitor thread can still see the closed bridge (`requestStop` closes the TUN at once), so `monitorTunnel` must look at `stopRequested` before it calls
  anything a failure. In `#rate`, `bad=1.00` together with `quar=1` is a failure recorded minutes ago. `versionCode` comes from the CI run number: a patch does not bump it.
- Patch 57, compared against a clone of ByeByeDPI at `4ca350c` (2026-10-14) and the AOSP / hev sources: ByeByeDPI pins `hufrea/byedpi` at `ba532298`, the SAME commit as `KINESCOPE_VENDOR.txt`;
  its `proxytest_strategies.list` is identical to `dpi_strategies_bundled.txt`; it pins `hev-socks5-tunnel` at tag 2.14.4 (Kinescope: 2.17.1, newer). Its strategy test fetches about thirty real hosts (13
  YouTube names, 19 `rrN---sn-*.googlevideo.com` nodes) and counts a host only when the announced body length arrived; its tunnel is IPv4-only by default, gives the TUN the DNS `1.1.1.1` unless a Private DNS
  host name is set, and writes only `mtu`, `task-stack-size` and `udp` to hev's configuration. `VpnService.Builder` (AOSP, `allowFamily`): with no address, route or DNS server of one family that family is blocked for
  the apps the VPN carries; `addDnsServer`: with none set "the DNS servers of the default network will be used". hev 2.17.1 `hev-config.c`: `tunnel.ipv6` is optional (absent = no IPv6 address configured).
  `LinkProperties.privateDnsServerName` (API 28) is the call ByeByeDPI's own Private DNS check makes; its AOSP text could not be fetched in the session, so that one rests on ByeByeDPI's compiled use.

## How to read the next report

1. `srch done ... pass=N` and the `#top` lines: did the search finish, how good are the best three?
2. For one job: `run` (`src`, `auth`), `ladder`, `chk`, `route`, `slow`, `stall`, `hb`, `end`, and for Instagram
   `fmt`. `ph=js` with a long idle means the QuickJS challenge, not the network. A `fmt` id of the form
   `dash-...vd+dash-...ad` means the VP9 route was taken.
3. `vpn probe` / `vpn rotate`: is the tunnel's strategy holding under load? `#state vpn=1`: a third-party VPN was on.
4. Patch 56: `transport stopped unexpectedly engine=down|up bridge=down|up run=Ns deaths=N fate=restart_same|rotate|stopped_by_user` says which side died and what was
   decided (a stop the user asked for is no longer reported as a failure); `rotate ... why=probe|one_way|transport`; `#group net=wifi|mobile cur=1|0 chain= known= seeded=
   checked=Nh rand=Nh last=works/tested` is one line per strategy group (`chain=0` on the group the phone has not been on is normal); `srch rand ... n=5` is a refresh button
   run, `n=2` an automatic one.
5. Patches 54-55: `#state ... v4only=1` means the engine runs IPv4-only on this class (learned); `chk=due` means this class has not been
   checked for the running app version; `rand=Nh` is the hours since its last random check. `vpn chk ... rc=4` is the SOCKS reply of a failed
   CONNECT; `byp reach net=... none ... dns=ok a4=N a6=N tcp4=... tcp6=...` is the no-route evidence (which IP family connects); `reach ... v4only=learned`
   is the IPv6 fallback working; `srch rand net=... works= fault=` is a random check; `byp start search net= found=` is the start-up search.
6. Patch 57: `tun up ... v6=0 dns=1.1.1.1|system` (system = the phone's Private DNS host name applies; `#state ... pdns=strict|off|unknown` says which); in a search the `pass` lines now carry `cov=A/B edge=C/D cw=[why=count]`: A of B real hosts arrived in full, C of D of them are video-server nodes,
   `cw` the commonest reasons the others failed (`short` = the body stopped before its announced length, `stall` = it stopped arriving, `tls`, `conn_rN` = SOCKS reply N, `timeout`, `reset`, `eof`, `badhead`). Many `conn_r4`
   or `tls` on the edge nodes for EVERY strategy means those node names do not answer from this network (they are cache nodes of particular providers), not that the strategies are bad.

## Key learnings

- **Never write machine-specific config into a tracked file.** An absolute JDK path committed to
  `gradle.properties` worked in one Codespace and broke the first CI run; such settings belong in
  `$HOME/.gradle/gradle.properties`.
- **`applicationId` is fixed** (`com.kinescope.app`); changing it after the first device install is effectively
  irreversible.
- **Verify library APIs against the pinned version's own tagged source**, not a README snippet or a newer
  doc: a Compose BOM version that did not exist, a wrong nested-class assumption (`YoutubeDL.UpdateChannel`) and a
  `painterResource()` crash on an animated framework drawable were each caught only by primary sources. The Compose
  BOM 2024.11.00 pulls Material3 1.3.1; recheck call sites if it is bumped (1.3.1 deprecates
  `LinearProgressIndicator(progress = Float)`; the call sites use the lambda overload since patch 43).
- **A Codespace can carry several JDKs and Gradle has a hard JDK ceiling per version**, failing with a terse
  error; check the release notes early. A GitHub Actions runner is a different, clean environment.
- **XML comments cannot contain `--`**, and an unescaped ASCII apostrophe in a string resource breaks AAPT; the
  patch scripts check both.
- **Application.onCreate runs in every process** (`:dpi`, `:dpi_vpn`); guard process-wide work by process name.
- **Hold/release pairs need a `finally`.** The strategy-search hold taken per download was never released until
  patch 39; a counter test pins the semantics, the `finally` at the call site is what fixes the leak.
- **Move-only refactors are verifiable when the moves are mechanical.** Cut members out by anchor and keep the bodies verbatim (a `ContextWrapper` around the service lets code that calls `getString` or passes `this` as a Context move unchanged), audit the result line by line, and compile before and after. For Compose files without the Compose libraries, compile with name-resolving stubs for every imported symbol and compare the error profiles: a missing import or a `private`-in-file reference shows up as a difference.
- **A layout switch must move the content, not rebuild it.** Compose keeps state by call site: if the screen content
  is composed in two different branches (`if (rail) A { content() } else B { content() }`), crossing the breakpoint
  (a phone turned to landscape, a resized window) discards the state of every screen below, including a WebView
  sign-in. Keep one call site and vary only the siblings around it (patch 42).
- **Focus on TV is not free in Compose.** `Modifier.onFocusChanged` on a parent reports the combined state of the
  focus targets below it: `isFocused` when the nearest one is itself focused, `hasFocus` (without `isFocused`) when
  a descendant is. `FocusRing` relies on that. It is a wrapper composable on purpose: a `@Composable` or
  `composed` modifier factory may draw Compose lint findings (severity not checked) and `lintDebug` is a gate. Read
  from the androidx source (main), not from the pinned tag.
- **Format selection is not neutral.** yt-dlp's default sort prefers a labelled codec; always state the codec you
  want when a site labels only some streams.
- **A failure before the strategy acts is not the strategy's failure (patch 54).** Where a failure happens decides what it says: CONNECT
  with "unreachable" is the route, TLS or HTTP is the strategy. Storing the first as the second rated every strategy 0 on one bad network.
- **A check needs a goal, not a list (patch 55).** Scanning 72 strategies costs minutes and data to prove what five working ones already show;
  most of the list fails fast and cheaply, so the cost is in the passes (about 0.8 MB each), which the goal caps.
- **A gap in the brief goes in the changelog, not in a question (patch 55).** The patch states how each loose phrase was read ("working",
  "100%", "the very bottom", "first toggle of a launch") so the user can correct one rule without redoing the work.
- **A later patch can silently break an earlier patch's idempotency check** when it rewrites text the earlier one
  looked for; run patch chains several times from a clean copy (`AGENTS.md`).
- **`assembleDebug` does not compile the unit tests.** Patch 42 shipped a test that no longer compiled and only
  the release workflow (`testDebugUnitTest`) noticed. The local gate is the full one (`AGENTS.md`).
- **A pinned toolchain must be pinned in the build file.** The NDK was "required" in three docs and installed in
  two scripts, but `ndkVersion` was unset, so AGP's default was what actually built the native code until patch 43.
- `pipefail` plus `yes |` raises SIGPIPE in setup scripts; dot-directories are skipped by some transfer tools
  (`git add -A` from a terminal keeps them).
- **An order written by one rule must not be rewritten by another (patch 61).** The chain was led by the strategy that carried real traffic, then re-ordered by rating alone a moment later, so the lead never lasted. When two
  rules order the same list, the stronger evidence (real traffic) is a leader in BOTH, and a pure function that both call is tested with the report's own numbers.
- **Compare with a working reference before guessing (patch 57).** The user's phone runs ByeByeDPI perfectly; reading its code and its pinned dependencies (the engine commit, the list, the tunnel library) first showed what was already
  identical, so the patch changed only what differed. A "works on my phone" reference is evidence a guess is not: clone it (`git clone --no-recurse-submodules`, then `git ls-tree` shows the pinned commits), do not rely on a zip alone (submodule folders are empty in it).

- **A Windows port reuses logic by shim, not by rewrite.** The phone app's router, ledger and stores run unchanged on a JVM behind a small Android shim and same-named desktop replacements of the few platform-bound types; the compiler is the guard (a shared file that needs
  more Android fails to compile). Cheaper and safer than copying 18k lines of tuned logic, and it keeps both apps ranking strategies by one rulebook.
- **No free trusted code-signing certificate exists for a private repo.** Do not promise "no SmartScreen warning": ship portable + an install script that removes the Mark of the Web, offer your own certificate as an option, and say what cannot be promised (antivirus heuristics, Smart App Control).
- **Reproduce a CI failure before fixing it.** Extract the failing `run:` block and run it in the sandbox with the runner's quirks (backslash paths); the fix is then proven by the same command, not guessed.

## How to resume in a new conversation

1. Export a fresh repomix XML of the repository and attach it; it is the source of truth.
2. Read `CLAUDE.md`, this file, `ROADMAP.md`, `AGENTS.md`; `CHANGELOG.md` for the history of any area you touch.
3. Check the user's latest device or Actions report before changing any `[ ]` in `ROADMAP.md`.
4. If a device gate failed, start there; otherwise do not invent a new implementation phase.
5. Windows app: read `WINDOWS.md` and the section "Windows app" above; the next step is the user's report of the first successful (or next failing) run of the Windows release workflow and of `./gradlew -p windows test`. Do not extend features before those two are green.
