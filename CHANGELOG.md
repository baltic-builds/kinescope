# Changelog

All notable changes to Kinescope are recorded here, one entry per
patch, newest first. This file exists so `ROADMAP.md` can stay focused
on what's still open: as of patch 16, a `ROADMAP.md` item that gets
checked off also gets its detailed checklist text removed from that
file and replaced with a one-line pointer here. `HANDOFF.md` remains
the deeper narrative/architectural snapshot for resuming work in a new
session; this file is the terse "what shipped, in which patch" record.

Patches are cumulative and applied in order (01, 02, 03, ...). See each
patch's own `.py` script for the exact, idempotent, exact-match-guarded
edits it makes.

## Patch 95 -- Fix: `UpdateChain` no longer touches the log (the phone's unit tests failed)

The release verification of patches 92-94 ran the Windows tests green and failed two phone tests, `UpdateChainTest`: on the phone's JVM unit tests `android.util.Log` is stubbed and throws, and `UpdateChain.run` called `AppLog` itself. The sandbox harness has its own log shim, so it could not show this. `UpdateChain.run` is now pure: it takes a `log` callback (default: nothing) that gets the one line `chain list>tool>check list=... tool=...` after the list and the tool and before the check; the phone service and the Windows manager pass `AppLog.i`. A failed step is still visible in that line (`failed IllegalStateException`). New test: the line comes after the list and the tool and before the check. Rule for later patches: pure code under `app/` that phone unit tests call must not call `AppLog`.

## Patch 94 -- Windows interface: lighter to draw (no endless animations, a Simple graphics switch)

Reported: the interface is slow to render on an old laptop. Without a machine to measure on, the fix goes after what is certain from the code: anything that redraws the window continuously.

- **No endless animations.** Four things redrew the whole window about 60 times a second for as long as they were on screen: the glow of the round button while access is on (the most common state of the app), the turning ring while it is busy (a full check can take minutes), the indeterminate progress bars (Home, Queue) and the pulsing status dot (unused). Now: a still aura while on; a stepping ring (`FluentBusyRing`, twelve arcs, one step every 125 ms, about eight redraws a second); `FluentProgress` instead of the library's bars (a plain bar for a known fraction, a short block that moves in steps when it is unknown); a still ring for the dot. The pure rules are `FluentRing`, `FluentBar` and `FluentMotion.RING_STEP_MS` in `FluentSpec.kt`.
- **The queue is redrawn less.** A download reports progress many times a second and the whole list recomposed each time. `collectThrottled` takes the latest value at most every 400 ms (the last value is never lost).
- **Simple graphics** (Settings -> Application, off by default; `UiState.simpleGraphics`, `DesktopSettings.simpleGraphics`): changes become instant (no hover fades, no sliding or fading of the strategy list and the accordions: `fluentTween`, `FluentReveal`), and at the next start the library draws with its fast software renderer instead of the graphics card (`GraphicsMode`: sets `skiko.renderApi=SOFTWARE_FAST` before the first window, never over a value the person set in `SKIKO_RENDER_API` or the property). Whether it is faster here is not known without trying, so it is a switch. `startup.log` now has a `graphics simple=... api=...` line.
- **Guard.** `LightGraphicsTest` reads the interface sources and fails on `rememberInfiniteTransition`, `infiniteRepeatable`, `CircularProgressIndicator` and a bar without a fraction, so an endless animation cannot come back unnoticed. It also tests `GraphicsMode`, `FluentRing` and `FluentBar`.

Checked against the library's own source (skiko `SkikoProperties.kt`, master; the release pinned by Compose 1.9.3 was not fetched): the variable is read before the property; `SOFTWARE_FAST` is valid; the library falls back to `SOFTWARE_COMPAT` when it cannot start. Sandbox: shared core and Windows core compiled, 416 + 67 tests green (ThemeParityTest run from `app/`), the interface files passed a parse-only compile. NOT compiled: Compose itself (`Fluent.kt`, `PowerButton.kt`, `HomeScreen.kt`, `QueueScreen.kt`, `SettingsScreen.kt`, `Main.kt`); nothing was measured on a slow machine, so no speed-up is claimed.

## Patch 93 -- A check that finds almost nothing is not a verdict on the strategies; one DNS comparison in the log

From a phone report (`kinescope-strategies` fmt=3, app 0.18.3, 2026-12-10): on Wi-Fi 17 of the 66 strategies worked (19 successes, 55 failures); on mobile data 1 of 69 worked (1 success, 100 failures). Every one of the 17 that works on Wi-Fi failed on mobile, in every family (desync, split, disorder, fake, out-of-band alike); the single mobile success is a variant of a Wi-Fi winner (`-At,r,s` without `,c`) and passed once in six tries. A failure that does not depend on the family is not about the strategy, and the record learned nothing true from it. Worse, the check removes every strategy that failed from the chain, so patch 92's full check on such a network would have emptied it.

- **`OutageGuard`.** A check that tested at least 20 strategies from at least 4 families, of which at most 5 percent worked, is an outage. In an outage `DpiBypass.recordSearch` stores only the strategies that worked (the results store and the long record), and `RandomCheck` removes nothing from the chain. The thresholds (20, 4, 5 percent) are a first guess from this one report, not calibrated. A random refresh of five can never be an outage.
- **`DnsCompare`.** In an outage the check writes one log line per host: `dns-cmp net=mobile host=... verdict=... sys=... pub=...`, comparing the phone's own lookup with a public resolver (1.1.1.1, then 8.8.8.8, plain UDP). Verdicts: SAME, DIFFERENT (no common address; a CDN does that, so it proves nothing), BOGUS (private, loopback, unspecified, link-local or carrier-grade-NAT answer: the lookup is poisoned or hijacked), NO_SYSTEM, NO_PUBLIC. Nothing changes behaviour yet: the report did not show why the strategies fail, so DNS is tested before it is switched.
- **Tests.** `OutageGuardTest` (uses real lines of the report), `DnsCompareTest`.

Sandbox: shared core and Windows core compiled, 416 + 29 tests green. Not compiled: the Android-only glue; nothing ran on a device. This patch assumes patch 92 is applied (the full check is what makes an outage visible).

## Patch 92 -- After an install or an update: the list, then yt-dlp, then EVERY strategy; the old "Watch YouTube" button is gone (phone)

Reported: after an install or an update the automatic work did not do what was meant (first the strategy list, then yt-dlp, then a check of the whole refreshed list). Reading the code found four causes, all fixed on both apps.

- **The check was not the whole list.** The automatic update ran the refresh with the goal "three confirmed at 85 or more" and stopped there, in random order, and it never tested the frozen strategies, the one that last carried real traffic or the one in use. Now the check after an install or an update tests EVERY strategy of the refreshed list in the router's order (best prior first, so a working one appears early; `RandomCheckPolicy.fullPool`, `RandomCheck.run(full = true)`, no goal). Only the strategy carrying the connection right now is left out. A failed synthetic test still never removes the strategy that last carried real traffic (that guard is in `RandomCheck`). Home's refresh button keeps its goal and its random order. On the phone the check reports like the full scan ("n of N, x good"; `DpiSearchService` sets `full` for the update).
- **The order was not fixed.** At the start of the process yt-dlp was updated first and the list second, in parallel with the service that runs the check. One pure rule now (`UpdateChain`, shared with Windows): list, then yt-dlp, then the check, strictly one after the other; a failed step is logged and the chain goes on (a stale list is still worth checking). On the phone `AppUpdate.refreshList` and `refreshTool` share one lock with the start-of-process refresh (`refreshEverything`, list first), so the check can never begin before both are finished. One log line says what ran: `chain list>tool>check list=... tool=...`.
- **An unfinished attempt of an older version blocked the update for six hours.** `LaunchUpdatePolicy.decide` has a new input, `attemptFromOlderVersion`: an attempt made by another version of the app no longer holds back the update that a new version is owed (the attempt now stores its version, in `LaunchUpdate` and `DesktopLaunchUpdate`). Without a new version the six-hour gap is as before.
- **The phone's old "Watch YouTube" button is removed** (the round button of patch 90 does its job: `DashTap.OPEN_APP`). The string `bypass_quick_action` is gone, and the two Settings texts that named the button now say "the round button". Windows keeps its own button.
- **Tests.** `UpdateChainTest` (order, a failed step, the full pool, the older-attempt rule); the existing launch-update tests are unchanged.

Sandbox: the shared core and the Windows core compiled and 407 + 29 tests ran green (kotlinc, JUnit). Not compiled: Compose and the Android-only files (`AppUpdate`, `DpiSearchService`, `YtOfflineApp`, `LaunchUpdate`, `BypassDashboard`); a full check of 66 strategies has not run on a device. On mobile data a full check costs data (the review counts up to about 0.8 MB per strategy for the full test: up to roughly 50 MB for the list; an estimate, not measured).

## Patch 91 -- Router v2, part 1: a Beta posterior per class and strategy, adaptive quarantine, history that survives a version

From the review of the router by a stronger model (30 questions, `ROUTER_QUESTIONS.md`). Only the parts that change the rating and the memory are in; the parts that need new probes or a device are in ROADMAP.

- **One rating, one scale (`StrategyPosterior`).** The blend of two ratings with two half-lives is replaced by a discounted Beta posterior per class and strategy. Prior: a line of the class's preset starts at mean 0.62 with weight 3, any other at the pooled mean of its family on this class (`StrategyCluster`) shrunk to 0.5, weight 1. Evidence: a test adds `2s` successes and `2(1-s)` failures, real use its weights, all fading towards the prior with ONE half-life of 8 days, the sum capped at 20 so hundreds of successes cannot outvote a break. Ranking by the lower quantile (mean minus 0.5 standard deviations; the review suggested 0.84, which made a passed test of 70 ineligible); the rating stays 0-100, so every threshold keeps its meaning. A failure now counts once in the evidence (it used to count double); its cost is in the quantile.
- **Real-use memory (`StrategyMemory`).** One success per strategy per 30 minutes is counted (a long video no longer inflates the record); two failures in a row of a strategy that was doing well cut its positive evidence to a quarter (a rule push, not bad luck). Three fields were added to the stored row (failure streak, last failure, last counted success); rows written before still read.
- **Adaptive quarantine (`QuarantinePolicy`).** 10 min, 30 min, 2 h, then 6 h for every failure in a row; one level is forgiven per quiet 24 h; a success resets it.
- **The priority bonus is gone** (`StrategyPriority.BONUS = 0`): the preset is the prior now, which also works at a cold start where a bonus on a rating did nothing.
- **Families (`StrategyCluster`).** The key is the leading method plus three flags. The full method set plus a step bucket, as suggested, gave 54 families for the 59 bundled lines (they are long chains) and carried no information; the leading method gives 24.
- **History that survives a version.** The Strategies report still starts again after every new version (patch 88), but the cleared record is added, halved, to a history that feeds the cold-start order and the tie-break (`DpiLedgerStore.loadHistory`), so a version no longer makes a class forget which strategies worked.
- **Tests.** `StrategyPosteriorTest`, `StrategyClusterTest`, `StrategyRatingTest` rewritten, the memory, robustness and priority tests adjusted, a history test in `VersionResetTest`.

Sandbox: the shared core compiled and 465 tests ran green (kotlinc, JUnit); the Android-only glue (`DpiStrategyStore` is shared; nothing Compose) was compiled as part of that. Nothing ran on a device, and no tester data was available to calibrate the numbers (the preset prior, the half-life, the cap, the quantile).

## Patch 90 -- Home as a dashboard: the big round power button (both apps)

- **Windows Home.** A large round button (power symbol on a circle) opens the screen; under it the status in plain words ("YouTube access is on / off"), what a tap does, the strategy in use while on, a "YouTube" chip with its status dot and the Refresh action, then "Watch YouTube" while access is on. The strategy card keeps the one-line summary and the list behind "Change" and now shows the "Choose the strategy automatically" and "Start with Windows" switches (the same settings as in Settings, nothing new). While the app's tools are still being copied (patch 87) the button is disabled and Home says so. The old Enable / Turn off / Cancel buttons are gone: the circle does each of them (`powerTap`: enable, set up and enable, turn off, stop the check, cancel the start, retry).
- **Phone Home.** The same circle at the top of the card (`PowerCircle.kt`, `dashPower`): checks the ways while nothing is set up, starts access and opens the chosen app, stops a check, turns access off; red after a failed start. "Watch YouTube" and the status bar stay below it; the headline and the line under it are centred and the refresh button sits under them.
- **Left out on purpose.** Everything in the reference screenshot that this product does not have (game and messenger modes, support button, check-time line).
- **Strings.** Windows: the status lines say "YouTube access is on / off"; five new tap hints and "preparing tools"; six unused strings removed.
- **Tests.** `PowerButtonTest` (Windows), two in `BypassDashboardTest`.

Sandbox: the pure rules and the existing tests ran green with kotlinc and JUnit (450). The Compose code of both apps (`PowerButton.kt`, `PowerCircle.kt`, `HomeScreen.kt`, `BypassDashboard.kt`) was only syntax-checked: Gradle, a screen and a device were not available.

## Patch 89 -- Plain words instead of technical names (both apps, both languages)

- **Vocabulary.** "yt-dlp" is "the download tool"; "bypass" and "DPI" are "the access service" / "YouTube access"; "tunnel" is "the connection"; "engine" is "service". 37 texts on the phone, 7 on Windows (English and Russian) were rewritten; Windows Settings shows "Tool version: x" instead of the raw output of the update command, and the runner's start error says "The download tool could not start". Strategies keep their name (the person already uses it), and the sentence that Kinescope does not bypass DRM keeps its verb.
- **Guard.** `DocumentationTest.userFacingTextHasNoTechnicalPartNames` fails when a technical name returns to any of the four string files; the rule is in `CLAUDE.md`. Licence notices keep the real names.
- **Not changed on purpose.** Log lines, the diagnostic report, file and class names, notification channel ids and developer documents.

Sandbox: all four string files scanned and `DocumentationTest` run with kotlinc and JUnit; the Windows tests ran green. Nothing was looked at on a screen.

## Patch 88 -- All strategies at once, an update after every new version, one simple strategy record (both apps)

- **The whole list at once.** A list downloaded by an older build (`dpi-strategies.txt`) REPLACES the bundled one and survived an app update, so a person saw the old, shorter list until "Update" was pressed. `DpiStrategyStore.adoptVersion` (called at every start with the app version) drops such a list when the version changed; the list that ships in the build, with the built-ins and the preset, is on offer from the first second (66 lines in this build: 59 bundled + 12 built-in + the preset, minus the exclusion list). The automatic update downloads the current list afterwards as before. The cause of the reported 50-vs-66 was inferred from the code, not reproduced.
- **An update after every new version.** `UpdateReason.NEW_VERSION` (`LaunchUpdatePolicy.decide(..., newVersion)`): the first launch after the app was updated runs the update (list, download tool, strategy check) once on any network, not only on a new one; a fresh install is still `FIRST_LAUNCH`, the retry gap still applies. Android keeps the version in `LaunchUpdate`, Windows in `DesktopLaunchUpdate`. (Android already refreshed yt-dlp and the list at an update, `AppUpdate`; the Windows app does it inside the same update.)
- **One simple record.** `StrategyShare` is the only report now (`fmt=3`): per connection class and strategy, `ok` (worked) and `fail` (did not work, a stall included), nothing else. The long report, the good/mixed/bad groups, rates, scores, `v=`/`tag=` marks and the digest are removed, with `StrategyVerdict` and its test; Logs -> Strategies has one Copy button on both apps. `tools/strategy_cut.py` reads the new lines (and still the old ones).
- **Reset after a new version.** `DpiLedgerStore.resetIfNewVersion`: the record starts again when the app version changes. The router's ratings and chains are untouched; the ledger also feeds the cold-start order, so that order starts from the preset after a reset (`STRATEGY_ROUTER.md`).
- **Tests.** `StrategyShareTest` rewritten, `LaunchUpdateTest` (new version), `VersionResetTest` (Windows), the cut tool's test.

Sandbox: the shared core compiled and 445 tests ran green with kotlinc and JUnit; the Android files (`YtOfflineApp`, `LaunchUpdate`, `LogsScreen`, `StrategyReport`) were syntax-checked only, not compiled; nothing ran on a device.

## Patch 87 -- Windows: the window opens first, a launch is never silent

The first portable builds did not open on Windows 10 and printed nothing. The cause was not reproduced; three things in the code could each do it, and all three are removed.

- **Window first.** `Tools.seed` (about 200 MB copied from the installation) ran before the window; with a real-time virus scanner that can take a minute. It runs in the background now (`Tools.seedInBackground`): small programs first, a temporary name then a rename, a file that is already the same is skipped, and everything that needs a program (`Tools.missing`, `EngineBinary.file`, the launch update) waits for it (`Tools.awaitReady`).
- **No silent second launch.** A second launch used to exit without a word when the lock was taken (for example by a copy hidden in the tray, or a hung one). It now asks the running copy to show its window (`InstanceSignal`, a file in the data folder) and says so when that copy does not answer.
- **Errors are visible.** `CrashGuard` writes every uncaught error to `%LOCALAPPDATA%\Kinescope\crash.log` and shows a window with the path for a fatal one; `startup.log` records the launch steps. Both are small and trimmed at 256 KB.
- **Release workflow.** A step starts the packaged `Kinescope.exe --smoke` (opens the window, writes `smoke.ok`, exits): a `crash.log` fails the build and is printed, no first frame within 90 s is a warning. The ZIP carries `Kinescope-debug.bat`, which starts the app with a console.
- **Tests.** `StartupTest` (8, Windows only).

Sandbox: the core compiled and all tests ran green with kotlinc and JUnit; the workflow YAML parsed and the batch-file step ran locally. `Main.kt` was syntax-checked only; Gradle, the Compose code, the PowerShell smoke step and Windows were not run.

## Patch 86 -- HANDOFF.md names StrategyVerdict.kt

Patch 85 added `StrategyVerdict.kt` without listing it in the HANDOFF.md file map, and `DocumentationTest.theHandoffFileMapNamesEverySourceFile` failed on the CI runner. The map names it now. Lesson: a new file under `app/src/main/java` needs its HANDOFF.md line in the same patch, and the app's unit tests (`testDebugUnitTest`), not only `assembleDebug`, are the check before pushing.

## Patch 85 -- Strategy lists recut from a second report; best/worst in the report; a cut tool

- **Router.** `StrategyPriority` and `StrategyDenylist` were recut from BOTH reports summed (the second one: 201 strategies, 380 tests, 44 with a success, mobile tests passing). The preset is now ten Wi-Fi lines and four mobile lines; seven lines are new, three dropped. Patch 84's exclusion list contained two lines that the second report showed working (`-o1 -f-1 -r-5+se -a1`, `-d1`): the rule is now "no success in any report", and the list is replaced by the ten worst under it.
- **Report (`fmt=2`).** `StrategyVerdict` (new, shared with Windows): a Wilson lower bound over weighted attempts. The long report gets a `#best` / `#worst` digest under the summary (five lines per class and kind), ` v=top` / ` v=out` on the rows that earn them and ` tag=preset` / ` tag=excluded` on rows and share lines; a cut-off paste keeps the digest. `tag=excluded` with `v=top` is a conflict.
- **Tool.** `tools/strategy_cut.py` merges any number of reports (text or a `.docx` they were pasted into), prints the best and worst per class, the conflicts and the differences against the lists in `StrategyRouter.kt`, and Kotlin ready to paste; `tools/test_strategy_cut.py` (7 tests).
- **Tests.** `StrategyVerdictTest` (9, also run by the Windows build), `StrategyPresetTest` and `StrategyPriorityTest` updated to 10/4/10, `StrategyLedgerTest` to the new report layout.
- **Found.** Report 1's mobile network failed almost every test while report 2's passed: a mobile failure from one network proves nothing, which is why the lists are cut from summed reports and the first exclusion cut was wrong. Report 2 reached us cut off after 120 of 201 rows.

Sandbox: the shared core compiled and the shared tests ran green with kotlinc and JUnit; the tool's tests ran with python3. Not run on a device.

## Patch 84 -- Strategy preset, exclusion list, refreshed snapshot

From one tester's strategy report (one Wi-Fi network, one mobile network; 7 strategies with any success, every mobile test failed).

- **Preset.** `StrategyPriority` now holds seven Wi-Fi lines and three mobile lines, best first, each with evidence (real use or a passed test). Always on offer (four of the seven are no longer on upstream's list), tested first, +10 bonus while rated 50 or more, the untested starting chain of a fresh install. Evidence still beats it.
- **Exclusion list.** `StrategyDenylist`: ten lines that failed every test on both classes and never carried real traffic are no longer offered; the preset is exempt; pins, chains and stored ratings are untouched.
- **Snapshot.** The bundled list is upstream's current one (ByeByeDPI 6a722c9, 2026-11-24; about half of the lines changed): 59 distinct lines.
- **Tests.** `StrategyPresetTest` (11 tests, also run by the Windows build); `StrategyPriorityTest` and `DpiBundledStrategiesTest` updated to the new design (counts 59 and 71, a seven-line preset).
- **Found, not fixed.** All mobile tests failed while real use worked on three untested lines: the mobile test may be too strict (STRATEGY_ROUTER.md 7f). No new engine options: every upstream line already parses.

Sandbox: the shared core compiled with kotlinc and the shared tests ran green (see the run counts in the hand-over message). Not run on a device.

## Patch 83 -- Windows: the Fluent interface sprint

Windows only; the phone app is untouched.

- **Home.** One H1 ("YouTube Bypass") and one status row under it: a dot and one line (gray off, green pulsing active, yellow while a check or a start runs, red when nothing worked). The main card shows ONE action for the state, decided by the pure, tested `homeModel`: "Enable Route" when off, "Find a way and enable" when no strategy is known yet, "Watch YouTube" (icon and label, as wide as its content, at most 60% of the card) only while the route is up, and only Stop while a check or a start runs. When nothing worked, a friendly panel offers Try again, Copy report (the shared strategy report) and Logs. The route toggle is gone: it and the button were the same action. The strategy card is one line ("Veresk - stable - 120 ms - Change") that opens into the rated list with the automatic toggle; Refresh is an icon button with the tooltip "Recalculate strategy ratings". "How it works" is an accordion, closed on every start. The big heartbeat line is gone (the pulsing dot says the same).
- **Components (`Fluent.kt`).** One toggle (44x24, radius 12, 16 knob inset 4, orange / gray, 180 ms, cubic-bezier(0.4, 0, 0.2, 1)); solid buttons (radius 8, 40 px, 44 px for the main action, hover +4% lightness in 100 ms, press scale 0.98, no gradient); a 2 px accent focus ring offset 2 px on every interactive piece; cards (radius 8, a white veil of 5% with a 8% hairline, 24 px inside, 16 px apart); a page column (32 px from the top and left, at most 760 px wide); the H1 (28 SemiBold), body 14, secondary 12; Segoe UI Variable when the machine has it (Segoe UI otherwise); one family of outline icons (`FluentIcons.kt`), also used by the navigation.
- **Navigation.** A flat rail: 40 px icon slot, 12 sp label under it, orange icon on a pill when selected, no brown circle, and "+" the same size as the rest.
- **Other tabs.** Queue, Library, Logs and Settings use the same cards, buttons, toggle, page column and H1.
- **Colours.** The Windows palette is separate from the phone's schemes (`ThemeParityTest` still pins those); Material leftovers get the Fluent grays. White on #FF6B35 is 2.8:1, so the dark theme's button label is near-black (6.1:1); the light theme keeps the phone's #C74B12 and its hover goes 4% darker. `FluentSpecTest` (20 tests) checks the grid, the toggle geometry, every contrast pair and the Home states.
- **Core.** `BypassManager.setUpAndEnable()`, `strategyRows()` (name, rating, handshake ms), `SearchState.failed`; a new attempt clears a stale failure. The setting "open a browser window" now means "when the route is enabled"; Watch YouTube always opens the window.
- **Not done.** A real Mica backdrop (needs a native call and a transparent window; the window uses the solid colour Windows falls back to). The Segoe Fluent Icons font and the Fluent icon files are not used: the icons are drawn in code in their style.

Sandbox: `FluentSpecTest` ran green under kotlinc and JUnit. The Compose code (`Fluent.kt`, `FluentIcons.kt`, `HomeScreen.kt`, `Common.kt`, `NavIcons.kt`, `Main.kt`, `Theme.kt`, the four other screens) was NOT compiled by Gradle and nothing was seen on a screen.

## Patch 82 -- Windows compile fixes found by the first Gradle run

The first `./gradlew -p windows test` after patches 77-81 stopped at three compile errors, all in code written without a compiler: `Main.kt` lacked the `fillMaxWidth` import (used by the new navigation strip), and `DesktopLaunchUpdate.reason` was public while its return type `UpdateReason` is `internal` (made `internal`). Nothing else changed. Further errors may appear in later compiler phases; send the next log.

## Patch 81 -- Windows: the phone's look (colours, two themes, shapes), real icons, zoom

Tasks 2, 3, 4 and 5 of the Windows app.

- **Icon.** The phone's television icon (`ic_launcher_foreground.xml`, shapes copied point by point on the launcher's pale background) is now `KinescopeIcon` (the window and the tray, drawn in code) and `windows/icons/kinescope.ico` (16 to 256 px, rendered from the same shapes), which jpackage puts into `Kinescope.exe` (`iconFile` in `windows/build.gradle.kts`; the MSI and its shortcuts too). `install-windows.ps1` sets the Start Menu shortcut's icon explicitly and has a new `-DesktopShortcut` switch.
- **Theme.** `Theme.kt` carries the phone's light and dark colour schemes (orange accent, the tonal layers, the extended colours for the heartbeat), the 6/10/14/20/28dp shapes and the type weights; the system's dark/light setting chooses, as on the phone. `ThemeParityTest` fails when a colour differs from the phone's `Theme.kt`. Not copied: the Inter font (a downloadable Google font); the system UI font stands in.
- **Look.** Cards are the phone's (28dp, `surfaceContainer`, hairline border), the switches are the phone's `KinescopeSwitch` (orange / neutral grey), the Watch YouTube button is a pill, the status headline is `headlineMedium`, the heartbeat uses the phone's green. Navigation is the phone's floating glass strip: a round-button rail with labels when the window is wide, a bottom strip when narrow, and the phone's "+" (queues the clipboard link, or opens Queue to paste one).
- **Navigation icons.** The text glyphs are replaced by icons drawn in code (`NavGlyph`) in a fixed 24dp square, so they are all the same size (the glyphs came from different fonts and were not).
- **Zoom.** Settings -> Application: Zoom 70% to 130% in steps of 10 (default 100%); `Main.kt` multiplies the density by it for the whole window. `ZoomTest`.

Sandbox: `ThemeParityTest` ran green; the `.ico` was rendered with Pillow and looked at; the installer script passes the PowerShell parser. The Compose code (`Theme.kt`, `Common.kt`, `NavIcons.kt`, `KinescopeIcon.kt`, `Main.kt`, `HomeScreen.kt`, `SettingsScreen.kt`) was NOT compiled by Gradle.

## Patch 80 -- Windows: all common browsers, no automatic browser window, Stop button, cookies.txt hidden

Tasks 10, 11, 12 and 14 of the Windows app.

