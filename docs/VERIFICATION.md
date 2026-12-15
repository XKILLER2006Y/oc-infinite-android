# Verification

<!-- verified-runs: 48966048286 48966680475 48967006628 48967553485 48967886104 48968513205 48968811816 48969095898 48969496405 48969824048 48970719041 48970719202 48972736585 48973065051 48974242442 48974242470 48974399068 48974398956 48975325285 48975325338 48980472940 48980472934 48988004846 48988304337 48989104294 48990814552 48990814579 48990814590 48992078637 48992090700 48992090728 48996412020 48996825147 48997255931 48997828043 48997828072 48998140220 48998140251 49091658270 49092206541 49092757118 49093694120 49093697934 49095566862 49096272382 49096805985 49097585140 49097587789 49100585943 49100941899 49101477297 49101837997 49101838121 49102520784 49102520747 49103408173 49103785463 49103785527 49103782510 49124355781 49125401035 49125400940 49126468288 49126468304 49128614268 49129831441 49130655343 49130961576 49131463416 49131463478 49133398569 49134079133 49134079271 49136893852 49136893858 49136893812 49137509486 49137509465 49140669182 49142155615 49143027332 49143490376 49143490372 49143490336 49144161864 49144161847 49147491359 49147877771 49148327056 49148326932 49148326890 49149080040 49149080102 49150228091 49150717144 49154809770 49154809832 49154809851 49226647563 49226647562 49231322862 49231897614 49232524512 49232524550 49234246118 49234793654 49234793741 49236995604 49237486173 49237486179 49238149060 49238149081 49241193925 49241193961 49241825276 49244258193 49244417533 49244417557 49245048090 49245048109 49247235167 49247235193 49248277275 49248277377 49248277424 49249537087 49249537196 49259501307 49259501346 49259501358 49260274666 49260283225 49260283407 49260283450 49261248236 49263209270 49264924126 49264924141 49264924194 49266236567 49266873404 49266873505 49266873665 49268087926 49268836253 49269184794 49269184862 49270010893 49273283790 49273283793 49273283970 49274550109 49276061168 49276061249 49277380738 49277380739 49277380805 49279052878 49281241431 49281853326 49283720976 49283721040 49283721193 49481548728 49481548755 -->

Every claim on this page names a run. `.github/scripts/check-evidence.sh` reads
the marker above and asks GitHub for each run's conclusion, so a note cannot cite
a run that failed or never happened. Historical failures stay in prose, where
they belong: a red run and the fix it forced are part of the record.

## 1.9.21 - 1.9.19, three lies that only the hardware and CI could find

1.9.20 has no tag: 1.9.21 carries it. The stall watchdog it added never shipped
alone, and saying so here is cheaper than pretending the ladder was tidy.

### 1.9.21 - a start cannot adopt a corpse, and an adopted engine keeps its route engine

`49281853306`: `emulator-34` failed `theRouteEngineStartsAndReportsItself` with
`route engine not running: null` while `emulator-36` ran the same APK green. The
logcat named a `start` waiting on the watchdog's own `start`:

```
Long monitor contention with owner oc-engine at
EngineRuntime.start(EmbeddedEngine.kt:139) waiters=0 in EngineRuntime.start for 708ms
```

Two holes, one lie: `stop()` SIGKILLed without waiting, so an engine that answered
HTTP while it died was adopted by the next `start`; and both early returns in
`start()` - a live child, and a port that answers as ours - returned before
`InfiniteDaemon.start`, so the adopted engine came with no route engine at all.
The class comment on `InfiniteDaemon.start` had already promised the opposite.

`stop()` now waits after the forcible kill, `ensureRouteEngine` runs on both early
returns and keeps the reason in `infiniteError` when the daemon cannot come up,
and `InfiniteDaemonTest` stops the service, the engine and the daemon in `@Before`
and waits for the port to close: a class must not depend on what the class before
it left running.

The tag carries the same evidence: `49481548755` ran both emulators green on
`app-v1.9.21`, and `49481548728` built the two APKs from the tag.

### 1.9.20 - a silent transfer is stopped and named, not left at 0%

On the phone a stopped-and-restarted 1.9.19 transfer sat on
`0% - 0 B of 93.7 MB` for two minutes with the buttons disabled: nothing said it
was dead, and the only timeout was the socket's own two minutes - exactly how long
it looked frozen. The update client's read timeout is 30 s now, and a watchdog
beside the transfer cancels it after 30 s without a chunk, saying how much is kept:

```
No data for 30 s, so the transfer was stopped. 2.6 MB is kept - Continue download resumes.
```

The first attempt did not compile (`bare cancel()`, `49281241175`) and the second
would have cancelled the watchdog instead of the transfer. The fix takes the
download job, clears the field, and cancels that. `stalled(lastChunkAt, now)` is
pure and unit-tested.

### 1.9.19 - no rate from a burst, and a stop ordered by when it was asked for

1.9.18 made the rate count only this attempt's bytes; the phone then showed the
next way the same number lies - half a second after a resume:

```
31% - 29.1 MB of 93.7 MB at 2.6 MB/s - under a minute left
```

while the file moved 2.93 MB in 10 s (286 KB/s). The first half second is a burst,
and extrapolating it read ten times the link. `transferRate` reports nothing until
three seconds of the attempt exist, so a young transfer shows bytes and no speed.
The sheet also updates once a second as well as on a percent step, because between
steps the numbers sat frozen for four seconds at a time.

The same release replaced 1.9.18's stop token with timestamps. A token compares
*arrival*, and arrival is not intent: `ACTION_STOP` is delivered on the main
thread while the stop runs on the worker. `EngineService.stop(context)` now stamps
`EXTRA_STOP_AT` and `EngineRuntime.stopIfRequestedBefore` does nothing when a start
happened after that moment. `49276061079` is the run that said so - `emulator-34`
failed the same way `emulator-36` had, on the build that carried the token.

### The red runs this trio forced

| Run | What it proved |
|---|---|
| [49268836131](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49268836131) | `sortedBy` cannot key on `List<Int>`; the silenced-line sort needed zero-padded version strings - the android job failing on the commit whose device job failed for the same reason |
| [49276061079](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49276061079) | 1.9.18's stop token was not enough: `emulator-34` lost the engine again, which is what the timestamps replaced |
| [49281241175](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49281241175) | `e: Unresolved reference 'cancel'` - the stall callback has no scope, so the fix needed the job |
| [49281241108](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49281241108) | the device job on the same commit, red for the same compile error |
| [49281853306](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49281853306) | `route engine not running: null` on `emulator-34` only - the corpse-adopting start that 1.9.21 fixed |

Also worth keeping, because it is the pattern rather than the incident: these are
all test-isolation or measurement defects, not flaky tests. Each one was fixed
where the defect lived - the engine's stop, the engine's start, the sheet's
arithmetic - and the test that noticed it was left alone except for the isolation
it was missing.

## 1.9.18 - 1.9.13, the channel under load

Six releases, every one of them driven by something the phone or the device job
did rather than by something the code looked like.

### 1.9.18 - a start outranks a queued stop, and the rate counts this attempt

The device job caught a real defect behind a `PtyTest` failure on `emulator-36`:

```
Long monitor contention with owner Instr at
EngineRuntime.start-IoAF18A(android.content.Context)(EmbeddedEngine.kt:122)
waiters=0 in void EngineRuntime.stop() for 1.047s
```

`EngineService.stop()` is a fire-and-forget intent. Android delivers
`ACTION_STOP` on the main thread and the actual `EngineRuntime.stop()` runs on
the service worker, so a caller that stopped the engine and then started it again
had its own stop arrive late and kill the engine it had just brought up.

`EngineRuntime` gave the stop a token in 1.9.18 so the newest request won. That was
not enough - see 1.9.19 below: "newest" meant newest *arrival*, and the intent
arrives on the main thread while the stop runs on the worker.

The same release fixes the rate on the download line: a stopped-and-continued
transfer read `at 777 KB/s` on the phone while the connection was doing about a
third of that, because the resumed prefix was counted as if it had just arrived.
`transferRate(written, baseline, elapsed)` starts counting at the first chunk of
this attempt.

### 1.9.17 - the silenced releases are visible, and can be un-silenced

**Later** was a one-way door: a dismissed tag was never announced again and
nothing on the sheet said which ones had been silenced. The sheet now carries a
**Silenced** row (`silencedLine`, oldest first - `1.9.13, 1.9.15`) and an
**Announce them again** button that forgets every dismissal and asks once more.

### 1.9.16 - the APK must be the version that was announced

The digest proves the bytes are the published ones and the ABI check proves they
fit this phone. Neither says the file *is* the release: an asset attached to the
wrong tag hashes perfectly and installs something nobody asked for.

`apkIdentity` reads the downloaded file with `PackageManager.getPackageArchiveInfo`
and `newerThan(apkCode, installedCode)` decides. A file that is not newer, or not
a readable APK, is discarded with the reason on screen - Android refuses a
downgrade anyway, so a file that cannot install is not a 98 MB promise.

### 1.9.15 - the download says how far it is, and can be stopped

98 MB took 663 s on the phone's relay (measured on the 1.9.14 hop). The sheet
showed a percentage and nothing else, so slow and dead looked identical, and the
only way out of a running transfer was to kill the app.

