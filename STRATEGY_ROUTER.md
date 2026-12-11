# Strategy router (patches 53-60)

How Kinescope decides which bypass strategy to use, on which kind of connection, and when to change it. This is the one
place that describes the mechanism end to end; `HANDOFF.md` has the short version and the file map, `CHANGELOG.md` the
history. The code that decides is pure and unit-tested (`NetClass.kt`, `StrategyRating.kt`, `StrategyRouter.kt` (which also holds
`StrategyRank`, `RandomCheckPolicy` and `ClassCheckPolicy`), `ChainPlanner.kt`, `StrategyMemory.kt`, `DpiSearch.kt` (`SearchGoal`));
the code that stores and acts is `DpiStrategyStore.kt` (`DpiPrefs`), `DpiBypass.kt`, `DpiSearchService.kt` (`RandomCheck`), `RouteLadder.kt`
and `BypassVpnService.kt`.

Status: per-class records and the rating (patch 53), the reachability verdict (patch 54) and the goal-bound, per-class and random checks
(patch 55) are implemented, **none confirmed on a device**. The checklist is in `ROADMAP.md`.

## 1. Why it exists

A strategy is a ByeDPI command line that gets traffic past a network's filter. What works depends on the equipment between
the phone and the internet, so a strategy that is excellent on a Wi-Fi network can be useless on a mobile operator's
network (this was reported on the device). Before patch 53 the app kept ONE chain, ONE learned record and ONE set of test
results for every network, so what it learned on Wi-Fi was applied on mobile data and vice versa.

The router keeps a separate record per **connection class** and chooses, orders and replaces strategies from that record.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Connection class (`NetClass`) | `WIFI` or `MOBILE`. Everything below is kept once per class. |
| Test | The result of a strategy search on a class (`StoredResult.score` 0-100: hosts reached, a real transfer, simultaneous connections, handshake speed). Stored in `DpiResultsStore`. |
| Real use | What happened when the app really used a strategy: a finished download or a window of real traffic through the YouTube tunnel (`REAL_OK`), a failure that another route then survived (`REAL_BAD`). Stored in `StrategyMemory` (`DpiPrefs.learned`). |
| Rating | One number 0-100 per strategy and class, made of the test and real use (section 4). It is what the stars and the order are made from. |
| Chain | The strategies a class uses, in the order they are tried: six at most (`ChainPlanner.MAX_CHAIN`). Stored per class. |
| Pin | A strategy the user chose; it leads its class's chain. Per class. |
| Seeded chain | A chain borrowed from the other class because this one has never been tested. Marked, and its time stays 0. |
| Quarantine | Ten minutes at the back of the chain after a real failure. Per class. |
| Goal (`SearchGoal`) | When a check has found enough: `GOOD` (patch 62) = 3 working strategies that each score 80 or more; `QUICK` = 2 working; none = scan everything (Settings). `STANDARD` (patch 55: 5 working, 3 perfect) is retired. |
| Working / perfect | Working (`StrategyResult.works`): every required host answered and a real transfer completed. Perfect (`perfect`, "100%"): every probed host, the transfer and every simultaneous connection completed. |
| Ranking (`StrategyRank`) | ALL the strategies of a class in order: good evidence first, never tested next, did badly last with the newest failure at the very bottom. Derived, not stored. |
| Frozen | Among the last 15 of the ranking, the ones that did badly and were tested less than 75 days ago: left alone until the 75 days pass. |
| Class check (`ClassCheckPolicy`) | The check of one class for one app version (after an install or an update). |
| Random check (`RandomCheckPolicy`, `RandomCheck`) | Two random strategies of the class, tested the first time the bypass is switched on in each twelve hours. |
| Reach verdict (`DpiBypass.reach`) | Whether the engine can reach the hosts at all on this connection (section 7). |

## 3. Connection classes

`NetworkState.connectionClass` reads the transports and the "metered" flag of the active network (`NetClass.classify`):