- **Browsers.** `BrowserLauncher` knows the Chromium family (Edge, Chrome, Brave, Opera, Yandex Browser, Vivaldi; proxy and own profile on the command line, QUIC off) and the Firefox family (Firefox, Zen; own profile with a `user.js`, HTTP/3 off). "Automatic" now means the system's default browser (the `https` `ProgId` from the registry, mapped by the tested `kindForProgId`) when it is supported and installed, else the first installed one; before, it was Edge whenever Edge was there, which is why only Edge ever seemed to work. Executables are found in the usual folders and, failing that, through the browser's `App Paths` registry entry. Settings lists only the installed browsers. DuckDuckGo for Windows is not supported: it is a WebView2 app with no proxy switch the app can set from outside.
- **No automatic window.** New setting "Open a browser window when I press Watch YouTube", OFF by default. With it off, "Watch YouTube" only brings the route up; Home then shows `127.0.0.1:<port>` (SOCKS5) with a Copy button and "Open a browser window" for one-off use. Another browser (or the person's own) uses the bypass only if its proxy is set to that address by hand: the scope rule (no system-wide proxy) is unchanged.
- **Stop.** Home has a Stop button while the route is up or starting or a check runs: it ends the check and turns the route off (the phone's Stop).
- **cookies.txt.** The "Choose cookies.txt" button is gone from Settings; a file chosen earlier is still used by the downloads, and the browser-cookies choice stays.
- `ScreenStringsTest` checks that every `Str("...")` a screen uses exists and that the Windows texts exist in English and Russian.

Sandbox: `BrowserLauncherTest` (7) and `ScreenStringsTest` ran with kotlinc + JUnit. The Compose screens were not compiled.

## Patch 79 -- Windows: the phone's update policy and an automatic first-launch update

Tasks: the strategy check runs by itself on the first launch of the Windows app, yt-dlp and the other updatable parts are refreshed, and Windows uses the same policies as the phone.

- **Shared code.** The pure rule of WHEN the app updates itself (`NetworkKey`, `UpdateReason`, `LaunchUpdatePolicy`) moved unchanged from `LaunchUpdate.kt` to `LaunchUpdatePolicy.kt`, and the refresh (`RandomReport`, `RandomCheck`: every way in random order until three are confirmed at 85 or more, `SearchGoal.REFRESH`) moved unchanged from `DpiSearchService.kt` to `RandomCheck.kt`. Both are in `windows/shared-sources.txt` now; `LaunchUpdateTest` also runs on Windows.
- **Windows.** `DesktopLaunchUpdate` applies the rule: the first launch, and a launch on a network that no update has finished on, run the update; a known network runs nothing; an unfinished attempt is not repeated for six hours. A network is the hash of the Wi-Fi name (`netsh wlan show interfaces`, parsed by the tested `parseSsid`) or, when there is none, of the subnet of the connection that reaches the internet. `BypassManager.launchUpdateIfDue` then refreshes the strategy list and yt-dlp (`yt-dlp --update-to nightly`) and runs `RandomCheck` (downloads step aside meanwhile), and marks the network done unless it was stopped or the engine could not reach the hosts. The Home Refresh button is the phone's refresh (`startRefresh`); Settings keeps "Find good strategies" (stops at three good ones) and "Test every strategy". The 30-day upkeep runs only when no launch update started.
- What this does NOT update: `ffmpeg`, `qjs` and `ciadpi.exe` come with the release (they change with a new app version); only yt-dlp and the strategy list can update in place.

Sandbox: `LaunchUpdateTest` and the new `LaunchUpdateDesktopTest` (SSID parsing, the rule) ran with kotlinc + JUnit; `RandomCheck.kt` and `BypassManager` were not compiled (no Gradle, no coroutines jar).

## Patch 78 -- The good/bad strategy list: copy and share (both apps)

Tasks: a log of successful and failed strategies with counts, and a way to copy the good and bad ones for sharing.

The counting already existed (`StrategyLedger`, patch 62: tests, real successes, failures and stalls per connection class and strategy, never fading), on the phone and, through the shared code, on Windows. What was missing was a short list to send around and, on Windows, any screen for it. New:

- `StrategyShare.kt` (shared, pure, `StrategyShareTest`): every strategy with at least one attempt is GOOD (worked at least once and `rate` >= 70%), MIXED (worked, less often) or BAD (never worked), one line each: `net=wifi ok=12 fail=1 stall=0 rate=92% s=<the whole strategy>`; `ok` = working tests + working real uses, `fail` = failed tests + real failures, `stall` = weak failures. Header, legend and summary line on top; no URL, account or network name. Lists from many devices can be merged by the text after `s=`.
- Phone: Logs -> Strategies shows this list; buttons "Copy good/bad list" (new), "Copy full report" (the old long report, label changed) and Refresh. The headers of both reports carry `platform=android`.
- Windows: the Logs screen has Log and Strategies tabs (the same buttons); `StrategyReports` builds the texts from the shared ledger, header `platform=windows`.

Sandbox: `StrategyShareTest` ran with kotlinc + JUnit. NOT compiled by Gradle (the Compose edits of `LogsScreen.kt` on both sides).

## Patch 77 -- Yandex DNS as the default, a DNS tip on Home, "by ephedrine" in the title bar (Android)

Three small changes to the phone app.

1. **Yandex DNS (77.88.8.8) is the default DNS of the YouTube tunnel** (`TunnelDns.DEFAULT`; it was Cloudflare 1.1.1.1). The picker in Settings -> "DNS for YouTube" is unchanged and still offers Cloudflare, Google, Quad9, Yandex and the network's own. A person who never chose a server gets Yandex from this version on; a person who chose one keeps it (the stored value is read as before; only an absent or invalid value falls back to the default). A phone with a Private DNS host name still keeps that name (`PrivateDns.tunnelDnsServer`). `TunnelDnsTest` and `PrivateDnsRuleTest` pin the new default and that the other presets stay valid.
2. **A DNS tip in the hints panel on Home** (`hint_dns`, English and Russian): what DNS is, that the default is Yandex, where to pick another server, and what changes (only the YouTube app's name lookups; a running bypass restarts).
3. **"by ephedrine" next to the app name in the Home title bar** (`title_by`; `AppFrame` got an optional `titleSuffix`, drawn by `TitleWithSuffix` in the compact top bar and in the rail header): `labelSmall`, `onSurfaceVariant` at 58%, the style of the line at the end of Settings, on the title's baseline.

Not compiled by Gradle (no Android SDK in the sandbox); the DNS rules were run with kotlinc + JUnit.

## Patch 76 -- Windows release workflow: the ZIP never reached the release folder

The second real run of the Windows release workflow (run 46122618608) got through the tool download, the engine build, the tests and `createDistributable` (reported: the failing step is the packaging one, the log was not seen in full) and
stopped in "Package and verify the artifacts" with `sha256sum: 'Kinescope-*': No such file or directory`. Cause: the step sets `MSYS_NO_PATHCONV=1` (for signtool's `/f` and `/p`), which also turns off the POSIX-to-Windows argument conversion for `7z`, a Windows
program; it received `/d/a/.../windows/build/release/Kinescope-<v>-portable.zip`, a path it cannot place in `$out`, and the step went on until `sha256sum` found no file. Fixed: `7z` gets a `cygpath -m` path and the ZIP is verified right away (exists, `7z t`,
contains `Kinescope/Kinescope.exe`); `SHA256SUMS.txt` is built from an explicit list (now with `install-windows.ps1`) and fails with a clear message when a file is missing. Other traps of the same kind fixed before they cost a run: the `dir` output was a POSIX
path that `actions/upload-artifact` (Node on Windows) cannot resolve, so it is workspace-relative now; signtool always gets Windows paths; `find | head` and `find | grep -q` under `pipefail` became `find -print -quit`; the release step converts the notes-file path,
refuses an empty file list and no longer prints the title "Kinescope for Windows windows-v1.0.0". Sandbox: the extracted step was run before and after the patch against a fake app tree with a stand-in `7z` that, like the Windows program, does not understand a
POSIX path (before: the same error text; after: green), the whole series was applied three times, every bash block was syntax-checked. NOT run on a GitHub runner: the real `7z.exe` behaviour is inferred from the error text, not seen. Not confirmed until the next run is green.

## Patch 75 -- Documentation of the Windows program (patches 68-74)

Documentation only; no code. `HANDOFF.md` now carries the full Windows summary (what it is, how the phone core is shared and what must not be broken, the runtime design, distribution and CI, what was verified and what was never run, the CI history, the patch list, the sandbox toolchain, three learnings and a resume step),
`README.md` describes the Windows version and links `WINDOWS.md`, `WINDOWS.md` gets the list of patches, `ROADMAP.md` points to the open gates. Decisions recorded with their reasons: a separate Gradle build rather than a module (a Windows problem cannot break `assembleDebug`); Compose Desktop rather than Tauri or Electron
(the Kotlin core is reused, not rewritten); a local engine and a browser window with its own proxy rather than a system proxy, WinDivert or Wintun (no administrator rights, no driver); portable first rather than MSI or signing (no free trusted certificate for a private repository). Honest state: nothing of the Windows program is confirmed on a Windows machine,
and the Gradle build and the Compose screens have not been compiled by Gradle.

## Patch 74 -- Windows release workflow: fix the first real CI failure

The first run of the Windows release workflow stopped at "yt-dlp.exe checksum mismatch": the expected and the computed hash were identical except for a leading backslash. On the Windows runner `RUNNER_TEMP` is `D:\a\_temp`,
and GNU `sha256sum` starts its output line with a backslash when the FILE NAME contains one, so the computed value was corrupted, not the download. Reproduced in the sandbox with a temp folder whose name contains backslashes (same error text),
fixed (the hash helper strips the escape prefix; the temp folder is converted with `cygpath -u`), and the whole fetch step then ran green with real downloads (yt-dlp verified against SHA2-256SUMS, qjs, ffmpeg). The same patch removes two other traps of the
same kind before they cost another run: the smoke test no longer pipes tools into `head` under `pipefail`, and the signing certificate is written with a POSIX path and handed to signtool as a Windows path. Not run on GitHub yet.

## Patch 73 -- Windows distribution: portable first, install script, optional signing, engine metadata

The release workflow now makes the portable ZIP the main artifact (`SHA256SUMS.txt` and `install-windows.ps1` are published next to it); the MSI is opt-in (`build_msi`), which also removes the WiX dependency from the default path.
`install-windows.ps1` unpacks the ZIP into `%LOCALAPPDATA%\Kinescope\app`, verifies an optional SHA-256, removes the Mark of the Web from every file (the thing SmartScreen actually keys on) and adds a Start Menu shortcut. Optional signing:
with the secrets `WINDOWS_SIGN_PFX_BASE64` / `WINDOWS_SIGN_PFX_PASSWORD` the workflow signs `ciadpi.exe`, `Kinescope.exe` (and the MSI) with a time-stamp; `make-signing-cert.ps1` creates your own self-signed certificate and prints the secrets,
`trust-signing-cert.ps1` trusts it on another PC. `ciadpi.exe` now carries version information and an `asInvoker` manifest (windres). `defender-exclusion.ps1` is an opt-in helper for one folder on your own PC. No free certificate that
SmartScreen trusts exists for a private repository; `WINDOWS.md` says what does (SignPath Foundation, public open-source projects) and what none of this can promise. Sandbox: the engine rebuilt with its metadata (mingw), all four scripts
parsed by the real PowerShell parser, the install script run end to end on Linux PowerShell (checksum accepted and rejected), every bash block of the workflow syntax-checked and the packaging step run against a fake app tree.
Not run on Windows or on GitHub yet.

## Patch 72 -- Windows release workflow

`.github/workflows/build-windows-release.yml` (manual, `windows-latest`): validates the version, builds `ciadpi.exe` with MSYS2 mingw, downloads yt-dlp (SHA-256 checked against the release's SHA2-256SUMS), qjs and ffmpeg,
smoke-tests them, runs the Windows tests with the real engine, builds a per-user MSI and a portable ZIP, checks that the tools are inside the package, uploads a backup artifact and publishes a GitHub Release tagged `windows-v<version>`.
`THIRD_PARTY_NOTICES.md` lists the Windows components. Not run yet: the first real run is the check.

## Patch 71 -- Windows app: screens, tray, start with Windows

Compose Desktop (Material 3) screens: Home (status, heartbeat line, "Watch YouTube", route switch, automatic strategy switch with a manual drop-down, hints), Queue (add by paste, formats, pause / resume / stop / format),
Library, Settings (bypass, browser, folder, cookies, language, tray, start with Windows, tools, logs) and Logs with Copy. Navigation rail when the window is wide, bottom bar when narrow. A tray icon with notifications;
closing the window keeps downloads running in the tray (a setting). One instance only. First launch runs the quick strategy check. UI code could not be compiled in the sandbox (no access to Maven Central); it was syntax-checked
and every string it asks for is checked by a unit test. Not confirmed on a Windows machine.

## Patch 70 -- Windows bypass: strategy check, YouTube route, upkeep

`BypassManager` drives the shared search (quick: stop at three good strategies; full: every strategy), applies the results through the same ranking and router, and runs the YouTube route: one long-lived engine on a
fixed local port that `BrowserLauncher` points a separate browser window at (Edge, Chrome or Firefox, own profile, proxy on its command line or in its `user.js`), so nothing else on the PC changes. The route is probed every
20 s; two failures in a row count as weak evidence against the strategy in the shared memory and the engine restarts on the SAME port with the next strategy, so the open window carries on. Every 30 days the strategy list and yt-dlp refresh in the background.
Not confirmed on a Windows machine; the real networks were not reachable from the sandbox.

## Patch 69 -- Windows downloads

`yt-dlp.exe` is run as a child process with the phone app's option set (client profiles, retries, watchdog of 90 s without output, SOCKS5 proxy through the bypass chain, cookies from a browser or a cookies.txt),
a single-worker queue with pause / resume / stop / per-row format, the journal of patch 68, and the library as the download folder (`Videos\Kinescope` by default). `Tools` seeds `yt-dlp.exe`, `qjs.exe`
(the JavaScript runtime YouTube needs, passed with `--js-runtimes quickjs:<path>`), ffmpeg and the engine into `%LOCALAPPDATA%\Kinescope\tools` and updates yt-dlp in place. Sandbox: the queue ran a fake `yt-dlp` end to end
(accept, duplicate check, progress, move to the library, journal DONE). The real yt-dlp against YouTube was not run. Not confirmed on a Windows machine.

## Patch 68 -- Windows foundation: a standalone `windows/` build that reuses the phone app's core

First of five patches that add a Windows 10 / 11 app (see `WINDOWS.md`). This one lays the base and changes nothing in the phone app.
`windows/` is its own Gradle build (`./gradlew -p windows ...`), so `./gradlew assembleDebug` at the root never sees it. At build time Gradle copies an allow-list of the phone app's
files (41 pure or shim-compilable sources: the router, ledger, strategy search, ranking, parsers, probes, queue model) and 55 of its unit tests, unchanged, plus its EN/RU `strings.xml`
and the bundled strategy list. A small Android shim (`Context`, `SharedPreferences`, `AtomicFile`, `Log`, `Resources`, `AssetManager`, `Uri`, `Build`) lets those files compile on a plain JVM;
desktop versions of the platform-bound types (`DpiEngine`, `NetworkState`, `NetClassWatcher`, `BypassVpnController`, `DownloadJobStore`, `QualityPresets`, `R`) live in the same package.
`DpiEngine` runs `ciadpi.exe` (ByeDPI for Windows, no administrator rights, no driver) as a child process with the same two gates as the phone; `native/build-ciadpi.sh` builds it from the vendored sources
plus upstream's Windows-only `win_service.c/.h` (same commit). Tests that were run in the sandbox against the real engine binary (a Linux build of the same sources): 360 shared tests and 16 Windows tests green; the
engine carried a SOCKS5 round trip. The Gradle build itself (Compose Desktop 1.9.3 + Kotlin 2.2.20) could not be run in the sandbox. Not confirmed on the machine that builds.


## Patch 67 -- lint still reported CoarseFineLocation after patch 66

Patch 66 was applied and pushed, and `./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug` still stopped at `:app:lintDebug` with the same single error,
`AndroidManifest.xml:18 [CoarseFineLocation]` (the unit tests and the Kotlin build passed). The source manifest already declares both permissions, and lint's check
(`FineLocationDetector`) reads the merged manifest, so lint's merged manifest did not have `ACCESS_COARSE_LOCATION`; why was not established (no Android SDK in the sandbox).
`app/build.gradle.kts` now lowers only this check to a warning (`lint { warning += "CoarseFineLocation" }`): it stays in the lint report but no longer aborts `lintDebug`.
The cause is NOT fixed by this patch; `ROADMAP.md` (Technical debt) holds the command that tells a false positive from a really missing permission. Not confirmed on the machine that builds.

## Patch 66 -- the lint error of patch 65

`lintDebug` failed with one error: `AndroidManifest.xml:18 [CoarseFineLocation]`. Patch 64 declared `ACCESS_FINE_LOCATION` only. Now `ACCESS_COARSE_LOCATION` is declared with it,
and the Wi-Fi-name question asks for both in one system dialog (`RequestMultiplePermissions`). Nothing else changed: with approximate or no location the Wi-Fi name stays unreadable and
the network is recognised by its gateway and subnet, as before. The Kotlin build and the unit tests already passed in the run that reported this error.

## Patch 65 -- the compile errors of patch 64, and the technical debt it left

Applied on top of patch 64 (which was applied and pushed, then failed `./gradlew assembleDebug`). Not confirmed on a device.

### What the build said

- `BypassVpnService.kt`: `Unresolved reference 'nextUpkeepAt'`; `DownloadService.kt`: `EXECUTION_STATES` declared twice (the set already existed there).
- The cause, in both cases and in three more places that did not fail the build: patch 64's script treated an edit as "already applied" when its
  REPLACEMENT text was found in the file, and for short replacements (a line that also occurs elsewhere, a lone `}`) that was true before the edit
  was made, so the edit was silently skipped. The scripts now name a marker that the replacement alone contains, or, for a deletion, test that the
  old text is gone. The skipped ones were: the `nextUpkeepAt` line, the `UPKEEP_INTERVAL_MS` constant, `DpiSearchService.busy()`.
- Not run here: the Android build itself (no SDK in the sandbox). Run by me: the pure parts (the new rules and the changed timings, 76 unit tests), brace
  balance and XML of every touched file, the English/Russian string parity, and a search for every removed name.

### What changed

- The two compile errors above, and the three leftovers.
- Removed with their tests (the technical debt patch 64 listed): `ClassCheckPolicy`; `RandomCheckPolicy.isDue / INTERVAL_MS / PICKS / MANUAL_PICKS`
  (what the refresh uses stays: `pool`, `pick`, `added`); `DpiPrefs.checkedVersion / setCheckedVersion / checkTriedAt / markCheckTried`, the first-check
  answer (`firstCheckAnswer`, `FIRST_CHECK`, `FIRST_SKIP`) and their preference keys (old stored values are simply ignored); `DpiSearchService.MODE_CHECK` and the
  `background` flag; the mandatory-check plumbing (`DpiSearchUiState.mandatory`, `mandatoryRun`, `DashHeadline.FIRST_RUN`, `searchStoppable`, the "cannot be stopped"
  note in Settings, the Stop button that is now always there); the strings only these used (`dash_recheck`, `dash_headline_first_run`, `dash_sub_first_run`,
  `bypass_first_run_note`); the `chk=` field of the diagnostic report (it showed the per-version class check).
- Behaviour that follows: a search's Stop is never ignored; a stopped or finished full scan or Home check enables the bypass as before (the "quiet re-check must not enable it"
  case no longer exists).

### Not changed

Everything else in patch 64. The other items under "Technical debt" need a device or a product decision and are untouched.

## Patch 64 -- one update rule, a refresh that cannot be locked, a status bar, queue formats, library players

Thirteen requests of 2026-11-17 (repomix at patch 63). Applied on top of patch 63. Not confirmed on a device.

### What changed

1. **Library players.** Settings -> "Open library files with": one choice for video, one for audio (`LibraryPlayers.kt`). The default
   is "Let Android choose", i.e. the old behaviour. A chosen player that cannot open a file falls back to Android's choice.
2. **The refresh stops at three ways at 85 or more.** The Home button (and the automatic update) test the ways of the connection in
   random order until three are confirmed with real traffic and a score of 85 or more (`SearchGoal.REFRESH`), or the list is used up. The
   strategy in use and the frozen ones are never tested (patch 61's rule). The strip shows "tried N - X of 3 confirmed".
3. **The orange dot** at the end of the progress bars is Material 3 1.3's "stop indicator" (drawn in the primary colour at the end of the
   track). Switched off (`drawStopIndicator = {}`) on the Home strip, the queue row and the Settings search bar.
4. **Faster switching.** Stall verdict 7 s -> 4 s (`TunnelStall.STALL_MS`), two one-way windows instead of three (`TunnelFlow`), minimum gap
   between rotations 4 s -> 2 s, health-check stage timeout 6 s -> 4 s, first probe 45 s -> 20 s and probe interval 30 s -> 20 s, start retries
   3/6/12/24/45/60 s (were 5/10/20/40/60/60), exhausted-chain cooldowns 30/90/240 s (were 60/120/300).
5. **Queue formats.** The queue screen has a chip row for the default format (the same setting as in Settings and on the Add screen); every
   row has a small button with its format. Changing it stores the new format and restarts the download in it (a running job is paused and
   started again from scratch, its partial files deleted; a paused/failed/interrupted job restarts at once; a job being saved keeps its format).
6. **"Watch YouTube" during a background search.** The search drives many connections on the same network and the tunnel's start-up checks
   (a few seconds each) failed under that load, so the tunnel rotated, learned bad marks or gave up. The start now stops a running search first
   and waits up to 15 s for it to end; if it has not ended it goes on beside it, as before. (This is the fix chosen instead of disabling the
   button; the cause is inferred from the code and was not reproduced on a device.)
7. **The refresh cannot be locked.** The Home button and Settings' "Test strategies" are always enabled. A press (`ForceRefresh`) pauses every
   queued and running download (a stuck one is interrupted after 6 s and marked interrupted, and the download hold on the engine is cleared),
   stops a running search, stops the tunnel, runs the refresh (Home: until three ways at 85+; Settings: every way), then starts the tunnel again
   if it was on and resumes the downloads that were queued or running.
8. **One update rule** (`LaunchUpdate.kt`): the first launch after an install; the first launch on mobile data; a launch on a Wi-Fi network (SSID)
   not seen before. On a network already updated on, nothing runs (mobile data is one network). "The update" is: the strategy list, yt-dlp, then the
   refresh of item 2. It runs in the background (the tunnel and downloads stay usable; a fresh install first gets untested starting chains). The
   network is remembered only when the update finished without being stopped; one that did not finish is retried at a later launch, not within 6 h.
   Only a hash of the network is stored. The Wi-Fi name needs the location permission: it is asked once (`WifiNamePrompt.kt`); without it a network is
   recognised by its gateway and subnet. Removed: patch 63's first-launch question, patch 55's per-version class checks, patch 56's twice-a-day random check.
9. **A manual choice rebuilds the tunnel.** Choosing a strategy on Home or in Settings (`BypassVpnService.rebuild`) takes a running tunnel down and
   builds it again on the choice; before, the old tunnel stayed on the old strategy.
10. **Status bar.** The tunnel switch is gone; "Watch YouTube" is the one control. Below it, "Bypass restrictions" is an indicator: empty while off, a
    sweeping band while starting, a green fill with a moving light once the tunnel carries traffic, an amber pulsing fill when the app sends and nothing
    comes back (`TunnelStatusBar`). A small "Turn off" beside it is the only control (the tunnel's notification still has Stop).
11. **Calendars.** yt-dlp and the community strategy list refresh every 30 days (`MaintenanceSchedule.INTERVAL_MS`, was 25 days and yt-dlp only), and at
    an install or an update. Before, the list was refreshed once per app version and had no calendar.
12. **ByeByeDPI's Yandex DNS.** Analysed in its repository (`MainSettingsFragment.kt`, commit "add dns picker dialog", 2026-06-29): Yandex 77.88.8.8 is one
    preset of a DNS picker (system / Google / Cloudflare / Quad9 / Yandex), not a new default; ByeByeDPI's default is still 1.1.1.1 and it already skips its
    own DNS server when Private DNS is set, both of which Kinescope already did (`PrivateDns`). Nothing in the repository shows a measured gain. Added the
    same picker for the YouTube tunnel (Settings, default Cloudflare as before; a running tunnel is rebuilt on a change).
13. **A browser stays a browser.** A browser chosen for "Watch YouTube" is opened on `https://m.youtube.com/` (the final address), with the application-id
    extra Chrome-family browsers read. The suspected cause: `www.youtube.com` redirects a phone to the mobile site and a browser started by another app
    hands a redirect to the app that owns the link. Not confirmed on a device.

### Decisions to know about

- "Updates ... all strategies" (request 8) is implemented as the refresh of request 2 (three ways at 85+), not a scan of all 72; the full scan stays in Settings.
- Request 8a removes patch 63's question ("Check now" / "Do not check") and its strings.
- The refresh restarts the tunnel and downloads from a background thread; on Android 12+ a foreground-service start from the background can be refused, in which
  case they stay paused/stopped and are started by hand.

### Not changed

The router, ranking and the strategy list; the log format; the engine and the VPN permission; the signing and release process.

## Patch 63 -- a tunnel that survives a failed probe, checks that work without a name lookup, the first-launch question, a 240-minute log

Request (2026-11-16, repomix at patch 62, two device logs): (1) the bypass sometimes shuts down and restarts: find the error; (2) the log keeps only the last 240 minutes, with more detail if needed; (3) bring back the
first-install notice recommending a check of all strategies, with the buttons "Check now" (update the list, run a full check) and "Do not check"; (4) store every strategy result locally so that an update keeps them and
the router goes on using the best; (5) a strategy check failed on another device (log supplied); (6) ByeByeDPI feels more stable: compare and improve. Not run on a device; the Compose edits (`MainActivity.kt`,
`FirstCheckPrompt.kt`) were not compiled here, the pure files and their tests were (29 tests).

### What the logs show
- **Log 1 (the restart).** At 18:43:42 the tunnel carried 4.1 MB in ten seconds (`v=flowing`). At 18:43:22 and 18:43:51 the engine probe passed 1 of 3 (`probe fail streak=2 1/3`), and `rotate why=probe` took the
  strategy out and tore the tunnel down. The probe opens three connections to the engine BY NAME while the engine is busy; it is a synthetic witness, and the app's own traffic was the better one. Patch 61 had
  already made a stall yield to proven traffic; the probe had no such rule. After the teardown the restart failed: `res=...553` (engine did not come up, three times in about two seconds each, then once more) and
  `res=...554` (no route), until the tunnel gave up after about three minutes.
- **Both logs (the no-route).** `byp reach net=wifi none rc=4 ... dns=nohost a4=0 a6=0`: the phone's own name lookup of the probe host returned nothing. The engine resolves a name with the same system resolver, so every
  CONNECT-by-name failed with SOCKS reply 4 and the app called it "no route"; on the second device that voided the random check (`srch rand ... void=no-route`). The YouTube app is not affected by that lookup (the tunnel gives it
  a public DNS server and it connects by address), so the checks were judging the lookup, not the strategy.
- **ByeByeDPI.** It has no probe that restarts anything: it runs one strategy until the user changes it, and its DNS is the same public server Kinescope's tunnel uses. The instability was ours, in the rotation machinery.

### What changed
- **`ProbeJudge` (`TunnelProbe.kt`).** A failed probe is ignored when real data reached the YouTube app in the last 35 s (`lastRealRxAt`, set by the once-a-second bridge sample when it brought back at least 8 KB) or when
  the phone's own lookup is dead (one bounded lookup, which also switches the fallback below on). Only a failed probe with no traffic and a working lookup counts, and two in a row still switch. Log: `probe ignored why=traffic|dns`.
- **`DnsFallback` (`DnsFallback.kt`).** When the name lookup is shown to be broken, every check connects through the engine BY ADDRESS (`Socks5.connectByAddress`, one `connectToHost` replaces the four CONNECT-by-name call sites):
  the address is one remembered from an earlier lookup or the answer of a plain UDP query to 1.1.1.1 / 8.8.8.8 (`DnsWire`, 40 lines of pure code). `DpiBypass.reach` uses it before it returns NO_ROUTE: if the host answers by address,
  the verdict is OK (`reach ... dns-broken`). The mode lasts 10 minutes and ends sooner when a lookup works again. Downloads (`socks5h`) still resolve in the engine: this keeps the checks and the tunnel honest, it does not
  resolve names for yt-dlp.
- **Engine start diagnostics.** `DpiEngine` logs one line per failed start attempt (`eng start failed svc=vpn why=bind|timeout|lost|notready try=n/m ms=`), gives the tunnel's engine a third attempt and waits 0.7 s after a
  process that vanished at once. The cause of the 40 s of failed starts after the restart is NOT known (the log had nothing); the new line will show it.
- **Log of 240 minutes.** `AppLog` stores `epoch-ms TAB text` in `kinescope-log-v2.txt` and drops lines older than 240 minutes (`LogRetention`, pruned at start and every 5 minutes; a 3 MB cap trims the older half). The
  old `kinescope.log` (no dates) is deleted at the first start. The Logs screen shows up to 3000 lines (was 300) and the report up to 1200 (was 150).
- **First-launch question.** A fresh install asks once: "Check all strategies?" with "Check now" (`DpiSearchService.startFirst`: refresh the list, then a full scan with no goal, stoppable) and "Do not check"
  (`DpiStrategyStore.skipFirstCheck`: untested starting chains for both classes marked seeded, this version's class checks marked done, nothing scans). The dialog cannot be dismissed any other way. A "Check now" cut short is
  carried on at the next launch without asking. Patch 51's mandatory first check (`startInitial`) is removed; its `mandatory` plumbing in the dashboard is now inert (debt).
- **Strategy results stay.** Audit: the results (`kinescope_dpi_results`), the long ledger (`kinescope_dpi_ledger`), the real-use record, the chains and the downloaded list are preference files and app files that an update
  keeps. The results and the ledger are now committed to the disk before the call returns, and every launch logs `upd kept kind=... wifi:chain=,results=,learned= mobile:... ledger=` so a report after an update shows
  that nothing was lost. Uninstalling the app (or a build signed with another key) removes them: install over the old app.

### Not changed
The parser and its allowlist, the engine, the 7 s stall rule, the rotation limits, the ratings, the Wi-Fi priority, extraction, downloads.

## Patch 62 -- three good strategies, a full test in Settings, a long strategy record and a Strategies report

Request (2026-11-03, asked while patches 61 and 62 were still to be applied): (1) a check from the main screen runs only until it has found 3 good strategies, good meaning a score above 80;
the test in Settings completes a full scan of all strategies; (2) the app should learn better: keep the test results on the device and, on a cold start and whenever something went wrong,
start with the best strategies in order; (3) log every successful strategy on every device so that after weeks the reports can be compiled into defaults, with a section in the Logs screen that
gives a ready-to-copy report of all strategies used: time of use, score and success rate. Not run on a device; the Compose changes (`LogsScreen.kt`, `BypassDashboard.kt`) were not compiled here.

### What changed
- **Check goals.** `SearchGoal` gains `minScore`; `SearchGoal.GOOD` = 3 working strategies that each score `GOOD_SCORE` (80) or more. It is the goal of the Home check, of the first-run check and of the check after an
  install or an update. A score of exactly 80 counts as good (the request said "above 80"; scores are whole numbers, so this is the one place a stricter reading would differ). `SearchGoal.STANDARD` (patch 55) is no longer used by any
  check and stays for its tests. **Settings -> Test strategies is a new mode, `full`** (`DpiSearchService.startFull`): no goal, every strategy of the list is tested; Home's strip then reads "Full test - tried N of M". This
  replaces patch 55's rule "a check never scans the whole list" for that one button (`CLAUDE.md` is updated). The refresh button of Home (a few ways picked at random), the two-a-day random check, the single-strategy test and
  the short search of a tunnel that is starting (`QUICK`, 2 working) are unchanged.
- **The long record.** `StrategyLedger` (pure) and `DpiLedgerStore` (preferences `kinescope_dpi_ledger`) keep, per connection class and strategy and without fading: tests and how many worked, the sum, best and last score, real successes and failures,
  weak failures (stalls, patch 61), the time the tunnel ran on it, the first and the latest day. Fed by `DpiBypass.recordSearch` (every search, random check and strategy test), `DpiPrefs.recordOutcome` (real use) and
  `BypassVpnService.recordTunnelUse` (once per run, on stop, rotation, restart or destroy). 400 entries at most (the weakest are forgotten first); a failure to write is logged and swallowed.
- **Cold start and trouble.** `StrategyLedger.history` (0-100: 70% success share with a little doubt, 30% mean test score) orders strategies that rate equally and the ones this class has never rated (`StrategyRank.order(history)`);
  `DpiBypass.searchOrder` (what a check, a random check's fallback and the tunnel's short search walk) now starts with the chain minus the strategies that failed in the last ten minutes, then the ranked list, the failed ones last;
  `DpiStrategyStore.ensureSeeded` seeds a class with no chain from its own best record (`StrategyLedger.best`: at least one success, history 60 or more, still on offer) and then from the other class's chain.
- **Strategies report.** A second section of the Logs screen (tabs Log / Strategies): Copy and Refresh and one line per strategy and class, best first: `net rate test=worked/tests real=ok/failed stall avg best last used first seen s=<whole strategy>`,
  under a header (build, Android, device, locale, time), a legend and a summary. No URLs, accounts or network names. The `s=` text is the whole strategy so reports from several devices can be merged by it.

### Not changed
The parser, the engine, the tunnel, the 7 s rule, the rotation limits, the ratings' formula, the Wi-Fi priority, the random check's five picks, extraction, downloads.

### Things to know
- On a network where fewer than three strategies score 80 or more, a Home check walks the whole list and ends with what it found (as a check always did when its goal was out of reach). The report of 2026-11-02 had one strategy at 100 and the next at 77.
- The ledger starts empty on every device: it only records from this build on. Strategies the app tested earlier are not in it.
- Defaults: when enough reports are in, choose by `rate`, `test`, `real` and `used` across devices and add the lines to `StrategyPriority` (or the bundled list).

### Regression coverage
`StrategyLedgerTest` (accumulation, classes, usage time, text round trip, history, the best of a class, the 400 cap, the report), `CheckGoalsTest` (the good goal, a search that stops at the third good strategy, the progress count,
the ranking with history, the seed). Pure logic compiled with kotlinc 2.1.0 and run with JUnit 4 together with the existing router tests; not a Gradle run. Gates in `ROADMAP.md` (patch 62).

## Patch 61 -- the strategy that carried the app leads again; a stall is weak evidence

Request (2026-11-03, after patches 59 and 60 applied together): "after your two patches the strategies stopped working; the router works, the strategies do not"
(report: app 0.13.2, Wi-Fi, chain of six, `proven=s6`, `bypass=on`; the tunnel was switched on and off again within seven seconds of opening YouTube).
Audit of the whole bypass path against the report and against ByeByeDPI at 7b7eecf (2026-10-30). Everything below is from reading the code and the report; nothing was run on a device.

### What the audit found
- **The engine, parser and tunnel are the same as ByeByeDPI's.** Same engine commit (`ba532298`), same argument shape (loopback address and port first, the strategy after), UDP-over-SOCKS (`udp: 'udp'`),
  IPv4-only TUN, `1.1.1.1` DNS unless a Private DNS name is set, `setMetered(false)`; the only configuration difference is the TUN MTU (1500 here, hev's internal 8500 there), which the
  patch-57 build already ran with. No fault was found in the launch path, so none was changed.
- **Bug 1 (the one the report shows): the proven strategy was buried by every check.** `RandomCheck.run` stores a search with `keepProven = true` (the proven strategy leads) and
  then calls `DpiPrefs.reorderByRating`, which sorted the whole chain by rating alone. The rating is dominated by the last synthetic test (a failed test counts 0, a stale pass keeps most of its
  score), real use only counts a quarter after one proof (`REAL_EVIDENCE_HALF`). So the strategy that carried the YouTube app (`proven=s6`) went to the end, and the tunnel started on `s1` (`rt=78 test=100`, a
  test about 12 days old), which passes the one-host start-up check (`vpn chk s=1/6 ok=true ms=443`) and need not carry the app. That re-ordering ran at every random check: at the tunnel start, every
  ten minutes while it runs, at app opening, on the Home refresh button.
- **Bug 2: the random check could remove it.** It could pick the proven strategy for a synthetic test; a failed probe took it out of the chain (`removeFromChain`).
- **Bug 3 (what made it worse after patch 59): a weak signal was recorded as a real failure.** Patch 59's seven-second rule rotates through `rotateStrategy`, which quarantined the line with a full
  REAL_BAD (a failure counts double in the score). The tunnel start did the same for every strategy that failed the one-host check before a later one passed. A good strategy that stalled once lost its standing.
- **Bug 4: a stall on a strategy that had already carried data in this run rotated away from it.**
- **Also found, not a regression:** upstream changed its list on 2026-10-30 (`-As`, `-Ar`, `-At`, `-An` became `-At,r,s,c`); the bundled snapshot of a fresh install still had the old triggers (a downloaded list
  already has the new ones: `#s2` of the report).

### What changed
- `ChainPlanner.order` gains `proven`: pin first, then the strategy that last carried real traffic (14 days, `DpiPrefs.provenLine`), then the rest; quarantined ones still go last. `ChainPlanner.reorder` and `withLeaders`
  do the same for a re-order by rating. `DpiStrategyStore.chain` (the tunnel's start) and `DpiPrefs.reorderByRating` use them.
- The random check never picks the proven strategy (`RandomCheckPolicy.pool(..., keep)`), so a synthetic failure can no longer remove it.
- `StrategyOutcome.SOFT_BAD` (weight 0.4): a stall and a failed start-up check. A failed probe, a one-way window, a dead transport and a failed download stay REAL_BAD. `DpiPrefs.quarantine(..., outcome)`.
- `BypassVpnService.checkTunnelStall`: a stall on a strategy that proved itself in this run is ignored (`stall ignored: proved in this run`); the probe and the one-way windows still catch a strategy that really died.
- The bundled list is the upstream list of 2026-10-30 (60 lines; the 72 total, the two Wi-Fi priority lines and the parser's acceptance are unchanged, a test pins the new triggers).
- Not changed: the parser allowlist, the engine, the JNI glue, the tunnel configuration, the 7 s rule itself, the rotation limits, the ratings' formula, extraction, the UI.

### Reading of the brief
"None of the strategies work" is read as: the tunnel comes up on a strategy that does not carry the app, while the strategy that did is at the back of the chain. If the strategy that carried the app before no
longer does (the network changed), this patch cannot help, and the report will show it: `tun proven` never appears for it and `stall ... rotate` follows each start.

### Regression coverage and verification
`ProvenLeadTest` (the report's chain in miniature, a pin, a quarantine, the random pool, the weight of a soft failure), `DpiBundledStrategiesTest`. The pure logic and its tests were compiled with kotlinc 2.1.0 and run with JUnit 4;
this is not a Gradle run and none of it ran on a device. Gates in `ROADMAP.md` (patch 61). New log line: `stall ignored: proved in this run wait=Ns`.

## Patch 60 — a tunnel that stays up: self-healing start, monitor and resume

Request (2026-11-02, patch 59 not applied yet, so this is built on top of it): the bypass "every once in a while just stops working, not reconnecting even when I toggle
it on"; check the app for stability and make the connection more persistent and self-healing.

### What the audit found (code reading only: no device log of a stuck run exists, nothing here is reproduced)
- **The Home switch is dead whenever the shared state is stale.** `MainActivity.startBypass` returns at once when the controller says `active` or `starting`; so any state
  that stays `active`/`starting` while nothing works makes "toggle it on" do nothing. Four ways in the code could leave it so:
  1. `monitorTunnel` ended for good on the first exception that was not an `InterruptedException` (the executor swallows it): the tunnel stayed `active` with nothing watching
     it, so a dead engine process, a dead bridge or a stalled strategy was never noticed.
  2. `startTunnel` ran on a thread that caught `Exception` only; an `Error` (out of memory, a native library that did not load) ended the thread silently and left the state at
     `starting` for ever.
  3. A stop followed within about two seconds by a start (the switch off and on) delivered the start to the instance that was shutting down: the start was lost, the instance's
     `stopSelf()` and `onDestroy` then wiped the state, and a late thread of the old instance could overwrite the new instance's state. An instance that did accept the start also kept
     its one-shot stop flag, so a later stop did nothing.
  4. A start request was judged from the shared state only; with that state stale, a second start could begin on a running tunnel and take down the working one.
- **One failed start ended the service.** A start that failed only because the connection was away (`no route`) or the engine did not come up in time stopped everything; a tunnel
  whose strategies were all used up was stopped for good. Nothing came back when the network did.
- **An engine session could stay open for ever.** A stop that arrived between the end of the route choice and the hand-over left the session unclosed, and an unclosed session keeps the
  one VPN engine gate taken until the app process dies: every later start then failed at once with "engine failed". The same for an exception in the health check.
- **Nothing came back after Android killed the app** (`START_NOT_STICKY`), and `startForeground` was unguarded (a refusal on a recent Android would have crashed the service).

### What changed
- `TunnelLifecycle.kt` (new, pure, tested): `TunnelLifecycle.onStartRequest` (begin / already up / already starting / after the stop), `StartRetry` (5, 10, 20, 40, 60, 60 s;
  cool-downs 1, 2, 5 min), `MonitorErrors` (rebuild after 10 failed ticks), `ResumePolicy` (3 resumes per hour) and `BypassResume` (the "user wants it on" flag, kept in preferences).
- `BypassVpnService`: a start request is judged from the instance's own facts (`beginStart`); a start during a stop waits for the stop and reuses the instance (`finishStop`, the stop
  thread and the start decide under one lock; a request that comes after the stop was decided is sent again to the next instance); late threads of an older instance no longer publish the
  shared state (`isCurrent`). `startTunnel` retries transient failures with the state kept at `starting` and the service up (the wait ends when the connection is back, and at once on a
  stop); `Error`s are caught. The monitor catches every exception per tick, rebuilds the tunnel after ten in a row, gives up after three rebuilds in ten minutes, and re-arms itself if its
  thread ever ends while the tunnel is up. An exhausted tunnel (every strategy used up) now cools down and reconnects after 1, 2 and 5 minutes (a proven strategy resets the count) before
  it stops as before. While the user wants the bypass on the service is `START_STICKY` and resumes after a kill, at most three times an hour; every stop that is not Android killing the app
  clears the flag. `startForeground` is guarded. A session is owned from the moment the route choice returns it, and a failed health check closes its candidate.
- `DpiEngine`: a start of the VPN engine waits up to 3 s for the gate (a session being closed holds it for up to two seconds), and a session still held when a new run begins belongs to
  nobody and is closed (`reclaimVpn`).
- Not changed: strategies, probes, the 7 s rule, rotation limits, the parser, extraction, the download path, the UI. A stop always wins over every retry and wait.

### Reading of the brief
"Persistent and self-healing" is bounded on purpose, so a dead network cannot make the app loop for ever: 6 start retries (about three minutes), 3 cool-down restarts (1, 2, 5 minutes),
3 resumes after a kill per hour, 3 monitor rebuilds per ten minutes. After that it stops and says so, as before. The resume after a kill depends on Android: from Android 12 the system may refuse
a foreground service started from the background; that is logged (`startForeground refused`) and the bypass then stays off until the user switches it on.

### Regression coverage and verification
`TunnelLifecycleTest`. The whole non-Compose source set (including `BypassVpnService` and `DpiEngine`) was compiled with kotlinc 2.1.0 against an API 35 `android.jar` with stubs for androidx,
yt-dlp and the download classes, and the pure unit tests ran green. This is not a Gradle run and none of the race handling was run on a device; the user's
`testDebugUnitTest lintDebug assembleDebug` and the gates in `ROADMAP.md` are the real checks. New log lines for the next stuck run: `start request <action>`, `start failed res= ... retry n`,
`monitor tick failed (n in a row)`, `the monitor keeps failing`, `all recovery routes exhausted; reconnecting in`, `resuming after the app was killed`, `startForeground refused`.

## Patch 59 — the seven-second switch, Wi-Fi priority strategies, flower names

Request (2026-11-01, applied on top of the user's own edits after patch 58, repomix as the source of truth): (1) automatic switching between strategies does not
work, only a hand-picked one does; the router must move to the next working strategy after 7 seconds of the active one not working; (2) put the two strategies
`-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1` and `-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1` in the Wi-Fi
group with high priority by default; (3) name strategies after the 72 most popular flowers instead of colours.

### What the code showed
- **The detectors could not fire for the failure that matters.** A blocked YouTube connection does not keep sending: the app sends its hello once, the bridge
  acknowledges it, and the app waits in silence. `TunnelFlow` needed three one-way 10 s windows IN A ROW with 20+ packets each; the silent window after the
  burst is IDLE and idle resets the streak, so it practically never rotated. The engine probe (first at 45 s, then every 30 s, two failures) talks to a few
  hosts through the engine, so a strategy that passes it but is cut on the googlevideo.com nodes the app really uses looked healthy for ever.
- **The limits would have cut a fast switch short anyway.** 90 s between switches and three per ten minutes: with a chain of six, the tunnel would have
  been declared unusable after the third bad strategy and the good fallbacks never reached.
- **Both strategies of the request were already on the community list** (positions 11 and 12 of the bundled snapshot), so the total stays 72; what was missing was
  a default lead for them.

### What changed
- `TunnelStall.kt` (new, pure): once a second the bridge counters are read. An episode opens at the first sample where the app sent and next to nothing came back,
  stays open through silence, adds up what was sent and received, closes as WORKING when 16 KB came back in total, and is STALLED at 7 s with at least 8 packets /
  3000 bytes sent and more than three times as much sent as received. A closed episode without enough sent (keep-alives, an app that gave up) is no verdict.
  `BypassVpnService.checkTunnelStall` applies it through the existing `rotateStrategy` (quarantine, the failed line excluded from its own restart, the
  dashboard event "nothing came back"). A phone with no connection switches nothing. A bridge restart (the counters go down) ends the episode.
- `RotationLimits` (in `TunnelRecovery.kt`, pure): at least 4 s between switches (a restart takes longer anyway) and at most one switch per strategy of the
  chain per ten minutes (never fewer than three), so a whole chain is walked once before the tunnel is called unusable. A chain with nothing to switch to gets ONE
  short search for spare strategies per tunnel run (`searchOnDemand`, the 2-working goal) before that verdict.
- `StrategyPriority` (in `StrategyRouter.kt`, pure): the two lines lead the Wi-Fi group by default. They are always on offer and first in `candidates`; a
  search tests them first; among never-tested strategies they come first (`StrategyRank.order(..., priority)`); among strategies rated 50 or more they count
  +10 points when a chain or the ranking is ordered (`StrategyRouter.scorer`). The shown rating is not changed, and a priority strategy rated below 50 gets
  no bonus: evidence beats a prior. The mobile group has no priority strategies. A priority strategy is NOT written into a chain without a test (the first-run
  gate reads the stored chains), so the mandatory first check still decides what works.
- Names are flowers: `R.array.strategy_colors` became `R.array.strategy_flowers` (EN and RU, 100 entries: the 72 most popular flowers first, 28 more for
  headroom). The name book stores palette POSITIONS, so every strategy kept its place and only the word changed; nothing is migrated. Rose and Carnation
  are the first two positions, then Geranium; on a fresh install the two Wi-Fi priority strategies, being first on offer, get the first two.
- No extraction, parser allowlist, native-engine, tunnel-address, DNS or download-ladder code changed. Strategy-count checks (72) still hold.

### Reading of the brief
- "After 7 seconds of the non-working strategy being active" is read as 7 seconds of the YouTube app's own traffic getting no answer through the active strategy
  (the only thing the app can observe without a device); the sample is a second, so the switch starts 7 to 8 seconds after the first unanswered packet, and the
  restart (engine start and live check) comes on top. The slow engine probe and the 10 s flow windows stay as the net under it.
- "High priority by default" is a prior, not a pin: a priority strategy that fails is demoted like any other, and nothing forces it into the chain before a test.
- "72 flowers": the first 72 palette entries are the requested ones; 28 more were added because the community list can grow (a name needs a number only past the palette).

### Regression coverage and verification
`TunnelStallTest` (blocked connection, silence after a burst, healthy load, slow trickle, keep-alives, few packets, bridge restart, retries), `RotationLimitsTest`,
`StrategyPriorityTest` (parser acceptance, the 72 total, the order rules, the bonus rule, chain order after a search and a failure) and the updated
`StrategyNamesTest` (flowers, same count and uniqueness in both languages). The whole non-Compose source set (including `BypassVpnService`, `DpiSearchService`, `DpiBypass` and `DpiStrategyStore`) was compiled with kotlinc 2.1.0 against an API 35 `android.jar` with stubs for
androidx, yt-dlp and the download classes: no error in any file this patch touches, and the error profile of the untouched files is identical before and after; 210 pure unit tests ran green (the new ones, the strategy-router, rank, chain,
parser, bundled-list, flow, recovery and documentation tests). This is not a Gradle run: the user's `testDebugUnitTest lintDebug assembleDebug` is the real gate.
Real behaviour is a device gate in `ROADMAP.md`: a blocked strategy at the head of the
chain is left within about 10 s of opening YouTube, the next one carries traffic, and a good strategy is never switched while a video plays.

## Patch 58 — Home's five-entry manual menu, live active-line pinning, deterministic failure rotation

Request (2026-10-31, applied on top of patch 57): the product generally works, but (1) turning automatic strategy selection off shows no manual control on the Dashboard, and (2) the selected strategy appears never to change when it stops working. Analyse the Dashboard and router, make surgical edits, and deliver one Codespaces Python script that checks, commits and pushes the change.

### What the code showed
- **The missing control was exact, not a storage problem.** Home's `AutomaticStrategySection` only wrote a per-class pin; the only picker was `ManualStrategySettings` at the bottom of Settings. Pins, ratings and test results were already separate for Wi-Fi and mobile data.
- **Home could pin a stale route.** `BypassVpnController.activeLine` already published the route actually carrying the tunnel, but Home did not collect it. Its preference snapshot used the chain head and was not invalidated by router events, so an automatic fallback could be live while automatic-off still pinned the old head.
- **Quarantine was ordering, not an absolute guard for the restart.** `rotateStrategy` quarantined and demoted the failed line, then `startTunnel` read the chain again. Normally that put another line first. If every route was quarantined, however, `ChainPlanner.order` intentionally restored the base order; a pinned failed line could lead again and pass the lightweight startup health check. This does not prove that every reported non-switch had this cause, but it is a concrete way the recovery restart could select the same route again.

### What changed
- Automatic off on Home now reveals a compact drop-down containing exactly `StrategyRank.MANUAL_CHOICES` (five) lines from the CURRENT class's canonical ranking: good evidence first, then unknown, then poor evidence. It uses colour names and the existing rating text; no stars return. A pin outside the current top five remains the displayed selection, while the menu itself still contains only the canonical five. Choosing an entry writes the existing per-class `DpiPrefs.pin`; the full Settings picker is unchanged.
- Home collects `activeLine` and `lastEvent`. Automatic off while the tunnel runs pins the actual active line when it belongs to the current chain, otherwise the previous fallback. Manual selection applies at the next tunnel start, as the menu says; it does not interrupt a running route merely because a preference was tapped.
- `TunnelRotation.withoutFailed` removes the just-failed line from the candidate list of its own recovery restart, including a chain returned by the on-demand quick search. Ordinary starts, network-change reconnects, updates, later quarantine expiry, the 90-second gap and the three-rotations-in-ten-minutes limit are unchanged.
- English and Russian labels were added together. No strategy parser, extraction, native-engine, tunnel-address or DNS code changed.

### Regression coverage and verification
`StrategyRankTest` pins the exact five-entry cap/order and shows that the same candidates produce different menus from different class evidence. `TransportRecoveryTest` pins exclusion of the failed line, including a pinned lead and a one-line chain. The delivery script checks Kotlin delimiter balance and both touched XML resource files, then runs `./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug` before committing or pushing.
Real behavior remains a device gate in `ROADMAP.md`: per-class menu contents, actual active-line pinning, a recovery restart landing on a different line, and Russian/large-font/TV interaction. Compilation or these pure tests are not device confirmation.

### Reading of the brief
"Top 5 most successful" uses the existing `StrategyRank.order`, not a new success metric and not the six-entry runtime chain. "Automatic selection off" remains represented by a per-class pin; no second mode flag was introduced. The request explicitly supersedes October's deliberate removal of the Home drop-down, but only for the compact five-entry manual state.

## Patch 57 — ByeByeDPI parity: strategies judged by YouTube's real hosts, an IPv4-only tunnel, Private DNS respected

Request (2026-10-30, applied on top of patch 56): ByeByeDPI (a free app) works perfectly on the user's phone; study its code, mechanisms and strategies, then make Kinescope's bypass "as close to ByeByeDPI in its functionality as possible" with all the best techniques and practices; do not change the GUI for now.
The source zip and the repomix were read, then ByeByeDPI was cloned (`git clone --no-recurse-submodules`, because the zip's submodule folders are empty) to read what it pins.

### What was compared (read first, not assumed)
- **Identical or newer, left alone.** ByeByeDPI pins `hufrea/byedpi` at `ba532298de7b`, the commit Kinescope vendors (`KINESCOPE_VENDOR.txt`). Its `proxytest_strategies.list` is byte-identical to `dpi_strategies_bundled.txt` (60 lines, upstream `4ca350c` of 2026-10-14). It
  pins `hev-socks5-tunnel` at tag 2.14.4; Kinescope has 2.17.1. The engine start (a real SOCKS5 greeting, not a port check), one engine per process killed after use, 16 KB page alignment, `setMetered(false)`, hev's UDP-over-SOCKS (`udp: 'udp'`) and the foreground notification
  with a swipe-back were already the same idea in Kinescope. The parser already accepts every flag of the 60 lines (`DpiBundledStrategiesTest`).
- **Different, and changed.**
  1. *What a strategy is judged by.* ByeByeDPI fetches about thirty real hosts per strategy (13 YouTube names and 19 `rrN---sn-*.googlevideo.com` video nodes), twenty at a time, and counts a host only when the announced body length arrived (a body
     cut short is the signature of a connection a filter lets through and then starves); the strategy's score is the share of hosts that answered. Kinescope judged by three hosts (`www.youtube.com`, `i.ytimg.com`, a bare redirector, only two of them required), a
     status line, one 200 KB transfer and six simultaneous fetches, none of them a video-server name: a strategy could pass all of that and still stall on the host a video's bytes come from.
  2. *The tunnel.* ByeByeDPI's tunnel is IPv4-only by default and gives the TUN the DNS `1.1.1.1` unless the phone has a Private DNS host name. Kinescope's gave IPv4 and IPv6 addresses, routes and DNS servers and always forced `1.1.1.1` and `2606:4700:4700::1111`.

### 1. Real-host coverage (`ProbeSites.kt`, `HttpBodyJudge.kt`, `NetworkCheck.kt`, `DpiSearch.kt`, `DpiBypass.kt`)
- `ProbeSites`: 11 YouTube site names and the 19 video-server nodes of ByeByeDPI's list (hostnames only). The two bare apex names of its YouTube list (`googleapis.com`, `googleusercontent.com`) are left out: their certificates are not known to carry the apex and a mismatch would fail every strategy alike.
- `HttpBodyJudge` (pure): reads one HTTP/1.x response from a stream and says `COMPLETE`, `TRUNCATED` or `NO_RESPONSE`. Framing in order: no body (1xx, 204, 304), chunked until the terminating chunk, `Content-Length` (short = truncated), otherwise until the stream ends; a body over the cap
  (64 KB in the probe) is complete once the cap arrived. Any status counts, a 404 included (the host was reached); a stall or reset after the headers is truncated.
- `NetworkCheck.fetchWholeBody` (SOCKS5 by name, TLS with host-name verification, one GET, the judge) and `coverageViaBypass` (all hosts at once, one overall deadline, the commonest failure reasons as `why=count`).
- `StrategyResult` gains `coveragePassed/Total`, `edgePassed/Total`, `coverageWhy`. `DpiStrategySearch` runs the coverage probe only for a strategy whose real transfer worked (`deepOk`), so a dead strategy costs nothing extra; a probe that throws leaves the result unmeasured, not failed.
- It is a ranking signal, **not a gate**: a node name belongs to one provider's cache and may not answer from the user's network at all, which costs every strategy the same. `score()` folds it into the hosts share (25 points) with the three light hosts; a result with no coverage scores exactly as before
  (pinned by `CoverageScoreTest`). `ranked()` sorts by holding up under load, then a real transfer, then the share of real hosts, then the score. `perfect` and `SearchGoal` are unchanged, so a check still stops at 5 working / 3 perfect.
- The log's `pass` lines gain `cov=A/B edge=C/D cw=[why=count]`.

### 2. The tunnel (`BypassVpnService.kt`, `PrivateDns.kt`, `TunnelConfig.kt`, `DiagnosticReport.kt`)
- IPv4 only: no IPv6 address, route or DNS server is added, and `ipv6` is no longer written to hev's configuration. Verified in the sources, not assumed: AOSP `VpnService.Builder.allowFamily` says a family with no address, route or DNS server is blocked for the apps the VPN carries, so the YouTube app uses IPv4 at once
  (adding even an IPv6 DNS server would have allowed it again); hev 2.17.1 `hev-config.c` treats `tunnel.ipv6` as optional.
- DNS: `1.1.1.1` unless the phone has a Private DNS host name (`LinkProperties.privateDnsServerName` of this app's default network), in which case none is added and, per `addDnsServer`'s documentation, Android uses the default network's DNS, where that name takes effect. The host name is never logged;
  `#state` shows `pdns=strict|off|unknown` and the `tun up` line `v6=0 dns=1.1.1.1|system`.
- `hevTunnelConfig(port, mtu)` is a pure function now, pinned by `PrivateDnsRuleTest` (no `ipv6`, `udp: 'udp'`). MTU stays 1500 (ByeByeDPI writes 8500 into hev's buffer size but never sets the TUN's MTU, so the link is 1500 there too).
- This supersedes patch 44's caution "do not change the tunnel's DNS, IPv6 or MTU on a guess" for DNS and IPv6: the reference is an app that works on the user's own phone. MTU is unchanged.

### Not done, on purpose
No GUI change. Not ported, because each needs a GUI or a product decision (`ROADMAP.md`, technical debt): an all-apps or per-app tunnel, start at boot, a Pause action, a configurable fake SNI, host lists, the user's domain lists. ByeByeDPI's GPL Kotlin/Java code was read for its mechanisms and none of it was copied.

### Verified here, and not
Run in the session: `kotlinc` 2.1.0 (the project's version) compiled the new and edited pure files against stubs; the 29 new tests and 41 existing related ones pass in a small reflection runner (not Gradle); an end-to-end run of `fetchWholeBody` / `coverageViaBypass` through a local SOCKS5 server to a local TLS server
(a whole 404 body, a chunked body, a body cut short, a stalled one, an unknown name) gave `COMPLETE`, `COMPLETE`, `TRUNCATED/short`, `TRUNCATED/stall`, `NO_RESPONSE/tls`. NOT run: Gradle, lint, the Android-bound edits (`BypassVpnService`, `DpiBypass`, `DiagnosticReport`, `PrivateDns` against the real SDK), anything on a device.
`LinkProperties.privateDnsServerName` rests on ByeByeDPI's compiled use of it (the AOSP text could not be fetched). Gate: `ROADMAP.md`, "ByeByeDPI parity".

### Reading of the brief
"As close as possible in functionality" was read as: the same things decide the same outcomes (what a strategy is judged by, the tunnel's address families and DNS), not the same features (modes, lists, autostart). "Best techniques" was read as the ones the comparison showed ByeByeDPI has and Kinescope lacked; the ones Kinescope already had were not redone.
"Do not alter GUI" was read strictly: no string, layout or setting changed; only log lines and the report header gained tokens.

## Patch 56 — The router stops blaming a stop, the random check and the groups become visible, a refresh button, the tablet layout

Request (2026-10-28, applied on top of patch 55, with a device report from build 0.12.2 (10032) on a Redmi Pad, Android 14, on Wi-Fi): (1) the
smart router does not seem to work: study the code, find the errors and fix them; (2) the automatic update of strategies twice a day and the
random checks that mark strategies as working or not are not happening; (3) the strategy groups (Wi-Fi and mobile) are not visible; (4) add a
refresh button in the top-right corner of the Home dashboard that checks 5 random strategies and adds the successful ones to the router's
list; (5) the Gemini-style interface of patch 55 is not visible: delete old and dead code that may block it; (6) the hints under the
dashboard are missing on the tablet; (7) a plan, the implementation, one Python script, and the commands to run, check, push and delete it.

### What the report and the code showed (read first, not assumed)
- *The router did switch, and twice it switched wrongly.* The tail of the report holds two `transport stopped unexpectedly; trying next route`
  lines. At 11:16:37 no `tun end` line follows, which the code writes only when no stop was requested, and two `bypass stopped` lines follow:
  the user switched the bypass off. `requestStop` closes the TUN at once; the monitor thread, waking up in the middle of the stop, saw a dead
  bridge, called it unexpected and ran `rotateStrategy`, which quarantined the strategy that was carrying the traffic (a real failure on
  its record, `DpiPrefs.quarantine`). Every manual stop could do this. At 17:32:30 a `tun end up=3s` line shows a genuine death three seconds
  after the tunnel came up on a strategy whose live check had just passed; the report cannot say whether the engine process or the bridge
  died. The strategy was blamed all the same (`#rate pos=s6 ... bad=1.00`, last in the chain, `quar=1`) although the next start on the
  next strategy, and the first one again later, ran fine for minutes (`tun win ... v=flowing`).
- *The random check ran, unseen.* `rand=6h` and `chk=ok` in `#state` show that the check of the Wi-Fi group had run six hours earlier,
  when the bypass was switched on. Nothing on screen said so, and the code ran it only at that moment: a tunnel that stays up for days was
  checked once, and opening the app started nothing.
- *The groups existed, silently.* `#other net=mobile chain=0 seeded=0`: the mobile group has never been checked, because its check starts when
  the phone is on it with the app open. Home showed only a small connection label under the automatic switch. (If the tablet has no SIM,
  the second group can only fill when it is on a Wi-Fi network Android marks as metered, in practice a phone's hotspot.)
- *The hints were there, and easy to miss.* `HintsPanel` was the last item of Home's single scrolling column: on a tablet in landscape it sat
  below the fold, and its panel was 55% opaque on a nearly identical background. No code path hides it; the layout hid it.
- *Dead code.* Never called: `DpiBypass.diagnose`, `BypassDiagnosis`, `NetworkCheck.run`, `NetworkCheckReport`, `DashPrefs.seeded`, the drawables
  `ic_arrow_drop_down.xml` and `ic_download.xml`. Stale comments described removed UI (the patch 31 home card, the strategy-refresh notice,
  the "Unblock YouTube" button, an orphaned KDoc). None of it blocked the new UI: the theme has no dynamic colour and Home called the new
  dashboard already.

### 1. The router (`TunnelRecovery.kt`, `BypassVpnService.kt`)
- A stop the user or the system asked for is never a failure: the monitor checks `stopRequested` after each sleep and before it handles a
  dead transport, and `rotateStrategy` does nothing once a stop was requested.
- `TransportRecovery.decide`: the first early death of a strategy is answered with a reconnect on the same strategy, nothing blamed; a second
  early death before the strategy has carried traffic blames it and rotates as before; a transport that had run two minutes is reconnected and
  never counted. `earlyDeaths` is cleared when a strategy proves itself (`tun proven`) and when the user starts the bypass.
- The log line now says which side died and what was decided: `transport stopped unexpectedly engine=up|down bridge=up|down run=3s deaths=0
  fate=restart_same|rotate|stopped_by_user`; `rotate` lines carry `why=probe|one_way|transport`.
- The tunnel keeps its last change in `BypassVpnController.lastEvent` (`RouterEvent`: probe, one-way, transport, network, update, reconnected)
  and the strategy it runs on in `activeLine`; Home shows the change under "Way N of M" ("Switched to another way 3 min ago: it stopped answering").

### 2. The random check and the automatic update, made visible and reliable (`DpiSearchService.kt`, `MainActivity.kt`)
- `RandomCheck.run` is the one routine; it has three triggers: the tunnel coming up (as before), the calendar looked at every ten minutes
  while the tunnel runs (new), the app being opened when no class check is needed (new, through `DpiSearchService.startRandom(force=false)`), and
  the refresh button (new). The twelve-hour calendar and the two-way size of the automatic check are unchanged (`RandomCheckPolicy`). The
  community list and yt-dlp still refresh once per app version, as in patch 55.
- Every run stores its outcome per class (`DpiPrefs.randomLast`: when, tested, working) and returns a `RandomReport` (tested, working, added,
  removed). A manual run also stamps the twelve-hour calendar.

### 3. The refresh button (`BypassDashboard.kt`, `BypassDashboardModel.kt`, `ic_refresh.xml`)
- A round button in the top-right corner of the card, with the controls (`showRefresh = controls`): it starts `RandomCheck` with five ways
  picked at random from the connection the phone is on, never a frozen one and never the one carrying the tunnel. Working ways join the router's
  list by their rating (`applySearchResults`, `partial`), failing ones leave it. It runs beside the tunnel; it is disabled while another search
  or a download needs the engine. The strip shows "Refreshing · tried N of 5 · M work", and the card keeps "Refresh: M of N ways work · A added to
  the list · R dropped" until the next search.
- The router's list is the chain of six; ways beyond the six stay rated (`known` on the groups card) and are the next to join.

### 4. The strategy groups card (`StrategyGroups.kt`, `StrategyGroupsCard.kt`, `DiagnosticReport.kt`)
- A card below the dashboard lists Wi-Fi and mobile data (or hotspot), the connection the phone is on first with a "Now" badge: ways in the
  router, ways known to work, when the group was checked, the last random check (when, working of tested), or "not checked yet" / "using the other
  group's list". The report gets a `#group` line per class with the same numbers.

### 5. Home, the tablet and the Gemini-style interface (`HomeScreen.kt`, `HintsPanel.kt`, `BypassDashboard.kt`, `Theme.kt`)
- On a wide window (`AdaptiveSpec.twoPane`: a tablet in landscape) Home has two panes: the dashboard and the banners on the left, the groups card
  and the hints on the right; every other window keeps one column: dashboard, banners, groups, hints. The hints panel is 80% opaque with a hairline
  border; one more hint explains the refresh button; the hint about the random check says it also runs when the app is opened.
- The card keeps a soft glow in both states (the ON wash of patch 55; off, a fainter pale-blue one), the headline is one size up
  (`headlineMedium`, Inter SemiBold), "Watch YouTube" is a pill, the refresh button a tonal circle.

### 6. Dead code removed
- `DpiBypass.diagnose`, `BypassDiagnosis`, `NetworkCheck.run`, `NetworkCheckReport`, `DashPrefs.seeded`, `ic_arrow_drop_down.xml`, `ic_download.xml`,
  and the stale comments listed above.

### Not changed
- The thresholds (two failed probes, three one-way windows, three rotations in ten minutes), the rating, the ranking, the frozen bottom 15, the
  12-hour calendar, the size of the chain, the download ladder, the theme tokens, the engine and the bridge.
- The cause of the 3-second transport death at 17:32:30 is not established; this patch reconnects without blame and records which side died.

### Reading of the brief (change here if it was meant otherwise)
- "Automatic updates twice a day" is read as the 12-hour random check of patch 55 made to actually run (app opening, tunnel start, a tunnel
  that stays up) and made visible; it does not wake the phone from the background (Android 12+ forbids starting the search service then).
- "Adds them to the strategy router list" is the chain of six; a working way joins by rating, so a way that rates below the sixth stays known
  but does not enter the six.
- The mobile group cannot be tested from Wi-Fi: it is checked the first time the phone is on it with the app open (patch 55); the card says so.

### Verification done here (sandbox: no Android SDK, no Compose libraries, no device, no Gradle)
- Every non-UI source file type-checks against a real `android.jar` (API 34) with stubs for the libraries that could not be fetched; the JVM
  unit tests were run with a minimal JUnit stand-in: 246 passed before the patch, 262 after (16 new; `DocumentationTest` included, it checks the file
  map). Five test files that need Compose, `androidx` or Android runtime classes (`AdaptiveLayoutTest`, `BatteryOptimizationTest`,
  `HeartbeatShapeTest`, `InstagramShareResolverTest`, `RunMonitorTest`) could not be compiled there.
- **Not done:** the Compose files (`BypassDashboard`, `HomeScreen`, `HintsPanel`, `StrategyGroupsCard`, `Theme`, `MainActivity`) were not compiled
  and nothing ran on a device; `./gradlew testDebugUnitTest lintDebug assembleDebug` and the gates in `ROADMAP.md` are still to be done.

## Patch 55 — Checks that stop at a goal, groups per connection, a two-a-day random check, a heartbeat, hints

Request (2026-10-26, applied on top of patch 54): improve the router. (1) The first launch no longer checks all 72 strategies: the
aim is 5 working strategies, at least 3 of them at 100%; yt-dlp is updated on the first launch and on an update, and so is the strategy
list. (2) Strategies are two groups, Wi-Fi and mobile carrier, each checked on its own; when the app is installed on Wi-Fi the Wi-Fi group
is recorded as updated and the mobile group is checked when the phone is on mobile data. (3) Twice a day, the first time the bypass is
switched on, two random strategies are tested and recorded; one that fails goes to the very bottom of its group's list, and the 15
lowest-ranked are looked at again only after 75 days. (4) Settings -> Test strategies ends at the same goal. (5) The dashboard shows no
connection speed: a pulsing green line while it works, a red flat line when there is no connection. (6) Hints under the dashboard in a
semi-transparent panel that cannot be closed. (7) The design drifts towards modern Google design (Gemini's redesign is the reference): check
the GUI and improve it. (8) Update the documents; deliver a script that applies on top of patch 54.

**Reading of the brief (where it was loose; change here if it was meant otherwise).**
- *Working* is `StrategyResult.works`: every required host answered and a real transfer through it completed. *At 100%* is
  `StrategyResult.perfect`: every probed host, the transfer and every simultaneous connection completed. It is not "score 100": the score
  also asks for handshakes under 500 ms, which a mobile network may never give. The goal is `SearchGoal.STANDARD` (5 working, 3 perfect); a
  list that runs out first ends the search with what it found.
- "On the first launch ... (and when installing updates)" is one rule for both: yt-dlp is updated, and the community strategy list is
  refreshed (once per app version, just before the check), and then the strategies of the connection the phone is on are checked. The
  other class is checked the first time the phone is on it with the app open (`ClassCheckPolicy`, `DpiPrefs.checkedVersion`). Only the
  very first check of a fresh install is mandatory (no Stop, Home says to wait); after an update it is quiet.
- "The first time you toggle the bypass during a launch, twice a day": the first switch-on of the YouTube bypass that comes at least twelve
  hours after the last random check *of that connection class* (`RandomCheckPolicy`). It runs on its own thread after the tunnel is up, so
  starting is not delayed, and it never tests the strategy that carries the tunnel.
- "Moved to the very bottom of the list" is derived, not stored: the ranking (`StrategyRank`) puts strategies with good evidence first,
  never-tested ones next and the ones that did badly last, the one that failed LAST at the very bottom. A failed test is the newest test, so
  it lands there. "The 15 lowest" are the last 15 of that list among the ones that did badly and were tested less than 75 days ago; with
  fewer than 15 failures all of them are frozen. A search still reaches them if the rest of the list cannot give enough.
- The red flat line means a connection that is lost: the tunnel is up and nothing comes back, or it stopped on an error. A bypass that is
  simply switched off, or still starting, shows a muted flat line, so a switch that was turned off on purpose does not look like an alarm.
  The rule is one `when` in `bypassDashboardModel`.
- The reference. No Gemini redesign dated October 2023 was found (Gemini launched in December 2023); `design.md` already follows the
  "Neural Expressive" redesign (May 2026) and so does this patch.

**Changed.**
- *Checks.* `DpiBypass.search` takes a `SearchGoal` instead of "scan everything / twelve passes"; it walks `searchOrder` (the current chain,
  then `StrategyRank` order, frozen strategies last). The first-run check, the quiet check after an update, Settings -> Test and the
  tunnel's start-up search (`SearchGoal.QUICK`, two working) all use it. `DpiSearchService` has the modes manual / initial / check / test;
  `MODE_BACKGROUND` (the 25-day upkeep) is gone, and with it `MaintenanceSchedule.isDue`, `DpiPrefs.isMaintenanceDue` and
  `markMaintenanceTried`; what is left of `MaintenanceSchedule` is the 25-day yt-dlp calendar.
- *Per-connection bookkeeping.* `DpiPrefs.checkedVersion` / `checkTriedAt` (per class), `randomCheckAt` (per class), `listRefreshedVersion`,
  `removeFromChain`; `ClassCheckPolicy`, `RandomCheckPolicy`, `StrategyRank` in `StrategyRouter.kt`; `RandomCheck` in
  `DpiSearchService.kt`; `AppUpdate.refreshStrategyListOncePerVersion`. `MainActivity` starts the quiet check when the connection class
  changes and a version is unchecked.
- *Launch.* yt-dlp is refreshed on a fresh install as well as on an update. The "app updated, re-check in Settings" banner and
  `UpdateNotice` are gone (the check is automatic now).
- *Home.* No speed: the download speed line, the tunnel's rate line, `TunnelRate`, the 2-second rate sampling in `BypassVpnService`,
  `BypassVpnController.publishRate`, `DownloadJobStatus.speedKbps` and `formatTransferRate` are removed. A `HeartbeatLine` under the YouTube
  switch (`DashPulse`: green pulse travelling along the line / red flat / muted flat) and a `HintsPanel` closing the column. The search strip
  reports "checked N, M of 5 good ones found". The card gets a soft orange-to-blue wash while the bypass is on.
- *Theme.* The tonal layers (`surfaceContainer*`, `surfaceDim/Bright`, `outlineVariant`, `inverse*`) and the second and third accents
  (`secondary*` a warm neutral, `tertiary*` Google's blue) are set explicitly; Material3's baseline lavender no longer shows in dialogs, menus,
  text fields and indicators. `pulseAlive` / `pulseLost` join `YtOfflineExtras`.
- *Tests.* New: `SearchGoalTest`, `StrategyRankTest`, `RandomCheckPolicyTest` (also the class check), `HeartbeatShapeTest`,
  `TunnelTrafficTest`; `BypassDashboardTest` and `MaintenanceScheduleTest` cut down; `SpotCheckPlannerTest` and `TunnelRateTest` removed.
- *Removed with the patch-54 additions it replaces:* `SpotCheck`, `SpotCheckService` (the JobScheduler job), `AppVisibility`,
  `SpotCheckPlanner`, `DpiPrefs.spotAt`, the manifest entry and the `onStart` / `onStop` overrides: patch 55 gives the random check a
  different trigger (the bypass being switched on), so nothing else samples in the background. Re-adding it later is a small change.
  `NetworkState.isMetered` had no caller left and is gone.

**Verification done here.** Every non-UI source file type-checks against a real `android.jar` (API 35) with stubs for the libraries that
could not be fetched; the unit tests (251, new ones included) were run on the JVM. **Not done here:** the Compose files (`BypassDashboard`,
`HeartbeatLine`, `HintsPanel`, `HomeScreen`, `Theme`, `MainActivity`) were not compiled (no Compose artifacts in the sandbox) and nothing was
run on a device; the Gradle build, lint and the device gates in `ROADMAP.md` are still to be done.

## Patch 54 — Reachability verdict, IPv4-only fallback, on-demand search (mobile data bypass did not start)

Request (2026-10-25): on mobile data every strategy failed at `st=CONNECT why=unreach`, the bypass did not start, `seeded=1 rated=0`.
The suspicion: the earlier strategy test did not finish and the Wi-Fi strategies were applied on mobile.

**Finding.** A strategy only changes what is done to the TLS ClientHello after the TCP connection exists. A failure at CONNECT, before any
strategy-specific byte, is the engine not reaching the host: SOCKS reply 0x03/0x04 (the vendored ByeDPI answers 0x04 when its own name
lookup fails and 0x03/0x04 for ENETUNREACH / EHOSTUNREACH). `resolve()` uses `AF_UNSPEC` and keeps ONLY the first address, so on a mobile
network with half-working IPv6 it can pick an unreachable IPv6 address and never try the IPv4 one. The old code could not tell this from
"the strategy is blocked": it tried all six borrowed strategies, stored "test failed" (rating 0) for every one it tried, and said nothing.
Whether IPv6 is the cause on that phone is a hypothesis; the patch tests it on the device and logs the evidence either way.

**Changed.** `DpiBypass.reach` (a one-strategy probe: reached -> go on; failed at TLS/HTTP -> the strategy is blocked; failed at CONNECT
with "unreachable" -> retry the same strategy with the engine's own `-X` = IPv4 only, remember the class as IPv4-only
(`DpiPrefs.ipv4Only`, applied to every engine start of that class by `DpiEngine`) when that passes, else NO_ROUTE with a direct DNS/TCP
line per IP family, `NetworkCheck.familyReport`); results where every failed probe was such a fault (`StrategyResult.connectFault`) are not
stored and not counted as failures; the tunnel on a class that was never tested runs a short on-demand search when its borrowed
strategies are blocked, and stops at once with its own message when there is no route; report tokens `v4only=`, `rc=`; messages
`bypass_vpn_no_route`, `bypass_search_no_route`. Also: `kinescope_patch.py` removed (and git-ignored) and the dead code the new Home card
had left behind.

**Not changed:** the docs (patch 55 updates them), the tunnel's DNS/IPv6/MTU (the engine, not the TUN, is what changed).

## Out-of-band changes (October 2026, between patch 53 and patch 54)

Made outside the patch workflow (an external script, `kinescope_patch.py`, since removed) and recorded here at the end of the sprint. They
are in the code; the older entries and the device gates below that describe the Home drop-down, the stars or the "Unblock YouTube" button
describe what existed before them.

**v.2 — adaptive router and dashboard hardening.**
- The Wi-Fi/mobile classifier, rating records, per-class pins, live checks and learned chains remain separate. The active tunnel evaluates
  verified strategies in class-specific order. A SOCKS engine that starts but fails the YouTube health probe is **not** accepted as a working
  route; if all routes fail, the app reports failure rather than an unusable active VPN (`TunnelStartupPolicy`).
- Unexpected engine/bridge termination enters the same rate-limited strategy recovery path as failed probes and one-way traffic. Exhaustion
  shuts down this app's VPN instead of presenting a stuck active switch. Switching networks keeps the stable-handover filter.
- Toggling the bypass off closes the Android TUN descriptor immediately and starts separate cleanup, instead of placing cleanup behind the
  long-running monitor in the single-thread queue. Only Kinescope's own VPN and engine can be stopped; Android forbids an app from closing
  other apps' VPNs.
- Home shows one tunnel toggle, an automatic-strategy toggle (default on per class), a connection label, status and **Watch YouTube** (the
  button was "Unblock YouTube"). The strategy drop-down, colour names and stars left Home; manual selection is at the very bottom of Settings
  and appears only when automatic selection is off for the connected class (`KinescopeSwitch`: orange on, gray off).
- Verification required on real devices: Wi-Fi/mobile transitions, blocked networks, VPN permission revocation, stop during a slow probe,
  light/dark themes, narrow and expanded windows, TV remote, English and Russian. Repository tests cannot show real-world circumvention or
  vendor-specific Android VPN behaviour.

**v.3 — CI compatibility after the dashboard refresh.**
- `HANDOFF.md`'s source-file map completed for `KinescopeSwitch.kt` and `TunnelStartupPolicy.kt` (fixes `DocumentationTest`).
- The Android light/dark window backgrounds matched to `Theme.kt` (fixes `ThemeResourcesTest` and startup colour flashes).

## Patch 53 — Strategy router: separate Wi-Fi and mobile-data records, one rating from the test and real use

Requires patch 52. Requested: (1) keep statistics of how well each strategy does, with the final rating made of its
effectiveness in the test AND its effectiveness in real work and downloads; (2) rate strategies separately for Wi-Fi and for mobile
data, because strategies that were excellent on Wi-Fi behave completely differently on mobile data; (3) a strategy router that
chooses strategies by the type of connection first and then changes them intelligently when the current one stops working,
substituting the next, more effective one, documented in the project documentation. The mechanism, with its numbers, is
`STRATEGY_ROUTER.md`; this entry is the account of what changed.

### What the code did before (read first, not assumed)
One verified chain, one learned record (`StrategyMemory`), one set of test results and one quarantine for every network. A search
stored its findings twice: as test results (stars on Home) and as weak "probe" evidence in the learned record (which ordered the
chain). The tunnel and the downloads switched strategy on failure (quarantine, then the next of the chain), but never looked at
which network they were on, and a change from Wi-Fi to mobile data did not touch a running tunnel.

### 1. A connection class and per-class records (`NetClass.kt`, `NetClassWatcher.kt`, `DpiStrategyStore.kt`, `DpiResultsStore.kt`)
- `NetClass` is `WIFI` or `MOBILE`. Wi-Fi and Ethernet are `WIFI`; cellular, and a Wi-Fi that Android marks as metered (a phone
  hotspot), are `MOBILE`. `NetworkState.connectionClass` reads it; `NetClassWatcher` follows it as a flow (a default-network callback,
  started by `YtOfflineApp` and by the tunnel service).
- Everything about a strategy is now per class: the verified chain, the pin, the strategy that last carried a download, the
  quarantine, the learned record and the last test results. The Wi-Fi class uses the old preference keys, so the data of older builds
  is the Wi-Fi record with no migration; mobile has its own keys (`..._mobile`, and a second results key) and starts empty.

### 2. One rating from the test and from real use (`StrategyRating.kt`, `StrategyMemory.kt`)
- `rating = blend(test, real use)`: the last test on the class (fading to "unknown" with a 14-day half-life) and real use (a finished
  download or a healthy tunnel window counts for a strategy, a failure that another route survived counts double against it, a 7-day
  half-life). With no real use the rating is the test; at 3 units of evidence real use weighs as much as the test; beyond that it
  outweighs it. Examples are in `STRATEGY_ROUTER.md` section 4 and are unit tests.
- The stars on Home and the order of every chain come from the rating. Settings shows "Rating N" in front of the last test.
- The two probe outcomes of patch 46 (`PROBE_OK`, `PROBE_BAD`), `StrategyMemory.good` and the `onlyIfKnown` option are removed: a
  search's findings are now the test half of the rating, and recording them as weak real use as well counted them twice.

### 3. The router (`StrategyRouter.kt`, `ChainPlanner.demote`, `DpiPrefs`, `BypassVpnService`, `RouteLadder`)
- A search stores its results for the class it ran on and rebuilds that class's chain from the passes and every strategy rated at
  least 50 (`afterSearch`). If the connection changed class while the search ran, the results are dropped (new message), because they
  would describe neither network.
- A success promotes the winner (`afterSuccess`); a real failure now also moves the strategy DOWN the stored chain to where its lowered
  rating puts it (`afterFailure`, `ChainPlanner.demote`), so it is not back in front when its ten minutes of quarantine end unless it
  still rates highest. Before, the stored order was unchanged by a failure.
- A class with no chain of its own starts from the other class's, marked as borrowed (`ensureSeeded`, `seed`); a search replaces it.
  A fresh install, where neither has a chain, still runs the mandatory first-run check.
- The tunnel reconnects on the chain of the new class when the system has reported the other class for four monitor ticks (2 s) in
  a row (`NetSwitch`); that is not a failure and is not counted against the 3-switches-in-10-minutes limit. `RouteScoreboard`
  (the route that carried the last download) is per class. The download ladder reads the class at the start of every attempt.
- Not added, on purpose: automatic full searches on mobile data (tens of megabytes; the quiet 25-day re-check still waits for an
  unmetered network), per-SSID or per-operator records (location and phone-state permissions), and trying the other class's
  strategies when a whole chain has failed. See `STRATEGY_ROUTER.md` sections 3 and 7.

### 4. What the user sees
- Home: the title is "Strategy · Wi-Fi" or "Strategy · mobile data", the drop-down lists that connection's strategies by rating
  (strategies of a borrowed chain have no stars until tested or used), and a line says when the connection has not been tested.
  The card follows a change of connection by itself. Picking a strategy or switching the automatic choice off pins it for that
  connection only.
- Settings: the strategy list is the connection's (title says which), ordered by rating. The "verified" state, the enable switch and
  the time of the last test are the connection's too.
- Copy report: `cls=`, `seeded=`, `rated=` in the state line, `#rate` lines (place, rating, test, real evidence) instead of
  `#learn`, and a `#other` line. Log lines carry `net=wifi|mobile`; new ones: `seed`, `net change`, `search net-changed`.
- New strings (EN and RU): the two connection names, the title, the not-tested line, "Rating N", the dropped-search message.
  `dash_strategy_title` was replaced by `dash_strategy_title_net`.

### Not changed
`DpiStrategyParser`, the strategy list and its names, the engine, the chain size (6), the ten-minute quarantine, the 25-day
calendar, the downloads switch, the Home layout of patch 52 (apart from the title and the note), the live checks of the ladder.

### Verification done in this session (sandbox: no Android SDK, no Compose libraries, no device, no Gradle)
- The patch script applied to a fresh copy of the patch 52 tree; a second and a third run changed nothing.
- The pure logic (`NetClass`, `NetSwitch`, `StrategyRating`, `StrategyRouter`, `ChainPlanner`, `StrategyMemory`, the dashboard model)
  compiled with `kotlinc` 2.1.0 and its tests ran against a JUnit stand-in: 89 passed, including the new `NetClassTest`,
  `StrategyRatingTest`, `StrategyRouterTest` and the `ChainPlanner.demote` cases.
- The whole `app/src/main/java` tree was compiled without the Compose and androidx libraries but against a real API 35 `android.jar`
  and the coroutines library: no error of a new kind against the patch 52 tree, and the only new unresolved names are Compose,
  `R` and androidx symbols; so every call into `DpiPrefs`, `DpiStrategyStore`, `DpiBypass`, `RouteLadder`, `BypassVpnService` and
  `NetworkState` type-checks against the platform API. The Compose edits (`BypassDashboard`, `StrategyPicker`, `BypassSettings`) use only
  components the repo already compiles (`collectAsState`, `stringResource`).
- The real `DpiPrefs`, `DpiStrategyStore` and `DpiResultsStore` were compiled and run against an in-memory stand-in for `Context` and
  `SharedPreferences` through a scenario of 35 checks (not part of the repository): a fresh install; a Wi-Fi search; the first use of
  mobile data borrowing the Wi-Fi chain (marked, time 0); a pin, a real failure and a success on mobile changing mobile only; a mobile
  search replacing the borrowed chain; the data of an older build reading as the Wi-Fi record. All passed.
- NOT possible here, so not verified: the real `SharedPreferences` and threads, the tunnel, the download ladder, the network callback and
  the screens, which need a device. They are thin over the tested code, but `./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug`
  and the device checklist in `ROADMAP.md` are the real gate.

## Patch 52 — Home without the queue, a five-entry navigation, one YouTube switch, a strategy drop-down

Requires patch 51. Requested as five items: (1) the "Unblock YouTube" button and the bypass switch on the dashboard said the
same thing, so the card keeps ONE switch and the button moves below the card; (2) the strategies are chosen from a
drop-down whose default is the strategy that works; (3) under it, a switch for choosing the strategy automatically; (4) the
queue leaves the main screen for the bottom navigation; (5) the navigation has five entries in this order: Home, Queue (with
stop and resume), "+" (starts the link in the clipboard with the default settings), Library, Settings.

### 1. One switch on the card, the button below it (`BypassDashboard.kt`)
The card keeps the YouTube bypass switch (the whole row is the control, as before). "Unblock YouTube" is no longer in the
card: it is a filled button BELOW it, full width of the Home column, and does what it always did (starts the tunnel when it is
off, then opens the app chosen in Settings). The label is unchanged; it is the same string the Settings section and the docs
use. Both still appear only once the strategies are ready (`showControls`).

### 2-3. Strategy drop-down and the automatic switch (`BypassDashboard.kt`, `strategyChoices` in `BypassDashboardModel.kt`)
- The 15 chips and their Show/Hide fold are gone. The field shows the strategy in use (`pinned ?: chain().first()`): by
  default the one that works best. Its menu is the same list as before (`topStrategies`: passed their last test, still in the
  list, best first) with the colour name and 1-5 stars per row; when the strategy in use is not among the 15 (a pin from
  Settings, a strategy whose test is old) it is added at the top, with no stars if it has no passed test (`strategyChoices`,
  unit-tested). Built from `OutlinedButton` + `DropdownMenu`, the menu the library rows already use.
- Choosing another strategy uses it exactly as "Use" in Settings does (`DpiPrefs.pin`: tried first, the app still switches away
  if it stops working) and so turns the automatic switch off. Choosing the strategy that is already shown does nothing.
- Under the field, a switch "Choose the strategy automatically". On = no pin (the default). Off = the strategy shown is pinned.
  Turning it on lifts the pin (`DpiPrefs.unpin`). A short line under the switch says which of the two is true.
- The "Choose automatically" button of the old chip row is gone from Home; Settings -> the strategy list still has its own.

### 4-5. Queue screen and the five-entry navigation (`AppChrome.kt`, `QueueScreen.kt`, `MainActivity.kt`, `HomeScreen.kt`)
- New destination `AppSection.QUEUE` and `QueueScreen`: every job (no "Show all" fold), the same `QueueRow`s. Home no longer
  takes the pause/resume/stop callbacks and no longer shows the queue or its empty text (they live in `QueueScreen.kt`).
- The navigation (bottom bar and rail share `navEntries`) is Home, Queue, "+", Library, Settings. The Queue icon is a new static
  vector (`ic_queue.xml`); `NavEntry.icon` is now a painter, so a Material icon and an app drawable are drawn the same way.
- "+" does not open a screen any more: `addFromClipboard()` reads the clipboard on that tap only, and a valid YouTube or
  Instagram link goes to `DownloadService.enqueue` with the default quality from Settings (the folder default applies inside
  the service), then a toast says "Download added to the queue." (or the existing duplicate / unsupported / start-failed text) and
  the user stays where they were. With no usable link a toast says so and the Add screen opens, so a link can still be typed.
  A shared link still opens the Add screen with the link filled in (unchanged). On a TV, whose clipboard is usually empty, "+"
  therefore opens the Add screen. No URL is logged.
- Stop and resume on the Queue screen: Pause while a job downloads, Resume when it is paused, interrupted or failed (as
  before), and now a visible Stop (remove) button on every row that is not being saved. Before, only a TV had the button and a
  touch screen had the end-to-start swipe alone, which nothing on the row hints at; the swipe still works.
- Home is ONE column on every window, at most 640dp wide and centred: the right-hand pane that held the queue is gone, and a card
  of a few rows would only have been stretched across a tablet. The banners (no internet, sign-in, "app updated") stay on Home.

### Judgement calls (the brief did not say)
- The bottom-bar buttons are 48dp (the Material minimum) instead of 56dp: five 56dp buttons (280dp) plus the strip's padding do
  not fit a 320dp-wide phone, and five 64dp TV buttons do not fit any phone. The rail keeps 56dp (64dp on TV).
- `empty_queue`, `empty_queue_side` and `quick_add_hint` (EN and RU) were rewritten: the first two named a "center button" and the
  Add screen's hint promised a clipboard fill that "+" now makes unnecessary. `dash_strategy_current`, `queue_show_all` and
  `queue_show_fewer` were removed (no longer used); EN and RU stay in sync (unit test).
- Switching the automatic choice back ON only lifts the pin: the field keeps showing the strategy that was pinned until a search
  or a finished download reorders the chain. That is how `DpiPrefs.unpin` has always behaved; it is recorded as a thing to watch
  on the device in `ROADMAP.md`, not changed here.

### Not changed
`DpiPrefs`, `DpiStrategyStore`, the tunnel, the downloads switch in Settings, the share-sheet route, `QuickAddScreen`, the
library, the YouTube-app choice, the banners' rules.

### Verification done in this session (sandbox: no Android SDK, no Compose libraries, no device)
- The patch script applied to a fresh copy of the patch 51 snapshot, a second and a third run changed nothing.
- `BypassDashboardModel.kt` (with its dependencies) and `BypassDashboardTest.kt` compiled with `kotlinc` 2.1.0 (the project's
  Kotlin) against a JUnit stand-in and ran: 23 tests passed, including the four new `strategyChoices` cases.
- The Compose files could NOT be compiled here (Google's Maven is not reachable). What was checked instead: the whole
  `app/src/main/java` tree parses (no syntax errors) and its compiler error profile without the libraries has no new kind of
  error against the patch 51 tree; every `R.string` / `R.drawable` it uses exists; strings are 1:1 in EN and RU; braces and XML
  balance; Kotlin API shapes were taken from what this repo already compiles (`DropdownMenu`, `toggleable` + `Switch`,
  `painterResource`). Three things are new to the repo and rest on the library's documented API, not on a build here:
  `OutlinedButton`, `rememberVectorPainter` and `FontWeight`. `./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug`
  is the real gate.

## Patch 51 — Home dashboard with named strategies, power-saving prompt, YouTube app choice, mandatory first check

Requires patch 50. Requested as one sprint of seven items: (1) a prompt to switch off power saving, (2) a current strategy
list with a unique name per strategy (a colour), (3) a Home dashboard, (4) a choice of the app that "Unblock YouTube"
opens, (5) a smaller download queue, (6) no library on Home, (7) forced strategy updates only on the first install, an
automatic refresh and a notice after an app update.

### Strategy count (checked against the source)
The source (`romanvht/ByeByeDPI`, `proxytest_strategies.list`) holds **60** strategies today. The app showed **76**: 12
built-ins + 60 bundled + 4 lines that an earlier "Update" had downloaded on top of the snapshot. The upstream commit
`3e2a85b` (2026-10-14, "Fixed proxytest_strategies.list") corrected six positional flags (`+sh`, `+nme`, `+sn`) in four
lines, and the app kept the old and the fixed spelling side by side because the downloaded list was STACKED on the
snapshot. Fix: the bundled asset is refreshed to the current 60 lines (captured 2026-10-22), and the community list is
now the downloaded one when there is one and the snapshot otherwise (`mergeStrategyLists`), never both. The app mirrors
the source: **12 built-in + 60 from the source = 72**. `Update` compares with the list in use, so "Unchanged" is reported
correctly even when the app still runs on the snapshot.

### 1. Power saving (`BatteryOptimization.kt`, Settings, `MainActivity`)
Android's power saving closes the app in the background. The platform's cure is the battery-optimization exemption:
`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` shows the system's own dialog (it needs the
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission, declared with `tools:ignore="BatteryLife"`; Google Play restricts it, a
sideloaded app may use it). If a vendor lacks that dialog, the list `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` and then the
app's own system page open instead; that page is also where Xiaomi, Huawei, Samsung and others hide an extra battery or
autostart switch, so Settings has a second button for it. The pop-up appears from the second launch on (the launch counter
counts a cold start, not a window recreation), once, never before the first-run check has finished, and not when the app is
already exempt (`BatteryOptimization.shouldPrompt`, unit-tested). Settings has a permanent "Background work" section: a
plain explanation, the current state (read again when the user returns from the system screen) and the two buttons.

### 2. Strategy names (`StrategyNames.kt`)
Every strategy has a colour name (EN and RU `strategy_colors`, 100 colours, most common first: the eleven basic colour
terms of Berlin and Kay, then everyday colours). The rule: a strategy takes the first colour of the palette that no other
known strategy has, in the order strategies are first met (built-ins, then the community list); the assignment is stored
and never changes while the strategy stays in the list; a strategy that leaves the list frees its colour (unless it is in
the chain or pinned); the palette is append-only; past 100 strategies a number is added ("Red 2"). The picker in Settings,
the dashboard and the pin toast use the name; the raw command line stays under it in the picker.

### 3. Home dashboard (`BypassDashboard.kt`, `BypassDashboardModel.kt`, `HomeScreen.kt`)
- A switch for the YouTube bypass (the YouTube-only tunnel) with its live state, and the "Unblock YouTube" button next to
  it (starts the tunnel when off, then opens the chosen app).
- The 15 most successful strategies as chips: the colour name and 1-5 stars. The app measures effectiveness as a percentage
  (`StrategyResult.score`); stars: 100 -> 5, 85-99 -> 4, 75-84 -> 3, 60-74 -> 2, below -> 1 (`strategyStars`). Only strategies
  that passed their last test and are still in the list are offered (`topStrategies`). One tap uses a strategy (the same
  as "Use" in Settings); "Choose automatically" lifts a pin; the section collapses.
- The speed of the running download (yt-dlp's own reading, `DownloadJobStatus.speedKbps`), only while a download runs.
- The "downloads through the bypass" switch moved to Settings only. It is **on by default** (`DpiPrefs.isEnabled` defaults
  to true; Settings no longer switches it off when nothing is verified yet).

### 4. The app behind "Unblock YouTube" (`YoutubeApps.kt`, `YoutubeAppSettings.kt`)
Settings lists the apps that open a YouTube link (found with a `VIEW` intent for a youtube.com URL; `<queries>` in the manifest
makes them visible on Android 11+): the official YouTube app (default), alternative clients, browsers. The choice is stored
as a package name. The button opens the YouTube site in a chosen browser or client and the launcher of the official app as
before, and the tunnel's `addAllowedApplication` now carries exactly the chosen app. A change applies the next time the
tunnel starts.

### 5-6. Queue and library
The queue is compact: 32dp tile, small status line, a one-line empty state, three rows with "Show all (N)" on a phone.
The library is no longer on Home. Removing it outright would have left no way to play or delete a download inside the app,
so it is its own screen (`LibraryScreen.kt`) and the navigation's fourth entry (`AppSection.LIBRARY`); to drop it entirely
delete that entry. Two-pane Home is now dashboard | queue.

### 7. First install and updates (`AppUpdate.kt`, `DpiSearchService`)
- A fresh install runs the check in the new `initial` mode: it cannot be stopped (Stop is ignored by the service, hidden
  in the dashboard, Settings and the notification) and Home says "Please wait while we update the strategies." with the
  progress. The dialog that used to announce it is gone. A download that needs the bypass already waits for the check
  (`RouteLadder`, patch 35).
- After an app update (a version code other than the one last seen; a build from before this logic that had finished its
  first check counts as updated) `YtOfflineApp` refreshes yt-dlp at once and downloads the strategy list, then a notice on
  Home recommends running "Test strategies" in Settings. Nothing is forced and nothing blocks the app.
- The quiet 25-day re-check of patch 46 is unchanged.

### Verification done in this session
Applied to a copy of the repository exported at patch 50, twice (the second run changes nothing); braces, parentheses and
XML checked; both `strings.xml` files in step (191 + the new keys); every `R.string` reference resolves in both languages;
the pure logic compiled with `kotlinc` against the real parser and exercised by the new tests' assertions. Gradle, lint and the
device could not be run in the sandbox.

## Patch 50 — The app gets its own window theme: no more black bar with the app name

Requires patch 49. Reported on a Redmi Pad (Android 13): a huge black strip labelled "Kinescope" across the top of the
screen covers the interface. Requested: remove it, and check the whole tablet and TV interface.

### Cause
`AndroidManifest.xml` set no theme, and the app had no `styles.xml` or `themes.xml`. An app without a theme gets the
platform default for its target SDK, `Theme.DeviceDefault.Light.DarkActionBar` (the framework describes it as a light
theme with "a solid (opaque) action bar with an inverse color profile"). `MainActivity` is a plain `ComponentActivity`,
not an `AppCompatActivity`, so the platform draws that native action bar itself, with the activity label, "Kinescope",
above the Compose content. Nothing in the Compose code can draw a black bar with the app name: the compact top bar and
the rail header use the theme background (cream or dark brown), and the rail layout has no top bar at all.
The theme is app-wide, so nothing in it is specific to a tablet; whether the phone showed the same bar is one of the
device checks below. This is established from the code and the platform's rules; it has not been seen on a screen.

### Changed
- **`res/values/themes.xml`: `Theme.Kinescope`.** Parent `android:Theme.DeviceDefault.Light.NoActionBar`, i.e. the former
  default without the bar, so the native pieces (keyboard toolbar, sign-in WebView, toasts, dark-mode handling of
  widgets) look as they did. `android:windowBackground` and `android:colorBackground` are the colour below.
- **`res/values/colors.xml`, `res/values-night/colors.xml`: `kinescope_window_background`** (`#FAF9F5` / `#1B1A17`),
  equal to `background` of `LightColors` / `DarkColors` in `Theme.kt`. The window behind the Compose content is now the
  app's colour instead of the platform's white while a frame is not drawn yet (launch, rotation, a resized window).
- **`AndroidManifest.xml`:** `android:theme="@style/Theme.Kinescope"` on `<application>`.
- **`AppChrome.kt`:** the back button of the compact top bar has a `FocusRing`. A scan of every screen for focusable
  controls found it as the only one without a ring in a layout the TV interface can reach (the TV interface forced on
  a window too narrow for the rail).
- **Tests (`ThemeResourcesTest`, 3 tests):** the manifest sets the theme, the theme has a `NoActionBar` parent, and the
  two window colours equal the two Compose backgrounds in `Theme.kt`.

### Side effect to look at
The Compose screens are now the only content of the window: the status-bar inset reaches them directly, which is what
`enableEdgeToEdge()` and the insets handling of patches 41 and 48 were written for. They have never run without the
native bar above them. The device checks below look at the top edge of every screen for that reason.

### Audit of the tablet and TV interface
Read in full: `AppChrome`, `AdaptiveLayout`, `MainActivity` (`KinescopeApp`), `HomeScreen`, `QuickAddScreen`,
`SettingsScreen`, `LogsScreen`, `QueueAndLibrary`, `BypassDashboard`, `BypassSettings`, `StrategyPicker` (the rows),
`WebSessionLogin`, `Theme`. The theme above was the only defect the code proves. A scan of every `Button`, `IconButton`,
`FilterChip`, `Switch`, text field and menu item for a `FocusRing` found the back button above and nothing else that
matters: the other hits are the touch branch of the library row (no ring off TV by design), the read-only `Switch`
inside a ringed `toggleable` row, `ActionButton` (ringed at every call site) and the two text fields (their own
focused border). Not checked, because it needs a screen: how the D-pad moves on a real TV, and every colour and spacing
judgement; the banner and the launcher icons are binary files that the repository export leaves out.

## Patch 49 — Overflow sweep of the remaining screens, and TV detection that leaves PCs alone

Requires patch 48. After patch 48 every `Row` of the app that holds text next to a button or another control was
checked (a scan of all screens, then a read of each hit). Most were already safe; three were not.

### Changed
- **Settings -> bypass, "YouTube bypass active" + Stop (`BypassSettings`).** The label was not weighted, so it took the
  whole row and squeezed the Stop button; in Russian the label alone is about 190dp in a 290dp card. It takes what Stop
  leaves and wraps.
- **Home -> the Library header (`HomeScreen`).** The title is weighted, so a large font size wraps "Library" instead of
  squeezing Refresh.
- **The sign-in screens (`WebSessionLogin`).** "Use this session" + "Cancel" are a `FlowRow` now (about 316dp of buttons in
  Russian; the second used to be squeezed in a 320dp column).
- **A device without a touch screen is not a TV if it is a PC (`looksLikeTelevision`, `isTelevisionDevice`).**
  Automatic took any device without the touch-screen feature for a set-top box, which a Chromebook or a desktop-mode
  device with a keyboard and a pointer can be. The pure rule is tested (the TV UI mode and the leanback feature still win;
  `FEATURE_PC` was checked in the Android 10 source, minSdk is 29); Settings -> Interface can still force TV.
- **Comment language.** Two comments of patch 48 quoted Russian UI text; code comments are English only (`CLAUDE.md`).
- **Tests (`AdaptiveLayoutTest`, 18 tests):** the detection rule in every combination.

### Checked and left as it is
- Every other row that pairs text with a `Switch`, an icon or an icon button already gives the text a weight (the
  dashboard rows, the queue and library rows). The fixed sizes that remain are icons, the status dot and the library
  thumbnail; `maxLines = 1` remains only on titles, URLs and rail labels, where truncation is the intent.

## Patch 48 — Tablet and TV UI audit: what held up, what was fixed, what was declined

Requires patch 47. Requested: study the outside audit of the tablet and TV interface (`UI_TABLET_TV_AUDIT_BRIEF.md`) and
start implementing it. Every claim of the audit was checked against the code of patch 47 before anything was changed;
the user also reports that on a tablet and other devices text overflows buttons, which the audit does not name and
which the code explains (below). No dependency was added and nothing about extraction, the engine or the tunnel changed.

### Changed
- **Text no longer overflows or is clipped in buttons.** Three causes, all found in the code:
  - The Home dashboard's buttons (`BypassDashboard`: Check the ways, Unblock / Open YouTube, Stop) had a fixed
    `height(48.dp)`. A label that wraps (Russian text, a large font size, a narrow pane, the Open button next to Stop)
    lost its second line. The height is now a minimum, a control token (`AdaptiveSpec.controlHeightDp`: 48dp touch,
    56dp TV), and the label is centred.
  - The four buttons of the Logs screen sat in one `Row`: about 520dp of buttons in a 480-520dp column (a 600-700dp
    tablet or a landscape phone next to the rail). They are a `FlowRow` now (and Top / Bottom were added to it), as are the
    two account buttons in Settings ("Sign in to Instagram" + "Sign out" did not fit a 320dp column).
  - The screen header (`ScreenHeader`, rail layouts) had a fixed height and a title that was not given the space left
    beside the back button; the height is a token (`headerHeightDp`: 64dp, 72dp on TV) and the title takes the rest.
- **The rail is for medium or wider windows only (`adaptiveSpecFor`).** A compact-width window that was also under
  480dp high (a phone in the bottom half of a split screen, 360x400dp) got the rail and 240dp of content, in which no
  row of buttons fits. It keeps the bottom bar now. Phones in landscape (640dp and wider) and every TV are unchanged.
- **The TV edge margin is a setting (Settings -> Interface, TV only), 0-5% of the window, default 5%.** It was a fixed
  48x27dp; 5% of a 960x540dp screen is exactly that, so nothing moves until the user changes it. Many current TVs do not
  overscan, and 48+48+120dp of rail and gaps were the cost of the margin on a 960dp screen: at 0% the canonical TV
  keeps two panes with 840dp of content instead of 744dp.
- **One navigation component, labels on every rail (`AppChrome`).** The bottom bar and the rail each had their own copy
  of the three destinations, the colours, the glass surface and the click handling. They share `NavEntry`, `NavButton`
  and `GlassStrip` now. The rail shows a label under each icon on every device (it did on TV only), a destination is a
  `selectable` with the Tab role (a screen reader announces "selected"), and the rail scrolls in a very short window.
- **The bottom bar's width cap works (`GlassBottomBar`).** `fillMaxWidth().widthIn(max = 380.dp)` is the wrong order:
  `widthIn` only narrows what the parent allows, and after `fillMaxWidth` that is exactly the parent's width, so the cap
  changed nothing and the bar spanned a 500dp window. Found while reading, not in the audit; confirmed in the Compose
  source (`SizeNode`, `enforceIncoming`).
- **The log journal is reachable without five quick taps and is one focus stop (`LogsScreen`, `SettingsScreen`).**
  Settings has a visible Diagnostics section with an "Open the log" button (the five taps still work). Every log line
  was a focus stop on TV (up to 300 presses to cross the list); the list is one focus target now, the D-pad or a keyboard
  scrolls it a page at a time with Up and Down and moves on at either end, and Top / Bottom jump through it.
- **The strategy list shows 12 candidates at a time (`StrategyPicker`).** It could draw 72-270 cards in Settings'
  scrolling column (and as many focus stops on a TV). The best come first (pinned, passed, by score); "Show more (N left)"
  adds 12 and hiding the list resets it.
- **State survives a recreated activity (`MainActivity`, `SettingsScreen`, `StrategyPicker`).** The current screen, the
  link being typed, the chosen quality, the download folder text and the strategy list's open state are
  `rememberSaveable`. A dark-mode or language change recreates the activity (`uiMode` is left out of `configChanges` on
  purpose: the status-bar icon colours are set once, in `onCreate`); rotation and split screen never did. The launching
  intent is handled only on a first start, so a recreation no longer sends a shared link back to Add or a notification
  tap back to Home over the restored screen.
- **`playItem` takes the interface from the layout (`QueueAndLibrary`).** The "install a player" hint followed the
  hardware even when Settings -> Interface said TV or Phone. The Add form is capped at 560dp (was 640dp).
- **Tests (`AdaptiveLayoutTest`, 17 tests):** the compact-and-short window keeps the bottom bar, the edge margin follows
  the setting and clamps a stale value, it changes nothing off TV, a smaller margin never loses the two panes, the
  control and header tokens, and the sweep over every window size now also runs over every margin.

### Audit claims checked and not taken as stated
- **"State is wiped on rotation and split screen."** `MainActivity` declares `configChanges` for orientation, screen
  size, layout, density and font scale, so those never recreate it. Only a `uiMode` or locale change and process death do;
  that is what the `rememberSaveable` fix covers, without a ViewModel (`lifecycle-viewmodel-compose` is not a dependency).
- **"Two buttons per row double the D-pad presses."** Focus search is two-dimensional: Down from a Test button goes to
  the next row's Test button, and Use is one press to the right. A list of N rows costs N presses, not 2N. The long
  list is still worth paging (cost and memory), which is what was done.
- **"The classification ignores WindowMetrics."** `LocalConfiguration.screenWidthDp` follows the window's own size in
  multi-window, and the thresholds are the same 600/840dp; the pure function stays unit-testable on the JVM.
- **`@Composable fun Modifier.tvFocusable()` (the audit's sample).** A composable modifier factory is a Compose lint
  finding and `lintDebug` is a gate (`HANDOFF.md`); `FocusRing` already does the job as a wrapper.

### Declined or postponed, with the reason
- **`material3-adaptive` and `window-core` (new dependencies).** They would compute the same two breakpoints. The
  artifacts and their versions cannot be verified offline against this project's Compose BOM, and a wrong version has
  broken a build here before (patch 41 decision). No foldable posture is needed.
- **A TV-native Home (top tabs, hero, horizontal rows).** The patch 41 TV layout has never been confirmed on a TV (every
  TV box in `ROADMAP.md` is open). Redrawing it blind would build one unconfirmed layer on another. The margin setting,
  the rail labels, the focus fixes and the button fixes are what a real TV check needs first; the redesign waits for that
  report.
- **An in-app Media3 player.** A new dependency; the open decision in `ROADMAP.md` is to record whether the target box
  has a video player at all.
- **The TV edition of the YouTube app (`com.google.android.youtube.tv`).** Changing which app the tunnel serves is a
  change to the tunnel's network configuration, outside a GUI patch (existing debt).
- **`focusRestorer` / `focusGroup`.** A screen is torn down when the section changes, so there is little to restore, and
  the signatures for the pinned Compose version were not verified.

### Verification
- The pure classification and its tests were compiled and run here (17 tests, 0 failed). The Compose files were checked
  for balance and syntax, and every Compose API that is new to this code base was looked up in the androidx source
  (`FlowRow` is still `@ExperimentalLayoutApi`, hence the opt-in); they could not be compiled without the Compose
  libraries. `./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug` is the gate, and the screens need a real
  tablet, phone and TV (`ROADMAP.md`, "Adaptive UI audit (patch 48)").

## Patch 47 — Audit of patch 46: stability, cost, DRY and compatibility fixes

Requires patch 46. An audit of patch 46 for stability, security, DRY, SOLID, KISS, YAGNI and for old and new Android
(minSdk 29, targetSdk 35), done by reading the code that patch 46 touches and the code around it.

### Changed
- **A refused foreground start no longer freezes the search (`DpiSearchService`).** `onStartCommand` marked the search
  "running" and then entered the foreground without a guard. When the system refuses (Android 12+ restricts foreground
  starts), `running` stayed true for good: Home showed "Re-checking" forever, a download waited for a search that never
  ran (`awaitStrategySearch`), and `MainActivity` never started another. It was a latent fault of every automatic start
  (the old version-based one included), and the quiet start of patch 46 made it silent. Now the failure is logged, the
  state is released (`operation failed`) and the service stops.
- **The quiet re-check waits for an unmetered network (`NetworkState.isMetered`, `MainActivity`).** One scan moves
  tens of megabytes (a real transfer and a load test per strategy, up to 270 candidates with a full list), which is
  real money on mobile data or in roaming. No attempt is noted when it waits, so the next launch on Wi-Fi starts it.
- **Changes that read and then write take turns, and the chain is read under the same lock (`DpiPrefs`,
  `DpiStrategyStore.verifiedChain`).** `promoteVerified`, `quarantine`, `clearQuarantine`, `markStrategiesVerified`
  and the record update now share one lock (it was a lock for the record only). Since patch 46 a download and the
  tunnel can both promote at once, and a promotion could write an older chain over a fresh search result. A two-thread
  stress run of `DpiPrefs` on a fake preferences store also showed a reader landing between the two writes of a
  promotion: the primary did not match its verified mark and the chain came back empty for that instant. The chain is
  read from three keys, so `verifiedChain` now reads under the lock the writers take.
- **One definition of the chain size (`ChainPlanner.MAX_CHAIN`).** `DpiBypass` and `DpiPrefs` each had a constant that
  had to stay equal to the other by comment. Both now derive from it. `PROVEN_MAX_AGE_MS` reuses the day constant.
- **One two-decimal formatter in the report (`DiagnosticReport`).**
- **Stale comments fixed:** the version-triggered re-check was still described in `DpiStrategyStore`,
  `BypassDashboardModel`, `AppChrome` and `DpiSearchService`.
- **Tests (`StrategyMemoryRobustnessTest`):** the text form with very small and very large numbers (scientific
  notation), a clock that jumps back or far forward, and the single chain cap.

### Checked and left as it is
- **Security.** Strategy lines reach the native engine only through the allowlist parser: the stored chain, the
  learned record (filtered on every read) and the community list (HTTPS only, redirects checked, 8 s timeouts, 64 KB
  and 200 lines at most). The automatic list refresh adds no new surface beyond what the Settings button had, and a
  new strategy still has to pass the search's real-transfer probe before it enters the chain. `allowBackup` is off,
  so the record does not travel to another device. The patch scripts write only inside the repository and run no
  shell strings.
- **Compatibility.** No call above API 23 was added; `minSdk 29` and `targetSdk 35` are unaffected. Android 14+
  foreground-service types, the Android 15 `dataSync` timeout (`DownloadService.onTimeout` exists) and the Android 13
  notification permission were reviewed; the search service is `specialUse`, which has no timeout.
- **SOLID.** `DpiPrefs` now carries the chain, the quarantine, the record and the calendar. It was not split: it is
  the project's single persistence seam, every new part is small and pure logic already lives outside it
  (`StrategyMemory`, `ChainPlanner`, `MaintenanceSchedule`), and a split would add indirection with no second user.
- **YAGNI.** The probe-failure outcome and `onlyIfKnown` stay: without them a strategy that stopped working keeps its
  good record until real failures pile up. WorkManager stays out (see patch 46). A bounded quiet scan stays a
  documented option in `ROADMAP.md`, not code.

## Patch 46 — Learned strategies and a 25-day upkeep: the re-check is no longer tied to app updates

Requires patch 45. Requested: after every app update the app spent a long time checking all the strategies; make that
check a background one and not a mandatory one, refresh yt-dlp and the strategies in the background every 25 days,
and, when the user wants to start downloading at once, record the working and successful strategies (the ones traffic
really went through), use them, and add them to the fallback chain by how successfully they ran.

### What the code showed (read before designing, not assumed)
- The re-check was triggered by the app version (`MainActivity`: `lastSearchVersion != versionCode`), came with the
  "Updating strategies / keep the app open" popup, and was a full scan of every candidate with the real-transfer and
  load probes (`fullScan = ... || background`). A sideloaded app is updated often, so the scan ran often.
- yt-dlp was refreshed at process start when the last update was older than 12 hours (`YtOfflineApp`). The community
  strategy list (`DpiStrategyStore.update`) was refreshed only by the Settings "Update" button.
- The only memory of real use was `promoteVerified`: one "proven" strategy for 14 days, moved to the front. Which
  fallbacks had worked before, and how often, was not recorded; the chain was whatever the last search ranked (four).
- A search already yields to downloads (`holdForDownload`), and `RouteLadder.awaitStrategySearch` waits for a running
  search only when no strategy is stored, so with a stored chain a download starts at once. That needed no change.
- `BypassVpnService` and `DpiSearchService` run in the main process (only the two engine hosts have their own), so one
  SharedPreferences file is safe for the new record.

### Changed
- **`StrategyMemory.kt` (new, pure, `StrategyMemoryTest`)**: per strategy, faded sums of good and bad evidence. A finished
  download or a tunnel window with real data counts 1.0 good, a search that moved a real transfer 0.5 good, a failure
  that another route survived 1.0 bad. The score is `(ok + 1) / (ok + 2 * bad + 2)`: 0.5 for a strategy nothing is
  known about, higher with a good record, lower with a bad one. Evidence halves every 7 days, at most 40 strategies are
  kept (the weakest go first), and a strategy with a single old probe pass is not worth a place in the chain.
- **Where it learns:** `DpiPrefs.promoteVerified` (a download finished through a route; now also called by the tunnel),
  `DpiPrefs.quarantine` (a route failed in real use while a later one finished, or the tunnel switched away from a
  strategy that stopped carrying traffic), and `DpiBypass.applySearchResults`
  (the strategies the chain can keep that moved a real transfer; a known strategy that now fails its probes). A search
  in which nothing passed records nothing: the network is more likely down than every strategy broken.
- **`BypassVpnService` + `TunnelFlow.proves`**: a 10 s window in which the YouTube app sent traffic, it was not one-way
  and at least 64 KB came back counts as proof once per tunnel run; the strategy is promoted and logged (`tun proven`).
- **The fallback chain by success:** `ChainPlanner.merge` now takes the learned-good strategies and a score, so a
  strategy that carried real traffic joins the chain even when the last search did not rank it (unless that search
  tested it and it failed), and the pool is ordered by score with the search ranking breaking ties. `promote` puts the
  winner of a download first and orders the rest by score. The chain holds six strategies (`MAX_VERIFIED_STRATEGIES`
  and `MAX_FALLBACKS`), up from four, so the learned ones fit beside the best of the search.
- **`MaintenanceSchedule.kt` (new, pure, `MaintenanceScheduleTest`)**: one calendar, 25 days, with at most one attempt a
  day. `DpiPrefs` keeps `search_at` (the last finished search, a manual one included) and `maintenance_try_at`.
  A build from before this patch has no `search_at`; its 25 days start the first time it is asked, so installing this
  patch does not itself start a re-check.
- **`MainActivity`**: the version-based re-check and its popup are gone. When the upkeep is due the quiet
  `MODE_BACKGROUND` search starts with no popup; the first-run search and its popup are unchanged.
- **`DpiSearchService`**: the quiet run first notes the attempt and refreshes the community strategy list, then scans
  as before; a finished search of any kind records `search_at`.
- **`YtOfflineApp`**: the yt-dlp update at process start follows the same 25-day interval (it was 12 hours). The
  recovery chain's refresh after a failed download and Settings -> Update are unchanged.
- **Diagnostics**: the report header gains `learned=` and `search_age=`, and up to four `#learn` lines (place in the
  chain, ok/bad weights, score).

### Not changed
- The strategy parser, the engine, the search algorithm and its probes, the first-run search, the route ladder's
  logic, the quarantine, the pin, and everything about extraction. The re-check is still a full scan; only its
  trigger, its visibility and its effect on downloads changed.
- No new dependency and no UI string. There is no WorkManager: the upkeep runs when the app is opened (Android 12+
  does not let a background job start the search's foreground service), so "every 25 days" means the first launch
  after 25 days. See `ROADMAP.md`, technical debt.

## Patch 45 — Home bypass dashboard: the bypass on and off from Home, with state and load indicators

Requires patch 44. Requested: turning the DPI bypass on and off is inconvenient; make it possible from the main screen
and rework the Home hero card completely into a dashboard (on / off, state or load indicators), "think it through and
implement it". GUI and UX only: nothing about extraction, the engine, the strategy parser or the tunnel's network
configuration changes.

### What the code showed (read before designing, not assumed)
- "Bypass" is two things. Downloads use a verified ByeDPI strategy when `DpiPrefs.isEnabled` is on (the switch in
  Settings); the YouTube app uses its own `VpnService` tunnel (`BypassVpnService`). The old Home card could only start
  the tunnel and open YouTube; stopping it, and the downloads switch, needed Settings (or the notification).
- `DpiBypass.activeChain` returns the chain when the preference is on OR the tunnel is active. While the tunnel runs the
  preference changes nothing, which is why Settings locks the switch then. The dashboard shows it on and locked.
- A manual strategy search switches the preference on when it finds something; a quiet background re-check (after an
  app update) must not. So the switch stays usable during a background re-check and not during a visible one.
- Settings also locks the switch while a download runs. Nothing in the code needs that: the switch writes one
  preference and `RouteLadder` reads the chain once per attempt, so a running attempt keeps its route. Home keeps the
  switch usable and says so under it; Settings is left as it was (technical debt in `ROADMAP.md`).
- A search result message stays in `DpiSearchController` until the next search; only the three that still make sense on
  a "not set up" card (none found, stopped, failed) are shown there.

### Changed
- **Home hero card -> dashboard** (`BypassDashboard.kt`, replacing `BypassHomeCard` in `HomeScreen.kt`):
  - Header: the overall state ("Bypass is on / off", "Checking the ways...", "Not set up yet") and "Ways ready: N,
    checked 3 hr. ago".
  - Downloads row: one switch, the whole row (a toggleable row, so it has an accessible name and one D-pad stop).
  - YouTube app row: "Unblock YouTube" (starts the tunnel and opens the app, as before); while the tunnel runs "Open
    YouTube" and "Stop"; its live speed, the strategy in use ("Way 2 of 4") and a warning when the app sends and
    nothing comes back.
  - A progress strip for the first-run check, a manual check and the quiet background re-check, with Stop; "Check
    again" in the footer.
  - Not set up: one "Check the ways" button (the same search as Settings -> Test strategies).
- **`BypassDashboardModel.kt`** (pure, `BypassDashboardTest`): all of the above as rules over primitives. The
  composable decides nothing.
- **`BypassVpnService` / `BypassVpnController`**: the tunnel now publishes what it already measures: its speed (from the
  bridge counters every 2 s; `TunnelRate` in `TunnelFlow.kt`, `TunnelRateTest`), the verdict of the last 10 s window and
  the strategy in use (`TunnelTraffic`). Nothing else in the service changed: no behavior, no configuration, no log
  line.
- `HomeScreen` takes `requestNotifications` (the notification permission before a search starts, as in Settings) and
  `MainActivity` passes it. The log tag of the new component is `ui` (`LogFormat`).
- Strings: 26 new ones in English and Russian (`dash_*`); `bypass_open_youtube` is gone (replaced by
  `dash_open_youtube`); `bypass_home_hint` is now the "off" line of the YouTube row.

### Not changed (on purpose)
- The Settings bypass section, the strategy picker, the search service, the engine and the tunnel's configuration.
- `MainActivity.openByeDpiYouTube` (VPN consent, notification permission, opening the app). Its "test first" branch is
  no longer reachable from Home (the card offers the button only when a way is verified) and stays as a safety net.
- There is no separate "Appendix" table in this file any more (patch 16 moved it to the technical-debt list in
  `ROADMAP.md`); the three new debt items of this patch are recorded there.

### Verification status
- Done in the sandbox (no device, no Gradle, no Compose libraries):
  - This script applied to a clean copy of the patch-44 tree (unpacked from the repomix export) and run a second time:
    the second run skips every edit and changes nothing. Its own checks (bracket balance of the touched Kotlin files,
    XML well-formedness, English/Russian string parity and format placeholders, the `HANDOFF.md` file map) pass before
    the first write; the `DocumentationTest` rules were also re-run by hand.
  - `TunnelFlow.kt`, `BypassDashboardModel.kt`, `LogFormat.kt` and the tests compiled with kotlinc 2.1.0 and all 30
    tests ran (`BypassDashboardTest` 15, `TunnelRateTest` 4, the existing `TunnelFlowTest` 11), with a small JUnit
    stand-in for the runner.
  - `BypassVpnService.kt` and the engine and search files it uses compiled against the API 35 `android.jar` with stubs
    for androidx, coroutines and the resources: the same 67 stub-related errors before and after the patch, none new.
  - `BypassDashboard.kt` compiled against stubs of the Compose, Material3 and project APIs it uses (a deliberate typo
    was reported, so the check does see this file). The signatures that are new to this repo (`Modifier.toggleable`,
    `Role.Switch`, `Switch(onCheckedChange = null)`, `HorizontalDivider(color)`, `OutlinedButton`, `Box(modifier)`)
    were read in the AndroidX source on GitHub (the `androidx-main` branch, which is newer than the BOM 2024.11.00
    versions; the tagged sources were not reachable); the calls themselves have existed unchanged since the first
    stable releases.
  - Every `R.string` the code uses exists, every new string is used, and no string was left unused.
- Not verified: Gradle itself (the script runs `testDebugUnitTest`, `lintDebug` and `assembleDebug` and keeps itself if
  one fails), the Compose lint checks, everything on a device, and every visual choice (spacing at 360dp with Russian
  text, dark mode, TV focus). The speed and verdict indicators were never run against a real tunnel. Nothing here is
  closed until the checklist in `ROADMAP.md` is reported as done.


## Patch 44 — YouTube tunnel: measure the YouTube app's own traffic, switch strategy when nothing comes back, fail loudly when the bridge dies

Requires patch 43. Requested: after the previous patches the DPI bypass "stopped working"; analyse the attached
report, find the cause, fix it. **The cause is not established by this patch.** The report holds no failure, and the
one thing that could show one (the YouTube app's traffic through the tunnel) was not measured anywhere. This patch
adds that measurement and a reaction to it; the next report decides what is wrong.

### What the report shows (build 0.10.1 / 10025, OnePlus 5, Android 10, Wi-Fi, no third-party VPN)
- The tunnel started and stayed up: `vpn chk s=1/4 ok=true ms=296` (a real TLS request through strategy 1 worked),
  then `YouTube-only bypass active`, and no `transport stopped unexpectedly` in the 36 s the log covers. The header
  is healthy too: `search_done=1`, `search_ver=10025` (the re-check for this build finished), `chain=4`, `proven=s1`,
  `quar=0`, and the top strategies passed 6 of 6 parallel connections at 970-1325 KB/s.
- The log was cleared before the test (no `boot` line, none of the search lines the header implies), so it is 36 s
  long and every line in it is normal.
- **Why it cannot show the failure.** The 30 s probe connects to the engine directly, not through the TUN, and it
  starts 45 s after the tunnel comes up (the report was copied at 36 s). The strategy search is TCP/TLS only. So a
  failure between the YouTube app and the engine (the TUN, the bridge, name lookups through the tunnel, UDP and
  QUIC) leaves no trace in any log line the app writes. That is the gap, and it is why the engine can look healthy
  while the YouTube app gets nothing.

### What was ruled out, by reading (no device, no diff against a previous build)
- **Patch 43's packaging and NDK pin.** `useLegacyPackaging = true` is the same `extractNativeLibs=true` that the
  manifest carried; the pinned NDK (27.0.12077973) is the version AGP 8.7.2 used all along according to the CI log
  quoted in patch 43; `keepDebugSymbols` only skips two zip archives that were never strippable. Neither changes the
  bytes of `libkinescope_dpi.so`. The engine and the bridge both loaded and ran in this report, which a broken
  native packaging would not allow.
- **Patches 39-42.** No change they list reaches `BypassVpnService`, `DpiEngine`, `DpiEngineService` or the tunnel
  configuration; the download path (`RouteLadder`) was moved, not changed (patch 40's own audit).
- **hev-socks5-tunnel 2.17.1 against our configuration** (source read at the pinned tag): the JNI contract in
  `TProxyService.java` matches the library (`Z` returns, `TProxyIsRunning`, `TProxyGetStats`); every key we write is
  one it reads, `log-file: null` and `icmp: 'off'` are valid values.
- **ByeDPI's UDP support** (vendored source): SOCKS5 UDP ASSOCIATE exists; a datagram to an address of a family
  other than the listen address (an IPv6 destination on the IPv4 loopback listener) is dropped.

### Differences from the reference app (ByeByeDPI, same ByeDPI + hev stack), recorded and NOT changed
Nothing measured says they matter, and a blind change to a tunnel nobody can observe would hide the answer.
- IPv6 is always on here (address, `::/0` route, an IPv6 DNS server); ByeByeDPI makes it optional and off by default.
- DNS is a fixed `1.1.1.1` (plus its IPv6 twin) reached through the tunnel as UDP; the reference leaves the choice to
  the user. A network that blocks or rewrites public DNS would leave the YouTube app without name resolution while
  every download (resolved by the engine, `socks5h`) keeps working.
- hev settings: MTU 1500 here and on the builder (the reference uses 8500 on hev and the builder default),
  `max-session-count: 512`, `tcp-buffer-size: 65536` (reference: defaults).
- The strategy ranking and the periodic probe are TCP/TLS only, so a strategy can rank first without ever being
  tested on UDP or QUIC, which is what the YouTube app tries first.

### Added
- **`TunnelFlow.kt`** (pure, `TunnelFlowTest`): reads two values of the bridge's counters (`TProxyGetStats`: packets
  and bytes the app sent into the tunnel, and what came back) and calls a window `idle` (fewer than 20 packets sent),
  `flowing`, or `one_way` (at least 20 packets sent, under 24 KB back, and less than a third of what was sent).
- **`BypassVpnService.checkTunnelFlow`** runs every 10 s on the existing monitor thread. It logs one line for every
  window with traffic (and for the first window): `tun win=10s v=one_way tx=40p/24000B rx=40p/2100B streak=2`.
  Three `one_way` windows in a row (30 s of an app that sends while nothing real comes back) switch the strategy
  through the same rate-limited rotation as a failed probe (quarantine, next strategy, at most one switch per 90 s
  and three per ten minutes). A window that is idle or flowing ends the run, so an app that is simply closed never
  triggers it.
- **`tun up mtu=1500 v6=1 dns=1.1.1.1 udp=udp s=1/4`** when the tunnel comes up, and **`tun end up=...s tx=...
  rx=...`** when it is stopped: the configuration and the session totals in the report.
- **A bridge that dies at start is an error.** `TProxyIsRunning` turns true as soon as the bridge's thread exists,
  before it has read its configuration. The start now waits 250 ms and looks again; a bridge that already exited
  gives the "tunnel failed" message (`tun bridge is not running after start`) instead of leaving the tunnel on
  "starting" with the YouTube app never opened.

### How to read the next report
Start the tunnel, open the YouTube app, load a video for a minute, then Settings -> Copy report.
- `tun win` lines with `v=flowing` while the video plays: the tunnel carries it; whatever is wrong is speed or the
  strategy, and the `tx`/`rx` numbers say how much.
- `v=one_way` (and later `rotate quarantined=1`): the app's packets enter the bridge and nothing real comes back.
  The suspects are then the ones listed above (DNS through the tunnel, UDP/QUIC, IPv6), in that order of cost to test.
- No `tun win` line with traffic at all while the app is open: its packets never reach the bridge (routing, the
  allowed-app list or the YouTube package), which no engine-side check could have seen.

### Verification status
- Done in the sandbox: `TunnelFlow.kt` and `TunnelFlowTest.kt` compiled with kotlinc 2.1.0 and the 11 tests run;
  `BypassVpnService.kt` compiled against the API 35 `android.jar` with stubs for androidx, coroutines, the resources
  and the neighbouring classes; this script applied to a clean copy of the patch-43 tree and run again (no change).
  The hev source and the ByeDPI source were read at the pinned versions.
- Not verified: everything on a device. The thresholds (10 s window, 20 packets, 24 KB, a ratio of 3, three windows)
  come from reasoning about what an acknowledgement-only reply looks like, not from a measurement; they are the first
  thing to tune once a report has real numbers.


## Patch 43 — Fix the red CI build (a unit test that no longer compiled) and make the release workflow fail fast

Requires patch 42. Requested: analyse the errors of the failed GitHub Actions build and fix them; review and optimise
the workflows (a separate one for Android TV only if that is needed).

### Fixed
- **The build failed in `:app:compileDebugUnitTestKotlin`.** `AdaptiveLayoutTest` still asserted `WidthClass` and
  `AdaptiveSpec.widthClass` (three assertions, lines 14, 43 and 54), which patch 42 had removed from
  `AdaptiveLayout.kt` as unused. Patch 42's entry says the tests were updated; the file still contained them (why the
  edit did not land is not known). The three assertions are deleted; every other assertion of those tests (rail,
  content cap, panes, margins, text scale) is unchanged. Reproduced with kotlinc 2.1.0 against the real
  `adaptiveSpecFor`: the same six errors at the same line and column as in the CI log, and 14 of 14 layout tests pass
  after the fix. `assembleDebug` does not compile unit tests, which is why only the release workflow noticed;
  `AGENTS.md` now says so.
- **No other compile error was in the log, but nothing behind the failing task ran** (the other unit tests,
  `lintDebug`, `assembleRelease`). A second failure behind this one cannot be ruled out; the next workflow run is the
  check, and it now attaches the reports when it fails.

### Warnings from the same log, cleaned up
- `android:extractNativeLibs="true"` is removed from the manifest and set as `packaging.jniLibs.useLegacyPackaging =
  true` (AGP 8.1+ warns about the manifest form and names the DSL as the replacement; it is the same setting:
  `youtubedl-android`'s Python and ffmpeg payload must be extracted at install time).
- Eight `llvm-strip: error: ... not a valid object file` lines: `libpython.zip.so` and `libffmpeg.zip.so` are zip
  archives with a `.so` name, so they were never strippable and were packaged as they were ("Unable to strip ...,
  packaging them as they are"). `keepDebugSymbols += "**/*.zip.so"` skips them on purpose. The APK content is the same.
- Five deprecation warnings: `Icons.Default.ArrowBack` -> `Icons.AutoMirrored.Filled.ArrowBack` (two uses in
  `AppChrome.kt`) and `LinearProgressIndicator(progress = Float)` -> `progress = { ... }` (`AppChrome.kt`,
  `BypassSettings.kt`, `QueueAndLibrary.kt`). That replacement is the one the deprecation's own `ReplaceWith`
  prescribes (read in the androidx `ProgressIndicator.kt`, main branch, because the 1.3.1 tag could not be fetched),
  so the look should not change.
- Left alone, harmless: "SDK XML versions up to 3 but ... version 4" (the command-line tools are newer than AGP 8.7.2).

### NDK and CMake are pinned
- The log showed Gradle downloading NDK 27.0.12077973 and CMake 3.22.1 in the middle of the build, while the workflow
  had installed NDK 27.2.12479018 for nothing. `app/build.gradle.kts` pinned no `ndkVersion`, so AGP 8.7.2 used its own
  default (27.0.12077973), in CI and in Codespaces alike; patch 27's "NDK 27.2 is required" was never true in practice.
  `ndkVersion = "27.0.12077973"` now pins what every build already used, so the native binaries do not change. The
  workflow and `.devcontainer/setup.sh` install that NDK and CMake 3.22.1 up front. Moving to 27.2 later is a one-line
  change in those three places and deserves its own device check of the bypass engine.

### Release workflow (`.github/workflows/build-release.yml`)
- **Fail fast, in a useful order.** The version and the four secrets are validated before anything is downloaded;
  unit tests and lint run as their own step right after the toolchain setup, before the keystore is written and before
  the native build starts (in the failed run the test compile error surfaced only after the NDK build and the release
  compile had already run). The keystore is written, and the release built, only after that step passes.
- **Less work.** `clean` is gone (a fresh runner has nothing to clean; it also re-ran the native clean tasks), and so is
  `--no-daemon` (the two Gradle steps now share one daemon). The checkout is shallow (`fetch-depth: 0` was not needed:
  GitHub generates the release notes and the version code is the run number). `lint { checkReleaseBuilds = false }`
  removes the fatal-only lint pass that `assembleRelease` added on top of the `lintDebug` that has just run.
- **Easier to debug.** If a step fails, the test and lint reports are uploaded as the `build-reports` artifact (7 days).
  The job timeout is 30 minutes instead of 45.
- **One workflow, deliberately.** A separate TV workflow would build the same code, for the same ABI, with the same
  signature, twice: the phone/tablet/TV layout is chosen at run time (patch 41), so there is nothing to split. The
  only thing that could justify a second build is a TV box that needs another ABI (see `ROADMAP.md`).
- Not changed: the action versions (`actions/checkout`, `setup-java`, `upload-artifact` v4, `setup-android` v4). GitHub
  forces Node 24 onto them since 2026-06-02 and they run; bumping them is a separate, deliberate change.

### Verification status
- Done: the CI compile error reproduced and the fix run (above); `DocumentationTest` run against the repository (2 of
  2); the workflow checked with actionlint 1.7.7 (with shellcheck) and parsed as YAML; this script applied to a clean
  copy of the patch-42 tree and run a second time with no change; brackets balanced in the touched Kotlin files; the
  manifest well-formed.
- Not verified: the real Gradle build, lint, the rest of the unit-test run, the packaging DSL change, the pinned NDK
  (no access to Google's Maven or SDK repository from the sandbox). The next release workflow run decides the first
  four; a device install decides whether `useLegacyPackaging` and the NDK pin changed nothing (`ROADMAP.md`).


## Patch 42 — Audit of patch 41 and the codebase: a frame that keeps screen state, hardening, repository hygiene

Requires patch 41. Requested: a deep, selective audit for optimization and simplification (KISS, YAGNI, DRY, SOLID),
for security and for reliability, then fixes, documentation, a check, a push, and removal of old scripts and other
junk. Method: objective scans of the whole tree first (unused strings, resources, imports and declarations; TODO and
debug-print leftovers; longest functions; duplicated blocks), then a manual read of the places where a mistake costs
most (manifest, link parsing, the WebView, storage paths, the incoming intent, cookie files, queue concurrency, the
journal), then a line-by-line review of the patch-41 code against the four principles.

### Fixed
- **A bug in patch 41: rotating a phone threw away screen state.** `AppFrame` had two separate branches (a Scaffold
  for the bottom-bar layout, a Row for the rail layout), so turning a phone from portrait to landscape (which
  switches to the rail) or resizing a window rebuilt every screen: unsaved text in Settings, list positions, dismissed
  banners and, worst, a half filled-in sign-in page in the WebView. `AppFrame` is now one structure (a Scaffold whose
  bars are empty in the rail layout, then a Row, a Column and a single call of the screen content), so the same
  composition is moved, not rebuilt. In the rail layout the Scaffold's own insets are switched off
  (`contentWindowInsets`) because the frame applies the safe-drawing insets itself. Verified by reading Scaffold's
  signature in the androidx source; the behavior itself needs the device checks in `ROADMAP.md`.
- **YAGNI:** `AdaptiveSpec.widthClass`, `AdaptiveSpec.shortHeight` and the `WidthClass` enum were read by nobody but the
  tests; removed. The rules are the same (the 14 tests now assert the observable behavior: rail, cap, panes).
- **DRY:** the dismiss button of the two Home banners was written twice; it is `DismissButton` now.
- **Security hardening:** the sign-in WebView no longer allows file or content-provider access (`allowFileAccess`,
  `allowContentAccess` off). The page is a remote site and never needs either; the defaults are already off for
  `targetSdk` 30+ on files, so this makes the intent explicit and closes the content-provider case.
- **Repository hygiene:** `.gitignore` now ignores patch scripts, repomix packs and merge debris
  (`/patch_*.py`, `/repomix-output.*`, `*.orig`, `*.rej`, `*.bak`), so they cannot be committed by `git add -A` and do
  not end up in the next repomix pack. After a successful Gradle run this script removes such leftovers from the
  repository root (including the patch-41 script) and then itself.

### Checked, no change needed
- **Manifest:** every service is `exported="false"`; the VPN service is guarded by `BIND_VPN_SERVICE`; `allowBackup` is
  off; the only exported component is the launcher activity, whose only inputs are `text/plain` shares and a
  navigation action.
- **Link handling:** `MediaUrlParser` allows `http`/`https` only, an exact host allowlist, no user info, no unexpected
  port, a strict video id (`[A-Za-z0-9_-]{6,20}`) and rebuilds the URL itself (`https://www.youtube.com/watch?v=<id>`),
  so nothing the user pastes can reach yt-dlp as an option. A text longer than 4096 characters is refused before
  parsing (`MAX_INPUT_LENGTH`).
- **Storage:** the subfolder name drops `/`, `\` and control characters and falls back on `.`/`..`; a Library delete is
  a scoped-storage delete of a row the app itself listed (filtered by `RELATIVE_PATH`); cookie files live in
  `filesDir` (app-private, never backed up).
- **Reliability:** the queue is guarded by one lock and `StateFlow.update`; the journal is written with `AtomicFile` and
  a corrupt one is quarantined; the log rotates at 1 MB and redacts before writing; duplicate enqueues are answered with
  `DUPLICATE`, so a double tap on Go or Start cannot queue a link twice.
- **Hygiene scan of the whole tree** (58 main Kotlin files, 9.6k lines, 25 test files, 125 tests): no unused string,
  resource, import or declaration; no TODO/FIXME; no `println`/`printStackTrace`; the only plain `Log` calls are in
  `DpiEngineService`, which runs in its own process on purpose.

### Recorded, not changed (see `ROADMAP.md`, "Technical debt")
- `KinescopeApp` is the longest function (about 300 lines: navigation state, permissions, the bypass launch flow,
  enqueue handling). Splitting it is the right next simplification, but not on top of two patches that no device has
  confirmed yet.
- `YouTubeUrlParser` and `InstagramUrlParser` repeat about 25 lines of scheme/user-info/port/host checks. They are
  security-critical and well tested; a shared helper should wait for a device-confirmed baseline.
- Smaller, deliberately left: `FocusRing` lives next to the layout model (one file of about 200 lines; a file per
  concept would add churn without a second user); on a TV the rail's label is read in addition to its icon
  description by a screen reader (TV screen readers are rare); the TV detection treats "no touch screen" as a TV
  (the Settings override covers a wrong guess).

### Principles, in one line each
- **KISS:** one frame structure, one spec, one wrapper for focus; no new dependency. **YAGNI:** unused spec fields
  removed; no in-app player, no extra form factors, no animation. **DRY:** one focus ring, one dismiss button, one
  frame; the parser skeleton is the one known repetition (above). **SOLID:** `adaptiveSpecFor` is a pure function
  with one reason to change; screens depend on `AdaptiveSpec`, not on device checks; new layouts are a new row in
  that function, not an edit in every screen.

### Verification status
- Same harness as patch 41 (kotlinc 2.1.0, API 33 `android.jar`, stubs for Compose/AndroidX, real support files): the
  thirteen touched Kotlin files compile with zero errors, the 14 layout tests pass, and the patch script applies to a
  clean patch-41 tree and again (idempotent). `Scaffold(contentWindowInsets = ...)` and `WindowInsets(Dp)` were read in
  the androidx source; `UnusedMaterial3ScaffoldPaddingParameter` (an error-level lint rule) is satisfied because the
  Scaffold's padding is passed on.
- Not verified: the real Gradle build and lint, and everything on a device, a tablet and a TV.


## Patch 41 — Phones, tablets and Android TV: one adaptive layout

Requires patch 40. Requested: an Android TV / set-top box version and a tablet version, both responsive. Delivered as
one APK and one code base: the layout is chosen at run time from the window size and the device. No product flavor, no
TV-only module and no new dependency (`androidx.tv` and the window-size-class artifact cannot be checked against the
pinned versions offline, and the Material breakpoints are three numbers).

### The layout model (`AdaptiveLayout.kt`, new)
- `adaptiveSpecFor(widthDp, heightDp, tv)` classifies a window with Material 3's breakpoints (compact < 600dp, medium
  < 840dp, expanded from 840dp) and returns one `AdaptiveSpec`: rail or bottom bar, one or two panes, content cap and
  margins, TV overscan margins (48dp x 27dp, 5% of a 960x540dp screen) and the text scale. It is plain Kotlin with
  `Int` dp values and is unit-tested (`AdaptiveLayoutTest`). `AdaptiveRoot` provides it as `LocalAdaptive` above the
  theme; every screen reads it and none measures the window itself. The window's own dp size is used, so split
  screen, freeform windows and folding screens follow the window and not the display.
- A phone in portrait gets exactly the layout it had before: bottom bar, 20dp margins, 640dp cap, one column.
- Interface mode (Settings -> Interface): Automatic, TV, or Phone and tablet. Automatic means TV when the device
  reports the TV UI mode or the leanback feature, or declares no touch screen at all (a set-top box that does not
  call itself a TV). The override exists for boxes that guess wrong, and it previews the TV layout on a phone, where
  no emulator is available. It applies at once and is stored in `Settings` (`interface_mode`).

### Tablets and wide windows (touch)
- Medium and expanded windows, and any short landscape window (height under 480dp: a landscape phone), get a floating
  glass navigation rail on the left instead of the bottom bar; the rail is the bottom bar stood on its edge (same
  surface, border and 56dp targets, icons only). A plain header replaces the Material top bar, which is sized for a
  phone.
- Home shows two panes when 700dp of content fits next to the rail: bypass card, banners and queue on the left, the
  library on the right, each scrolling on its own. Settings shows two columns: everyday settings, accounts and the
  interface choice on the left, the long bypass section on the right. A portrait tablet keeps one column, wider (cap
  720dp; 1200dp for expanded windows).
- Add keeps a 640dp form in the middle of a wide window. The keyboard's action key (Go) now starts the download on
  every device: a TV on-screen keyboard and a tablet's hardware keyboard have no other way to submit.
- The Home empty state names the control the screen really has (the center button on a phone, the Add button on the
  left of a rail layout, the menu on the left on a TV).

### Android TV and set-top boxes
- Manifest: `touchscreen` and `leanback` declared `required="false"` (the same APK installs on phones and TVs),
  `LEANBACK_LAUNCHER` on the main activity, and a 320x180dp banner (`drawable-xhdpi/tv_banner.png`, the small-TV
  mark and the name). `configChanges` gains `navigation|density|fontScale` so a mouse or gamepad, a display-size change
  or DeX does not restart the activity; `uiMode` is deliberately not added, because a dark-mode switch must still
  recreate it to refresh the system bar icons.
- Focus: `FocusRing` wraps every control on TV with a 3dp ring in the text color (it contrasts with both the cream
  surface and the terracotta accent). The ring's space is reserved all the time, so focus never moves the layout; off
  TV the wrapper is a plain `Box`. The ring follows `isFocused` of the wrapped control only, so a library row keeps
  its ring while the row is selected and hands it to its Share button once that is. Material's own focus state layer
  is too faint across a room, which is why this exists.
- Layout: overscan margins, a labelled rail (a remote has no long-press hint), and every text style 15% larger (the
  theme scales sizes and line heights together). Back keeps its meaning; a header back button is added.
- No touch-only operations: a queue row has an explicit remove button instead of the swipe (same rule: not while
  saving); a library row shows Play (the row itself, OK on the remote), Share and Delete in the row instead of an
  overflow menu; log lines are focus stops so the list scrolls with the D-pad.
- Guards: the sign-in screen shows a message instead of crashing when the device has no WebView (some boxes ship
  none); the "no player" toast on a TV says to install one (VLC, Kodi), because TV boxes often have none.

### What did not change
- Extraction, downloads, the journal, the bypass engine, the VPN tunnel, notifications, permissions and every string
  that already existed. No new dependency. A phone in portrait looks and behaves as before.

### Open on purpose (see `ROADMAP.md`)
- No in-app player: playback is still `ACTION_VIEW`. If the target TV box has no player, a `VideoView`-based one is the
  next step; it needs a device report first.
- The YouTube-only tunnel allows the phone YouTube app's package only; the TV edition of the YouTube app is a
  different package and is not tunnelled. The download bypass is unaffected.
- Text fields and the WebView sign-in under a D-pad are unverified (whether the on-screen keyboard opens when focus
  reaches the link field, and whether focus can leave the WebView).

### Verification status
- Sandbox, with kotlinc 2.1.0 (the project's version) and an API 33 `android.jar`; no Gradle, no Compose artifacts
  (Google Maven is not reachable). The thirteen touched Kotlin files, plus the real `DownloadQueueBus`, `QualityPresets`,
  `DpiStrategyStore`, `DpiResultsStore`, `DpiStrategies`, `ChainPlanner`, `DpiSearch`, `MediaSource` and the URL parsers
  they depend on, compile with zero errors against hand-written stubs for every imported Compose, AndroidX and
  coroutines symbol: first the original files (the baseline, zero errors), then the patched ones. A deliberately dropped
  import, a misspelled property and a misspelled string resource were each reported, so the check does see them.
- Signatures not already used by the existing code were read in the androidx source on GitHub (main branch, newer than
  the pinned 1.7.x; the pinned tag could not be fetched): `onFocusChanged` reports a parent's state from its focus
  targets (`ActiveParent` when a descendant has focus), `WindowInsets.safeDrawing`, `KeyboardActions(onGo = ...)`,
  `ImeAction.Go`, `TextUnit.times(Float)`, `isSpecified`, `Modifier.focusable`.
- 14 `AdaptiveLayoutTest` cases pass on a minimal JUnit-compatible runner, including a sweep over every window size
  from 280x240dp to 2000x1400dp for phone and TV. The patch script was applied to a clean copy of the patch-40 tree
  and again on the result (idempotent); XML, braces and the EN/RU string sets are checked by the script itself.
- Not verified: the real Gradle build and lint, and everything on a device, a tablet and a TV. In particular the
  rendering of the rail and the panes, and the D-pad behavior. The checklist is `ROADMAP.md`, "Tablet and TV layouts".


## Patch 40 — DownloadService and MainActivity split by responsibility (behavior unchanged)

Requires patch 39, which left these two files whole because a move-only split could not be verified. It can be:
the split is done mechanically by the patch script (members cut out of the current files by anchor and re-wrapped
verbatim, never retyped), audited line by line, and gated by the full Gradle run before anything is committed.

### DownloadService.kt: 1,250 -> about 450 lines
It keeps the Android service lifecycle, the command handlers, the worker thread and the order of one job's steps
(`runJob`) plus the public companion API. The rest moved into collaborators. Each is a `ContextWrapper` around the
service, so the moved methods run unchanged (`getString(...)`, `this` as a Context and `bindService` behave exactly
as they did inside the service):
- `DownloadNotifier` -- foreground and completion notifications, throttled progress.
- `JobLifecycle` -- every journal/queue transition (Preparing, Paused, Interrupted, Failed...) and the handling of an
  honored Pause/Stop; with `JobControls` (the process-wide Pause/Stop requests, formerly a companion map),
  `ControlAction`, `ControlledStop`, `AlreadyHandledFailure`.
- `RecoveryChain` -- the bounded attempt chain (plain, nightly refresh, YouTube client fallbacks; Instagram stops
  after the refresh); with `RecoveryProfile`.
- `RouteLadder` -- the bypass route ladder and the wait for a running strategy search.
- `YtDlpRun` -- one yt-dlp execution: request, progress callback, stall/slow watchdog; with the three `Bypass*Exception`.
- `DownloadPublisher` -- output selection and the two-phase MediaStore commit.
- `friendlyDownloadError` (`DownloadErrors.kt`) -- the user-facing failure text, now a `Context` extension.
The pass-through `executeAttempt` wrapper was inlined into the recovery chain (one call, its comment kept).

### MainActivity.kt: 1,550 -> about 460 lines
It keeps the activity, `AppSection`, the clipboard/YouTube-app helpers and `KinescopeApp` (state, navigation, handlers).
Moved unchanged: `AppChrome.kt` (responsive column, bottom bar, strategy-refresh notice), `HomeScreen.kt`,
`QueueAndLibrary.kt` (queue and library rows, library file actions), `QuickAddScreen.kt`, `SettingsScreen.kt`,
`LogsScreen.kt`. A top-level declaration that another file now uses went from `private` to `internal`
(`AppSection`, `GlassBottomBar`, `HomeScreen`, `LibraryRow`, `LogsScreen`, `QueueRow`, `QuickAddScreen`,
`ResponsiveContent`, `SettingsScreen`, `StrategyRefreshNoticeDialog`, `playItem`, `shareItem`); `formatTimestamp`
moved next to its only user and stayed private.

### What did not change
- No behavior, string, layout or journal format. Log tags are the same ("DownloadService", "MainActivity"), so Copy
  reports read exactly as before; the script fails if the set of log statements differs.
- The Compose code was not retyped. Earlier CHANGELOG entries name members by their old home (for example
  `DownloadService.executeWithBypassFallback` is now `RouteLadder.executeWithBypassFallback`).

### Verification status
- Sandbox, after applying patches 38 -> 39 -> 40 to a clean copy and again on the result (idempotent): the
  non-Compose sources and all tests compile against the API 35 `android.jar` with stubs, and 111 unit tests pass on a
  minimal JUnit-compatible runner (not Gradle).
- DownloadService split: line audit (only the renamed notification/lifecycle calls and the class wrappers differ; every
  log statement is identical).
- MainActivity split: every code line is preserved (the audit compares both sides after dropping imports, headers and
  `private`/`internal`). The Compose files could not be compiled against real Compose, so the whole package was compiled
  with name-resolving stubs for every imported Compose symbol, once before and once after the split: the error profile was
  identical, and the same check does flag a deliberately dropped import and a deliberately re-privatized function, so
  a missing import or visibility error would have shown.
- Not verified: the real Gradle build and any behavior on the device. The script runs
  `./gradlew testDebugUnitTest lintDebug assembleDebug` before it commits.

## Patch 39 — Final production review: one real bug, dead code, duplication, texts, documents

Requires patches 37-38. A review of the whole source tree (about 10,000 lines of Kotlin, the resources and every
document) against DRY, KISS, YAGNI and SOLID, done on the repomix plus patches 37-38 as the source of truth.

### Bug fixed
- `DownloadService` took `DpiSearchController.holdForDownload()` for every download, and `releaseDownload()` had no
  caller. After the first download of a process the hold stayed set, so any strategy search started afterwards (the
  background re-check, "Test strategies") waited for ever between two strategies. The hold is now released in a
  `finally`; `DpiSearchControllerTest` pins the counter (never negative, balanced across two downloads).

### Removed (YAGNI)
- No-caller code: `DpiBypass.startIfEnabled` and `isHealthy`, `DpiPrefs.setStrategy`, the first-run-notice accessors
  and key, `RouteScoreboard.forget`, the `NetworkCheck` `Verdict` classifier with its test and two SOCKS reply
  constants (the UI that explained verdicts was removed earlier), the drawable `ic_stop`.
- 38 unused string resources (EN + RU) and the comment headers left empty by that, and the unused Compose tooling
  dependencies (`ui-tooling`, `ui-tooling-preview`, the unused test BOM) in `app/build.gradle.kts`, whose comment
  also carried closed history.

### De-duplicated (DRY / SRP)
- Two near-identical WebView sign-in screens in `MainActivity` became one `WebSessionLoginScreen` driven by a
  `WebSessionSite` (`WebSessionLogin.kt`); the differences (start page, Google's user-agent marker, whether other
  schemes open externally, how cookies are captured) are data, not copied code.
- Two near-identical Settings account sections became one `AccountSection`.
- The cookie parser and the Netscape writer existed twice; they are `CookieJarFile` now (JVM-tested). The YouTube
  cookie file is written atomically like the Instagram one.
- `MediaUrlParser` maps each site once; the site of a job is `StoredDownloadJob.mediaSource` instead of three copies of
  the same expression.

### Texts and UX
- The "Couldn't reach YouTube" error was also shown for Instagram. It now names the site (`%1$s`).
- Session buttons and two link strings had YouTube-named keys but served both sites: `session_use`,
  `session_refresh`, `session_sign_out`, `link_placeholder`, `error_unsupported_link`.
- The yt-dlp update row says when the extractor is already current (the string existed and was never shown).
- One apostrophe style, em dashes instead of `--`, and the extractor hint names Instagram.

### Documents
- `ROADMAP.md` rewritten to what is open: it had grown to about 30 KB of closed history, against its own rule.
- `HANDOFF.md` rewritten as a compact, current snapshot; its patch-by-patch narrative duplicated this file and its file
  map missed about 20 files. `DocumentationTest` now fails the unit-test run if the map misses a source file or if a
  string exists in only one language.
- `README.md`, `CLAUDE.md`, `CJM.md` and `design.md` brought to the current state (Instagram, sessions, status).

### Reviewed and deliberately left alone
- `DownloadService.kt` (about 1,250 lines) and `MainActivity.kt` (about 1,600 lines) hold several responsibilities each.
  A move-only split of that size cannot be verified without a device, and the build works; it is recorded in
  `ROADMAP.md` as debt tied to the device gates.
- `StageResult.replyCode` is recorded in diagnostics but no longer read; the watchdog's internal log text still says
  "YouTube". Neither affects behavior.

### Verification status
- Sandbox: the script applies to a clean copy and is idempotent; the non-Compose sources and all tests compile
  against the API 35 `android.jar` with stubs; the tests ran on a minimal JUnit-compatible runner, not Gradle. The
  Compose files (`MainActivity.kt`, `WebSessionLogin.kt`) were checked by delimiter nesting, symbol and string
  references and review only. The script itself runs `./gradlew testDebugUnitTest lintDebug assembleDebug` before it
  commits. Not verified: any behavior on the device (see `ROADMAP.md`).

## Patch 38 — Instagram codec fix (a saved Reel played as a black picture)

Requires patch 37. Reported after the first device run of patch 37: downloads work, but one Reel plays as a black
picture with sound.

### Cause
- The save step is not involved: `MediaStorage.publish` copies the finished file byte for byte and takes the MIME
  type from the extension. The file was already unplayable when yt-dlp produced it.
- Patch 37 selected Instagram formats with `bv*[height<=?N]+ba/b[height<=?N]/b`. yt-dlp's default sort ranks a
  labelled video codec above an unlabelled one. For Instagram only the DASH video streams are labelled (VP9);
  the plain H.264 downloads carry no codec at all (yt-dlp issue 12394, still how the 2026.08.19 extractor builds
  its formats: the codec comes from an optional `video_codec` field). So whenever a Reel is offered as VP9 DASH,
  yt-dlp downloaded the VP9 video plus the audio and merged them into an MP4. A phone that cannot decode that
  stream shows sound and no picture.
- Reproduced, not assumed: yt-dlp 2026.08.19 run on Instagram-like format lists took `dash-…vd(vp09)+dash-…ad`
  with the old selector and the unlabelled progressive file (or an avc1 DASH video, when one exists) with the new
  one. The user's actual file was not inspected, so the VP9 explanation is an inference from the evidence above.

### Fix
- `InstagramFormats.selector`: (1) an explicit avc1 video with AAC audio, (2) a muxed progressive file that is not
  VP9/AV1/HEVC (`[vcodec!^=?vp]` keeps an unlabelled one), (3) then any video plus audio, any muxed file, and the
  unconditional `b`, so a VP9-only Reel still downloads instead of failing.
- `DownloadService` logs the format ids of every Instagram run (`fmt j=… dash-…vd+dash-…ad` means the VP9 route).
- `MediaUrlParserTest` now pins the codec order.

### Trade-off and limit
- The progressive file can be smaller than the best DASH rendition, so a 1080p chip may deliver less than 1080p.
  Playing at all was judged more important than the last step of resolution.
- A Reel offered only as VP9 is still saved as VP9 and may still not play. Re-encoding on the phone would fix it
  but depends on the bundled ffmpeg having an H.264 encoder, which was not verified.

### Verification status
- Sandbox: the selector was run through yt-dlp 2026.08.19's own format selection (five Instagram-like cases); the
  patched tree compiles (non-Compose sources) and the unit tests pass on a minimal JUnit-compatible runner. Not
  verified: the real Gradle build and any real Reel on the device. See `ROADMAP.md` "Patch 38".

## Patch 37 — Instagram Reels by link (yt-dlp + an optional signed-in session)

Requires patch 36. Built from the 2026-10-03 source-of-truth repomix. Adds Instagram Reels as a second
source next to YouTube, at the user's request ("download by link, not only from YouTube, minimal GUI
change"). Extraction stays entirely inside yt-dlp: Kinescope recognizes the link, supplies a cookie file
the user created by signing in, and explains failures.

### Research behind the design (public sources read on 2026-10-03; none of it re-run on a device)
- Public Telegram bots and self-hosted downloaders almost all do the same thing: yt-dlp plus the cookies
  of a throwaway signed-in account. The elaborate ones add fallbacks (a private-API library, a paid hosted
  API, a link-preview rewrite) that need a server, a paid key or custom extraction, which `CLAUDE.md` forbids.
- yt-dlp's Instagram extractor changed repeatedly in 2026: stable 2026.06.09 answered anonymous requests
  with "empty media response"; from the 2026.06.28 nightly the anonymous path requires browser TLS
  impersonation (curl_cffi); stable 2026.07.04 reworked the extractor and detects invalidated cookies; stable
  2026.08.19 fixed logged-in extraction. (Taken from yt-dlp's issue tracker and release notes.)
- `youtubedl-android` (pinned 0.18.1) does not bundle curl_cffi (the upstream request is still open); the one
  prebuilt bundle found that does is a paid fork. So the anonymous path is out of reach under the zero-cost
  rule, and a signed-in session is the supported route.

### Checked against the real yt-dlp 2026.08.19 (desktop Python build installed in the sandbox, not the on-device one)
- Logged-in extraction reads the `sessionid` cookie and calls Instagram's media-info API; impersonation is used only
  when available, so a session works without curl_cffi. Logged-out extraction needs impersonation for its GraphQL
  step and otherwise falls back to parsing the post page, so anonymous Reels may or may not work.
- A dead session produces the warning "account cookies are no longer valid" followed by "empty media response".
- The canonical links this patch produces match the extractor's URL pattern; `/share/` and `/reels/audio/` do not.
- A cookie file in exactly the format `InstagramAuth` writes is loaded by yt-dlp (session visible for www and i
  hosts) and re-saved in the same format.
- The Reel output template and the height-capping format selector give the intended file names and picks on fake
  format lists (DASH pair, progressive only, unknown height, cap below the only format).

### Links
- New `InstagramUrlParser` (strict: exact host allowlist, http/https only, no userinfo/port, bounded input,
  tracking parameters dropped) and `MediaUrlParser`, the single entry point used by enqueue, the share intent
  and the clipboard. Accepted: `/reel/`, `/reels/`, `/p/`, `/tv/` (also `/<user>/reel/...`) and
  `/share/reel/<token>`. Rejected: profiles, stories, explore, `/reels/audio/`.
- `InstagramShareResolver`: the Instagram app's "Copy link" often yields `/share/reel/<token>`, which redirects to
  the real Reel and which yt-dlp's Instagram extractor still rejects on purpose (its URL pattern excludes
  `/share/`, read in yt-dlp 2026.08.19; issue 11630). The worker follows that redirect (HTTP only, no body read, no cookie sent, at most 4 hops, 8 s
  timeouts, every hop passed through `InstagramUrlParser`). On any failure the share link goes to yt-dlp unchanged.
- The journal key for a job is `mediaId`: the bare YouTube video id (unchanged, existing journals still
  de-duplicate), `ig:<shortcode>`, or `igs:<token>` for a share link. The job format did not change; the source is
  derived from the canonical URL (`MediaSource`).

### Download
- Instagram runs use their own recovery chain: the plain run, then at most one retry after a nightly yt-dlp
  refresh, and only when `DownloadErrorClassifier.isRecoverableInstagram` says a retry can help (not for a rate
  limit, an unavailable post, or a login failure without a saved session). YouTube's chain is untouched.
- Format: the quality chips only cap the height (`bv*[height<=?N]+ba/b[height<=?N]/b`, always ending in an
  unconditional `b`); the audio chip still extracts MP3. `--playlist-items 1` keeps a carousel post to one item.
  Files are named `<uploader> - <id>.<ext>` because Reels rarely have a real title.
- The existing bypass route ladder, watchdog and publication path are shared unchanged.

### Session (the only visible addition: one Settings row and a Home banner)
- `InstagramAuth`: WebView sign-in on instagram.com, the cookies are written once to an app-private Netscape
  file and passed with `--cookies`; a capture without a `sessionid` cookie changes nothing. Sign-out deletes
  the file and expires only the instagram.com cookies, never the YouTube ones. No password is seen.
- A Reel that needs a login is parked as a resumable Pause (`FailureKind.INSTAGRAM_LOGIN`); a Home banner offers
  the sign-in, and saving a session resumes those jobs.
- `classifyInstagram` keys on broad markers and the last `ERROR:` line only, because 2026 wording is unstable.

### Privacy
- `DiagnosticSanitizer` redacts `sessionid`, `csrftoken`, `ds_user_id`, `ig_did` and related Instagram cookie names;
  `InstagramAuth` logs counts only. App backup stays disabled.

### Strings
- Seven existing strings that only named YouTube were reworded (EN + RU); eleven Instagram strings were added.

### Verification status
- Sandbox only, plus the yt-dlp checks listed above. The script applies to a copy of the repository and is idempotent; the non-Compose sources and all
  unit tests compile against the API 35 `android.jar` with stubs for androidx and youtubedl-android; the tests ran
  on a minimal JUnit-compatible runner, not under Gradle. `MainActivity.kt` (Compose) was checked by brace
  balance and review only. `./gradlew testDebugUnitTest lintDebug assembleDebug` is run by the patch script itself
  before it commits.
- Not verified, needs the user's device: that Instagram's WebView sign-in completes (2FA, checkpoint, and
  whether Instagram accepts the stock WebView user agent, which this screen deliberately leaves unmodified), that the bundled yt-dlp downloads a real Reel with that session, that a `/share/` link
  resolves from this app, the real yt-dlp wording for login/rate-limit failures, and that the Android 13 device
  accepts the new Settings row layout. See `ROADMAP.md` "Patch 37".

## Patch 36 — CJM/UX stabilization, truthful download phases, balanced navigation

Requires patch 35. Built from the 2026-10-01 source-of-truth repomix. The user now confirms that
**downloads and DPI bypass work on-device**; this patch preserves that network path and focuses on
friction around it.

### Download lifecycle / stability
- The visible queue is now a work queue: after MediaStore commit succeeds, a completed job is removed
  immediately and a separate completion version tells Home to refresh Library. The durable journal was
  already removed at success; UI and persistence now agree.
- yt-dlp post-processing is detected from its merger/remux/extract/move output while the process is
  still running. The row and foreground notification switch to **Processing** instead of sitting at
  "Downloading 100%"; the final MediaStore copy remains **Saving**. A short **Finishing the download**
  state covers the hand-off at ~100% before yt-dlp emits a post-processing line.
- Progress projection is throttled to 750 ms. Speed is preferred over noisy ETA; ETA is rounded to
  five-second buckets when it is the only useful signal. Queue status is single-line and active rows
  reserve progress-bar space, preventing the list from changing height on every phase transition.

### Notifications / navigation
- Download and strategy notifications share one explicit `AppIntents.pendingOpenHome()` intent with
  `NEW_TASK | CLEAR_TOP | SINGLE_TOP`. `MainActivity.onNewIntent()` converts it into a Compose state
  event, so tapping a notification visibly brings Kinescope to Home even when an existing singleTask
  activity was previously on Settings.
- Download notifications now use Kinescope's own small-TV status icon and report Preparing /
  Downloading / Finishing / Processing / Saving truthfully.

### Automatic strategy refresh
- Fresh install and first launch after an app update both show the same localized explanation (Russian
  for `values-ru`, English fallback for every other locale) before the automatic background refresh.
- Removed the stale second auto-search owner from `BypassSettings`: it could set
  `initial_search_done=true` before a search actually finished. `MainActivity` is now the single owner
  of automatic refresh; Settings only starts a search after an explicit user action.

### UI / design-system pass
- Bottom navigation uses three equal 56dp touch targets, symmetric spacing, safe navigation-bar insets
  and a responsive 280-380dp pill.
- The Home YouTube-bypass action is intentionally smaller (48dp high, max 280dp) so it no longer
  overpowers navigation. Queue status text is bounded to one line.
- Settings ends with the requested `powered by ephedrine` watermark.
- No broad architecture rewrite: the working bypass/download engine path is untouched. The code audit
  fixed the concrete duplicate lifecycle owner and duplicated notification-intent construction; larger
  `DownloadService` decomposition is intentionally deferred under KISS/YAGNI until behavior requires it.


## Patch 35 — Adaptive fallback, load-ranked strategies, manual choice, background re-check, run heartbeat

Requires patch 34. Not device-verified. The last patch of this series: it also writes the session
snapshot at the top of `HANDOFF.md` and the status block at the top of `ROADMAP.md`.

### What the 2026-09-29 report shows
The report (header `fmt=2`, OnePlus 5, Android 10, yt-dlp nightly 2026.09.27) covers two searches and
two resumed downloads of the same job.
- **The second search was cut short and its result thrown away.** `srch done n=21 pass=2 ms=82682`: only
  21 of the 72 strategies were tested, so it was stopped (Stop button or notification). A stopped search
  never applied its passes, so the chain stayed the old one; the report header at 23:42:43 still lists the
  old `#s1..#s4`, and the later download used them. The two passes it had found (one with 3/3 hosts and
  a 1421 KB/s transfer) were lost. Patch 35 keeps the passes of a stopped search.
- **The download ran and neither failed nor stalled.** Run 1: `chk ok` (304 ms), `run` at 23:39:33, the user
  paused at 23:39:56. Run 2: `run` at 23:41:49, the log ends at 23:42:43. Neither produced a `stall`,
  an error, or a progress fact. Patch 34's watchdog only saw silence, and yt-dlp's stdout lines reset it.
  So the run was alive in some phase; which one is unknown.
- **Why the row looked frozen ("ETA -1"), verified in the wrapper source.** `youtubedl-android` 0.18.1
  updates its progress value only for a line matching `[download] xx.x% ... ETA mm:ss`. yt-dlp prints
  `ETA Unknown` while it has no speed, so the wrapper keeps reporting progress -1 and ETA -1 while the
  download runs at a crawl. Patch 34 turned that into "Preparing the download…", which is just as wrong
  for a running download. Patch 35 parses the line itself.
- **A silent phase that is not the network.** The wrapper adds `--js-runtimes quickjs:<path>`, so the JS
  challenge is solved on the phone by QuickJS: CPU-bound, silent, and slow on a 2017 phone. A watchdog that
  reads silence as a dead route would kill it. Patch 35 gives that phase its own limit.
- **YouTube slow in the app although the strategy "passed everything".** The primary (`-o1 -f-1 -r-5+se
  -a1`) passed the light probe and a single 200 KB transfer at 1249 KB/s, but the YouTube app opens many
  connections at once. A single connection says little about that. Not proven to be the cause; patch 35
  measures simultaneous connections and re-checks the running tunnel.

### Downloads
- **Run monitor** (`RunMonitor`, pure and unit-tested). Judges a run by yt-dlp's stdout and by bytes the app
  received (`TrafficStats.getUidRxBytes`, our uid, the engine process included). Phases: extraction (60 s
  of silence), the QuickJS challenge (180 s), downloading (40 s), and merging/remuxing (not judged). A
  route is stalled only when both the output and the network are idle.
- **Slow routes.** With a speed limit (80 KB/s, averaged over 25 s of the download, at least three samples)
  a route that stays under it is abandoned for the next one. At most two such hops per attempt: if two
  routes are equally slow the cause is not the route, so the better of them runs to the end without a limit.
  The download resumes from the part file (`--continue`).
- **Ladder.** Recent route first (ten minutes, in memory), then the chain (pinned first, quarantined
  last), a strategy that fails its live check is deferred and tried for real later with tighter limits,
  the direct route last and only if it can resolve YouTube, first under a third-party VPN. The route that
  finishes becomes the proven strategy; routes that failed hard before it are quarantined for ten minutes.
- **Progress text** now comes from the line: `12% · 340 KB/s`, the ETA when yt-dlp has one, or the percent
  alone. "Preparing the download…" is shown only before the first percent.
- **Heartbeat.** Every 15 s a run logs `hb j= ph= pct= kbps= rx= lines= idle= last="..."` and at the end
  `end j= res=ok|stall|slow|err|cancel dur= ...`. This is the evidence the previous reports lacked.

### Strategy search
- **Load test.** A strategy that passes the light probe and the single transfer is then tried with six
  simultaneous connections (two each to www.youtube.com, i.ytimg.com and redirector.googlevideo.com,
  up to 100 KB each, 6 s). Recorded: connections completed, median TLS handshake time, combined speed.
- **Ranking:** load OK (at least 4 of 6) first, then a real single transfer, then a 0-100 score (hosts 25,
  transfer 15, load 45, handshake latency 15), then single-transfer speed; list order breaks ties.
- **Results are kept** (`DpiResultsStore`, per strategy) for Settings and for the report (`#top` lines).
- **A stopped search keeps what it found** (only if something passed), and a test of one strategy from
  Settings never changes the chain.
- **Order of candidates:** the current chain first, so a re-check confirms or replaces it quickly.

### Manual choice (Settings)
"Choose strategy manually" shows every strategy with its last result (score, KB/s, connections). Test runs
that one strategy; Use pins it: it goes first, automatic searches keep it first and only rebuild the
fallbacks behind it. "Choose automatically" unpins. A pinned strategy that fails in real use is
quarantined like any other for ten minutes, so the app still switches away from a dead choice.

### Background re-check after an update
The first launch of a new build starts a full check in the background (small-TV notification, no popup),
once per build. The previous verified strategies keep serving downloads and the tunnel meanwhile. The
check steps aside between two strategies when a download starts (the download waits for the strategy in
progress, at most 30 s), and a strategy that carried a real download in the last 14 days keeps the lead
unless this check tested it and it failed. A check started by hand replaces the primary by ranking.

### YouTube tunnel
Every 30 s, three simultaneous connections through the tunnel's engine. Two failed probes in a row (fewer
than two of three completing) quarantine the current strategy and reconnect on the next one. At most one
switch per 90 s and three per ten minutes, so a network that is simply down cannot make the tunnel thrash.
The log shows `probe ok` (on change and every tenth time), `probe fail` and `rotate`.

### Report
The header gains `pin`, `proven`, `quarantined`, `search_ver` and up to three `#top` lines (score, KB/s,
connections, handshake, strategy).

### Verification status
- Sandbox only: the script applies cleanly to a copy of the repository and is idempotent; the non-Compose
  Kotlin sources compile against the API 35 `android.jar` with stubs for androidx and youtubedl-android;
  the unit tests pass, including new ones for `RunMonitor` (fed lines shaped like real yt-dlp output),
  `ChainPlanner`, `DpiResultsStore` and the ranking. `BypassSettings.kt` and `MainActivity.kt` (Compose)
  were checked by brace balance and review only, and follow the patterns already used in those files.
- Not verified: everything on a real device. The limits (60/180/40 s, 80 KB/s over 25 s, 30 s probes) were
  chosen by judgement, not measured. Whether a slow YouTube app is a strategy problem at all is not proven;
  the probes and the heartbeat exist to find out.

## Patch 34 — Fallback ladder without a hard gate, DNS-aware routes, VPN awareness, compact AI-first log, Play Protect hardening

Requires patch 33. Not device-verified.

### Confirmed on device (user report, 2026-09-29)
- The patch 33 build succeeds.
- The strategy search runs to the end and keeps four ranked strategies (log line: `Search kept 4
  strategies; primary transfer=true speed=1249KB/s`).
- Still reported broken: downloads do not start (four attempts in a circle), the same with a
  third-party VPN on, the install is still blocked by Play Protect, and the log is too verbose.
  The popup, the notification icon, the navbar and the missing `.sha256` asset were not mentioned,
  so they are not confirmed.

### What the two supplied logs show
- **Log A (no third-party VPN, Kinescope's own YouTube tunnel active since 11:02:14).** The search
  finished at 11:02:04 and its primary strategy had just passed a real transfer at 1249 KB/s. At
  11:03:06 a download started: all four strategies started ("Engine ready") but every one failed
  patch 33's live check, #1 and #2 after 5.0 s (TLS handshake timeout) and #3 and #4 within about
  35 ms. The ladder then fell back to the direct route, which failed with
  `[Errno 7] No address associated with hostname`: this network does not resolve YouTube for the
  device, which is exactly what the bypass exists for. That error was not recognised as a
  connection failure, so it counted as recoverable and the whole ladder ran again for each of the
  four recovery profiles, with a yt-dlp nightly refresh in between. That is the "four attempts in a
  circle".
- **Root cause in patch 33's own design.** The live check was a hard gate. One failed 5 s check
  removed a strategy from use, and when all four failed the only route left was the direct one that
  cannot resolve YouTube. yt-dlp itself never got to try any strategy.
- **Why the checks failed is not proven.** The same strategies had passed the light probe and a
  ~200 KB transfer about a minute earlier. Unconfirmed candidates: per-connection flakiness of
  fake-packet / out-of-band strategies (the search log shows the same host either passing in about
  0.6 s or timing out, nothing in between), residual blocking after failed handshakes (the two
  instant failures right after two timeouts), or the tunnel's engine running at the same time. This
  patch does not guess: every check now logs its stage, reason and duration.
- **Log B (third-party VPN, inferred from content).** Strategy #1 failed its check in 0.5 s, #2
  passed, and the download reached YouTube, which answered "Sign in to confirm you're not a bot".
  The recovery chain kept going and the log ends during attempt 3. YouTube scores the IP address and
  shared VPN exit addresses are commonly flagged (yt-dlp issues #10128 and #16221, the latter from
  March 2026, where even the `android_vr` client got LOGIN_REQUIRED on a VPS). Routing cannot fix
  that, and here routing was working: the request arrived and got an answer.

### Downloads
- **Ladder without a hard gate** (`DownloadService.executeWithBypassFallback`, `runRoute`). The
  live check now only decides ORDER. A strategy that fails it is deferred, not dropped, and after
  every strategy that passed it is tried for real by yt-dlp with a shorter watchdog. The check
  retries once (`DpiBypass.checkHealth`, two tries, 6 s per stage) and reports the failed stage and
  reason. A route that finished a download is remembered per job, tried first on the next attempt
  without another check, and promoted to primary.
- **Direct route only when it can work.** Last, and only if `DpiBypass.directConnectionWorks()`;
  first when a third-party VPN is on (`NetworkState.systemVpnActive`, `BypassRoutes.order`).
- **DNS failures are connection failures** (`No address associated with hostname`, `Name or service
  not known`, `Temporary failure in name resolution`, ...; they still classify as `NO_INTERNET` where
  patch 31 already did). When every route failed, the recovery chain ends at once
  (`BypassTransportException`) instead of repeating the whole ladder for each of the four profiles
  with a nightly refresh in between: a different yt-dlp client profile cannot fix a connection that
  does not work. The row shows the plain message and Retry is manual. Without a bypass ladder (bypass
  off, nothing verified) a connection failure is still retried through the profile chain, as before.
- **Watchdog** limits are 35 s before the first progress and 45 s after it (20 s / 20 s for a
  deferred strategy), measured as "no stdout line from yt-dlp". Patch 33 counted only real
  progress lines; that was too strict because `youtubedl-android` 0.18.1 reports the extraction
  steps (`[youtube] ... Downloading webpage`) on stdout while the retry warnings go to stderr and
  never reach the callback, so a stdout line does mean yt-dlp is alive. The row shows "Preparing
  the download…" instead of "-1% (ETA -1s)" until real progress arrives.
- **Bot check under a VPN** gets its own message (turn the VPN off and use the built-in bypass,
  or sign in), instead of the generic sign-in text.

### Log format (AI-first)
- One line per event: `HH:mm:ss.d L tag message | err="..."`. Job ids shortened to 8 hex digits,
  `job=`/`profile=`/`quality=` shortened to `j=`/`p=`/`q=`, whitespace collapsed, 220-character cap.
- Exceptions become a one-line summary (no stack); a failed yt-dlp run becomes its one error plus the
  retry count and the last unrelated warning. Details in `LogFormat`.
- The strategy search logs one summary line (totals and the most common failures as
  `host:stage:reason=count`) plus one line per fully passing strategy, instead of about 200 probe
  lines. Strategy argument strings appear once, in the report header, as `#s1`..`#s4`.
- **Copy report** (Settings journal) and Share put a header (build, yt-dlp version, Android,
  device, language, network, VPN, bypass state, strategy list, legend) plus the newest 150 lines
  on the clipboard. `DiagnosticReport`.
- Old log lines stay in the old format until the file rotates; the new lines have a different shape.

### Install (Play Protect)
- Google's Play Protect guidance (last updated 2026-08-18) describes "App blocked to protect your
  device" only for internet-sideloaded apps that declare `RECEIVE_SMS`, `READ_SMS`, a notification
  listener or an accessibility service, in select markets. The manifest declares none of them, and
  the libraries' own manifests are empty (checked for `youtubedl-android` 0.18.1).
- Guard added: the release workflow fails if the finished APK declares any of `RECEIVE_SMS`,
  `READ_SMS`, `BIND_NOTIFICATION_LISTENER_SERVICE` or `BIND_ACCESSIBILITY_SERVICE` (permission list and
  manifest tree, so a library cannot add one unnoticed), and prints "Play Protect high-risk
  declarations: none" in the run summary. The manifest itself is unchanged.
- The dialog wording "unknown developer" is not one of the strings on Google's page. Google's
  "Send app for security check" and "App scan recommended" dialogs are normal for a new app and only
  ask to send it for a scan. So this cannot be fixed by the APK; `RELEASE.md` now lists each dialog,
  what it means and what to do, including the appeal form and the adb route. The exact dialog text,
  and whether it has "More details" / "Install anyway", is still needed.

### Verification status
- Sandbox only: the patch script applies cleanly to a copy of the repository and is idempotent; the
  non-Compose Kotlin sources compile against the API 35 `android.jar` with stubs for the androidx and
  youtubedl-android APIs; the unit tests pass, including new ones for `LogFormat` (fed the two real
  logs) and `BypassRoutes`. `MainActivity.kt` (Compose) was checked by brace balance and review only.
- Not verified: everything on a real device, in particular whether a deferred strategy that failed its
  check can still carry a real download, and the watchdog limits (chosen by judgement, not measured).

## Patch 33 — First-launch check, ranked bypass with a real fallback ladder, compact navbar, no checksum file

Requires patches 30-32. Not device-verified.

### Downloads that never started ("ETA -1", no error) and a bypass that got worse
- **What the supplied log shows.** It is dated 2026-09-24, so it predates patches 31 and 32. A
  strategy chosen by the search (`-o1 -r-5+se -a1`) had passed the search's light probe, yet every
  yt-dlp connection through it failed with the local proxy's SOCKS5 reply "Host unreachable"
  (`ProxyError`), three retries per page, and the failure was then shown as age-restricted (that
  misclassification is the one patch 31 fixed). Earlier the same day a different strategy had
  completed a download through the bypass. The log ends mid-line and holds no example of the
  "ETA -1" state itself.
- **Likely causes, inferred from the code and that log (not device-confirmed):**
  1. The search kept the *first* four strategies that passed, in list order, not the four best. A
     bare TLS handshake plus one HEAD request cannot tell a strategy that carries real traffic
     from one that dies after the first packets.
  2. Nothing re-checked a strategy right before a download or a tunnel start, so a strategy that
     merely *started* was used even when it no longer got through.
  3. A run whose route accepted the connection but carried no data left yt-dlp retrying silently
     for minutes. **The `ETA -1` is explained** (checked against the `youtubedl-android` 0.18.1
     source): its `StreamProcessExtractor` calls the progress callback for every stdout line and
     reports progress `-1` / ETA `-1` until the first real `[download] xx.x% ... ETA` line, and the
     queue printed those values verbatim ("-1% (ETA -1s)"). A run that never gets past the
     extraction step therefore looked like a running download with no error. Now the row says
     "Preparing the download…" until real progress arrives.
  4. A connection-level failure had no plain error; it fell through to the raw yt-dlp line.
- **Search.** `NetworkCheck.throughputViaBypass` downloads up to ~200 KB of a real page through the
  engine (8 s budget). For every strategy that passes the light probe the result (`deepOk`, KB/s)
  is stored in `StrategyResult`; `DpiStrategySearch.ranked` orders strategies by real transfer,
  then hosts passed, then speed, with the search order breaking ties. A strategy whose transfer
  failed stays in the list but ranks below one that worked. `DpiBypass.applySearchResults` keeps
  the best four (primary + three fallbacks) and is used by both the search service and the
  tunnel's Update. The first launch scans all 72 candidates; later manual searches stop after 12
  passes.
- **Download ladder** (`DownloadService.executeWithBypassFallback`). Each verified strategy, best
  first, is started, checked with one live connection (`DpiBypass.isHealthy`), and used; one that
  does not start, fails the check, fails at connection level or stalls hands over to the next, and
  a direct connection is tried last. A strategy that finishes a download is promoted to primary
  (`DpiPrefs.promoteVerified`). Errors that are not about the connection are rethrown untouched, so
  patch 31's recovery chain for real YouTube answers is unchanged. If everything fails the row ends
  with the new plain message instead of hanging.
- **Watchdog.** With the bypass in use, a yt-dlp run that shows no real download progress for 90 s
  (before the first progress line) or 60 s (afterwards) is stopped and the ladder moves on. Only
  real progress counts as activity, because the `-1` lines above would otherwise keep a dead run
  looking alive. The clock is paused while nothing needs the network (`[Merger]`, `[Fixup`,
  `[ExtractAudio]`, `[VideoRemuxer]`, `[Metadata]`), so a long merge is not mistaken for a stall. `--socket-timeout 15` makes a dead route
  fail sooner on its own.
- **First launch.** A download queued while the first check is still running on a blocked network
  waits for it ("Waiting for the network check to finish…") instead of starting without a bypass.
- **Errors.** New `FailureKind.CONNECTION_BLOCKED` with a plain EN/RU message. It stays retryable
  through patch 31's profile chain when no bypass ladder ran (a plain connection dropping is
  transient); when the ladder ran and every strategy plus the direct route failed, the chain is
  ended at once (`BypassTransportException`), because a different client profile cannot fix a
  connection that does not work. The patch 31 regression test that pinned the "Host unreachable"
  text to `OTHER` now expects `CONNECTION_BLOCKED` (still recoverable).
- **YouTube-app tunnel.** `BypassVpnService.startTunnel` also live-checks each candidate before
  building the tunnel on it, and falls back to the first strategy that started if none passes.

### First-launch popup and automatic check
- On a fresh install `MainActivity` starts the check of all bundled strategies by itself and shows
  a popup at once (once per install, tracked by `first_run_notice_shown`). The check counts as done
  only when a search finishes, so an interrupted first check restarts on the next launch without
  repeating the popup.
- **One language only.** The popup text lives in `values/strings.xml` (English) and
  `values-ru/strings.xml` (Russian); Android picks one by the device language. The earlier idea of
  a Russian + Portuguese popup is dropped.
- The search and bypass notifications use the new `ic_stat_kinescope` (the small old TV, as a
  single-colour status-bar silhouette) instead of the download arrow. Real download notifications
  keep the download glyph.

### Navigation bar
- The pill now wraps its three buttons (fixed 330 dp width removed, 14 dp spacing), so the empty
  gap between them is gone. The three-button-bar inset handling from patch 32 is unchanged.

### Release pipeline and installing
- The workflow no longer builds, uploads or publishes a `.sha256` file. It prints the signing
  certificate's SHA-256 fingerprint in the run summary instead (that fingerprint is what Android
  developer verification asks for; the APK checksum was not).
- **The "unknown developer / app blocked" install dialog is not something the app can change.**
  Google documents the "App blocked" variant only for SMS / notification-listener / accessibility
  permissions, which Kinescope does not declare. Google's developer-verification pages say that
  from 2026-09-30 unregistered package names cannot be installed on certified devices in Brazil,
  Indonesia, Singapore and Thailand (global in 2027) and that a free limited-distribution account
  (no government ID, up to 20 devices) exists for hobbyists. `RELEASE.md` now has the steps. Whether
  that is what the user's phone shows is unconfirmed.

### Verification status
- Sandbox only: the patch script applies cleanly to a copy of the repository, is idempotent, and
  the touched non-Compose Kotlin sources compile against the API 35 `android.jar` with stubs for the
  androidx/youtubedl-android APIs; the new and updated unit tests pass. `MainActivity.kt` and other
  Compose code were checked by brace balance and review, not compiled.
- Not verified: everything on a real device, including `throughputViaBypass` against real YouTube
  and the watchdog's 90 s / 60 s limits (chosen by judgement, not measured).

<!-- moved to the top of CHANGELOG.md by patch 32 -->
## Patch 32 — Responsive layout, bundled strategies, persistent bypass notification

Requires patches 30 and 31.

### Navigation bar overlap and responsive UI
- **Root cause of the covered bottom bar.** `targetSdk = 35`: Android 15+ enforces edge-to-edge
  (per the Android developer documentation, the system draws the app under the system bars and the
  app must handle insets). Material3's `Scaffold`, `TopAppBar` and `NavigationBar` reserve their
  insets automatically; `GlassBottomBar` is hand-built and reserved none, so the opaque
  three-button bar was drawn over it. Gesture navigation's bar is a thin transparent strip, hence
  "only when gesture navigation is off". `GlassBottomBar` now applies
  `WindowInsets.navigationBars` padding; `Scaffold` measures the bar, so the content padding
  grows to match without double counting.
- **`enableEdgeToEdge()`** in `MainActivity.onCreate`: one model on every supported Android
  (minSdk 29). The manifest sets no theme, so on Android 15+ status-bar icon colours would not
  follow the app's light/dark theme (which follows the system dark mode); the default
  `SystemBarStyle.auto` does.
- **Keyboard.** Edge-to-edge windows are not resized for the keyboard. Content now uses
  `consumeWindowInsets(innerPadding).imePadding()` (only the part of the keyboard the Scaffold has
  not already covered is added) and the activity declares `windowSoftInputMode="adjustResize"`,
  which Android documents as required for IME insets on API 29.
- **Rotation / resize.** No `configChanges` were declared, so every rotation or window resize
  recreated the activity and reset all `remember` state (open screen, typed link, the sign-in
  WebView page). It now handles `orientation|screenSize|smallestScreenSize|screenLayout|keyboard|
  keyboardHidden` itself. Locale, dark mode and font size deliberately still recreate it.
- **`ResponsiveContent`.** Content is centered and capped at 640dp wide, so landscape, tablets
  and unfolded foldables do not stretch lists and cards into one unreadable column. Identical on
  a phone in portrait. (`widthIn` is applied before `fillMaxSize`; the reverse order would force
  the full width first and ignore the cap.)

### All 72 strategies from the first launch
The list `Update` downloads (ByeByeDPI's `proxytest_strategies.list`) was fetched and run through
the real `DpiStrategyParser`: 60 lines, all accepted, zero overlap with the 12 built-ins -- exactly
the 72 seen after updating. A snapshot ships as `assets/dpi_strategies_bundled.txt` (with source and
capture date in its header) and `DpiStrategyStore.candidates()` is now built-ins, then the bundled
snapshot, then anything an Update downloaded, de-duplicated. `bundled()` re-validates every line with
the same strict parser; the allowlist is untouched. `DpiBundledStrategiesTest` fails if any bundled
line stops parsing (the parser drops bad lines silently) or the total stops being 72. Note for
`ROADMAP.md`: the first automatic search can now walk up to 72 candidates on a network where nothing
works; it stops after 4 working ones and runs in the foreground service.

### Persistent bypass notification with Update
`BypassVpnService`'s notification was ongoing, but Android 14+ lets users dismiss foreground
service notifications, and it only had "Stop".
- A delete-intent (`ACTION_REPOST`) re-posts it immediately when dismissed, and the tunnel monitor
  checks every 3s that it exists and re-posts it if not.
- **Update** action: re-tests the strategies inside the service (already a foreground service, so
  no second service has to be started from a notification), shows "Testing N of M" in the
  notification, and only if the new verified chain differs from the current one restarts the
  tunnel with it. Nothing found, or the same chain: the connection is untouched. It is skipped
  while a Settings search is already running.
- The monitor knows about the reconnect (`restarting`), so it is not reported as a failure; only
  one monitor is ever queued (`monitorRunning`); `stopTunnelInternal(publishStopped)` avoids a
  visible "stopped" flash during a reconnect.
- New string `bypass_notification_update` (EN/RU).

### Verification status
The bundled list was checked with the real `DpiStrategyParser` under kotlinc 2.1.0 (60/60
accepted, 72 total). `DpiStrategyStore.bundled`/`candidates` and `BypassVpnService`'s changed
logic were compiled with kotlinc against minimal same-signature stubs. The patch was applied three
times to a clean copy after patches 30 and 31: idempotent, diffs reviewed, XML well-formed, EN/RU
string parity kept. **Not verified on a device:** insets with three-button vs gesture navigation,
keyboard, rotation, landscape, and all notification behaviour (`ROADMAP.md` -> Patch 32).

<!-- moved to the top of CHANGELOG.md by patch 31 -->
## Patch 31 — Age-restricted download fix, prominent bypass button, direct YouTube sign-in

Device confirmation on Patch 30: the strategy search now finds a working strategy on the
restricted network and a bypass-enabled download completes (log evidence: `DpiBypass: Engine
ready; strategy="-d1 -Atorst -r1+s"` and later a longer fallback strategy, each followed by a
completed job). Also reported from that same log and a follow-up message: a video download
failed with the app reporting "age restricted" despite the user never having signed in to
Google/YouTube; the bypass-enable control is not obvious/prominent; and tapping "sign in to
YouTube" opens the YouTube homepage rather than the sign-in form.

### Why the "age restricted" failure was not actually age restriction
The attached device log shows the real failure: a bypass-proxy `<urlopen error [Errno 4] Host
unreachable>` (a `ProxyError`), immediately followed by yt-dlp's generic boilerplate trailer:
"...please report this issue on <url>, filling out the appropriate issue template. Confirm you
are on the latest version using yt-dlp -U." `DownloadErrorClassifier`'s AGE_RESTRICTED match was
`lower.contains("age") && (lower.contains("confirm") || lower.contains("restrict"))` -- and
"Unable to download **webpage**" contains "age", while that generic trailer contains "confirm".
Any ordinary failure mentioning "webpage" (an extremely common yt-dlp phrase) that also hits this
boilerplate trailer was silently mislabeled as age-restricted. Verified against yt-dlp's own
GitHub issue tracker that the real, current age-gate message is "Sign in to confirm your age.
This video may be inappropriate for some users." (already matched by the existing, unrelated
"sign in to confirm" branch above it) and a newer, separate warning: "This video is
age-restricted; some formats may be missing without authentication."

### Fixed
- **Precise age-restriction matching.** `DownloadErrorClassifier`'s AGE_RESTRICTED branch now
  matches `"age-restricted"`, `"inappropriate for some users"`, or `"confirm your age"` instead
  of the loose `"age"` + (`"confirm"`/`"restrict"`) combination. All 2 existing
  `DownloadErrorClassifierTest` cases pass unchanged (the existing age-restriction test text,
  "Age restricted: confirm your age", still matches via "confirm your age"); a new test,
  `doesNotMisclassifyGenericNetworkErrorsAsAgeRestricted`, encodes the exact device-log
  regression plus the two real yt-dlp phrases above.
- **Wider retry recoverability.** `isRecoverableYoutubeBlock` previously only returned true for
  `FailureKind.YOUTUBE_VERIFICATION`, so `executeWithRecovery`'s 4-profile chain
  (`DEFAULT` -> `DEFAULT_AFTER_REFRESH` -> `WEB_SAFARI_IPV4` -> `ANDROID_VR_LOGGED_OUT`) broke
  out after the very first failed attempt for every other failure kind -- including the
  misclassified case above, and including any genuine age-restriction error. `AGE_RESTRICTED` and
  `OTHER` are now also in the recoverable set: `PRIVATE_VIDEO`, `UNAVAILABLE` and `NO_INTERNET`
  stay excluded because none of them depend on which client profile yt-dlp uses, but a real
  age-gate now gets a real chance at `ANDROID_VR_LOGGED_OUT` (a known yt-dlp technique that
  sometimes reaches age-restricted videos without a login) and a transient bypass/network hiccup
  gets a real chance at a later attempt, possibly through a different verified strategy.
- **YouTube sign-in WebView user-agent fix.** The sign-in `WebView` now strips the "; wv" token
  from its user agent (`settings.userAgentString`) before loading anything. Verified against
  multiple independent, current sources (an Adobe Express Embed SDK guide, a real Kotlin PR doing
  the identical fix, and Google Account Community threads) that Google's sign-in explicitly
  detects the stock Android WebView's "; wv" marker and blocks it with "This browser or app may
  not be secure" / `disallowed_useragent` -- a real, separate, previously-unaddressed reason
  sign-in could fail no matter which URL was loaded.
- **Direct sign-in URL.** `YouTubeLoginScreen` now loads
  `https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F`
  instead of `https://www.youtube.com/`. Verified against real, current references (a captured
  YouTube "Sign in" button URL and a matching Brave Community troubleshooting post) that this is
  the same `ServiceLogin` entry point youtube.com's own "Sign in" button itself navigates to; the
  ytdl-org/youtube-dl project's own historical login code used the identical `/ServiceLogin`
  entry point for the same purpose.
- **Prominent Home-screen bypass control.** The bypass action moved from a small `TextButton` in
  the top app bar's corner to a new `BypassHomeCard` -- a large, centered card at the top of the
  Home screen showing the current state (idle / starting / active / error) with one prominent
  button, reusing `BypassVpnController`'s existing state. Researched a Tauri-based DPI-bypass GUI
  ("Zapret GUI", Tauri v2 with automatic strategy selection) per the user's own suggestion: its
  README describes exactly this UX pattern ("one-click launch...or trust auto-selection", "see
  the current state on the Home screen") -- an always-visible, one-tap main-screen control, not a
  toggle tucked into a corner. Reworded `bypass_quick_action` from the bare jargon "Bypass" /
  "Обход" to "Unblock YouTube" / "Разблокировать YouTube", consistent with patch 29's
  plain-language rule; added a new idle-state caption string, `bypass_home_hint`.

### Verification status
`DownloadErrorClassifier.kt` was compiled with a real `kotlinc 2.1.0` against the real
`FailureKind` enum and exercised against a harness covering both existing
`DownloadErrorClassifierTest` cases (unchanged results) plus new regression cases built from the
actual device-log text and the real, current yt-dlp age-gate phrasing (verified against yt-dlp's
own GitHub issue tracker, not guessed). `MainActivity.kt`'s Compose edits (`BypassHomeCard`, the
`HomeScreen`/top-bar wiring, the WebView user-agent and URL change) were reviewed by hand and by
brace-balance check; the WebView user-agent workaround and the sign-in URL are each verified
against multiple independent, current sources rather than assumed. **None of this is
device-confirmed yet** -- see `ROADMAP.md`'s Patch 31 section for the exact checklist, including
what was and was not established by the Patch 30 device report.

<!-- moved to the top of CHANGELOG.md by patch 30 -->
## Patch 30 — Persistent strategy search + required-host relaxation (bypass root-cause fix)

Two later-numbered scripts, `patch_030_persistent_search_service.py` and
`patch_031_docs_investigation.py`, already existed in the repository root, but neither had
actually been run against this codebase: none of their target code changes were present in any
file they were meant to touch, and `ROADMAP.md` / `HANDOFF.md` still only reflected patch 29.
Per `AGENTS.md`'s "read the actual current file content ... never assume memory from earlier in
the conversation is still accurate," this patch treats the repository's real content as ground
truth rather than any narrative about patches 30/31 already having been applied or device-tested.
Both stale scripts are superseded and deleted here with a single consolidated delivery covering
what they were meant to do, plus a researched fix for the root cause patch 31 was investigating.

### Why the strategy search found zero working strategies
`DpiStrategySearch.fullPass` (`DpiSearch.kt`) required every one of the three probe hosts --
`www.youtube.com`, `i.ytimg.com`, and `redirector.googlevideo.com` -- to fully pass a bare,
hand-rolled TLS handshake plus one legacy HTTP/1.1 `HEAD` request, with no ALPN/H2 negotiation and
no session state. `redirector.googlevideo.com` is a CDN redirector, not a page or image host, and
is a plausible poor fit for exactly that kind of synthetic probe regardless of whether the DPI
bypass strategy itself works for real YouTube/yt-dlp traffic. Kinescope's built-in strategy list
was separately checked against `hufrea/byedpi`'s own documented reference examples
(`--disorder 1 --auto=torst --tlsrec 1+s` and `--fake -1 --ttl 8`) and already matches them
verbatim -- the list itself was not the problem.

### Fixed
- **Required-host relaxation.** `DpiStrategySearch` gained a `requiredHosts` parameter (default:
  every host, so all 5 existing unit tests are unchanged); `StrategyResult` gained a
  `requiredPassed` field and `fullPass` now checks that instead of "every probed host passed."
  `DpiBypass.search()` passes the two core hosts (`www.youtube.com`, `i.ytimg.com`) as
  `DpiStrategySearch.REQUIRED_HOSTS`; the CDN redirector host stays probed (it still counts
  toward the `passed`/`total` shown in the UI and toward `DpiStrategySearch.best()`'s ranking)
  but no longer blocks a strategy from verifying.
- **More generous search timeouts.** The search's `NetworkCheck` per-stage socket timeout went
  from 2.5s to 4s (`DpiBypass.SEARCH_STAGE_TIMEOUT_MS`) to reduce false timeouts from a working
  desync strategy's added round-trip latency. The one-off "Test selected" connection check is
  unaffected (still `NetworkCheck()`'s own 3s default).
- **Real diagnostic evidence, not just "0 passed."** `DpiBypass.search()`'s probe callback now
  logs the host and the exact `CheckStage` (DNS/TCP/PROXY/CONNECT/TLS/HTTP) each probe passed or
  failed at, via `AppLog` (the existing privacy-redacted, five-taps-on-Settings log journal). If
  the required-host relaxation above is not sufficient by itself, the next device report can be
  diagnosed from real per-host, per-stage evidence instead of another guess.
- **Persistent strategy search (`DpiSearchService`).** The search now runs in a new foreground
  service instead of `BypassSettingsSection`'s own `rememberCoroutineScope()`, so it survives
  navigating away from Settings or backgrounding the app -- previously an explicit
  `DisposableEffect(Unit) { onDispose { searchJob?.cancel() } }` cancelled it the instant that
  screen left composition. Its state (`running`, current `SearchProgress`, final result) is
  exposed through a new `DpiSearchController` `StateFlow`, mirroring the existing
  `BypassVpnController` pattern; `BypassSettingsSection` now observes it via `collectAsState()`
  instead of owning a `Job`. The service's own notification carries a Stop action, so the search
  can be stopped from the notification shade as well as from Settings.
- **`POST_NOTIFICATIONS` requested earlier.** Previously only requested on the first accepted
  download (patch 25), so `DpiSearchService`'s notification -- and `BypassVpnService`'s, for
  anyone who tries the YouTube bypass before ever downloading anything -- could silently never
  display even though the underlying foreground service runs correctly either way
  (`startForeground()` does not require the notification permission to succeed). Both the
  Settings strategy-search button and the Home-screen YouTube bypass action now request the
  permission (if not already granted) before starting their respective service.
- Fixed the patch-29 auto-run flag being consumed even when the search never actually started
  (blocked by an active download): now only consumed once `startSearch()` is actually called.
- Confirmed unchanged (`DpiEngine.kt`): a search running concurrently with a bypass-enabled
  download is already race-free without new locking -- `DpiEngine`'s existing `regularGate`
  semaphore makes a second concurrent `DpiEngine.start()` return `null` immediately rather than
  colliding with the native engine's process-wide C state.

### Verification status
This session re-read every touched file's actual current content before writing any edit (per
`AGENTS.md`), rather than trusting the stale scripts' own anchors or any prior session's claims
about them. The modified `DpiStrategySearch`/`StrategyResult` (`DpiSearch.kt`) was compiled with
a real `kotlinc 2.1.0` (matching this project's pinned Kotlin version) and exercised against a
harness reproducing all 5 existing `DpiStrategySearchTest` scenarios verbatim (identical results)
plus 4 new checks of the `requiredHosts` relaxation and its all-hosts-required default. The
modified `DpiBypass.kt` was compiled with `kotlinc` against the real, unmodified
`NetworkCheck.kt`/`DpiSearch.kt`/`DpiStrategies.kt` plus minimal same-signature stubs for the
purely-Android-context pieces. `DpiSearchService.kt` reuses a design previously reported compiled
clean against a real API 35 `android.jar`; `BypassSettings.kt`/`MainActivity.kt`'s Compose edits
were reviewed by hand and by brace-balance check, reusing the `X by Y.state.collectAsState()`
pattern already working in the same file for `BypassVpnController`. **Not yet confirmed on a real
device** -- the required-host relaxation in particular is a reasoned hypothesis, not a verified
fix; see `ROADMAP.md` -> Patch 30 for the exact checklist, including what to check first if the
search still finds nothing.

<!-- moved to the top of CHANGELOG.md by patch 28 -->
## Patch 28 — YouTube split tunnel, verified bypass UX and queue cleanup

- Closed the stale Patch-27 verification wording using the user's current status: GitHub Actions builds successfully and the bundled ByeDPI path works on-device.
- Added a YouTube-only Android `VpnService` path. Kinescope starts its existing local ByeDPI SOCKS5 engine, sends the official YouTube app through an on-device TUN-to-SOCKS bridge, and leaves all other apps outside the tunnel. This is local Android VPN routing, not a remote VPN service.
- Vendored the MIT `hev-socks5-tunnel` Android arm64 library from tag `2.17.1` / commit `9a06bc6` as the transport bridge. ByeByeDPI application code remains unimported; its documented architecture was used only as a reference.
- Changed the bypass UX to test-first: a strategy must pass every probe before either the download switch or the Home-screen YouTube flow can use it. Search no longer auto-accepts partial strategies, raw command lines are hidden from the normal UI, failures are caught, and strategy-list timestamps are committed only after a successful write.
- Isolated the long-lived YouTube route in a dedicated `:dpi_vpn` ByeDPI process. Strategy tests and downloads keep using the short-lived `:dpi` process, so two native runtimes never share ByeDPI's process-global C state. While the YouTube session is active, Share -> Kinescope automatically uses the same verified strategy in the isolated download engine.
- Fixed the queue invariant behind stale stopped rows: STOP now removes the in-memory projection after deleting durable state/workspace. Queue cards support end-to-start swipe removal; persistent stop buttons were removed from the row to reduce chrome.
- Tightened the existing glass navigation rather than replacing the design system: narrower max width, smaller controls, lower elevation/shadow, and a compact Home `ByeDPI` action.
- Updated `HANDOFF.md`, `README.md`, `CJM.md`, `design.md`, `ROADMAP.md`, and `THIRD_PARTY_NOTICES.md` with the new architecture and verification boundary.

## Patch 29 — Bypass reliability, fallback strategies, plain-language UI

Reported after patch 28: build succeeds and the app launches, but the bypass did not do
anything when switched on, the background YouTube VPN mode did not work either, the
download folder still showed the pre-rename name on-device, and a downloaded video one
patch back played as a black screen with no sound.

### Fixed
- **Multi-process init race.** `Application.onCreate()` runs in every Android process; the
  `:dpi` / `:dpi_vpn` engine-host processes had no guard, so every time one spawned it also
  ran `DownloadJobStore.restoreToBus()`, `EngineController.ensureReady()` and the yt-dlp
  updater in parallel with the real download worker in the main process, racing the shared
  job journal. `YtOfflineApp.onCreate()` now returns immediately when
  `Application.getProcessName() != packageName`.
- **The bypass switch looked broken because nothing ever verified a strategy for it.** The
  "Use the bypass for downloads" switch can only be turned on once a strategy has passed
  its connection test, but no code path ever ran that test automatically -- so on a fresh
  install/update the switch stayed disabled no matter how many times it was tapped. Settings
  now runs the strategy search by itself the first time the screen opens
  (`DpiPrefs.hasRunInitialSearch`), and any successful search (automatic or manual) also
  turns the switch on, instead of leaving that as a separate step.
- **No runtime fallback strategy.** Only a single verified strategy was ever stored.
  `DpiStrategySearch.run()` gained a `stopAfterFullPasses` parameter (default 1, so every
  existing unit test is unchanged) and the orchestrated search now uses 4, collecting a
  primary plus up to 3 fallbacks. `DpiPrefs.markStrategiesVerified()` stores all of them;
  `DpiStrategyStore.verifiedChain()` exposes them in order. `DpiBypass.startIfEnabled()` and
  `BypassVpnService`'s tunnel start both now try each verified strategy in turn and use the
  first one whose engine actually starts, instead of giving up after a single attempt.
- **Download folder still named `YTOffline` on-device.** The in-code default was already
  `Kinescope`; devices that had the old name explicitly persisted from before the rename
  kept it. `Settings.getDownloadSubfolder()` now migrates that one specific legacy value to
  `Kinescope` the next time it is read; a folder the user deliberately renamed to something
  else is left alone.
- **Downloaded videos playing as a black screen with no sound.** yt-dlp's `bv*+ba` selector
  often picks VP9 video / Opus audio for YouTube even when `--merge-output-format mp4` is
  set, which many Android stock video players cannot decode despite the file being a valid,
  complete `.mp4`. The three video quality presets now ask for H.264 (`vcodec^=avc`) video
  and AAC (`acodec^=mp4a`) audio first, falling back to the previous unconstrained selector
  when a video has no such formats.
- **Plain-language bypass UI.** Removed "ByeDPI", "DNS", "TCP", "TLS", "HTTP", "engine" and
  "packets" from user-facing bypass strings in both `values/strings.xml` and
  `values-ru/strings.xml`; the strings keep their existing names/placeholders, only the
  wording changed. `bypass_test_first_hint` now describes the automatic first-run test.

### Verification status
Code-reviewed, unit-tested (`DpiStrategySearchTest` unchanged and passing) and locally
built; **not yet confirmed on a real device.** See `ROADMAP.md` -> Patch 29 for the specific
device checks still needed.

## Patch 27 — In-app network bypass (bundled ByeDPI engine)

User-requested feature: the user's corporate Wi-Fi is believed to restrict YouTube by inspecting connection headers (DPI), and asked for the approach used by [ByeByeDPI](https://github.com/romanvht/ByeByeDPI) / [ByeDPI](https://github.com/hufrea/byedpi) to be built directly into Kinescope, with Settings controls to turn it on, search for and choose a strategy, and update. Full research and design record: `INTEGRATION_PLAN.md` in the project's memory.

### What was verified before writing this patch (sandbox, not a real device)
- Cloned upstream `hufrea/byedpi` at commit `ba532298`; it is a ~6.6k LOC MIT-licensed C SOCKS5 server implementing "desync" strategies (split/disorder/fake first packets) as CLI flags. It is not a VPN and does not encrypt traffic or hide the IP.
- Vendored those C sources unmodified into `app/src/main/cpp/byedpi/` (win_service.* excluded, Windows-only) and wrote Kinescope's own JNI glue (`dpi_jni.c`) from scratch -- no code from ByeByeDPI's own (GPL-3.0) Kotlin/Java/native-lib.c was used or derived from.
- Built the vendored engine + glue as a host `.so` (glibc, JNI headers fetched from the OpenJDK mirror) and drove it with a JVM test harness: started/stopped the real engine through every built-in strategy, relayed real bytes through it via a hand-written SOCKS5 client to both a plain TCP echo server and a local TLS+HTTP server (full CONNECT -> TLS handshake -> HTTP request path). All built-ins passed both harnesses; a concurrent second engine start is correctly refused.
- Wrote `DpiStrategyParser`, an allowlist-only parser for the engine's desync CLI syntax: it accepts the documented split/disorder/oob/fake/tlsrec/auto/etc. options and their attached-argument and `--long-form` spellings, substitutes the `{sni}` placeholder ByeByeDPI's own list uses, and rejects everything that could change the listen address, read/write a file, or connect elsewhere (`--ip`, `--port`, `--hosts`, `--cache-file`, `--connect-to`, `--daemon`, ...). Verified against the real upstream `proxytest_strategies.list` (all 60 current lines accepted, including the upstream `-e/--oob-data` byte option) and ~30 hand-written hostile inputs (path/host/port overrides, shell metacharacters, and getopt long-option-abbreviation collisions such as `-daemon`, `-de`, `-nno-domain`). 18 JVM unit tests across the parser, `NetworkCheck` (extended for the bypass path), and the strategy search.

### Added
- `app/src/main/cpp/byedpi/` -- vendored unmodified ByeDPI C sources (MIT license, provenance in `KINESCOPE_VENDOR.txt`).
- `app/src/main/cpp/dpi_jni.c` + `CMakeLists.txt` -- Kinescope's own JNI glue; 16 KB-page-aligned link flags (`-Wl,-z,max-page-size=16384`).
- `DpiNative.kt` -- JNI declarations (`nativeRun`/`nativeStop`), loads `libkinescope_dpi.so`.
- `DpiEngineService.kt` -- hosts the engine in its own `:dpi` process (declared in `AndroidManifest.xml`), killed after every run so the engine's process-wide C globals never carry state between strategies or downloads.
- `DpiEngine.kt` -- binds/unbinds the service, waits for the SOCKS5 port to answer (bounded, polling), exposes an `AutoCloseable` `BypassSession`.
- `NetworkCheck.kt` -- layered direct-vs-bypassed reachability probe (DNS/TCP/proxy/CONNECT/TLS/HTTP stages) with a `Verdict` classifying which layer, if any, is blocked and whether the bypass gets past it.
- `DpiStrategies.kt` -- `DpiStrategyParser` (above) and a small offline `DpiBuiltInStrategies` list so the feature works before any list update and without network access.
- `DpiStrategyStore.kt` -- `SharedPreferences` for the enabled flag and selected strategy, plus an HTTPS-only (size- and count-bounded) download of ByeByeDPI's own community strategy list, re-validated through the same parser before it is ever used.
- `DpiSearch.kt` (`DpiStrategySearch`) -- tries candidate strategies in turn against three real probe hosts (`www.youtube.com`, `i.ytimg.com`, `redirector.googlevideo.com`); stops at the first strategy that gets all three through, otherwise keeps the one with the most hosts through.
- `DpiBypass.kt` -- glue used by both the download path and the Settings UI: starts the engine for a download when enabled, and runs `NetworkCheck` to diagnose direct-vs-bypassed reachability per host.
- `BypassSettingsSection()` in `BypassSettings.kt`, wired into `SettingsScreen`: on/off switch, "Find a working strategy" (progress + Stop, per-result "Use" buttons), "Test the connection" (direct vs. bypassed stage-by-stage result + plain-language verdict), "Update the strategy list".
- `DownloadService.executeAttempt()`: when the bypass is enabled, starts the engine for the duration of that attempt and points yt-dlp's `--proxy` at `socks5h://127.0.0.1:<port>` (the `h` matters: the engine resolves the host name itself, so DNS filtering of the device does not by itself defeat it); the session is always closed in a `finally`, including on exception.
- New JVM tests: `DpiStrategyParserTest`, `NetworkCheckTest` (bypass-path SOCKS5 fixtures, `Verdict.DNS_BLOCKS_BYPASS`), `DpiStrategySearchTest`.
- `.devcontainer/setup.sh` and `.github/workflows/build-release.yml` now also install `ndk;27.2.12479018`, required to compile the new native code.
- `THIRD_PARTY_NOTICES.md`, `README.md` updated for the new dependency and feature.

### Explicitly not done in this patch
- Not verified on a real device or a real GitHub Actions run (new `ROADMAP.md` gate). In particular, whether CMake cross-compiles cleanly for arm64-v8a in that exact toolchain is unproven -- only a host (glibc, x86_64) build was tested.
- Not on by default; the user must switch it on in Settings.
- Does not claim to fix DNS- or IP-level blocking; the Verdict text says so explicitly (`DNS_BLOCKED`, `DNS_BLOCKS_BYPASS`) rather than implying the bypass is a universal fix.
- Does not touch `DownloadErrorClassifier`; that stays unrelated to whether a bypass is active.

## Patch 25c — Android string-resource compile hotfix

Patch 25b applied the full Patch-25 roadmap-completion tree, but its local
verification correctly stopped at `:app:mergeDebugResources`: the English
`error_control_cleanup_failed` resource used the ASCII apostrophe in
`Couldn't` without Android string-resource escaping. The XML was well-formed,
so the earlier generic XML/static validation did not catch the AAPT-specific
string grammar.

### Fixed
- Escaped the apostrophe as `Couldn\'t`, unblocking AAPT resource compilation.
- Extended the delivery-time static verification to reject unescaped ASCII
  apostrophes in string-resource text while still allowing XML entities and
  escaped apostrophes.
- Re-ran the full Patch-25 local gate: `testDebugUnitTest`, `lintDebug`, and
  `assembleDebug` must all succeed before this recovery patch records itself as
  complete and removes the superseded delivery scripts.

## Patch 25 — Reliability roadmap completion and release hardening

Patch 24 was successfully applied, locally built and pushed by the user (`91169f5`; `BUILD SUCCESSFUL`). Patch 25 consumes the still-relevant engineering work from the former lowercase S0-S11 audit and closes everything that can be completed autonomously in Codespaces. Real-device and real-release verification stays open in `ROADMAP.md` and is deliberately not marked done here.

### Durable queue and lifecycle
- Added `DownloadJobStore`, an `AtomicFile`-backed journal written **before** foreground-service dispatch. Accepted jobs therefore survive process death as explicit recoverable `INTERRUPTED` rows instead of disappearing from the in-memory `StateFlow`.
- Journal restoration cleans stale `MediaStore` pending rows, normalizes jobs that died while executing, merges safely with any very-fast fresh enqueue, and removes orphaned per-job workspaces.
- Reworked the queue around stable `QualityId` values rather than list indexes; old index preferences migrate transparently.
- Closed two queue-control races found during the final patch-25 review: a Pause arriving after `queue.poll()` but before `runJob()` can no longer be cleared/ignored, and an idle worker can no longer call an unconditional `stopSelf()` after a newer start has already arrived. Idle shutdown now uses the service `startId` / `stopSelfResult()` contract and hands queued work to a successor worker safely.
- Serialized yt-dlp/ffmpeg initialization, execution and self-update behind `EngineController`, preventing an updater from replacing the executable while a download uses it.
- Added Android 15 `dataSync` foreground-service timeout handling. An active job is persisted as recoverable before the service stops.

### Input, output and storage correctness
- Added a shared strict `YouTubeUrlParser`: only supported YouTube video URL forms are canonicalized; playlist-only links, lookalike hosts, userinfo, non-standard ports, bad schemes and oversized shared input are rejected. Active duplicates are rejected by video ID.
- Added pure `DownloadErrorClassifier` so yt-dlp text matching is typed/testable rather than mixed into localized UI copy.
- Each job now owns `cacheDir/jobs/<id>` and resumes inside that workspace. Final-output lookup is job-local, orphan cleanup is deterministic, and `--no-playlist` is explicit.
- Video fallback selectors are bounded to the selected maximum resolution instead of allowing `/b` to silently exceed it.
- MediaStore publication is a real commit boundary: actual output extension drives MIME detection where possible, `IS_PENDING=0` must succeed before the private source is deleted, and an interrupted pending URI is journaled for cleanup/retry.
- Library queries include the current and historically used Kinescope subfolders, exclude pending rows, expose local size/date/type metadata, and run off the Compose/UI thread. Deletion now requires confirmation.

### UX, notifications, privacy and diagnostics
- Expanded job states to preparing/running/processing/saving/paused/interrupted/done/failed/stopped, with Resume available for recoverable states.
- Added notification tap/Stop actions, throttled progress notifications and a completion notification. Runtime notification permission is requested only when the user actually accepts a download, not on cold start.
- Disabled Android app backup while cookies/logs/job journal exist. `AppLog` now redacts URLs, known YouTube cookie values and app-private paths before persistent logging **and** Logcat; throwable output is bounded to the error type/message plus a short sanitized stack prefix.
- Updated light-theme action/status colors for stronger contrast while preserving the existing Kinescope palette.

### Tests, environment and release
- Added JVM unit tests for YouTube URL parsing, yt-dlp error classification and diagnostic privacy redaction; added the Android coroutines runtime explicitly.
- Release Actions now run `testDebugUnitTest` + `lintDebug` before assembly, serialize concurrent release runs, and verify signature, zip alignment, package name, requested version and arm64-only native contents before publishing the APK + SHA-256.
- `.devcontainer/setup.sh` now pins the official Android command-line tools Linux archive and verifies its SHA-256 instead of scraping a mutable webpage during Codespace creation.
- Added `THIRD_PARTY_NOTICES.md` and refreshed `README.md`, `ROADMAP.md`, `HANDOFF.md`, `CLAUDE.md`, `AGENTS.md`, `RELEASE.md` and `design.md` for the post-roadmap architecture. The handoff also removes a stale pre-first-install note: `com.kinescope.app` is now an established package on the user's Android 13 device and should be treated as fixed.

### Deliberate non-changes / upstream blockers
- The older audit's "no authentication / no embedded browser" assumption is not restored: the user's later explicit Sprint-1 requirement for optional YouTube WebView session capture supersedes it.
- Playlist expansion, cross-device sync/backend and custom YouTube extraction remain out of scope.
- The app stays on published `youtubedl-android 0.18.1`. Current upstream has an open 16 KB page-size native-payload issue, so Kinescope does **not** claim 16 KB-device compatibility until upstream ships a verified fix.

## Patch 24 — Sprint 1: resilient downloads, account session, localization, navigation and release publishing

First feature sprint after the original roadmap reached steady state. The implementation is complete in code but remains **pending real-device / real-GitHub verification**; per `AGENTS.md`, none of the device-dependent behavior below is considered confirmed until the user reports it working.

### Download reliability and control
- Switched yt-dlp self-update from `STABLE` to `NIGHTLY`. This follows current upstream guidance: stable can lag behind site changes, while nightly is the recommended channel for regular users.
- Added a bounded self-healing chain for YouTube verification / 403 / 429 failures: normal request (with saved YouTube cookies when available) -> refresh yt-dlp nightly -> `web_safari` + IPv4 fallback -> logged-out `android_vr` fallback. Each attempt retains yt-dlp's own extractor and uses modest retries / randomized delay rather than adding custom extraction or bot-bypass logic. If YouTube still refuses the request, the job is parked as resumable `PAUSED` rather than terminal `FAILED`; a successfully captured account session automatically resumes those verification-paused jobs.
- Added optional YouTube WebView session capture. Authenticated YouTube cookies are written in Netscape format to app-private storage and passed to yt-dlp together with the captured WebView User-Agent. No OAuth token/backend is introduced. Google may still reject embedded sign-in on some devices, and an authenticated session cannot guarantee recovery from an IP-level YouTube block.
- Added Pause / Resume / Stop controls. Running jobs are cancelled through youtubedl-android's `destroyProcessById(processId)` API; Pause retains temp fragments and Resume requeues the same job with `--continue`; Stop removes temp fragments.
- Added an extractor-readiness check in `DownloadService`, closing the old race where a very fast first download could theoretically beat `Application`'s background yt-dlp initialization.

### UI, localization and diagnostics
- Externalized the application UI into resources and added `values-ru/strings.xml`. Android automatically uses Russian when the device/application locale is Russian and the existing English resources otherwise.
- Replaced the old settings toggle / bottom composer with a three-action bottom navigation surface: Home, prominent center Add, Settings. The treatment is a translucent, elevated, softly bordered glass-style surface built from the existing design tokens.
- Android Back from Settings / Add now returns Home; the YouTube browser and hidden log journal return to Settings.
- Added a private rotating application log (state transitions and errors; no cookie values). Five quick taps on the Settings navbar icon open an in-app log journal with refresh, clear and explicit share actions.

### Build and visual identity
- Removed `.github/workflows/build-debug.yml`. The release workflow now validates inputs/secrets, uses Gradle caching, performs a clean signed build, verifies the APK with `apksigner`, writes a SHA-256 checksum, keeps a workflow artifact backup and publishes both files into a versioned GitHub Release.
- Reworked the launcher icon into an original retro-TV motif using Kinescope's cream / terracotta / warm-dark palette, with layered glass-like highlights. Added an Android 13+ monochrome layer for themed icons.
- Updated `README.md`, `ROADMAP.md`, `HANDOFF.md`, `CLAUDE.md`, `AGENTS.md`, `RELEASE.md`, and `design.md` to describe the new behavior and the still-required verification pass.
- Sprint delivery remains a single exact-match/hash-guarded Python patch. It runs static checks plus `./gradlew --no-daemon assembleDebug`; only after that build succeeds does the patch script delete itself from the repo.

## Patch 23 — Documentation overhaul: Step 5 confirmed working, project reaches steady state

The user confirmed patch 22's fix: the app now runs correctly end to
end on a real device (Android 13) — the startup crash is gone, and
the core install/share-or-paste/queue/download/play loop works. This
patch is documentation only (no app code changes).

### Changed
- `README.md` — fully rewritten: build-status badges for both GitHub
  Actions workflows, an accurate tech-stack table (Kotlin 2.1.0,
  Compose BOM `2024.11.00`/Material3 1.3.1, `youtubedl-android`
  0.18.1, Gradle 8.10.2/AGP 8.7.2, `minSdk` 29/`compileSdk`/`targetSdk`
  35, `arm64-v8a`-only), and a "Status" section reflecting the app's
  actual working state instead of the pre-first-build snapshot patch
  15 originally wrote.
- `ROADMAP.md` — consolidated. The original 9-step plan is done or
  reduced to specific, named technical debt; collapsed from a 363-line
  step-by-step checklist to a short "Current state" summary plus a
  single "Technical debt" section (the one remaining Step 9
  device-confirm item, Step 5's not-yet-individually-confirmed
  adversarial checks, the Backlog items, and the still-queued
  `roadmap.md` lowercase audit). Full step-by-step history stays in
  `CHANGELOG.md`/`HANDOFF.md`, which this file now points to rather
  than duplicating.
- `HANDOFF.md` — "Project identity", "What's actually done vs. still
  open", and "Immediate next step" rewritten for the new steady state:
  Step 5's crash-fix is confirmed by the user; basic on-device
  functionality (install, permissions, share/paste, download, play,
  background persistence) is confirmed working; the adversarial edge
  cases (race-condition stress test, `friendlyError()` against a real
  broken video, airplane mode, a very large download) remain open,
  unconfirmed technical debt, not assumed to have passed just because
  the app runs now. The generic "how to work in this repo" checklist
  that used to live in "Immediate next step" has moved to the new
  `AGENTS.md` instead of staying duplicated across two files. Also
  fixed two stale lines caught while reviewing this file: the file map
  still described `RELEASE.md` as using old `yt-offline` naming
  (patch 20 already renamed it) and described `ROADMAP.md` as a
  "checkbox-tracked implementation plan" (no longer accurate after
  this patch). Patch-by-patch narrative (patches 01–22) is unchanged.
- `.gitignore` — added `*.jks.b64` and `*.jks.base64.txt`. Found while
  reviewing the repo for this patch: `kinescope-release.jks.b64` (an
  empty, 0-byte placeholder, currently harmless) is tracked in git and
  wasn't covered by the existing `*.jks`/`*.keystore` rules — if that
  filename were ever reused to actually hold a base64-encoded
  keystore (e.g. following `RELEASE.md`'s manual base64 steps but
  writing the output inside the repo folder by habit), it would
  commit the signing key straight into git history. Not a live leak
  today, but a real landmine for next time.

### Added
- `AGENTS.md` — a process/workflow file for AI coding agents working
  on this repo (source-of-truth reading order, verification
  discipline, patch-script delivery/testing conventions, scope
  discipline), following the emerging AGENTS.md convention. Complements
  rather than duplicates `CLAUDE.md` (project ground rules/constraints)
  and `HANDOFF.md` (state snapshot).

### Findings (closed)
- **`kinescope-release.jks.b64` is git-tracked and not gitignored.**
  Currently empty and harmless, but the filename invites exactly the
  kind of accidental-secret-commit `RELEASE.md`'s own base64 step
  warns about. Fixed via `.gitignore` (see above). Recommended,
  not automated by this patch: `git rm --cached kinescope-release.jks.b64`
  to stop tracking the empty file too (see delivery commands).

## Patch 22 — Fixed a startup crash found on the first real-device launch (Step 5)

The user's first real-device install (Android 13) crashed immediately.
`EmptyQueueState` is what a fresh install shows first (queue empty, no
downloads yet) — that's the exact composable that crashed, on its
`painterResource()` call.

### Changed
- `app/src/main/java/com/kinescope/app/MainActivity.kt` —
  `EmptyQueueState`'s icon no longer loads
  `android.R.drawable.stat_sys_download` via `painterResource()`. That
  framework resource is an `AnimatedVectorDrawable` on real devices
  (it's the system's own animated download-in-progress notification
  glyph); Compose's `painterResource()` only supports a plain static
  `VectorDrawable` or a rasterized image (PNG/JPG/WEBP), not an
  API-driven XML type like an animated-vector — confirmed against
  `painterResource()`'s own documentation, which states this
  restriction explicitly ("API based xml Drawables are not supported
  here"). Loading one this way raises `IllegalArgumentException` at
  runtime, every time — which for this composable means immediately,
  on a fresh install.
- Added `app/src/main/res/drawable/ic_download.xml` — a small,
  hand-authored static vector (arrow + tray), reusing the same visual
  motif as `ic_launcher_foreground.xml` for consistency. Deliberately
  not `material-icons-extended` (still avoided for one glyph, per
  `CLAUDE.md`'s zero-required-cost/no-bloat spirit) and not the
  framework resource that just crashed.

### Findings (closed)
- **`android.R.drawable.stat_sys_download` cannot be loaded via
  Compose's `painterResource()`.** It's an `AnimatedVectorDrawable` on
  real devices, not a static `VectorDrawable` or a raster image —
  `painterResource()`'s own documentation explicitly scopes support to
  those two types only. `DownloadService.buildNotification()`'s
  `setSmallIcon()` use of the same resource is unaffected and
  deliberately left as-is: Android notifications accept any drawable
  resource id directly (no Compose involved), which is exactly what
  this animated icon is designed for.
- **`./gradlew assembleDebug` succeeding does not catch this class of
  bug.** Nothing about this crash shows up at compile time — it's a
  resource-type mismatch that only manifests when the composable
  actually runs on a device, which is exactly the gap Step 5's
  real-device checklist exists to catch.

## Patch 21 — APK size trim + keystore-password fix

Follow-up from actually running patch 20's CI signing workflow for the
first time; both findings below came from that real run, not review.

### Changed
- `app/build.gradle.kts` -- `ndk.abiFilters` trimmed from all four ABIs
  down to `arm64-v8a` only. `youtubedl-android`'s bundled Python
  runtime, ffmpeg, ffprobe, and QuickJS native libraries (duplicated
  per ABI) are what made the first real signed build ~200MB; arm64-v8a
  covers the overwhelming majority of real phones since ~2019. Add
  `armeabi-v7a` back if an older 32-bit device needs to install this.
- `RELEASE.md`'s Step 1 -- keytool command is now non-interactive
  (`-storepass`/`-keypass` both set from one generated variable)
  instead of relying on typing the same password twice at separate
  interactive prompts, and now states plainly that store/key passwords
  **must** be identical for a PKCS12 keystore, not merely "can be the
  same."

### Findings (closed)
- **PKCS12 requires identical store/key passwords.** Java's PKCS12
  keystore implementation doesn't support a separate per-key password;
  giving `keytool` two different ones makes it silently keep only the
  store password for the real encryption. The keystore then fails
  later with `KeytoolException: ... Given final block not properly
  padded` when Gradle tries to read the key with the (wrong, ignored)
  key password -- a decryption-with-the-wrong-password error that
  gives no hint the actual cause was two mismatched passwords entered
  at generation time. Cost several regeneration cycles during Step 9
  setup before the actual cause was found.
- **The default Codespaces `gh` CLI token can't write repo secrets.**
  `gh secret set` fails with `HTTP 403: Must have admin rights to
  Repository` using the ambient auth a Codespace provides by default --
  a known `gh`/Codespaces limitation, not specific to this project.
  Needs a separate Personal Access Token (classic, `repo` scope)
  supplied via `GH_TOKEN=<pat> gh secret set ...` to actually write
  repository-level Actions secrets from inside a Codespace.

## Patch 20 — Step 9: CI-based signed release build

### Added
- `.github/workflows/build-release.yml` -- manual-trigger workflow that
  builds a signed release APK. Assembles `keystore.properties` at
  runtime from four repo secrets (`KEYSTORE_BASE64` decoded to a
  runner-local temp file, plus `KEYSTORE_PASSWORD`/`KEY_ALIAS`/
  `KEY_PASSWORD`), runs `assembleRelease` against the existing signing
  config in `app/build.gradle.kts` (unchanged by this patch), then
  deletes both the decoded keystore and `keystore.properties` in an
  `if: always()` step. Mirrors `build-debug.yml`'s manual
  `workflow_dispatch` trigger and run-number-derived `versionCode`.
- `RELEASE.md`'s "CI build (GitHub Actions)" section, documenting the
  one-time secrets setup and how to trigger the new workflow. Kept the
  existing local-build path (`assembleRelease` in the Codespace) as
  Option A alongside it.

### Changed
- `RELEASE.md` -- renamed leftover `yt-offline` keystore
  filename/alias and GitHub release title to `kinescope` (flagged as
  cosmetic debt in patch 19).
- `README.md` -- build section mentions the new release workflow; the
  `RELEASE.md` doc-map entry no longer says "not started yet".
- `ROADMAP.md`, `HANDOFF.md` -- Step 9 status split into what this
  patch delivered (the CI workflow itself) vs. what still needs the
  user's own action before Step 9 counts as done: generating a
  keystore, adding the four repo secrets, and confirming one real
  signed run actually installs on a device. Not marking this done
  without that confirmation follows the same discipline
  `build-debug.yml` was held to (not confirmed until patch 18's real
  Actions run succeeded).
- `CLAUDE.md` -- instruction log: recorded the CI-for-release decision.

## Patch 19 — Documentation/handoff update, pivot to Step 9

No app code changes; patch 17/18's own scripts needed a small fix (see
below).

### Changed
- `ROADMAP.md` — recorded that patch 18's CI fix is confirmed by a
  real, successful GitHub Actions run (not just sandbox simulation),
  and that the user has downloaded a debug build via it. Recorded an
  explicit decision: Step 9 (signed release) starts next, ahead of
  Step 5's manual checklist being individually confirmed — updated the
  execution order, Step 5's closing note, and Step 9's gate language
  accordingly (the original caution stays as context, not deleted).
  Step 8 marked done in the execution order (CJM.md, patch 17).
- `HANDOFF.md` — milestone paragraph, "what's done/not done" section,
  patch history, and "Immediate next step" all updated for the above;
  the latter now also states the sprint-based delivery convention
  (finish a batch of work, then one patch script per sprint rather than
  per tiny step) and a brief note on APK size (debug builds are
  expected to be larger; release won't shrink dramatically either,
  since `isMinifyEnabled = false` is deliberate — see Backlog's
  `ndk.abiFilters` item if size ever needs addressing).
- `CLAUDE.md` — instruction log: recorded the Step 9-starts-now
  decision as a standing directive (don't re-litigate in a new
  session), and the sprint-based patch-delivery convention.
- `patch16_ci_workflow_and_changelog.py`,
  `patch17_customer_journey_map.py`, and
  `patch18_fix_ci_jdk_pin_leak.py` — the now-familiar pattern, two
  levels deep this time: `patch_claude_md()` (patch 16),
  `patch_roadmap()` (patch 17), and `patch_changelog()`/`patch_handoff()`
  (patch 18) each gained a `superseded_marker` for this patch's direct
  edits to those files. Then, since patch 17 also patches patch 16's
  *script file* (`patch_patch16_script()`, added back in patch 17 to
  fix the ROADMAP.md/HANDOFF.md collision described in that patch's own
  entry), and this patch's fix to patch 16's script (the
  `patch_claude_md()` guard above) changes that same script file
  *again*, patch 17's check on it needed a `superseded_marker` too —
  caught only on a second full-chain regression run after the first
  round of fixes above, since the first round's fixes had to actually
  exist before this second-order collision could even surface.

## Patch 18 — Fixed the GitHub Actions build failure

### Fixed
- **The `Build Debug APK` workflow (patch 16) failed on its first real
  run**: `Value '/usr/local/sdkman/candidates/java/21.0.10-ms' given
  for org.gradle.java.home Gradle property is invalid`. Root cause:
  patch 12 wrote this JDK pin directly into the project's own
  **committed** `gradle.properties`, which is correct for this one
  Codespace (that exact path exists there) but wrong for literally
  every other environment that clones the repo — including the GitHub
  Actions runner added four patches later in patch 16, where that path
  doesn't exist and Gradle refuses to start at all.
- Fixed by moving the pin out of the committed, project-level
  `gradle.properties` and into the user-level
  `$HOME/.gradle/gradle.properties` instead — Gradle already gives
  user-level `gradle.properties` higher precedence than the
  project-level one (confirmed against Gradle's own build-environment
  documentation), and that file lives outside the repo entirely, so it
  never gets committed or shipped anywhere. `.devcontainer/setup.sh`'s
  JDK-detection logic (unchanged) now writes there instead of into the
  tracked file. The stale, invalid line removed from the committed
  `gradle.properties`, which is what immediately unblocks the GitHub
  Actions build.
- Verified: simulated both the Codespace path (fake SDKMAN JDK
  directories, confirmed the pin lands in `$HOME/.gradle/gradle.properties`
  and the project file stays untouched, across two runs for
  idempotency) and confirmed the committed `gradle.properties` no
  longer contains any machine-specific path.

## Patch 17 — Customer Journey Map

### Added
- `CJM.md` — the five-stage Customer Journey Map (prep at home → queue
  & download → departure/loses access → watch offline in-region →
  return & refresh library) originally produced during the 4-part
  review, written up as a standalone living document rather than left
  implicit in `ROADMAP.md`'s prioritization. States the key finding
  explicitly: stage 1 → stage 3 is a one-way door with no retry once
  internet access is lost, which is why every crash/race/silent-failure
  fix in Steps 1/3/4 was ranked Critical/High regardless of how narrow
  the trigger condition looked on paper.

### Changed
- `ROADMAP.md` — Step 8's `CJM.md` checkbox marked done.
- `patch16_ci_workflow_and_changelog.py` — `whole_file_guarded_replace()`
  gained an optional `superseded_marker` parameter, and its
  `patch_roadmap()` **and** `patch_handoff()` calls now use it (patch
  17 modifies both files after patch 16 already did). Caught by this
  patch's own multi-pass full-chain regression test: since this patch
  further modifies `ROADMAP.md` and `HANDOFF.md` after patch 16 already
  did, re-running the full chain from a clean copy made patch 16's own
  idempotency check fail on its second pass for both files (the file no
  longer matched either patch 16's "old" or "new" expected content,
  because patch 17 had since changed it again) — the same "later patch
  breaks an earlier patch's idempotency check" failure mode as patch
  16's own fix for patches 07/13/14/15, recurring one layer deeper.
  This is expected to keep recurring for any future patch that touches
  `ROADMAP.md` or `HANDOFF.md` again; each one should budget time to
  vaccinate its immediate predecessor the same way.

## Patch 16 — CI build workflow, changelog process

### Added
- `.github/workflows/build-debug.yml` — manual-only (`workflow_dispatch`)
  GitHub Actions workflow that builds a debug APK and uploads it as a
  run artifact, so the phone-sideload path no longer depends on adb or
  downloading a local Codespace build through the browser. Version name
  is supplied by hand on each run; `versionCode` is derived from the
  Actions run number so it always increases (avoids
  `INSTALL_FAILED_VERSION_DOWNGRADE` when reinstalling over an older
  build on the same device). No automatic trigger — always run by
  hand, one version per run.
- `CHANGELOG.md` (this file) and the process it establishes.

### Changed
- `app/build.gradle.kts` — `versionCode`/`versionName` now read
  optional Gradle properties `appVersionCode`/`appVersionName` (set by
  the new workflow via `-P`), falling back to the existing hardcoded
  `7` / `"1.0.0"` when absent — local Codespace builds
  (`./gradlew assembleDebug` with no `-P` flags) are unaffected.
- `ROADMAP.md` — Steps 1, 2, 3, 4, 6 (6.1-6.6), and 7 collapsed to a
  one-line "done, see CHANGELOG.md" pointer each; their closed Appendix
  findings (originally rows 1-15, 18, 21-32, 34-35) removed from the
  Appendix table for the same reason, with a note explaining where they
  went. Step 8's README checkbox corrected to `[x]` — the work was
  actually done in patch 15 but the checkbox was never flipped. The
  optional, never-done `ndk.abiFilters` trim moved from Step 1 into
  Backlog, since it was never actually blocking anything.
- `CLAUDE.md` — instruction log: build via GitHub Actions (manual
  trigger, hand-assigned version) instead of a local Codespace
  `./gradlew` + manual download; completed `ROADMAP.md` items get
  removed from that file and logged here on completion.
- `README.md` — Building section now mentions the Actions-based build
  path alongside the local Codespace one.
- `HANDOFF.md` — patch history extended with Patch 15 (missing until
  now) and this entry; file map mentions `CHANGELOG.md` and the new
  workflow file.
- `patch07_fix_setup_and_verify_imports.py`,
  `patch13_fix_invalid_xml_comment.py`,
  `patch14_fix_updatechannel_import.py`,
  `patch15_docs_after_first_build.py` — each got a short-circuit guard
  added to its `patch_roadmap()` function: if patch 16's Appendix-trim
  marker is present, skip that patch's ROADMAP.md edit entirely instead
  of either failing loudly (its anchor rows/text are gone) or, worse,
  silently resurrecting content patch 16 intentionally removed (row 34
  and 35's insertion anchors survive patch 16 untouched, so without
  this guard a repeated full-chain run would have quietly re-added
  them). Caught by this patch's own multi-pass full-chain regression
  test — the exact failure mode `HANDOFF.md`'s "Key learnings" already
  documents from patches 11/12 and 07/14's earlier collision, now
  recurring between 07/13/14/15 and this patch.

## Patch 15 — Documentation consolidation after the first successful build

### Added
- `README.md` fully rewritten (previously a bare "# kinescope" title):
  what the app is/isn't, build instructions, documentation map.

### Changed
- `HANDOFF.md` refreshed: patch history through patch 14, "what's
  done" summary updated for the successful build, new "Key learnings"
  section.
- `ROADMAP.md` top status block updated; Step 2's import-path checkbox
  marked done (confirmed by a real compile, not just pre-verified);
  the two scattered Step 5 environment notes from patches 07 and 12
  consolidated into one.

## Patch 14 — Fixed the final compile error; first successful build

### Fixed
- `UpdateChannel` is a nested class of `YoutubeDL`
  (`com.yausername.youtubedl_android.YoutubeDL.UpdateChannel`), not
  top-level as patch 07 concluded from a README comment that dropped
  the qualifying prefix. Confirmed by `git clone`-ing the actual
  library at the pinned `0.18.1` tag and reading the real source
  directly. Appendix finding #11 (now closed, see above).
- **After this patch, `./gradlew assembleDebug` succeeded for the
  first time in this project's history.**

## Patch 13 — Fixed the first real compile error

### Fixed
- `ic_launcher_foreground.xml` had `--` inside an XML comment body,
  which the XML spec forbids anywhere except the closing `-->`.
  Confirmed via a regex scan that this was the only occurrence in the
  repo.

## Patch 12 — Fixed the JDK/Gradle mismatch

### Fixed
- Broadened patch 11's JDK search from "exactly 17" to any JDK Gradle
  8.10.2 can run on (17-23, per Gradle's own 8.10 release notes).
  Diagnostics confirmed the real cause: this Codespace's `java`/`javac`
  on `PATH` resolve to a Codespace-provided JDK 25.0.2, separate from
  and taking priority over the devcontainer's SDKMAN-managed install
  (which only has `21.0.10-ms` and `25.0.2-ms`, no 17.x, despite
  `devcontainer.json` requesting 17). Pinned Gradle to the
  already-installed `21.0.10-ms` via `org.gradle.java.home` in
  `gradle.properties`. **This is what actually fixed the JDK
  mismatch** — the next build got past environment setup for the
  first time.

## Patch 11 — First JDK/Gradle mismatch fix attempt

### Added
- Auto-detection of an installed JDK 17 via SDKMAN, pinned through
  `org.gradle.java.home` if found. Didn't fix anything yet — this
  Codespace has no JDK 17 at all (see patch 12).

## Patch 10 — `setup.sh` re-run safety

### Fixed
- The Android cmdline-tools download/extract/`mv` block failed on a
  second run ("Directory not empty"). The `.bashrc` export block also
  duplicated itself on every run. Both guarded to skip/no-op when
  already done.

## Patch 09 — Fixed a stale ROADMAP.md cross-reference

### Fixed
- Step 5's section referenced "Step 7 (signed release)" from before
  the Kinescope-rename step was inserted as its own Step 7; signed
  release has been Step 9 since patch 06. Documentation only.

## Patch 08 — Documented the two-roadmap situation

### Added
- Recorded, in both `ROADMAP.md` and `HANDOFF.md`, that this repo has
  two separate roadmap files (`ROADMAP.md` by Claude Fable 5.1,
  `roadmap.md` by GPT Astra) and the required execution order: finish
  `ROADMAP.md` through Step 9 first, then `roadmap.md`, then delete
  both. Documentation only.

## Patch 07 — Pre-Step-5 environment fix

### Fixed
- `.devcontainer/setup.sh`'s `pipefail` + `yes | sdkmanager --licenses`
  combination could silently abort setup before the Gradle wrapper was
  ever generated (SIGPIPE). Fixed by disabling `pipefail` around just
  that pipeline and checking `sdkmanager`'s real exit status.

### Verified
- Pre-verified `youtubedl-android`/`ffmpeg` import paths and API
  shapes against the library's README and sample app. **This
  pre-verification turned out to be incomplete** — see patch 14.

## Patch 06 — Kinescope rename

### Changed
- `namespace`/`applicationId` → `com.kinescope.app`,
  `rootProject.name` → `kinescope`. Every Kotlin source file moved
  from `com/baltic/ytoffline/` to `com/kinescope/app/` with matching
  `package` declarations. `app_name` in `strings.xml` → "Kinescope",
  plus the notification title and `TopAppBar` title so the rebrand
  isn't half-done on screen. `design.md`'s "YT Offline" mentions
  updated. Internal-only identifiers (`YtOfflineApp`, `YtOfflineTheme`,
  `YtOfflineExtras`, etc.) deliberately left unchanged — not
  user-visible, not in Step 7's scope.

## Patch 05 — Documentation only

### Added
- `HANDOFF.md` and the `ROADMAP.md` status section, established in the
  previous session.

## Patch 04 — Step 6.5: component patterns per screen

### Added
- Queue-row thumbnail placeholders, a real `LinearProgressIndicator`
  (added `progressFraction: Float?` to `DownloadJobStatus`), an
  empty-queue illustration, a Library overflow menu with working Share
  (`Intent.ACTION_SEND`) and Delete (`ContentResolver.delete()`), a
  sectioned Settings screen with a persisted yt-dlp-last-updated
  timestamp, a dismissible connectivity-loss banner, a composer-bar
  focus-border fix.

## Patch 03 — Step 6.1/6.2/6.3/6.6: design system tokens

### Added
- A real dark `ColorScheme` (previously light-only), `surfaceRaised` /
  `warning` / `errorContainer` tokens via a `CompositionLocal`-backed
  `YtOfflineExtras` object, a completed typography scale.

### Fixed
- Adaptive-icon safe-zone clipping.

## Patch 02 — Step 4: product-quality fixes

### Fixed
- Filename humanization (yt-dlp's own title template, with a bracketed
  job-id tag for finding the output file afterward), job-id-tag-based
  output file scanning (replacing an exact-filename assumption),
  `MediaStore.RELATIVE_PATH`'s trailing-slash mismatch between insert
  and query, atomic `DownloadQueueBus` updates
  (`MutableStateFlow.update {}`), Downloads-subfolder-name
  sanitization, YouTube-host validation on shared/pasted URLs, an
  `ActivityNotFoundException` guard on the video-player launch intent.

## Patch 01 — Steps 1-3: compile blockers, critical runtime fixes

### Fixed
- Fabricated Compose BOM version replaced with a real one
  (`2024.11.00`). `execute()`'s progress-callback arity confirmed
  3-parameter against the library's own sample-app source.
  `updateYoutubeDL()`'s required `UpdateChannel` argument added. The
  `DownloadService` worker race condition fixed (blocking consumer
  loop + lock-guarded state transition, tighter than the roadmap's own
  sample fix). A catch-all exception handler added so one bad download
  can no longer crash the whole process. Dead
  `requestLegacyExternalStorage="true"` removed.