The line is now `34.2 MB of 93.7 MB at 320 KB/s - 3 min left`, with no estimate at
all when the rate is unknown. **Stop** cancels between chunks - closing the stream
mid-write leaves a corrupt tail - the bytes already written survive, and the
button then reads **Continue download** because that part file is what 1.9.13's
resume picks up. `download()` takes an `isActive` probe, so stopping is
cooperative instead of fighting the socket.

### 1.9.14 - Later remembers every release

**Later** stored one tag, so dismissing 1.9.13 and then 1.9.14 forgot the first
and a re-listed release would be announced again to someone who had said no. The
dismissals are a set now, one per line, and the 1.9.8 field is still read once so
an upgrade keeps what was dismissed.

### 1.9.13 - a cut-off download resumes, and the channel is asked on return

Bytes went straight to the final file, so a killed app lost the transfer. They
land in `update-<version>.apk.part`, a retry sends `Range: bytes=<n>-`, `206`
appends and `200` means the server ignored the range. The digest is still taken
over the assembled whole before the rename, so a resumed download carries the same
guarantee as a fresh one. A part survives a cut-off and is deleted on a digest
mismatch, because resuming on wrong bytes only stays wrong. `versionOf` reads
`.part` names, so a stale part ages out with its version.

The channel was asked once, on start, so a phone left on a session never saw a
release that landed meanwhile. Coming back asks again, throttled by
`shouldRecheck` to once per fifteen minutes.

### The device job stopped failing green runs

| Run | What went wrong |
|---|---|
| [49259105688](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49259105688) | `assertEquals(Long, Long, String)` - JUnit's three-arg form is `(message, expected, actual)`, and this file has now been bitten by it twice |
| [49260274894](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49260274894) | all 30 tests passed on `emulator-36`, then `adb logcat -d` exited 255 while writing the evidence file and the job went red |
| [49261248389](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49261248389) | the same capture, plus `ConnectScreenTest` timing out twice on API 34 while API 36 was green |
| [49262045025](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49262045025) | the first fix - a `grab()` shell function - died with `syntax error: end of file unexpected`: the runner feeds the script to `sh -c` one line at a time and cut the body at its first line |
| [49262951299](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49262951299) | the 60 s `ConnectScreenTest` change alone, on a run whose device job still carried the broken capture |
| [49268835937](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49268835937) | `sortedBy` cannot key on `List<Int>`; the silenced-line sort needed zero-padded version strings |
| [49271611143](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49271611143) | `PtyTest` failed on `emulator-36` with `engine died before it answered /api/info`; the logcat named the cause - the queued stop above |

The capture fix is per line, because that is the shape the runner accepts: try,
retry once, then write the reason into the file that was supposed to hold
evidence. `exit $tests` is unchanged, so the tests still decide the job.
`ConnectScreenTest` got 60 s **and** a timeout that names every string that was on
screen when it gave up.

Both proven on `49263209270`: `emulator-34 = success`, `emulator-36 = success`, on
the commit carrying both fixes. The `PtyTest` cause was then proven fixed on
`49273283970`: both emulators green with the token in place.

## 1.9.12 - 1.9.8, the app channel

All five releases came out of analysing ZappCode (`urzappy/ZappCode`, a
closed-source Android client for an OpenCode server). Its repository holds
`README.md` and nothing else - no source, no license - so nothing was copied.
The behaviour was read from its documentation and rebuilt against this project's
own releases: ask the channel once per start, hash the download before the
installer sees it, install over the previous version, never gate the person's own
tap, and say what changed before fetching anything.

### The channel

| Claim | Evidence |
|---|---|
| The channel is asked once per start, silently | cold start with `app-v1.9.9` published and 1.9.8 installed: the sheet appeared at 3 s with no tap |
| It offers the newer release, not the installed one | `Installed v1.9.8 (22)` / `Status 1.9.9 is available` / `New version v1.9.9` |
| Versions compare as numbers, not strings | from 1.9.9 the channel offered **1.9.10**; a string compare would have kept 1.9.9 |
| Size and date are the release's own | `Download 93.7 MB` = 98,278,700 B; `Published 2026-12-14` |
| The digest on screen is the published digest | sheet `3c9cc1d1b7f45609…`; release `sha256:3c9cc1d1b7f4560903323e26c0781369bcb736bad45343e2656de5d1b9bcd9c8` |
| The installed version cannot drift from the build | `App v1.9.9 (23)` in the runtime panel, read from `PackageManager` after an in-place update |
| Nothing downloads or installs without a tap | the download is a tap; the install is Android's own prompt |
| The install prompt is the only gate, and the app says so | with the app's install permission off the sheet read `Allow installs from this app, then tap Download again.` and opened `Settings > Install unknown apps > OC Infinite`; `appops get … REQUEST_INSTALL_PACKAGES` then read `allow` |
| The update replaces the APK in place | 1.9.8 -> 1.9.9 -> 1.9.10 -> 1.9.11 by this path, session list and server config intact after each |
| Up to date is not offered back | on 1.9.9 after the update: `Installed v1.9.9 (23)` / `Status Up to date - 1.9.9`, no sheet |
| **Later** silences exactly that release | on 1.9.9 with 1.9.10 available, **Later** closed the sheet; force-stop and relaunch did not announce it again; the Update row in the runtime panel is the deliberate way back |

### The APK matches the device

1.9.8 hard-coded `app-release.apk`, the arm64 build. On an x86_64 device that
digest verifies and the package manager then refuses the file. The release
publishes one APK per ABI and 1.9.9 picks by `SUPPORTED_ABIS`, taking that
asset's url, size and digest. A release that carries only the other ABI still
offers it: a present-but-other APK fails cleanly, a silently missing update does
not. The phone reads `Build arm64-v8a`, which is the asset it installed.

### The installer, not a chooser

On this phone `ACTION_VIEW` for an APK is answered by nine apps - Termux, App
Manager, Explorer, Manifest viewer - with the package installer about fourth from
the bottom. 1.9.8 sent the bare intent, so the middle of an update was `Open with
App Manager`. 1.9.10 resolves the candidates and addresses the installer by name
(`com.google.android.packageinstaller`, then `com.android.packageinstaller`, then
any package that calls itself a package installer), with a `<queries>` entry so
it stays visible on API 30+. `installerPackage` is pure and tested.

Hardware: the 1.9.9 -> 1.9.10 update still showed the chooser, because the
sender was 1.9.9. The 1.9.10 -> 1.9.11 update went straight to
`Update this app?` with no chooser in between.

### The cache stops growing

Each verified APK is ~93 MiB and nothing deleted one after the install. 1.9.11
pruned by age; the phone proved that wrong - two updates inside one hour left
282 MB of APKs that could never be installed again, all inside the grace. 1.9.12
prunes by version instead: an APK older than the installed one cannot be
installed at all, because Android refuses a downgrade. Stale APKs go at the next
start, the APK matching the install is kept for an hour in case the installer is
still reading it, and anything newer is an update in flight and is never touched.

Measured on the phone: `du -sk /data/data/ai.ocinfinity.mobile/cache` read
289,245 KB with three update APKs, and 97,101 KB with one after the 1.9.12 start.

### A tap is not refused by the engine's own housekeeping

`infinite-v0.1.9`. The daemon holds one action lock, and a switch or a new
address that arrived while the free-limit watcher, the proxy watchdog or
auto-rotate held it was answered with *another action is still running* - the
phone arguing with its owner about its own housekeeping.

`/mode`, `/new-ip` and `/fix` now take the lock through `take_lock`: an automatic
holder is preempted (`force_unlock` cancels its loop), another user action still
wins because two taps racing is the person racing themselves. The automatic names
are a named list with a test, not a guess.

### The red runs, and what each one forced

| Run | Commit | What broke |
|---|---|---|
| [49232524584](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49232524584) | `3a45e80` | the new test called `assertNull(Object, String)`, which does not exist in JUnit 4.13.2; the compiler picked `assertNull(String, Object)` and refused a `Release` in the message slot |
| [49234191439](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49234191439) | `57bbefe` | fixing that exposed the real defect: JUnit's three-arg `assertEquals` is `(message, expected, actual)`, so two digest assertions compared a digest against a sentence - a test that compiled and could never pass |
| [49236995425](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49236995425) | `7c38997` | `AppUpdateSheet` lives in `ai.ocinfinity.mobile.ui` and reached for `AppUpdater` from the parent package without an import |
| [49236995544](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49236995544) | `7c38997` | the same compile error took the device job with it |
| [49241193874](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49241193874) | `dfb2691` | `emulator-36` lost the engine-boot race: `PtyTest` waited two minutes for `/api/info` on a loaded emulator and reported only `no answer`. `emulator-34` passed on the same commit |
| [49244010426](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49244010426) | `d80f070` | `AppUpdater.prune(app)` was called in a coroutine that had no `app` in scope |
| [49244010428](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49244010428) | `d80f070` | the same compile error took the device job with it |

`PtyTest` was not re-run until green. The wait went to four minutes *and* the
test now fails the moment the engine process is gone with the port closed, after
a 15 s grace so the spawn race cannot read as a death: an opaque timeout where a
diagnosis was available is a test-isolation defect.

## 1.9.7 and 1.9.6 - WARP binds on the phone

WARP was never a routing problem. 1.9.4's card fix made the phone say so
plainly, the tunnel log named the failure (`Unable to update bind: permission
denied`), and the audit log named the cause:

> avc: denied { bind } ... tclass=netlink_route_socket comm="wireproxy"

wg-go starts a `NETLINK_ROUTE` socket for its sticky-sockets feature, and
Android's `untrusted_app` may not bind one. Root was the 1.9.5 guess and the
phone rejected it: no KernelSU manager is installed, so no grant prompt can be
answered, and the tunnel logged the same denial.