| Reported | Class |
|---|---|
| Ethernet | `WIFI` |
| Wi-Fi, not metered | `WIFI` |
| Wi-Fi, metered by Android (a phone's hotspot) | `MOBILE` (its traffic leaves through a mobile operator) |
| Cellular | `MOBILE` |
| Nothing usable (no network, a VPN with no transport underneath) | none: records are not touched, the tunnel waits, the screens show Wi-Fi |

`NetClassWatcher` keeps the class of the default network as a flow (a default-network callback, started in the main
process by `YtOfflineApp` and in the tunnel's process by `BypassVpnService`). Searches, downloads and the tunnel ask
`NetworkState.currentClass` / `NetClassWatcher.current` when they start.

Deliberate limits: networks of the same class are not told apart (a home and an office Wi-Fi share one record; the SSID needs
the location permission) and neither are mobile operators (that needs the phone-state permission). A third-party VPN is
classified by the transports it reports.

**Legacy data.** The Wi-Fi class uses the preference keys that existed before patch 53 (`NetClass.suffix` is empty), so
everything an older build recorded is the Wi-Fi record. The mobile class has the same keys with `_mobile` added, and the
results store has a second key. Nothing is migrated; the mobile record starts empty.

## 4. The rating

```
testPart  = 50 + (testScore - 50) * 0.5^(ageOfTest / 14 days)       50 when the strategy was never tested; a failed test is 0
evidence  = okWeight + badWeight                                      real use, each fading with a 7-day half-life
realShare = evidence / (evidence + 3)
realPart  = 100 * (ok + 1) / (ok + 2*bad + 2)                         50 when nothing is known; a failure counts double
rating    = round((1 - realShare) * testPart + realShare * realPart)
```

A strategy that was never tested and never used has **no** rating (it is not offered); one that is only known from real use
starts near 50. The line at 50 (`StrategyRating.ELIGIBLE`) is "better than unknown": strategies rated at least 50 may be
offered on Home and put in a chain by a search.

Worked examples (all computed by the code, see `StrategyRatingTest`):

| Situation | Rating |
|---|---|
| Tested 90 just now, never used | 90 |
| The same test, 14 days old / 28 days old | 70 / 60 |
| Tested 90 just now, then 1 / 2 / 3 / 4 / 5 real failures | 74 / 61 / 51 / 44 / 39 |
| Failed its test just now / 14 days ago | 0 / 25 |
| Never tested, 1 / 3 / 9 real successes | 54 / 65 / 81 |
| Never tested, 1 real failure | 44 |
| Tested 40, then 9 real successes | 78 |
| Tested 100, then 3 real successes | 90 (real use now weighs as much as the test) |

So a strategy that tested well but keeps failing for real sinks below the line after four failures within about a week, and
one that tested badly or never but keeps carrying traffic climbs. Old evidence of either kind fades by itself.

Settings shows the number ("Rating 74") in front of the last test. Patch 58's five-entry Home manual menu shows the same rating beside the flower name; the old stars are not restored.

## 4a. The rating after patch 91 (replaces the blend described above)

One discounted Beta posterior per class and strategy (`StrategyPosterior`). Prior: preset lines `Beta(0.62*3, 0.38*3)`, others the pooled mean of their family (`StrategyCluster`, the leading method plus the `sni`/`auto`/`quic` flags) shrunk to 0.5 with weight 1. Evidence: a test adds `2s` / `2(1-s)`, real use its weights (a failure counts once), everything fades towards the prior with one half-life of 8 days, the total is capped at 20. Two failures in a row of a strategy with mean above 0.8 cut its positive evidence to a quarter; one success per 30 minutes is counted. The rating is 100 times the lower quantile (mean minus 0.5 sd), so `ELIGIBLE = 50` and the rest keep their meaning; a strategy with no evidence has no rating. A failed strategy stays out of the front for 10 min, 30 min, 2 h, 6 h (consecutive failures; one level forgiven per quiet 24 h). `StrategyPriority.BONUS` is 0: the preset acts as the prior. Sections 4 and 5 describe the older blend; the constants of section 10 that mention it are superseded.

## 5. What changes a chain (`StrategyRouter`)

The stored chain of a class is a cache of the router's decisions; it is rewritten by exactly five events:

1. **A search finished on the class** (`afterSearch`). The pool is what passed the search plus every strategy of the class
   rated at least 50, minus those that were tested in this search and failed. It is ordered by rating (the test just stored
   is already part of it), the search's own ranking breaking ties; a pin leads; the strategy that carried a download in the
   last two weeks is kept near the front by a quiet background re-check; a search that was stopped early keeps the old chain
   behind what it found. Six strategies at most.
2. **A strategy carried real traffic** (`afterSuccess`, from `DpiPrefs.promoteVerified`: a download finished through it, or
   `TunnelFlow` saw a healthy window through the tunnel). `REAL_OK` is recorded, the strategy leads, the others follow by
   rating. "It works right now" outranks long-term statistics, and the success also raises its rating.
3. **A strategy failed in real use while another route finished the job** (`afterFailure`, from `DpiPrefs.quarantine`).
   `REAL_BAD` is recorded (the rating drops), the strategy is quarantined for ten minutes (last in the chain), and the stored
   chain is re-ordered at once: it moves down to where its lowered rating puts it, and never up. When the ten minutes pass it
   is not back in front unless its rating still puts it there.
4. **A class has no chain** (`seed`). The first time a class is used with no chain of its own (typically the first time on
   mobile data), it starts from the other class's chain (`DpiStrategyStore.ensureSeeded`): the chain is copied, marked
   seeded, and its time is 0. Those strategies are an untested guess; the next two mechanisms correct it. A search on the
   class replaces it. Nothing is seeded when the other class has no chain either (a fresh install: the mandatory first-run
   check runs).

5. **A random check finished** (patch 55, `RandomCheck`). A strategy that passed joins the chain by its rating (`applySearchResults`, partial);
   one that did not is taken out (`DpiPrefs.removeFromChain`; a pin stays) and its failed test, the newest on record, puts it at the very bottom of
   the ranking. A chain left empty is cleared and the class borrows the other one's again until it is checked.

What the chain is used as (`DpiStrategyStore.chain`): the pin first, then the stored order, with the quarantined
strategies last (`ChainPlanner.order`). Patch 58 adds one runtime guard: the restart caused by a strategy's own failure
excludes that strategy even if every route is quarantined, so it cannot pass a light startup check and become active again at once.

## 6. Where it is applied

**Initial choice by connection type.** Every consumer asks for the chain of the class it runs on, at the moment it starts:
the tunnel when it connects, a download at the start of each attempt (so a download retried after a change of network uses
the new class), the Home dashboard and Settings for what they show. A different class means a different chain, pin and
ratings.

**The YouTube tunnel** (`BypassVpnService`, process `:dpi_vpn`):
- Start: the chain of the current class is tried in order; each strategy is health-checked through the engine and the first
  healthy one is used (patch 54: a check that fails at CONNECT with "unreachable" asks `DpiBypass.reach` once; no route stops the start with a
  message, IPv4-only restarts the chain, and such a failure is never counted against a strategy; patch 54/55: when every strategy was blocked
  at the TLS stage a short search of the class (`SearchGoal.QUICK`) runs and its chain is tried; the notification shows its progress).
  Once the tunnel is up the random check starts on its own thread.
- Monitoring: the engine is probed about every 30 s (the first probe 45 s after the start) and the YouTube app's traffic is
  judged every 10 s. Two failed probes in a row, or three one-way windows in a row (the app sends, nothing comes back), mean
  the strategy stopped working. It is quarantined (`REAL_BAD`, demoted) and the tunnel reconnects on the next strategy of the
  chain, the best rated one that is not quarantined. Patch 58 also excludes the just-failed line from that one restart, including
  when it is pinned or every route is quarantined. At most 3 such switches in 10 minutes, at least 90 s apart.
- Change of connection: when the system reports the other class for four ticks in a row (two seconds, so a handover that
  flickers is ignored) the tunnel reconnects on the chain of the new class. That is not a failure: nothing is quarantined and
  it does not count towards the 3 switches.
- A healthy window of real traffic records `REAL_OK` once per tunnel run (`tun proven`) and promotes the strategy.

**Downloads** (`RouteLadder`): the routes of an attempt are the chain of the current class plus the direct route, ordered by
`BypassRoutes.order`: the route that carried the last download on this class in the last ten minutes (`RouteScoreboard` is per
class), then the chain, with a live check per route deciding the order. A route that stalls or fails is abandoned for the next
one; if another route then finishes the job, the finisher is promoted and the ones that failed first are quarantined and
demoted (all for the class the attempt ran on).

**Searches** (`DpiSearchService`, the tunnel's "Update"): a search stops at its goal (section 7) and describes the class it started on. If the connection has
changed class when it ends its results are dropped (`DpiBypass.recordSearch`, message "The connection changed during the
check"), because they would describe neither network. Otherwise the results go to the class's results store and then the
chain is rebuilt (event 1).

**Home and Settings** (`BypassDashboard`, `BypassSettings`): patch 58 supersedes the October no-picker decision. The Home card has
the tunnel switch (with the heartbeat line), the automatic switch and the connection label. Switching automatic off pins the tunnel's
actual active line when known (otherwise the chain head) for that class only and reveals a drop-down with exactly the five best lines of
`StrategyRank.order` for that class. It shows flower names and ratings, never stars; choosing one writes the same per-class pin as Settings.
The full paged list remains the last section of Settings. Home follows active-line and router-event flows as well as connection changes, so
a rotation cannot leave its next automatic-off action pointing at a stale chain head. A manual pick applies at the next tunnel start.

## 7. Checks (patch 55): when, how much, which strategies

A check no longer scans the list. It walks `DpiBypass.searchOrder` (the class's current chain, then `StrategyRank` order with the frozen ones
last) and stops when its goal is reached or the list runs out.

| Check | When | Goal | Mode |
|---|---|---|---|
| First check of a fresh install | the first launch; mandatory, no Stop | `GOOD` (3 working, score 80+) | `initial` |
| Check of a class after an install or an update | the first launch (the class the phone is on) and the first time the phone is on the other class with the app open; once per app version and class (`ClassCheckPolicy`, `DpiPrefs.checkedVersion`); a check that did not finish waits 6 hours | `GOOD` | `check` (quiet) |
| Home check button | by hand | `GOOD` | `manual` |\n| Settings -> Test strategies | by hand | none: every strategy of the list (patch 62) | `full` |
| Test of one strategy | by hand | that strategy | `test` |
| Start-up search | the tunnel is starting and every strategy of its chain was blocked | `QUICK` (2 working) | in `BypassVpnService` |
| Random check | at most once in twelve hours, per class (`RandomCheckPolicy`): when the tunnel comes up (own thread), every ten minutes while the tunnel runs (it asks the calendar), and when the app is opened with no class check needed (`DpiSearchService.startRandom(force=false)`; patch 56) | two random strategies | `RandomCheck` |
| Refresh button of Home (patch 56) | by hand, any time the engine is free of another search and of a download; also stamps the twelve-hour calendar | five random strategies | `random` (`DpiSearchService`) |

The first-run and class checks also refresh the community strategy list once per app version (`AppUpdate.refreshStrategyListOncePerVersion`),
and yt-dlp is updated on a fresh install and on an update (`YtOfflineApp`).

**The ranking** (`StrategyRank.order`): 1. strategies rated at least 50, best first; 2. strategies with no evidence on this class, in the order of the
list; 3. strategies rated below 50, the one tested longest ago first, so the one that failed last is at the very bottom. A failed check makes its
strategy the newest failure and so "moves it to the very bottom". **Frozen** (`StrategyRank.frozen`): among the last 15 of the ranking, the ones
in group 3 that were tested less than 75 days ago. The random check never picks a frozen strategy or the one carrying the tunnel; a check that
needs more than the rest of the list can give still reaches the frozen ones, because they are last, not removed.

**The random check** (`RandomCheck.run`, patch 56; `runIfDue` is the tunnel thread's gate): skipped before the first check is done, within twelve hours of the last one, or while a search, a
download or another engine run is busy. It picks two strategies, runs `DpiBypass.reach` first (no route: nothing is stored), tests them with the full
probe, drops results where the engine could not reach the host, stores the rest, lets what passed join the chain and takes what failed out of it. Patch 56: it returns a `RandomReport` (tested, working, added to the chain, dropped), stores `RandomLast` for the class (the groups card and
`#group ... last=` read it) and logs `srch rand net= kept works=W/T added= removed= chain=`. The refresh button runs it with five picks and no "busy" abort (it waits for a download).

**A transport that stops by itself** (patch 56, `TransportRecovery`): a stop the user asked for is never a failure; the first early death of a strategy reconnects on the same one with
nothing blamed; a second early death before it has carried traffic quarantines it and rotates; a transport that ran two minutes is reconnected and not counted. Rotations from a failed
probe or from one-way windows are unchanged. The last change is shown on Home (`RouterEvent`).

## 7a. The seven-second switch and the priority strategies (patch 59)

**Detecting a strategy that does not carry the app's traffic** (`TunnelStall`, once a second, from the bridge counters): an episode opens at the first sample in which the
YouTube app sent and less than 2 KB came back (and less than a third of what was sent); it stays open through silent samples (a blocked connection is silent: the bridge
acknowledges the app's hello and the app then waits); it adds up everything sent and received; 16 KB back in total closes it as WORKING; at 7 s, with at least 8 packets and
3000 bytes sent and more than three times as much sent as received, it is STALLED. An episode that reaches 7 s without enough sent closes without a verdict. Why not the earlier
detectors alone: the 10 s one-way windows (patch 44) need three in a row and the silent window after the burst resets the streak; the engine probe (every 30 s, first at 45 s)
tests a few hosts through the engine, not the video servers the app uses. Known blind spot: if some of the app's connections get data (API calls) while its video connections
do not, the episode closes as working; the slow detectors remain. A stall with no connection at all (`kind=none`) switches nothing.

**What a stall does** is what a failed probe does: `rotateStrategy` quarantines the line (a real failure on its record, 10 minutes at the back of the chain), restarts the tunnel with
that line excluded, and the live check of the start-up picks the next one that passes. **How often** (`RotationLimits`): at least 4 s apart, at most one switch per strategy of the
chain (never fewer than three) in ten minutes, so a chain of six is walked once; a chain with no alternative runs one `searchOnDemand` (the 2-working goal) per tunnel run
first; then the tunnel is stopped as unusable, as before.

**Priority strategies** (`StrategyPriority`; widened into the preset by patch 84, section 7f): per class, strategies that lead by default. Wi-Fi has two (the `-d1 -s1+s -d3+s ...-d35+s -a1` and `-d1 -s1+s -d1+s ...-s30+s -a1`
lines of the community list); mobile has none. They are first in `DpiStrategyStore.candidates`, first in a search of the class and first among never-tested strategies; among
strategies rated 50 or more they count +10 when a chain (`StrategyRouter.scorer`) or the ranking (`StrategyRank.order`) is ordered. The displayed rating is not changed;
a strategy rated below 50 gets no bonus. A priority is a prior: it is never written into a chain without a test, and a failed priority strategy sinks like any other.

## 7b. Staying up (patch 60)

The router decides WHICH strategy; this is what keeps a tunnel running at all (`TunnelLifecycle.kt`, `BypassVpnService.kt`, `DpiEngine.kt`). Every wait and retry here ends at once when a stop is asked for.

| Situation | What happens | Limit |
|---|---|---|
| A start fails with `no route` (no connection) or `engine failed` | state stays "starting", the service stays up; retry after 5, 10, 20, 40, 60, 60 s; the wait ends early when the connection returns | 6 retries, about 3 min, then the error as before |
| A start fails for any other reason (no strategy, app missing, VPN permission gone, an Error) | the error is shown and the service ends | no retry |
| Every strategy of the chain was used up (`RotationLimits`) | the tunnel is taken down, the history cleared, it reconnects after 1, 2, 5 min (a strategy that carries real traffic resets the count) | 3 cool-downs, then stops as before |
| One look of the monitor throws | logged (first and every tenth), the monitor goes on; 10 in a row rebuild the tunnel | 3 rebuilds per 10 min, then it gives up; the monitor re-arms itself if its thread ever ends while the tunnel is up |
| A start arrives while a stop is being carried out | the instance is reused: the stop finishes, the start thread is drained, the start runs; if the stop was already decided, the request is sent again to the next instance | drain wait 20 s |
| A start arrives while a tunnel is up or starting | judged from the instance's own facts (`TunnelLifecycle.onStartRequest`), not the shared UI state; nothing is started twice | |
| An engine session nobody owns still holds the VPN engine gate | closed at the beginning of the next run (`DpiEngine.reclaimVpn`); the gate is waited for up to 3 s | |
| Android kills the app while the user wants the bypass on | `START_STICKY`: the service is restarted and resumes (`BypassResume`) | 3 per hour; on Android 12+ the system may refuse a foreground start from the background (logged) |

The "wanted" flag is set when the user switches the bypass on and cleared by every stop that is not Android killing the app. Threads of an older service instance never publish the shared UI state once a
newer instance exists (`isCurrent`). The Home switch itself still ignores "on" while the state says active or starting (`MainActivity.startBypass`); the point of the above is that the state is then true.

## 7d. The long record and the cold start (patch 62)\n\nRatings fade and the last results are replaced; the ledger does not. `StrategyLedger` / `DpiLedgerStore` (preferences `kinescope_dpi_ledger`) keep per class and strategy, from the first launch of this build:\ntests and how many worked, the sum, best and last score, real successes (`REAL_OK`), real failures (`REAL_BAD`), weak failures (`SOFT_BAD`), the time the tunnel ran on it, the first and the latest day.\n`history` (0-100) = 70% `(successes + 1) / (successes + failures + 2)` (a weak failure counts 0.4) + 30% the mean test score (a failed test is 0).\n\n| Where the record is used | How |\n|---|---|\n| `StrategyRank.order` | strategies with equal ratings: the better record first; strategies never rated on the class: the better record first, then the list order |\n| `DpiBypass.searchOrder` | the chain without the strategies quarantined in the last ten minutes, then the ranked list, the quarantined ones last |\n| `DpiStrategyStore.ensureSeeded` | a class with no chain starts from `StrategyLedger.best` (a success, history 60+, still on offer), then from the other class's chain |\n| Logs -> Strategies (`StrategyReport`) | one line per class and strategy, best first, with the whole strategy at the end |\n\nChecks: the Home check, the first-run check and the check after an update stop at three good strategies (works and scores 80+); Settings -> Test strategies scans the whole list. The random check and the one-strategy test are as before.\n\n## 7c. The proven strategy leads (patch 61)

A test says how a strategy did at one moment against a few hosts; the YouTube app's own traffic through the tunnel (`tun proven`, a finished download) says whether it carries what the user watches. So real proof is a leader
in every place the chain is ordered, not one more term in a rating:

| Where | Order |
|---|---|
| `DpiStrategyStore.chain` (what a tunnel start and the ladder read) | pin, then the proven strategy (`DpiPrefs.provenLine`, 14 days), then the stored order; strategies quarantined in the last ten minutes last |
| `DpiPrefs.reorderByRating` (after a random check or a refresh) | pin, then the proven strategy unless quarantined, then by rating (with the Wi-Fi priority bonus) |
| `ChainPlanner.merge` after a background search (`keepProven`) | unchanged: the proven strategy leads unless that search tested it and it failed |
| `RandomCheckPolicy.pool` | never the active strategy, the frozen ones or the proven one: a synthetic failure cannot remove the strategy the app really uses |

Evidence has two weights since patch 61. A failed probe, a one-way window, a dead transport and a failed download are `REAL_BAD` (1.0, counted double in the score). A stall (`TunnelStall`) and a failed one-host start-up check are
`SOFT_BAD` (0.4): they may be a bad moment of the network. A stall on a strategy that already carried data in this run is ignored (`stall ignored: proved in this run`); the 30 s probe and the one-way windows remain for a strategy that
really died. Why: the tunnel starts on the first strategy that passes a one-host check, so a leader chosen on stale tests could start the tunnel on a strategy the app cannot use, and every seven-second switch then cost the good
strategies a double-weight failure.

## 7e. What judges a running tunnel, and a dead name lookup (patch 63)

The tunnel has three witnesses and they are NOT equal. In order of weight: (1) the YouTube app's own traffic (bridge counters, `TunnelFlow` / `TunnelStall`: real data back = the strategy works); (2) the 30 s engine probe (`ProbeJudge`: three connections by name through the engine); (3) the start-up check of a candidate. A failed probe is ignored when real data reached the app in the last 35 s (`ProbeJudge.TRAFFIC_GRACE_MS`) and when the phone's own lookup of the probe host is dead; only a failed probe with no traffic and a working lookup counts, and two in a row switch (`FAILS_BEFORE_ROTATE`).

A name lookup that returns nothing is not a missing route. `DnsFallback` turns on for 10 minutes when `DpiBypass.reach` finds that the host answers by address but not by name (or the tunnel's probe finds the lookup dead): every check then connects through the engine by IPv4 address (`connectToHost`), from an address remembered earlier or a plain UDP query to 1.1.1.1 / 8.8.8.8. It never changes ratings and never marks a strategy; it only stops a dead lookup from being read as a failed strategy. Downloads (`socks5h`) are not covered.

## 7f. The preset and the exclusion list (patches 84-85)

Sources: two testers' `kinescope-strategies` reports. Report 1 (one Wi-Fi and one mobile network): 108 strategies, 125 tests, 7 strategies with any success, and almost every test on the mobile network failed. Report 2 (a long-running install, 2026-11-03 to 2026-12-04): 201 strategies, 380 tests, 44 strategies with a success, and the mobile tests PASSED there (a good share of the mobile lines worked), so report 1's mobile failures were that network, not a broken test.

**The preset** is `StrategyPriority`: ten Wi-Fi lines and four mobile lines, best first, cut by `tools/strategy_cut.py` (section 7g) from both reports summed. It is always on offer (`withPriority` adds a line a downloaded list dropped; several proven lines are older forms that upstream has since changed), it is tested first, wins ties among strategies nothing is known about, gets the +10 bonus while rated 50 or more, and is the untested starting chain of a fresh install (`seedStartingChains`). Evidence beats it. What each line showed on its class:

Wi-Fi:

1. tests 8/8, real 1/0, stall 0: `-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1`
2. tests 3/3, real 8/1, stall 1: `-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
3. tests 5/5, real 7/1, stall 1: `-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1`
4. tests 6/6, real 0/0, stall 0: `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1`
5. tests 4/4, real 0/0, stall 0: `-d1 -d3+s -s6+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r3`
6. tests 0/0, real 2/0, stall 0: `-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1`
7. tests 2/2, real 1/0, stall 0: `-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
8. tests 4/4, real 0/0, stall 0: `-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1`
9. tests 6/6, real 0/0, stall 2: `-o1 -r-5+se -a1`
10. tests 3/3, real 0/0, stall 0: `-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -At,r,s,c -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1`

Mobile:

1. tests 1/1, real 4/0, stall 1: `-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
2. tests 2/3, real 2/0, stall 0: `-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
3. tests 4/4, real 1/0, stall 2: `-o1 -r-5+se -a1 -At,r,s,c -d1 -n {sni} -Qr -f-1 -a1`
4. tests 3/3, real 0/0, stall 0: `-s4+s -r9+s -Qr -n {sni} -S -a1`

Compared with patch 84's cut: seven lines are new (among them the fixed successor of the user's own Wi-Fi line, `-d1 -s1+s -d2+s ...`, which is the best mobile strategy of both reports), three dropped out because the second report did not back them (`-r-1+s -o20+sm ...`, and the older `-At,r,s` forms of the OOB+SNI and the tlsrec lines, whose current `-At,r,s,c` forms replaced them).

**The exclusion list** is `StrategyDenylist`: ten lines that failed at least four tests in the two reports together, never worked and never carried real traffic. `DpiStrategyStore.candidates` drops them (the preset is exempt), so checks and refreshes skip them and a downloaded list cannot bring them back. A pin, a stored chain and the stored ratings are not touched. The first cut (patch 84, one report) excluded two lines that report 2 showed working (`-o1 -f-1 -r-5+se -a1` on mobile, `-d1` on Wi-Fi); both are out of the list now. It is a one-way door (an excluded line is never offered, so it can never show new evidence): re-cut with every new report; the tool prints "excluded line worked" conflicts.

**The bundled snapshot** is upstream's list at commit 6a722c9 (2026-11-24, "Fix split cancel, offsets order and syntax errors"), 59 distinct lines.

## 7h. The record after patch 88

The ledger (`StrategyLedger`, `DpiLedgerStore`) is cleared at the first start of every new app version (`resetIfNewVersion`); `DpiStrategyStore.adoptVersion` drops a stored community list at the same moment, so the build's own list is on offer. Patch 91 changed this: the cleared record is added, halved, to a history (`DpiLedgerStore.loadHistory`) that still feeds the cold-start order (`best`) and the tie-break, so only the REPORT starts again; ratings, chains and stored test results are kept as before. The report is `StrategyShare` (`fmt=3`, `ok`/`fail` per class and strategy); sections 7d and 7g describe the older long report and digest, which no longer exist.

## 7g. Cutting the lists from reports (patch 85)

**What a report says now.** `fmt=2`. Under the summary the long report has a digest: `#best net=wifi n=5 of 12` and `#worst ...` blocks (at most five lines per class and kind, `net=wifi lb=79 ok=9 fail=0 stall=0 tag=preset s=...`), so the best and the worst survive a paste that is cut short. Every row may end with ` v=top` or ` v=out` (only those two) and ` tag=preset` or ` tag=excluded` before ` s=`; the good/bad share list gets the tag too. `tag=excluded` together with `v=top` is a conflict: a line the app no longer offers worked on this device.

**The rule** (`StrategyVerdict`, the same numbers as the tool): the score `lb` is the lower end of a Wilson interval (z = 1.64, about 90%) of the success rate over weighted attempts: a real use counts twice a test, a weak failure (7 s stall) half a failure. `v=top`: at least 3 weighted successes and `lb` of 0.50 or more. `v=out`: no success and at least 3 failures on the class. Eight tests of eight with one real use gives 0.79; two of two gives 0.4, so a lucky pair does not make the preset.

**The tool.** `tools/strategy_cut.py report1.txt report2.docx ...` (standard library only; a `.docx` the report was pasted into is read as well; `python3 -m unittest tools/test_strategy_cut.py` runs its tests). It sums the reports per class and line and prints the best per class (`--top`, default 8), the worst (no success anywhere and at least 4 failures in total, `--worst`, default 10), and, run from the repository, a comparison with the lists in `StrategyRouter.kt`: conflicts (a preset line that never worked, an excluded line that worked), new candidates and drop candidates, then Kotlin ready to paste. Different testers' networks are summed on purpose: a strategy that works on several networks outranks one that worked on a single network.

**To collect a report:** Logs -> Strategies -> Copy report (or Copy good/bad list), paste into a text file or a document, send it. The long report is best-first, so a cut-off loses the worst rows, and the digest at its top is the part that survives.

## 7i. The check after an install or an update (patch 92)

The automatic update (`LaunchUpdate` on the phone, `DesktopLaunchUpdate` on Windows) runs a fixed chain (`UpdateChain`): the community list, then yt-dlp, then EVERY strategy of the refreshed list in the router's order, with no goal and nothing skipped but the strategy carrying the connection. It runs on a fresh install, after a new version of the app (on any network, not held back by an unfinished attempt of an older version) and on a network not seen before. Home's refresh button is a different check: random order, goal three confirmed at 85 or more, frozen and proven strategies skipped.

## 7j. An outage is not a verdict (patch 93)

A check that tested at least 20 strategies from at least 4 families and found at most 5 percent working is an outage (`OutageGuard`): its failed results are not recorded and nothing leaves the chain; the strategies that worked are recorded as always. Mobile data in the first report with this shape: 1 of 69 worked, every Wi-Fi winner failed. In an outage the log gets `dns-cmp` lines (`DnsCompare`) so that a poisoned or hijacked name lookup can be told from a filter no lookup change fixes.

## 8. Reachability (patch 54)

A strategy only changes what is done to the TLS ClientHello after the TCP connection exists. A failure at the CONNECT stage with SOCKS reply
0x03 or 0x04 (`StageResult.isReachFault`) therefore says the engine could not reach the host (a failed name lookup, an unreachable address),
not that the strategy is blocked. `DpiBypass.reach` probes one strategy: reached -> `OK`; failed at TLS or HTTP -> `BLOCKED` (the ordinary case a
search is for); failed at CONNECT -> the same strategy with the engine's `-X` (IPv4 only). If that passes (or gets as far as TLS) the class is
remembered as IPv4-only (`DpiPrefs.ipv4Only`, applied by `DpiEngine` to every engine start of that class) -> `IPV4_ONLY`; if not, `NO_ROUTE`: the
search or the tunnel stops with a message, the log gets one line with the direct DNS and TCP picture per IP family (`NetworkCheck.familyReport`),
and nothing is stored or blamed. The vendored engine resolves with `AF_UNSPEC` and keeps only the first address, which is why a half-working
IPv6 can defeat it on a network where IPv4 would have worked. Results where every failed probe was such a fault (`StrategyResult.connectFault`)
are dropped before they are stored (`DpiBypass.withoutReachFaults`).

## 9. What it costs on mobile data

Most of a check is cheap: a strategy that fails costs a few kilobytes (a light probe of three hosts); the cost is in the ones that pass
(a real transfer and a load test, about 0.8 MB each), and the goal caps those at about five. So the check of the mobile class after an
install or an update, the quiet check and the random check all run on mobile data without asking; the whole list is never scanned
for its own sake (patch 55 removed the 25-day full re-check and its wait for an unmetered network). The mobile record is also built from real
use and from the cheap live checks that every download and every tunnel start do.

If every strategy of a seeded class is blocked, the tunnel runs a short search of its own at start-up (`SearchGoal.QUICK`); if the connection
does not reach YouTube at all it says so (section 8).

## 10. Constants

| Constant | Value | Where |
|---|---|---|
| Chain size | 6 | `ChainPlanner.MAX_CHAIN` |
| Rating line ("eligible") | 50 | `StrategyRating.ELIGIBLE` |
| Test half-life | 14 days | `StrategyRating.TEST_HALF_LIFE_MS` |
| Real-use half-life | 7 days | `StrategyMemory.HALF_LIFE_MS` |
| Evidence at which real use weighs as much as the test | 3 units | `StrategyRating.REAL_EVIDENCE_HALF` |
| A failure counts | double | `StrategyMemory.BAD_FACTOR` |
| Quarantine | 10 minutes | `DpiPrefs.QUARANTINE_MS` |
| A stall or a failed start-up check counts | 0.4 of a real failure | `StrategyOutcome.SOFT_BAD` |
| "Recently carried a download" | 14 days (chain), 10 minutes (route) | `DpiPrefs.PROVEN_MAX_AGE_MS`, `RouteScoreboard` |
| Class change must hold | 4 ticks of 500 ms = 2 s | `NetSwitch.STABLE_TICKS` |
| Tunnel probe / flow window / first probe | 30 s / 10 s / 45 s | `BypassVpnService` |
| Tunnel strategy switches | a 7 s stall (`TunnelStall`), 2 failed probes or 3 one-way windows; at most one per chain strategy (min 3) per 10 min, 4 s apart; the failed line is excluded from its own restart | `BypassVpnService`, `TunnelStall`, `RotationLimits`, `TunnelRotation` |
| Stall rule | read every 1 s; 7 s; 8 packets / 3000 B sent; 16 KB back = working; ratio 3 | `TunnelStall` |
| Priority bonus (preset: 7 Wi-Fi, 3 mobile lines) | +10 rating points when ordering, rated 50 or more only | `StrategyPriority.BONUS` |
| Home manual choices | 5 best of the current class's canonical ranking | `StrategyRank.MANUAL_CHOICES` |
| Check goal (Home, first, class) | 3 working, each scoring 80 or more | `SearchGoal.GOOD`, `SearchGoal.GOOD_SCORE` |\n| Settings -> Test strategies | every strategy of the list | mode `full` |\n| Cold-start record | `StrategyLedger.history` 60 or more and a success | `StrategyLedger.MIN_HISTORY` |\n| Ledger size | 400 (class, strategy) pairs | `StrategyLedger.MAX_ENTRIES` |
| Start-up search goal | 2 working | `SearchGoal.QUICK` |
| Random check | 2 strategies, 12 h apart per class | `RandomCheckPolicy.PICKS`, `INTERVAL_MS` |
| Frozen bottom | 15 strategies, 75 days | `StrategyRank.BOTTOM_COUNT`, `FREEZE_MS` |
| Retry after an unfinished class check | 6 h | `ClassCheckPolicy.RETRY_GAP_MS` |
| yt-dlp update | every 25 days, and on a fresh install / an update | `MaintenanceSchedule.INTERVAL_MS`, `YtOfflineApp` |

## 11. Reading a report

`Copy report` (Settings) describes the class the phone is on (patches 54-55 add `v4only=0|1`, `chk=ok|due` and `rand=<hours>|none` to `#state`):
- `#state ... cls=wifi|mobile seeded=0|1 ... chain=N pin= proven= quar= rated=N search_age=`: `seeded=1` means the chain is
  borrowed; `rated` is how many strategies are rated at least 50.
- `#rate pos=s2 rt=74 test=90 ok=0.00 bad=1.00 s=...`: the four best rated strategies: place in the chain (`out` when not
  in it), the rating, the last test score (`-` never tested, `fail` failed), the real evidence.
- `#other net=mobile chain=6 seeded=1 pin=0`: the other class, in one line.
- `#group net=wifi|mobile cur=1|0 chain=N known=N seeded=0|1 checked=Nh|none rand=Nh|none last=W/T|-` (patch 56): one line per group, as the Home card shows it.
- In the log (patches 54-55: `reach net=... v4only=learned|none`, `srch rand net=... works= fault=`, `byp start search net= found=`, `vpn chk ... rc=`): `seed net=mobile from=wifi`, `tun up ... net=mobile`, `net change wifi->mobile`, `rotate net=wifi quarantined=1`,
  `tun proven net=`, `ladder ... net=`, `kept net=... rated=`, `search net-changed ...`.

## 12. Rules for changing it

- Everything a strategy has done is per class. A new record, key or cache that is not keyed by `NetClass` reintroduces the
  problem this solves.
- A test and real use are the two halves of the rating; do not record a search's findings as real use (patch 53 removed the
  probe outcomes for that reason) and do not rank by the test alone.
- A change of connection is not a failure: it must not quarantine, demote or count towards the switch limit.
- A failure that happens before a strategy acts (CONNECT, "unreachable") is the route's, never the strategy's: it is not stored, not quarantined, not counted.
- A check has a goal and ends when it is reached; nothing scans the whole list for its own sake. The frozen bottom of the ranking is last, not removed.
- The pure files take no `Context`; keep policy there and storage in `DpiPrefs`, so it stays testable without a device.
- A failure-driven restart never offers the just-failed line again (`TunnelRotation.withoutFailed`); this does not change later starts or quarantine expiry.
- Patch 57: a strategy's test also fetches YouTube's real hosts in full (`ProbeSites`, `NetworkCheck.coverageViaBypass`, judged by `HttpBodyJudge`). It runs only for a strategy whose real transfer worked, feeds `StrategyResult.score()` (the hosts share) and
  `DpiStrategySearch.ranked` (after holding up under load, before the score), and is never a gate: nodes that do not answer from a network cost every strategy alike. It is not stored separately; the stored score carries it.