What actually fixes it is a build flag with a tag of our own.
`device/sticky_linux.go` carries no build tag, so an Android build compiles it
in. `infinite-v0.1.7` vendors wg-go beside the tunnel source, tags
`sticky_linux.go` files `!wg_android` and the default implementations
`|| wg_android`, and builds `GOOS=linux`, `CGO_ENABLED=0`, static, with
`-tags wg_android`. `GOOS=android` was tried first and rejected: `go build`
refuses `android/amd64` without cgo, so only the arm64 leg built.

The gate reads the linked binary, because `go list` still lists the file: if
`createNetlinkRouteSocket` survives, the release fails instead of shipping a
tunnel that cannot bind.

### Hardware, OnePlus 11R (CPH2487), Android 17 / SDK 37, no root granted

| Claim | Evidence |
|---|---|
| WARP comes up as an ordinary app | `POST /mode {"mode":"WARP"}` -> `{"ok":true,"ip":"2a09:bac5:3aff:2c5a::46b:4f","message":"WARP active (built in)","ms":1259}` |
| It carries traffic | through the tunnel proxy `cdn-cgi/trace` reads `warp=on`, `colo=MRS`, `loc=IN` |
| WireGuard completes a handshake | `warp-direct.log`: `Sending handshake initiation` / `Received handshake response` |
| Stop takes it down | `POST /mode NONE` -> `ok:true`; `ps` shows no `wireproxy`; a direct `trace` reads `warp=off` and the carrier address |
| The app tap works, not just the API | tapping **WARP** on the card reached `WARP connected` in 1.5 s; tapping **URnetwork** and back reached it again |
| The card tells the truth | panel read `WARP connected`, `Mode WARP`, `Exit IP 2a09:bac1:36a0:18::3b6:23`, `Engine link connected` ([`warp-connected.png`](evidence/oneplus-11r-196/warp-connected.png)) |
| A new address works on WARP | `POST /new-ip` -> `ok:true` in 24.6 s, `ip` changed, a new `WARP ok:true` row |
| A new address retires its progress line (1.9.7) | after `new-ip`, `note` reads `WARP connected: <address>`, not `Changing WARP IP - attempt 1/15.` |
| A repeated history row is not written | two `WARP ok:true` rows for two different addresses; no duplicates for one |

| Run | Commit / tag | Result |
|---|---|---|
| [49142155615](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49142155615) | `2867357` | success - engine 0.1.6 host tests and both daemons |
| [49143027332](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49143027332) | `infinite-v0.1.6` | success - the tag build published both daemons |
| [49143490376](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49143490376) | `5b03124` | success - the docs marker for 1.9.5 |
| [49143490372](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49143490372) | `5b03124` | success - 1.9.5 unit tests and both APKs |
| [49143490336](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49143490336) | `5b03124` | success - the 1.9.5 emulator matrix |
| [49144161864](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49144161864) | `app-v1.9.5` | success - the tag build published both APKs |
| [49144161847](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49144161847) | `app-v1.9.5` | success - the tag's emulator matrix |
| [49146979501](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49146979501) | `2744a9f` | failure - 0.1.7 with `GOOS=android` built arm64 and failed x86_64: `android/amd64 requires external (cgo) linking` |
| [49147491359](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49147491359) | `5325d96` | success - the `wg_android` tag, both arches |
| [49147877771](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49147877771) | `infinite-v0.1.7` | success - the tag build published both daemons |
| [49148327056](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49148327056) | `8b55541` | success - the docs marker for 1.9.6 |
| [49148326932](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49148326932) | `8b55541` | success - 1.9.6 unit tests and both APKs |
| [49148326890](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49148326890) | `8b55541` | success - the 1.9.6 emulator matrix |
| [49149080040](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49149080040) | `app-v1.9.6` | success - the tag build published both APKs |
| [49149080102](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49149080102) | `app-v1.9.6` | success - the tag's emulator matrix |
| [49150228091](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49150228091) | `12b8b67` | success - engine 0.1.8 host tests and both daemons |
| [49150717144](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49150717144) | `infinite-v0.1.8` | success - the tag build published both daemons |
| [49154809770](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49154809770) | `1780566` | success - the docs marker for 1.9.7 |
| [49154809832](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49154809832) | `1780566` | success - 1.9.7 unit tests and both APKs |
| [49154809851](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49154809851) | `1780566` | success - the 1.9.7 emulator matrix |
| [49226647563](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49226647563) | `app-v1.9.7` | success - the tag build published both APKs |
| [49226647562](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49226647562) | `app-v1.9.7` | success - the tag's emulator matrix |

### Artifacts

| Release | Asset | Bytes | SHA-256 |
|---|---|---|---|
| `infinite-v0.1.8` | `oc-infinite-android-aarch64.tar.gz` | 8,469,084 | `80d923628b55182f8afdb94531c57599e15ad88450dc682a705a4054ab926ffe` |
| `infinite-v0.1.8` | `oc-infinite-android-x86_64.tar.gz` | 9,254,614 | `b86d2eafc04a9b23d6dab7850ba641c3e58749ecbc76753ce9cda1957bc9bdd7` |
| `infinite-v0.1.7` | `oc-infinite-android-aarch64.tar.gz` | 8,468,542 | `2559d6ca63ffb76036cd95e0a714123a1b1710175cc7458f9be084a0ef3a22cc` |
| `infinite-v0.1.7` | `oc-infinite-android-x86_64.tar.gz` | 9,254,262 | `de37b6d9713bbb643efd795b7c7933b5fdaf2fe66db9008be37706529736a56c` |
| `app-v1.9.7` | `app-release.apk` (arm64-v8a) | 98,256,396 | `11df836099e6c1d1c20a71a7cc35b05159fc2c542324e571fec1fe1db6c44229` |
| `app-v1.9.7` | `app-release-x86_64.apk` | 98,489,112 | `b0597de4a720c6ad6c8906031d07628b4eaf55a2ec64daae20180cc4b8264722` |
| `app-v1.9.6` | `app-release.apk` (arm64-v8a) | 98,255,804 | `c7c407a131cea97356de56ef47de9c16b92031a79a071d2b41c9a2d482624240` |
| `app-v1.9.6` | `app-release-x86_64.apk` | 98,488,616 | `379f773af43a4b99baee1d0138fdac2e1c7075405d9e6da93c12f0dde9e85daa` |

### Not measured

- 1.9.5's `su` path was never exercised with a grant: the phone has no KernelSU
  manager, so no prompt could be answered. 1.9.6 removed the path and
  `infinite-v0.1.7` builds the tunnel so no grant is needed.
- Battery per hour and storage growth stay unmeasured (USB-powered,
  non-debuggable release APK).
- WARP through a real mobile-data handoff (roaming between networks) is not
  measured; sticky sockets are what that costs, and they are off in this build.

## 1.9.5 - WARP runs on the phone (wrong guess, kept for the record)

`infinite-v0.1.6` routed the tunnel spawn through `su` with `exec`, so a rooted
phone would keep the pid and Stop would kill the tunnel rather than a wrapper.
On hardware it did nothing: the phone has no KernelSU manager installed, the
grant prompt could never be answered, and the tunnel logged the same
`Unable to update bind: permission denied`. The "WARP needs root" message it
added was wrong and 1.9.6 removed it. Green runs are listed above because the
build itself passed; the claim in its notes is what failed.

## 1.9.4 - a mode is not a route

1.9.3 shipped the engine that refuses to lie and the first tap on hardware
showed the app still lying on top of it. The daemon recorded `WARP ok:false`
with its reason; the card read `WARP connected` next to `not checked yet` for
two minutes, because the headline was written from the mode alone.

| Change | Why |
|---|---|
| The headline needs an address | `routeHeadline` returned `"<mode> connected"` for any mode that was not `NONE`. It now says `did not answer` when a reason exists, `checking the exit` while a switch is in flight, and `connected` only with an address |
| The status dot follows the address | A route that carries nothing no longer gets a green light |
| The reason is on the card | **Last step** was a verbose-only row. It now shows whenever the route has no address, verbose or not |

| Run | Commit / tag | Result |
|---|---|---|
| [49136893852](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49136893852) | `1d3d0e8` | success - unit tests and both APKs |
| [49136893858](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49136893858) | `1d3d0e8` | success - the emulator matrix, API 34 and API 36 |
| [49136893812](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49136893812) | `1d3d0e8` | success - the docs marker check |
| [49137509486](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49137509486) | `app-v1.9.4` | success - the tag build published both APKs |
| [49137509465](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49137509465) | `app-v1.9.4` | success - the tag's own emulator matrix, both API levels |

### Artifacts

`app-v1.9.4`, published by run
[49137509486](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49137509486).
The route engine is `infinite-v0.1.5`, unchanged from 1.9.3.

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 98,271,056 | `d08ce7b14a3eab1a09ab4fdc0875d4b3c656c2c6b598bad625da78c8f0e29f97` |
| `app-release-x86_64.apk` | 98,505,420 | `4de9bc2376d74a4218a159c9a3ee5c6b404250a0ee339e928d8d33157bb7bcd3` |

Package `1.9.4`, versionCode 18, installed over 1.9.3 with `adb install -r` in
5,389 ms. The digest the phone installed is the digest GitHub reports.

### On hardware

The card was read from the screen during a live WARP attempt: `WARP: checking
the exit` at every sample from `t+6s` to `t+81s`, then `WARP did not answer` with
a **Last step** row carrying `The WARP tunnel stopped as soon as it started:
Interface state was Down, requested Up, now Down / permission denied`. The chips
were pushed below the fold by the longer card, which is the cost of putting the
reason on the card. Evidence: `docs/evidence/oneplus-11r-194/`.

The same session proved the 1.9.3 engine predicates against the phone's daemon
directly, not through the UI: `POST /mode NONE` answered `ok:true`, `POST /fix`
on that direct connection answered `ok:true` with an address and left the change
history at ten rows, and `POST /mode WARP` answered `ok:false` with the reason
above. Before 1.9.3 the doctor wrote a `NONE ok:true` row in that situation.

## 1.9.3 - the route engine stops shrugging

The two route findings from the 1.9.1 hardware pass belonged to the daemon, not
the APK. This release carries `infinite-v0.1.5`, which owns them.

| Change | Why |
|---|---|
| A failure leaves its reason | `/mode`, `/new-ip` and `/fix` sent the message to the caller and dropped it, so the panel's **Last step** row was blank after WARP failed. Every failure path now writes the reason into the note and into the status lines |
| `ok` without an address is a failure | WARP answered `ok:true` with no exit address and the panel read `connected` next to `Exit IP: not checked yet` until the route changed by hand. A switch that answers without an address is probed, and a probe that does not answer turns the switch into a failure |
| The doctor records only real route changes | `POST /fix` on a direct connection wrote `NONE ok:true` into the change history, so a phone that had just lost its tunnel showed a successful route change at the top |
| The tests answer twice the same | `infinite-v0.1.5`'s first tag run failed `auto_jb_writes_the_file_the_engine_reads` minutes after the same commit passed on `main`: two Auto JB tests write the same file and `cargo test` runs them in parallel. Every test that touches the shared home takes one lock |

| Run | Commit / tag | Result |
|---|---|---|
| [49129831441](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49129831441) | `29b03d4` | success - host tests compile the daemon changes before any tag exists |
| [49130125958](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49130125958) | `infinite-v0.1.5` (first cut) | **failure** - `auto_jb_writes_the_file_the_engine_reads`, the parallel-file race. The tag was deleted instead of publishing over it |
| [49130655343](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49130655343) | `c8109a7` | success - host tests, with one lock around every test that shares a home |
| [49130961576](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49130961576) | `infinite-v0.1.5` (second cut) | success - host tests and both ABI builds; published the route engine tarballs |
| [49131463416](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49131463416) | `9ac8849` | success - the app stages the new tag: unit tests, both APKs, pinned digests verified |
| [49131463478](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49131463478) | `9ac8849` | **failure then success** - API 34 failed `PtyTest` with `engine never answered /api/info`; API 36 passed. Rerun green on both. The cause was in the test: it slept before the stop, so `start()` adopted a dying engine. Kept here because it happened |
| [49133398569](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49133398569) | `ca81e74` | success - the emulator matrix with the `PtyTest` fix, API 34 and API 36 |
| [49134079133](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49134079133) | `app-v1.9.3` | success - the tag build published both APKs |
| [49134079271](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49134079271) | `app-v1.9.3` | success - the tag's own emulator matrix |

### The app

`app-v1.9.3`, published by run
[49134079133](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49134079133):
`app-release.apk` 98,271,112 B
`886f14ba33c221274b6b1f75931bc0275cbacd1176aa0f6aec432ea390945eff`, and
`app-release-x86_64.apk` 98,505,480 B
`33e72272284c5aba75c02b14757a4e8b3bb811fe1db3c36cf692f2e1f7086e85`.
Installed over 1.9.2 in 4,982 ms; the daemon on the phone answered
`"version": "0.1.5"` on the first panel read.

### Artifacts

`infinite-v0.1.5`, published by run
[49130961576](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49130961576).
The `wireproxy` members are byte-identical to `infinite-v0.1.4`; only the daemon
changed.

| Asset | Bytes | SHA-256 |
|---|---|---|
| `oc-infinite-android-aarch64.tar.gz` | 8,482,904 | `b46cea0a6c263807b068fdf881166fddadc8a81083c6ab8ede229abf197e9e06` |
| `oc-infinite-android-x86_64.tar.gz` | 9,271,677 | `ceccd7331592018151d2cae88650c7b0b441da779bc059c0383ff19eebd68a55` |

Inside the tarballs, downloaded from the release and hashed here:

| Member | Bytes | SHA-256 |
|---|---|---|
| `liboc_infinite_exec.so` (arm64) | 10,896,376 | `0764bdf1108e3c79509bbca1dad95fc426bc7a8c0f14edf6d6a8c4c6da6284fc` |
| `liboc_infinite_exec.so` (x86_64) | 12,116,168 | `2ebaa2ad8648a93950b6d960e37bfb410bd18ec0d3f21b357f6a940c2e40f415` |
| `libwireproxy_exec.so` (arm64) | 10,158,204 | `7ec8ebb1bc05c479018450b90464b24b28650904394c5dbf5c0d4ea31359b893` |
| `libwireproxy_exec.so` (x86_64) | 10,895,484 | `2d895073da8af0b23b76c8e451a1cecef2e5b490693ec43fcaac0c718ac4de6a` |

`.github/scripts/fetch-engine.sh` pins `infinite-v0.1.5` and both tarball
digests, so an app build that names the tag without those bytes fails.

## 1.9.2 - the hardware pass pays for itself

1.9.1 was the first build with the route engine to run on a phone. It worked
(the panel, URnetwork, a real free-limit rotation and resume, the tile, the
notification action) and it had four defects that no emulator row was going to
show. This release is those four, and nothing else.

| Fix | What went wrong on the phone |
|---|---|
| Diagnostics off the UI thread | `Copy diagnostics` ran the daemon HTTP call on the click thread, so the bundle was `NetworkOnMainThreadException`. It is a suspend call on `Dispatchers.IO` now, and a view-model function owns the clipboard write |
| The setup page asks for state | `openSetup()` refreshed the tunnel rows and never the daemon, so the page read `Route engine: missing` with the daemon up |
| `Use Auto` sets the mode | Auto-rotate took the busy flag, and the `setInfiniteMode` behind it returned at its guard on the same thread. Both calls run in one coroutine now, and the panel opens so the route is visible while it connects |
| Stop while busy | The button was disabled whenever the panel was busy, which is exactly when a 240-second switch needs cancelling |

The phone run also produced two route findings that this release does not
pretend to fix: WARP does not connect on that network (one switch recorded
`WARP ok:false`, another reported `WARP connected` with no exit address), and a
failed Auto switch leaves the engine on a direct connection while the daemon's
`lines` stay empty, so the panel has no reason to show. Both are recorded in
`docs/DEVICE-RESULTS.md` and both need the engine side, not this APK.

| Run | Commit / tag | Result |
|---|---|---|
| [49124355781](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49124355781) | `d54f569` | success - the three page/thread fixes compile, unit tests pass, both APKs |
| [49125401035](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49125401035) | `52d25d5` | success - adds the Stop fix; unit tests and both APKs |
| [49125400940](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49125400940) | `52d25d5` | success - the emulator matrix (API 34 and API 36) |
| [49126468288](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49126468288) | `app-v1.9.2` | success - the tag build published both APKs, `CN=OC Infinite`, route-engine digests verified |
| [49126468304](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49126468304) | `app-v1.9.2` | **failure then success** - the first attempt reported 30/30 tests passed on API 36 and then a screenshot step failed: `adb logcat -d` exited 255. Rerun green; the failure is kept here because it happened |

### Artifacts

Route engine `infinite-v0.1.4` is unchanged; this release touches only the app.

`app-v1.9.2`, published by run
[49126468288](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49126468288):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 98,269,064 | `0b4df72e97551a3dbe2a8177e4433a8c785e3bc73f1cb5c2ac4dd421d319531f` |
| `app-release-x86_64.apk` | 98,503,776 | `84e95f638aa0682c9b275caebbb9b925b75b88a7f6d20b7242d82b5d9cf7bbb0` |

Package `1.9.2`, versionCode 16; certificate `CN=OC Infinite` (SHA-256
`3aa6e85928f43d51c154c60a34ac07d3995abe3e2c5095e2be286f1745f856e8`), installed
over 1.9.1 on the phone with `adb install -r`. The digest the phone installed is
the digest GitHub reports for the asset, not a local rebuild.

### On hardware

Installed over 1.9.1 in place on the OnePlus 11R. The setup page read
`Route engine | in this build`, and `Copy diagnostics` produced a 5,805-character
bundle with `state`, `options`, `history`, `lines`, `agentsMd`, `paths`,
`providers` and both log tails. **Stop** reported `enabled=true` during a live
switch. URnetwork connected and rotated (`45.79.212.227` to `104.167.25.196`).
WARP is still unconfirmed on that network. The rows are in
[`DEVICE-RESULTS.md`](DEVICE-RESULTS.md).

## 1.9.1 - Change IP from the shade

A phone reaches for a control beside another app, not inside this one. 1.9.1
puts the desktop's **Change IP** in the Quick Settings shade and on the engine's
ongoing notification, and both run exactly the `POST /new-ip` the panel runs.

`InfiniteActions` is the shared half: the two action ids, the words the tile
shows for a given `/state`, and the sentence a daemon answer becomes. All pure
functions of JSON, so eight JVM tests pin the cases that matter - a build with no
route engine, a stopped engine, a rotation in flight, a recovery, the mode and
address line, and a refusal staying a refusal.

The tile is a view, never a supervisor: it repaints from `/state` on
`onStartListening` and deliberately does not start the daemon, because
`EngineService` already restarts it every 30 s and a tile that spawned a process
would leave one nothing watches. The notification action is handled by
`EngineService` itself; when the service is not supervising an engine it still
runs the call, leaves a low-importance **Route** notification with the answer and
stops, so no started service outlives its job.

No home-screen widget: a widget can only redraw while a process is alive, and
this app's state lives in a daemon that stops with it, so a widget would show a
route that can no longer be confirmed.

| Run | Commit / tag | Result |
|---|---|---|
| [49103408173](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49103408173) | `9ed7fcc` | success - **179 unit tests** (8 new for the tile and the action) and both APKs |
| [49103785463](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49103785463) | `app-v1.9.1` | success - the tag build published both APKs, `CN=OC Infinite`, both route-engine digests verified, and the release body it wrote carries only the 1.9.1 section |
| [49103785527](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49103785527) | `app-v1.9.1` | success - the emulator matrix (API 34 and API 36) on the tag commit |
| [49103782510](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49103782510) | `c4826a9` | success - every run id cited in this file is green |

The tag run also exercised the release-body change from 1.9.0's own commit: the
body it published has one `# OC Infinite 1.9.1` heading and none of the 1.9.0
text, which is what the `awk` in `android.yml` is for.

### Artifacts

Route engine `infinite-v0.1.4` (unchanged from 1.9.0, published by run
[49100941899](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49100941899)):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `oc-infinite-android-aarch64.tar.gz` | 8,482,443 | `90ce03cc49403f84a37a537a42d1216090da582719c71eee7466846a1b7e0eb6` |
| `oc-infinite-android-x86_64.tar.gz` | 9,269,424 | `d9ef5b52d3f36b6e23b8e736ce82f279f7236dce6351ac299720fb6ceace6461` |

`app-v1.9.1`, published by run
[49103785463](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49103785463):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 98,267,184 | `5cc6af7f432849e897d5d479cda6d255b657110ad6a57d4529029b232406ed73` |
| `app-release-x86_64.apk` | 98,501,896 | `5a7c02553ca4de9c305639eb046d49af333b513df39e7ea393f7159aab624ea6` |

Both route engines and both `wireproxy` members are byte-identical to the
`infinite-v0.1.4` tarballs (`93f5593b…`, `f9f95bf2…` for the daemons;
`7ec8ebb1…`, `2d895073…` for wireproxy).

Package `1.9.1`, versionCode 15; the certificate is still `CN=OC Infinite`
(SHA-256 `3aa6e85928f43d51c154c60a34ac07d3995abe3e2c5095e2be286f1745f856e8`), so
it installs over 1.9.0 without an uninstall. `releases/latest` reports
`app-v1.9.1`, and GitHub's own asset digests match the hashes above
(`sha256:5cc6af7f…ed73` for arm64, `sha256:5a7c0255…4ea6` for x86_64), which is
the server agreeing with the bytes rather than a note repeating itself.

### On hardware

The tile and the notification action were tapped on the OnePlus 11R on
2026-12-13, and both ran a real `POST /new-ip`: `click-tile` added `20:20 failed`
and `20:21 158.46.196.212` rows with no touch input, and tapping **New IP** in
the shade added `20:22 failed`. The same pass found two page defects, which is
what 1.9.2 is for. Every row, including the ones that were not run, is in
[`DEVICE-RESULTS.md`](DEVICE-RESULTS.md).

## 1.9.0 - the desktop surfaces that fit in a phone

1.8.3 closed the gap around the route. 1.9.0 copies the rest of the desktop's
Infinite bar, and where the desktop depends on a program an APK cannot carry, it
uses the app that replaces it.

Auto JB is `infinite-core`'s `agents_md`, exposed rather than reimplemented: the
daemon writes `<data>/agents-md/AGENTS.md`, refreshes it on a preset change, and
`POST /agents-md` runs the dialog's six actions (`enabled`, `content`, `reset`,
`preset`, `save`, `delete`), each answering the whole state. The app half is the
part the desktop got from `service_env()`: the engine is started with
`OPENCODE_INFINITE_AUTO_JB_FILE` and the same `OPENCODE_CONFIG_CONTENT`, so the
instruction loader drops the project and global `AGENTS.md` while the file has
text, and the free hosted models carry their real context windows (262,144 /
490,000 / 305,000) instead of the engine's smaller assumption.

The provider lanes are `ensure_providers()` at daemon start. The profile is
`include_str!` of the desktop's `provider-profile.json` inside `infinite-core`,
so DeepAI and OmniRoute are written into `opencode.json` with no asset and
survive the next run; `/providers` reports and saves their keys. The DeepAI
browser login stays desktop-only - it shells out to `xdg-open`/`rundll32`.

`GET /diagnostics` answers the live state, every saved option, the ten-entry
change history, the daemon's own 24-line status ring, both lanes and the host
paths. The panel copies that plus both log tails.

Ported app-side behaviour: the desktop's 20-second health pass with the
two-minute repair floor and its "only while Auto-rotate is off" rule; the
first-run page; **Full status detail** and **Advanced** as saved settings. Tor
runs through Orbot's SOCKS5 port when Orbot answers on 9050, and the Android VPN
apps are listed, opened and explained instead of offered as modes.

| Run | Commit / tag | Result |
|---|---|---|
| [49100585943](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49100585943) | `59097bc` | success - host tests **10 passed** (Auto JB writing the file the engine reads, the preset round trip, `/diagnostics` carrying the state and the lines, the lanes surviving a second run) and both ABI daemon builds |
| [49100941899](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49100941899) | `infinite-v0.1.4` | success - host tests, both ABI builds, published the route engine assets |
| [49101477297](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49101477297) | `63ffe2f` | success - **171 unit tests**, both APKs, `route engine <- infinite-v0.1.4` for both ABIs |
| [49101837997](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49101837997) | `app-v1.9.0` | success - the tag build published both APKs, `CN=OC Infinite`, both route-engine digests verified |
| [49101838121](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49101838121) | `app-v1.9.0` | success - the emulator matrix (API 34 and API 36) on the tag commit |

One red run is part of the record.
[49100586531](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49100586531)
failed on the commit before the fix: the new initial state called
`RouteExtras.installed(app)` from `initialState()`, where `app` is the
constructor parameter and not a property, so Kotlin resolved nothing
(`Unresolved reference 'app'`, AppViewModel.kt:164-165). `53b8b57` uses
`getApplication<Application>()`, which is what a ViewModel is supposed to use,
and the same 171 tests pass at 49101477297.

### Artifacts

Route engine `infinite-v0.1.4`, published by run
[49100941899](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49100941899):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `oc-infinite-android-aarch64.tar.gz` | 8,482,443 | `90ce03cc49403f84a37a537a42d1216090da582719c71eee7466846a1b7e0eb6` |
| `oc-infinite-android-x86_64.tar.gz` | 9,269,424 | `d9ef5b52d3f36b6e23b8e736ce82f279f7236dce6351ac299720fb6ceace6461` |

`app-v1.9.0`, published by run
[49101837997](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49101837997):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 98,261,292 | `da883ff16c999a856430a81b3d4a2fd26903d58f9ff0cc4a06d4b4b9d139255c` |
| `app-release-x86_64.apk` | 98,496,004 | `8ef76c77e07febe51f6e52d333a8ae2c10c135292c0f60dd8b4c5720cb78a831` |

Both daemons inside the APKs are byte-identical to the published
`infinite-v0.1.4` tarballs, and so are both `wireproxy` members:

| Member | Bytes | SHA-256 |
|---|---|---|
| `lib/arm64-v8a/liboc_infinite_exec.so` | 10,893,560 | `93f5593b6fc8d16c164c04df6613205c6dfca02e6d5825696c455b96f8ecae73` |
| `lib/x86_64/liboc_infinite_exec.so` | 12,111,816 | `f9f95bf250182bd431c964910914846bf4ea3f4597ed7b00be6d31180d54ec68` |
| `lib/arm64-v8a/libwireproxy_exec.so` | 10,158,204 | `7ec8ebb1bc05c479018450b90464b24b28650904394c5dbf5c0d4ea31359b893` |
| `lib/x86_64/libwireproxy_exec.so` | 10,895,484 | `2d895073da8af0b23b76c8e451a1cecef2e5b490693ec43fcaac0c718ac4de6a` |

`releases/latest` reports `app-v1.9.0`. Package `1.9.0`, versionCode 14; the
certificate is still `CN=OC Infinite` (SHA-256
`3aa6e85928f43d51c154c60a34ac07d3995abe3e2c5095e2be286f1745f856e8`), so it
installs over 1.8.3 without an uninstall.

### Not yet on hardware

The OnePlus 11R is still detached. The emulator matrix (171 unit tests, API 34
and 36), the JVM tests and the ten daemon host tests are green, but Auto JB
reaching a real model, a real DeepAI or OmniRoute answer, Orbot's SOCKS5 on a
phone, the health pass against a dropped Wi-Fi and the lanes after a restart have
not been run on hardware. `docs/DEVICE-CHECKLIST.md` carries the six rows.

## 1.8.3 - the doctor, the change history and a list from a URL

1.8.2 made the panel tell the truth about what it could run. 1.8.3 adds the three
desktop controls that a phone can genuinely use and would otherwise miss, and
leaves out the ones that need a keyboard or a second program.

`POST /fix` is the desktop's doctor: `check_ip` runs first and answers with the
exit address, restarting only a tunnel that is gone, so a route that works is
never given a new address for no reason. When nothing answers the repair takes
the rotation lock and follows the person's choice - Auto when `autoRoute` is set,
otherwise the route picked by name, so a working URnetwork login is not swapped
for WARP because the Wi-Fi blinked.

The change history lives in the daemon, not the app: Android can kill the app
between a rotation and the next launch, and the daemon is the party that performs
the change. `$HOME/.local/state/opencode-infinite/history.json`, ten at most,
newest first, `{at, mode, ok, ip}`; `/state` carries it.

`POST /fetch-list` hands a pasted URL to the engine's `fetch_list`, which accepts
only `http`/`https`, caps the body at 2 MB and gives up after 10 s. The app
appends what arrives to the proxy box, shows it, and saves it with the box.

The daemon's host tests grew from four to six: the ring that keeps the newest ten
changes and `/state` carrying them, and `fetch_list` refusing a `file://` URL.
The JVM test reads the history back through `InfiniteState.fromJson`.

| Run | Commit / tag | Result |
|---|---|---|
| [49095566862](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49095566862) | `ac579ac` | success - host tests **6 passed**, including the history ring and the URL refusal, and both ABI daemon builds |
| [49096272382](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49096272382) | `76dcd50` | success - 166 unit tests and both APKs after the test fix below |
| [49096805985](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49096805985) | `infinite-v0.1.3` | success - host tests, both ABI builds, published the route engine assets |
| [49097585140](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49097585140) | `4a57964` | success - unit tests and both APKs on the commit the tag points at, `infinite-v0.1.3` pinned |
| [49097587789](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49097587789) | `app-v1.8.3` | success - the tag build published both APKs, `CN=OC Infinite`, `route engine <- infinite-v0.1.3` for both ABIs |

One red run is part of the record.
[49095559069](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49095559069)
failed on the commit before the fix: the new JVM test called
`assertNull(route.history[1].ip, "message")`, but JUnit 4 takes
`(message, object)`, so the message was asserted as the value. The production
code was correct - the daemon and its host tests were green in the same commit.
`76dcd50` swaps the arguments, and 166 tests pass at 49096272382.

### Artifacts

Route engine `infinite-v0.1.3`, published by run
[49096805985](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49096805985):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `oc-infinite-android-aarch64.tar.gz` | 8,303,605 | `02bbd500b004f4f2b1ba71f398d8fbbe81d6494ecdc3c250096f0780f530b407` |
| `oc-infinite-android-x86_64.tar.gz` | 9,067,385 | `e4bb868279a878050a0fa7fb4170df6fee91fcd6a6c78902cfd550d62c1366c4` |

`app-v1.8.3`, published by run
[49097587789](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49097587789):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 98,046,164 | `e443505e0ca8fc72d260e1d2af6ed3213cf6df2c841536b7dfe5c22f62b932d0` |
| `app-release-x86_64.apk` | 98,255,584 | `df350084a29caa2c60c782fbb816d9a1cd197985ee4951205c1e3b99e9cc5f72` |

Both daemons inside the APKs are byte-identical to the published
`infinite-v0.1.3` tarballs:

| Member | Bytes | SHA-256 |
|---|---|---|
| `lib/arm64-v8a/liboc_infinite_exec.so` | 9,626,744 | `14398ef8541e141602538edc37af2c83d1f81ad996265a426757ec149d1292c0` |
| `lib/x86_64/liboc_infinite_exec.so` | 10,760,768 | `063ae23b756b5f75fe93c910b8c8d5f7573778d6dd6890de6b17eb279ce56b01` |

`releases/latest` reports `app-v1.8.3`. Package `1.8.3`, versionCode 13; the
certificate is still `CN=OC Infinite` (SHA-256
`3aa6e85928f43d51c154c60a34ac07d3995abe3e2c5095e2be286f1745f856e8`), so it
installs over 1.8.2 without an uninstall.

### Not yet on hardware

The OnePlus 11R is still detached. The emulator matrix (166 unit tests), the JVM
tests and the six daemon host tests are green, but **Fix connection** against a
real dropped tunnel, a real list download and the history surviving a process
kill have not been run on a phone. `docs/DEVICE-CHECKLIST.md` carries the rows.

## 1.8.2 - the panel, and the switch that was wired to the wrong option

1.8.1 shipped a recovery nobody could turn off. The Infinite panel's
Auto-rotate switch carried `autoRoute`, the flag that only records that Auto
picked the route in use; the flag that arms the watcher is `auto`, and it had no
surface at all. The route list had the mirror-image problem: it offered Psiphon,
Lantern and Tor, which need a tunnel program only the desktop installer ships,
and hid URnetwork, Proxy and SOCKS5, which this build can run.

1.8.2 fixes both and closes the option surface: exit country, fast mode,
addresses per rotation with keep-rotating, the change-IP URL, the proxy and
SOCKS5 lists, the WARP engine choice, reinforced WARP, goal recovery and
forget-used-addresses now sit under **More options**; the state card shows token
totals. The daemon reports those options in `/state`, adds `/clear-burned`, and
its host tests assert the keys and the stored forms. A JVM test reads a full
payload back through `InfiniteState.fromJson`.

| Run | Commit / tag | Result |
|---|---|---|
| [49091658270](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49091658270) | `89402ec` | success - unit tests, including `InfiniteStateTest`, and both APKs with `infinite-v0.1.1` still pinned |
| [49092206541](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49092206541) | `9528417` | success - host tests **4 passed**, including the `/state` key contract and `clearBurned`, and both ABI daemon builds |
| [49092757118](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49092757118) | `infinite-v0.1.2` | success - host tests, both ABI builds, published the route engine assets |
| [49093694120](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49093694120) | `e622a20` | success - unit tests and both APKs on the commit the tag points at, `infinite-v0.1.2` pinned |
| [49093697934](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49093697934) | `app-v1.8.2` | success - the tag build published both APKs, `CN=OC Infinite`, both route binaries asserted |

### Artifacts

Route engine `infinite-v0.1.2`, published by run
[49092757118](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49092757118):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `oc-infinite-android-aarch64.tar.gz` | 8,116,523 | `539827f84a6f4fb378c6776b61496e7048533b7b69515a3a1e2522d8ac3b6c11` |
| `oc-infinite-android-x86_64.tar.gz` | 8,857,056 | `6e0d5ed357144f15ad0322118cc62f205c16196473df25e542d34a8652f2283b` |

`fetch-engine.sh` pins both digests, so the APK build fails on a byte that does
not match what that run produced.

`app-v1.8.2`, published by run
[49093697934](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/49093697934):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 97,850,028 | `1e04df48b3b2a9b8582159edf3620b0eb2b7600f504b85a110d6a1790a0b0c6c` |
| `app-release-x86_64.apk` | 98,035,920 | `6546e53d6336c843fffdb11e917b58423d07c8e1eb47df8c0f2518635eb0d475` |

The daemon inside the arm64 APK (`lib/arm64-v8a/liboc_infinite_exec.so`) is
byte-identical to the `liboc_infinite_exec.so` in the published
`infinite-v0.1.2` tarball: SHA-256
`6523516d11056454838fd6a683dc64f2feb412b81fb5f3299521f16b78eef1c6` (9,191,672
bytes).

`releases/latest` reports `app-v1.8.2`. Package `1.8.2`, versionCode 12; the
certificate is still `CN=OC Infinite`, so it installs over 1.8.1.

### Not yet on hardware

The OnePlus 11R is still detached. The emulator matrix, the JVM tests and the
daemon host tests are green; a real free limit, a real rotation, the Auto-rotate
switch in both positions, and the URnetwork, Proxy and SOCKS5 routes have not
been run on a phone. `docs/DEVICE-CHECKLIST.md` carries the rows.

## 1.8.1 - recovery when the app missed the event

The 1.8.0 watcher recovered a free limit only while it was reading a live
event. Android can freeze or kill the app process and the daemon with it,
leaving the failed step on the last message with nothing left to act on it.
1.8.1 adds `POST /recover` to the daemon, an app-side check for the typed
`provider.free-limit` message (once per 30 minutes, only when Auto is on and
the failure is under 30 minutes old), a 30-second daemon health check in the
engine service, and host tests for the resume contract. The same tests caught
the curl shim completing `-w %{http_code}` too late for the status-only checks
PROXY and SOCKS use.

| Run | Commit / tag | Result |
|---|---|---|
| [48996412020](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48996412020) | `86ce0b6` | success - unit tests, including the recovery rule and `error.type` parsing, and both APKs |
| [48996419359](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48996419359) | `86ce0b6` | **failure** - host test: `curl_fetch` returned the raw `%{http_code}` because the substitution lived in the shim |
| [48996825147](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48996825147) | `8f777b2` | success - host tests and both ABI daemon builds; the write-out is completed inside the tested fetch |
| [48997255931](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48997255931) | `infinite-v0.1.1` | success - host tests, both ABI builds, published the route engine assets |
| [48997828043](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48997828043) | `50033a3` | success - unit tests and both APKs with `infinite-v0.1.1` pinned |
| [48998140220](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48998140220) | `app-v1.8.1` | success - the tag build published both APKs, `CN=OC Infinite`, both route binaries asserted |
| [48998140251](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48998140251) | `app-v1.8.1` | success - the tag commit's device matrix, **31 tests per API, 0 failures, 1 skip** |

### Artifacts

`app-v1.8.1`, published by run
[48998140220](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48998140220):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 97,823,132 | `848b5e48103329a8bcc6a41de3122999889ffa2399fc79d44291cfa2ddc47a01` |
| `app-release-x86_64.apk` | 98,004,760 | `c8d63f2acfcf7ad9ab41a22b484360476a7edbaae770263e03cae885947ebda1` |

The daemon inside the arm64 APK (`lib/arm64-v8a/liboc_infinite_exec.so`) is
byte-identical to the `liboc_infinite_exec.so` in the published
`infinite-v0.1.1` tarball: SHA-256
`7be8e77793bb0e15e0ffd2368bc82e7d9740b79a96c7825d76dce355932b635f`.

`releases/latest` reports `app-v1.8.1`. Package `1.8.1`, versionCode 11; the
certificate is still `CN=OC Infinite`, so it installs over 1.8.0.

### Not yet on hardware

The OnePlus 11R was disconnected for this release too. Cold start, font and
landscape, the terminal and the nine-minute screen-off soak remain valid for
1.7.1 and are unaffected by the route engine, but rotation, `New IP`, a real
free limit and the backgrounded-recovery path have not been run on a phone.
`docs/DEVICE-CHECKLIST.md` carries the steps, including **Limit after a
freeze**; until they are recorded, 1.8.1 is emulator- and host-tested only.

## 1.8.0 - the route engine on the phone

1.7.1 could not rotate anything: the engine bundle had no Infinite code in it.
The rotation lives in the desktop's Electron main process and in `infinite-rs`,
an addon that was never built for Android. 1.8.0 wraps `infinite-core` in
`native/oc-infinite`, ships it and `wireproxy` as `lib*_exec.so`, and starts the
engine with `HTTP_PROXY` pointing at the daemon's gate.

| Run | Commit / tag | Result |
|---|---|---|
| [48988004846](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48988004846) | `4b15560` | success — `infinite-core` daemon and `wireproxy` cross-compiled for both ABIs, ELF machine and `NEEDED` asserted |
| [48988304337](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48988304337) | `infinite-v0.1.0` | success — published `oc-infinite-android-{aarch64,x86_64}.tar.gz` |
| [48988748760](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48988748760) | `d008787` | **failure** — a dropped newline in `Prefs.kt` and a missing import; compile errors, not product defects |
| [48989104294](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48989104294) | `9d179aa` | success — the APK carries `liboc_infinite_exec.so` and `libwireproxy_exec.so`, tarballs pinned by digest |
| [48989671889](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48989671889) | `2cd829b` | **failure** — device: the daemon's `engine` flag was read before Node bound the port |
| [48990109097](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48990109097) | `1f3922b` | **failure** — the same flag race, plus the terminal scroll test raced a 40-line loop |
| [48990814579](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48990814579) | `fa621bb` | success — unit tests and both APKs, both route binaries asserted |
| [48990814552](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48990814552) | `fa621bb` | success — **31 tests per API, 0 failures, 1 skip** (`RealProviderTest`) |
| [48990814590](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48990814590) | `fa621bb` | success — `check-evidence.sh` on the docs |
| [48992090700](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48992090700) | `app-v1.8.0` | success — the tag build published both APKs, `CN=OC Infinite`, both route binaries asserted |
| [48992090728](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48992090728) | `app-v1.8.0` | success — the tag commit's own device matrix, **31 tests per API, 0 failures, 1 skip** |

`InfiniteDaemonTest` is the new contract, on both APIs: start the engine, wait
for `/api/info`, then require `/health`, the gate's `CONNECT` tunnel to a
loopback echo server, executable links for `wireproxy` and
`wireproxy-linux-{arm64,x64}`, `warp` reported ready by the core, a mode that is
not the `$undefined` sentinel, and an options round-trip that sticks.

### Artifacts

`app-v1.8.0`, published by run
[48992090700](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48992090700):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 97,815,912 | `dcd4c7458a24c3c68bf4676f002e93fd62a0b061251d7142cdcad4d46d8b3201` |
| `app-release-x86_64.apk` | 97,997,444 | `d90bf1b47007457624bd02ea9e0007de5684d4297430058c65b913f09a2c293a` |

`releases/latest` reports `app-v1.8.0`. The certificate is still
`CN=OC Infinite`; the APK grew by about 8 MB because it now carries
`liboc_infinite_exec.so` and `libwireproxy_exec.so` for its ABI.

### Not yet on hardware

The OnePlus 11R was disconnected for this release. Cold start, font and
landscape, the terminal and the nine-minute screen-off soak remain valid for
1.7.1 and are unaffected by this change, but rotation, `New IP` and a real
free-limit recovery have not been run on a phone. `docs/DEVICE-CHECKLIST.md`
carries the steps; until then this release is emulator-verified only.

## 1.7.1 — credentials, a bounded log, a real signature

Three things were still open after 1.7.0: the engine handed its own credentials
to commands the model ran, the log could grow while the engine ran, and every CI
run generated a fresh debug keystore so an update needed an uninstall.

| Run | Commit / tag | Result |
|---|---|---|
| [48973065051](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48973065051) | `engine-v0.3.0` | success — the patched engine built, booted and published |
| [48972736585](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48972736585) | `3198eac` | success — the release APK reports `CN=OC Infinite` |
| [48973503152](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48973503152) | `09252bc` | **failure** — device: two test flakes on API 34, not product defects |
| [48974242442](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48974242442) | `f4ca6fb` | success — the two flakes fixed |
| [48974242470](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48974242470) | `f4ca6fb` | success — device matrix, both APIs |
| [48974399068](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48974399068) | `496ef1c` | success — the credential test compiles and the APK is signed |
| [48974398956](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48974398956) | `496ef1c` | success — **23 tests per API, 0 failures, 1 skip**, including the credential test |
| [48975325285](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48975325285) | `app-v1.7.1` | success — the tag build published both APKs, signed `CN=OC Infinite` |
| [48975325338](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48975325338) | `app-v1.7.1` | success — the tag commit's own device matrix, both APIs |

### Artifacts

`app-v1.7.1`, published by run
[48975325285](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48975325285):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 89,700,698 | `15b66fbaf82e607fae6202e068ad3f06be1ad06174f5bae76c927b5656ebdd82` |
| `app-release-x86_64.apk` | 89,153,684 | `822fc9fa10d912b497afc523464e8cdfee5331f0033d2311e47cac1c69f241f7` |

`releases/latest` reports `app-v1.7.1`. The APK certificate is
`CN=OC Infinite, O=OC Infinite, C=IN`, asserted by the build from 1.7.1 on.

### Post-release proof: the layout contract and a startup budget

Two claims had no run behind them: that the interface survives a large font and
landscape, and that engine startup cannot silently regress. Both are tests now.

| Run | Commit | Result |
|---|---|---|
| [48980472940](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48980472940) | `81c9e52` | success — unit tests and both APKs |
| [48980472934](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48980472934) | `81c9e52` | success — **26 tests per API, 0 failures, 1 skip** |

`LayoutContractTest` renders the connect screen at 411x891 dp, at 200% font, and
at 891x411 dp through `DeviceConfigurationOverride`. Every control must exist,
scroll into view, and keep a 44 dp touch height. Three tests, 1.6-3.0 s each, on
both APIs. To render a screen without booting an engine, `AppViewModel` gained an
`autoProbe` flag; the app's default still probes and starts.

`EngineBootTest` measures start to `/api/info` and fails past 90 s. Observed
inside the suite: **2,133 ms on API 34 and 2,130 ms on API 36**. That is a warm
start - an earlier test in the same class has already unpacked and started the
engine - so the budget, not the number, is what covers the first unpack.

Hardware run (2026-12-12, OnePlus 11R, Android 17): 1.7.1 installed after the
documented one-time uninstall, cold start **2,361 ms** and warm **2,207 ms** to
the first HTTP answer, 200% font and landscape keep both actions reachable, light
and dark both render, the terminal runs `bash-5.3` commands, in-place reinstall
succeeds, and the engine still answered after nine minutes with the screen off.
[`DEVICE-RESULTS.md`](DEVICE-RESULTS.md) has the table and screenshots. Not run on
hardware: the agent loop and reply notification (no provider key), battery
discharge (USB-powered during the pass) and a reboot cycle.

[`DEVICE-CHECKLIST.md`](DEVICE-CHECKLIST.md) remains the instrument for the next
release: install and update, largest font, landscape, dark and light, terminal
resize, background delivery, idle battery, storage growth, reboot,
update-over-install.

### The engine no longer hands out its credentials

`Shell.create` spread `process.env` into every bash the model ran, so a prompt
injection in a repository only needed `printenv`. The engine build now patches
that to a name-based denylist — `*_KEY`, `*_TOKEN`, `*_SECRET`, `*_PASSWORD`,
`*_PASSWD`, `*_CREDENTIAL` and `OPENCODE_PASSWORD` — and fails if upstream moves
the code, so an unpatched engine cannot ship quietly.

The interactive terminal is a separate node-pty path, so a person typing still
has their own environment.

Proven twice: the engine workflow greps the regex out of the built bundle, and
`AgentLoopTest.shellToolDoesNotInheritTheEnginesCredentials` plants a sentinel
provider key, asks the mock model to run `env` through the shell tool, and
asserts that neither the sentinel nor the engine's local password appears while
`PATH` does (8.9 s on API 34, 13.1 s on API 36).

### The log is bounded while the engine runs

Rotation at start existed; nothing capped the file in between. A pump thread now
drains stdout and trims to the last 1 MB at a line boundary once the file passes
2 MB, reopening the stream after truncation so the next write does not land at a
stale offset. `EngineLogTest` covers the cut.

### The release is signed with a project key

A 4096-bit key held in repository secrets, decoded before `assembleRelease`, and
`apksigner` fails the build unless the certificate says `CN=OC Infinite`. The
release page appends the signature the run actually produced. Installing 1.7.1
over 1.7.0 needs one uninstall, because 1.7.0 was debug-signed.

### Two test flakes, both fixed here

- `ConnectScreenTest` asserted during the activity's loading frame:
  `waitForIdle` returns before the hero exists. Each test now waits for the
  screen (20 s) instead of for idleness.
- `MessageCopyTest` read the system clipboard back. From Android 10 that returns
  null to a window that is not focused, so API 36 passed and API 34 failed on the
  same code. It now injects a fake clipboard and checks the text the app hands
  over.

## 1.7.0 — branch `fix/audit-r1`

Fifty-three findings from a read-only audit (`builds/audit/CONSOLIDATED.md`) are
fixed one area per commit. Each commit gets its own `android` run, and the next
one does not start until the previous one is green. Red runs are listed too.

| Run | Commit | Result |
|---|---|---|
| [48966048286](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48966048286) | `b3f6f54` | success — terminal: queued size and early input, alt screen kept out of history, `ED 3`, DEL backspace |
| [48966680475](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48966680475) | `a415768` | success — chat: fixed cursor direction, stable merge key, single-flight send, follow-tail |
| [48967006628](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48967006628) | `4e3c743` | success — pairing confirmation, sealed tokens with migration, durable sign-out |
| [48967312529](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48967312529) | `f56ad5f` | **failure** — `EmbeddedEngine.kt:175` called `Process.pid()`, which is not in the Android compile stub |
| [48967553485](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48967553485) | `8613caa` | success — the pid now comes from `/proc/<pid>/task/<pid>/children` |
| [48967886104](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48967886104) | `05f9abb` | success — reduced motion re-read on resume, removal confirmation, 44 dp targets |
| [48968242896](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48968242896) | `5c95aff` | **failure** — a test still asserted that only `127.0.0.1` counts as loopback |
| [48968513205](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48968513205) | `80eca49` | success — all of 127/8 is loopback, `*.localhost` is not |
| [48968811816](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48968811816) | `730c7c2` | success — pinned engine digests, vendored CA, docs job runs |
| [48969095898](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48969095898) | `88a5266` | success — code-block 44 dp targets, markdown render tests compile |
| [48969496405](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48969496405) | `58315b0` | success — search responses are generation-guarded |
| [48969824048](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48969824048) | `ed3c7be` | success — the merge commit builds |
| [48969824101](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48969824101) | `ed3c7be` | **failure** — device matrix: `MessageCopyTest` still looked for the pre-rename `COPY` label |
| [48970719041](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48970719041) | `abd3ea0` | success — the label is matched by prefix and every failure now prints the semantics tree |

### Device matrix

The matrix ran on `abd3ea0`, the commit this release is built from. The release
tag adds documentation only; no app source differs.

| API | Result |
|---|---|
| 34 | success — **22 tests, 0 failures, 0 errors, 1 skip** |
| 36 | success — **22 tests, 0 failures, 0 errors, 1 skip** |

Run [48970719202](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48970719202).
`RealProviderTest` skips itself when the free hosted model refuses the runner's
IP; it reports SKIPPED rather than passing on an empty answer.

Suite: `AgentLoopTest`, `BatteryTest`, `ConnectScreenTest`, `EngineBootTest`,
`MarkdownRenderTest`, `MessageCopyTest`, `NotificationTest`, `PtyTest`,
`RealProviderTest`, `ShippedToolsTest`, `StorageTest`, `TerminalFlowTest`.

`TerminalFlowTest` asserts more than a painted row: after a resize `stty size`
reports the requested 30x100 grid, scrollback holds the lines that left the
screen, `ED 3` empties it, and a backspace byte deletes a character through the
real socket. `MarkdownRenderTest` renders a twelve-column table, a
10,000-character code line and a fence inside a list.

### Artifacts

`app-v1.7.0`, published by run
[48971274638](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48971274638):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 89,699,738 | `f3afedb66d1725bf9d20c47b0487ef523443546a01219572a18c7677cbb9f874` |
| `app-release-x86_64.apk` | 89,152,724 | `b48fc42d8826ea19f251b72b383d9140ca7ec887a192b421f10a5f9c7a2a894c` |

Both are debug-key-signed sideload builds. `/releases/latest/download/app-release.apk`
answers 302 to `/releases/download/app-v1.7.0/app-release.apk`, and
`releases/latest` reports `app-v1.7.0`.

## 1.6.0 — released (2026-12-12)

Two claims carry this release: the terminal is a real VT cell grid, and the
interface was rebuilt. Everything below was compiled and executed in GitHub
Actions; no build ran on a user machine. The physical OnePlus 11R (Android 17,
arm64) was used before it went away, and it found two defects the emulator had
not — both are recorded here, with logs in `docs/device-runs/`.

### Runs

| Run | Workflow | Commit / tag | Result |
|---|---|---|---|
| [48955525138](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48955525138) | android | `1a5f75b` | success: **99 unit tests**, debug + release + androidTest APKs |
| [48956990609](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48956990609) | android | `2483cde` | success: test APK made dependent on the Android coroutine handler |
| [48957691554](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48957691554) | android | `f05404c` | success: the real fix — ticket header + test handler shim |
| [48958221833](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48958221833) | device | `cd752af` | success: **API 34 and API 36, 15 tests each, 0 failures, 1 documented skip** |

Earlier failures kept as history: [48954596731](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48954596731)
(android, two test expectations still described the folded-text terminal),
[48954426220](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48954426220)
(android, duplicate `terminal` field from the ViewModel rewrite).

### Unit tests

`test-reports` from run 48957691554:

```
99 tests, 0 failures, 0 ignored - 100% success rate
```

New in this release, replacing `TerminalTextTest` (8 cases, deleted with the
folder that folded escape sequences into strings):

- `TerminalModelTest` (26): cursor addressing, erase display/line, insert and
  delete line/character, scroll regions, the alternate screen, SGR attributes,
  256/true colour, DEC line drawing, wide characters, DSR/DA replies.
- `Utf8StreamTest` (3): a multi-byte glyph split across frames survives.
- `TerminalRunsTest` (2): cells collapse into styled runs, colour changes split.

### Device tests

`device-evidence-34` and `device-evidence-36` from run 48958221833 report the
same on both API levels:

```
tests=15 failures=0 errors=0 skipped=1
AgentLoopTest, ConnectScreenTest (x3), EngineBootTest (x2), NotificationTest (x2),
PtyTest, RealProviderTest (skipped), ShippedToolsTest (x3), StorageTest,
TerminalFlowTest
```

`RealProviderTest` skips itself when the free hosted model refuses the runner's
IP; it reports SKIPPED rather than passing on an empty answer.

#### Terminal, end to end

`TerminalFlowTest` opens a real PTY through the engine, writes
`ESC[2J ESC[1;1H OC_VT_OK`, and asserts the *model's* first row — not a log line.
It also waits for `/api/info` before connecting, because `EngineRuntime.start`
returns before Node binds the port. It passes on API 34 and 36.

`PtyTest` keeps the 1.5.0 packaging proof green: the bionic `pty.node` loads,
`forkpty` runs bash, exit code 0, probe file written.

#### What the phone caught

The arm64 hardware run (CPH2487, Android 17, KernelSU root) ran the same 15-test
suite and reported 4 failures — 11 passing, including the engine and PTY tests.
Raw output: `docs/device-runs/20261212-a17-findings-1.txt` and `-2.txt`.

1. **The terminal had never really opened.** `POST /api/pty/:id/connect-token`
   requires `x-opencode-ticket: 1` — the engine uses it to force a CORS preflight
   so browser pages cannot mint tickets. The app sent no header, so every open
   returned `Forbidden`. Fixed in `f05404c`; the emulator jobs now prove it.
2. **Compose tests could not bootstrap on API 36+.** `kotlinx-coroutines-test`
   requires a handler named `kotlinx.coroutines.android.AndroidExceptionPreHandler`
   to be ServiceLoader-discoverable. AGP strips that class from the test APK
   (the app already ships it), and on API 36 instrumentation resolves coroutines
   from the test APK, so the suite died before its first assertion. A test-source
   stand-in with the exact name plus a `META-INF/services` entry makes the test
   APK self-sufficient; API 36 now passes all 15.

Both are the kind of defect a green emulator run alone would not have found,
which is why the physical run stays in the record even though it failed.

### Artifacts

`app-v1.6.0`, published by run
[48959537410](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48959537410):

| Asset | Bytes | SHA-256 |
|---|---|---|
| `app-release.apk` (arm64-v8a) | 89,659,614 | `76f79b48dbcdcbadb655448861ad923c8f41d7b1d4a79ebf39d3df36c96b549c` |
| `app-release-x86_64.apk` | 89,112,604 | `c55ca3814378903f83d3d166a1fbffadc58be5036f5bf6af6e1646d6c218a645` |

`/releases/latest/download/app-release.apk` resolves to
`/releases/download/app-v1.6.0/app-release.apk` (302), and `releases/latest`
reports `app-v1.6.0`.
