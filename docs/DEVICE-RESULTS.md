# OnePlus 11R — 1.7.1 on hardware

The physical pass that the emulator matrix cannot make. Run on 2026-12-12 against
the published release, not a local build.

- Device: OnePlus 11R (CPH2487), Android 17 (SDK 37), arm64-v8a
- APK: `app-v1.7.1` arm64, 89,700,698 B,
  `15b66fbaf82e607fae6202e068ad3f06be1ad06174f5bae76c927b5656ebdd82`
- Install path: the phone carried a debug-signed 1.6.0, so `install -r` failed
  with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. One uninstall, then the release
  installed. Reinstalling 1.7.1 over itself with `install -r` succeeded, so the
  project key keeps future updates in place.

| Check | Result | Evidence |
|---|---|---|
| Install / first start | PASS | `versionName=1.7.1`, `versionCode=9`; engine answered after launch |
| Cold start, fresh data | PASS — **2,361 ms** | `pm clear`, launch, first HTTP answer (`401` from `/api/info` via `adb forward`) |
| Warm start | PASS — **2,207 ms** | force-stop, relaunch, first answer |
| Engine process | PASS | `libnode_exec.so` alive; `/api/info` returns `401` (auth required, server answering) |
| 200% font, portrait | PASS | title, subtitle, search, empty state and both actions present; screenshot |
| 200% font, landscape | PASS | first screen needs one scroll; the swipe reveals `Start a session` and `Open terminal` |
| Dark theme | PASS | app default (`themeMode = 2`); screenshot |
| Light theme | PASS | selected in Settings → Appearance → Light; background and text invert cleanly; screenshot |
| Terminal | PASS | `bash-5.3$`, `echo ok` printed `ok`, `echo fast` at 40 ms/char printed `fast`; screenshot |
| Update over install | PASS | `adb install -r` over the same release succeeds |
| Screen off, engine idle | PASS | after nine minutes dozing, `/api/info` still answered `401` and the node process was alive |
| Agent loop | NOT RUN | no provider key was entered on the phone |
| Reply notification | NOT RUN | depends on a prompt, so it depends on the provider key |
| Battery per hour | NOT MEASURED | the phone was USB-powered; a discharge number from this run would be fiction |
| Storage growth | NOT MEASURED | the release is non-debuggable, so private storage is not readable over adb |
| Reboot recovery | NOT RUN | destructive to the session; the emulator suite covers stale-port reclaim |

## What the screenshots show

- `evidence/oneplus-11r/sessions-dark.jpg` — the session screen at default scale.
- `evidence/oneplus-11r/sessions-font200.jpg` — 200% font: everything wraps, both
  actions remain on screen.
- `evidence/oneplus-11r/settings-light.jpg` — the light palette, selected through
  the app's own Appearance control.
- `evidence/oneplus-11r/terminal.jpg` — bionic bash with the key bar and prior
  command output.

## One input finding, recorded honestly

A single `adb shell input text` burst typed faster than the IME can compose and
arrived scrambled (`echo` → `eech`, `uname m` → `uam m`). Typing the same
commands at 40 ms and 180 ms per character arrived intact and executed. This is
treated as a harness artifact - machine-speed key injection through Gboard - not
a terminal defect. If a real swipe-IME commit ever reproduces it, the terminal
input path deserves a stress test; the evidence for that would be a failing
`PtyTest`-style test, not a screenshot.

# OnePlus 11R - 1.9.1 on hardware

The physical pass over the releases that never ran here: the route engine, the
free-limit reset, the phone extras and the first-run page. Run on 2026-12-13
against the published release, installed over the 1.7.1 that the earlier pass
left on the phone.

- Device: OnePlus 11R (CPH2487), Android 17 (SDK 37), arm64-v8a, serial `a9090b55`
- APK: `app-v1.9.1` arm64, 98,267,184 B,
  `5cc6af7f432849e897d5d479cda6d255b657110ad6a57d4529029b232406ed73`
- Install path: `adb install -r` over 1.7.1, 4.8 s, `versionName=1.9.1`,
  `versionCode=15`. No uninstall and no `pm clear`, so the app data from the
  previous pass survived; this is the update path a person gets from the
  release page.

| Check | Result | Evidence |
|---|---|---|
| Update in place | PASS | `install -r` succeeded over 1.7.1; `versionName=1.9.1 versionCode=15`; the "Untitled session" from YESTERDAY still listed |
| Cold start | PASS - **2,387 ms** | launch to the first `401` from `/api/info` through `adb forward tcp:4096`; app pid 23705, `liboc_infinite_exec.so` 26622 and `libnode_exec.so` 26664 alive |
| Panel | PASS | route card, Engine link `connected`, 22 ms, engine `0.0.0-main-19`, PID 26664, stream `connected` |
| First run | **FAIL - fixed in 1.9.2** | the page read `Route engine: missing` while the daemon was running: `openSetup()` never asked for state, so it rendered the defaults it started with |
| Route diagnostics | **FAIL - fixed in 1.9.2** | Copy diagnostics handed back `{"ok":false,"message":"NetworkOnMainThreadException"}`: the daemon call ran on the click thread |
| WARP | FAIL on this network | picking WARP left no exit address after 60 s and wrote `WARP failed` to Recent changes at 19:41 and 19:56; Auto could not hold it either |
| URnetwork | PASS, then UNSTABLE | exit addresses changed across rotations: `50.116.42.138`, `193.25.215.69`, `66.117.134.103`, `158.46.196.212`; later attempts failed with `URnetwork answered with something unexpected` |
| Auto | PARTIAL | the chip connected at 20:27 (`Auto ok`, `158.46.196.212`) and the panel read `Direct connection` by 20:31 - see the findings below |
| New IP | PASS | the action ran and, with the URnetwork pool spent for this run, recorded `failed` instead of handing back an address already used |
| Fix connection | PASS | toast `The route answers.` with the URnetwork route intact |
| Free-limit recovery | PASS | a chat answered `Free usage limit reached` at 19:56; the watcher rotated (`19:57 Auto ok`), the exit address changed, and the same chat received `The free usage limit was hit. The IP has been changed and the limit is gone. Continue the previous request from where it stopped, without repeating completed work.` |
| Auto-rotate off | PASS | switch off, panel `Auto-rotate off`; the next request stayed limited and the watcher did not rotate |
| Change history | PASS | ten rows survived `am force-stop` and relaunch, times, modes, addresses and `ok`/`failed` intact |
| Quick Settings tile | PASS | `cmd statusbar add-tile .../.InfiniteTileService`; tile visible in the panel; `click-tile` produced `20:20 failed` and `20:21 158.46.196.212` with no touch input |
| Notification action | PASS | the engine notification expands to **New IP** and **Stop** with real PendingIntents; tapping **New IP** produced `20:22 failed`, and the notification carried the reason |
| Provider lanes | PASS | `DeepAI installed / key none`, `OmniRoute installed / key none`, URL `default` |
| Auto JB | PASS | the sheet toggles to `On: every request carries it`, presets `Default` and `example` listed, the example loads its 341 characters |
| Tunnel apps | PASS | `No tunnel app found`, `Orbot not running`, `System VPN off`: the phone has no Orbot and no VPN app, and the rows say that rather than guessing |
| Health pass | NOT OBSERVED | it leaves no trace the release APK can show; its effect is the Auto finding below, read after the fact |
| Proxy and SOCKS5 routes | NOT RUN | no proxy or SOCKS5 server was entered |
| Download a list | NOT RUN | needs a list URL; not exercised |
| Tor through Orbot | NOT RUN | Orbot is not installed on this phone |
| Psiphon, Lantern, Mullvad, Windscribe rows | NOT RUN | none of those apps is installed |
| Battery per hour | NOT MEASURED | the phone was USB-powered for the whole run |
| Storage growth | NOT MEASURED | the release is non-debuggable, so private storage is not readable over adb |

## What the pass found

Four app defects, all fixed in 1.9.2:

1. **Copy diagnostics ran a network call on the UI thread.** The bundle's body
   was Android's `NetworkOnMainThreadException`, not the route state. Fixed by
   making the fetch a suspend call on `Dispatchers.IO` and copying the result
   afterwards.
2. **The first-run page never asked the route engine anything.** `openSetup()`
   refreshed the tunnel rows but not the daemon state, so `Route engine` read
   `missing` on a phone whose daemon had been up for minutes. Fixed by
   refreshing on open and keeping the page live while it is open.
3. **`Use Auto` armed Auto-rotate and never set the mode.** `setInfiniteAutoRotate`
   takes the panel's busy flag; the `setInfiniteMode` that followed returned at
   its guard on the same thread. Fixed by running both daemon calls in one
   coroutine, and the panel now opens so the route is visible while it connects.
4. **Stop was disabled while an action ran.** The daemon budgets a switch at
   240 s and `/stop` exists to cancel it, but the button was greyed out exactly
   then and the view model returned early on its own busy flag. Fixed in both.

Two route findings on this network, recorded for the next engine tag:

- **WARP does not connect here.** Every attempt ended `WARP failed` with no exit
  address. This is the built-in tunnel rather than a child process, and the same
  binary is what the emulator suite installs, so the evidence points at the
  network rather than the build. The fixed diagnostics now carries the daemon's
  `warp` block and its status lines, which is what the next attempt needs.
- **Auto reaches a route and then falls back to direct.** The chip was tapped at
  20:26, the switch completed at 20:27 (`Auto ok`, `158.46.196.212`), and by
  20:31 the panel read `Direct connection` / `Mode None` with no new history
  row. Auto-rotate was off, so the daemon's health pass owned the route; it
  probes the exit, and its repair path ends at `NONE` without recording why.
  The URnetwork relay itself answered `URnetwork answered with something
  unexpected` at 20:22, which is the most likely reason both attempts ended
  where they did. The panel is honest about the state; it is the silence about
  the reason that should go.

## What the screenshots show

- `evidence/oneplus-11r-191/first-run.png` - the first-run page as 1.9.1 drew
  it: `Route engine: missing`, on a phone whose daemon had been up for minutes.
- `evidence/oneplus-11r-191/panel.png` - the panel with `URnetwork connected`,
  the exit address, the mode chips and the Auto JB / Provider lanes buttons.
- `evidence/oneplus-11r-191/quick-settings.png` - the `Change IP` tile in the
  Quick Settings panel.
- `evidence/oneplus-11r-191/notification-actions.png` - the expanded engine
  notification: **New IP** and **Stop**, and the line that names the failure
  (`URnetwork answered with something unexpected`).

## Could 1.9.1 have been caught before the phone?

The two page defects, yes: they are view-model state bugs, and a test that
asserts the setup page's rows come from a refreshed state would have failed on
1.9.1. The diagnostics one is a main-thread network call, which a lint rule
would flag. None of the current 179 unit tests touches a view-model thread; the
device matrix does not open these sheets. That is the gap to close, and it is
written down rather than fixed in a hurry.

## Not run on this release

Proxy and SOCKS5 need a server, Download a list needs a list URL, Tor needs
Orbot and the four desktop programs need their apps. Battery and storage need a
discharged phone and a debuggable build. Each row says NOT RUN or NOT MEASURED
above rather than borrowing the emulator's result.

## Earlier releases in this pass

# OnePlus 11R - 1.9.2 on hardware

The same phone, the release that carries the four fixes above, installed over
1.9.1 with `adb install -r` (no uninstall, no `pm clear`).

- APK: `app-v1.9.2` arm64, 98,269,064 B,
  `0b4df72e97551a3dbe2a8177e4433a8c785e3bc73f1cb5c2ac4dd421d319531f`, which is
  the digest GitHub reports for the published asset
- Installed over 1.9.1 in place; `versionName=1.9.2`, `versionCode=16`

| Check | Result | Evidence |
|---|---|---|
| Update in place | PASS | install succeeded over 1.9.1; `versionCode=16 versionName=1.9.2`; the session list and the Auto JB choice survived |
| Setup page shows the engine | **PASS (was FAIL)** | opened from the panel's **Set up**: `Route engine | in this build`, where 1.9.1 read `missing` on the same phone |
| Copy diagnostics | **PASS (was FAIL)** | the clipboard held a 5,805-character bundle: `state`, `options`, `history`, `lines`, `agentsMd`, `paths`, `providers`, then both log tails. No `NetworkOnMainThreadException` |
| Stop while busy | PASS as far as it goes | during a live mode switch the **Stop** node reports `enabled=true`; on 1.9.1 the same node was disabled whenever the panel was busy. Both actions tried here returned inside a second, so the cancel itself was not observed |
| WARP on 1.9.2 | still not confirmed | one switch recorded `WARP ok:false` and the daemon wrote `NONE ok:true` 19.5 s later; a second reported `WARP connected` with `Exit IP: not checked yet` and held there until the route was changed. Two different endings, no verified exit address either time |
| URnetwork on 1.9.2 | PASS | connected on `45.79.212.227`, then a **New IP** rotation moved it to `104.167.25.196` with the engine link still `connected` |

What the bundle added to the 1.9.1 findings:

- `state.warp` is `true`: the APK's built-in tunnel reports itself available, so
  the WARP failures are not a missing member.
- `lines` is `[]` at rest. The daemon keeps no status line to show after the
  fact, which is why the panel's **Last step** row was empty during the Auto
  fallback and only the notification carried the reason at the moment it
  happened.
- `agentsMd.enabled` is `true` with `active: "repo:example"` after the update:
  Auto JB is owned by the daemon and survives an app upgrade.

The phone was left on URnetwork with the engine connected, which is the state a
person would want it in.

## 1.8.0 through 1.9.0 are not in this pass

1.8.0 adds the route engine (WARP, the proxy gate, IP rotation, free-limit
recovery), 1.8.1 adds the recovery path for a limit the app missed, 1.8.2
exposes the desktop's controls and moves Auto-rotate onto the switch that arms
recovery, 1.8.3 adds the connection doctor, the change history and a proxy list
downloaded from a URL, and 1.9.0 adds Auto JB with its presets, the free
provider lanes, route diagnostics, the first-run page, the desktop's health pass
and the phone's tunnel-app rows. The 1.9.1 binary that ran here carries all of
it, so the rows above exercise that work; what they cannot do is attribute a
defect to the release that introduced it, which is why every fix in that table
is named against 1.9.2, the version that repairs it.

## What this does and does not claim

It claims 1.7.1 installs, starts in about 2.3 seconds, follows the app's theme
and font settings, keeps its engine alive with the screen off, and runs real
commands in a real PTY on a real OnePlus 11R.

It does not claim battery efficiency, notification delivery or an agent
conversation on this device. Those need credentials and instrumentation the run
did not have, and the checklist says so rather than turning a green matrix into a
broader claim.

# OnePlus 11R - 1.9.3 and 1.9.4 on hardware

The same phone, two releases in a row: 1.9.3 carried the engine that owns the
route findings, 1.9.4 carried the card that the engine's honesty exposed.

- 1.9.3: `app-v1.9.3` arm64, 98,271,112 B,
  `886f14ba33c221274b6b1f75931bc0275cbacd1176aa0f6aec432ea390945eff`,
  installed over 1.9.2 with `adb install -r` in 4,982 ms; `versionCode=17`
- 1.9.4: `app-v1.9.4` arm64, 98,271,056 B,
  `d08ce7b14a3eab1a09ab4fdc0875d4b3c656c2c6b598bad625da78c8f0e29f97`,
  installed over 1.9.3 in 5,389 ms; `versionCode=18`
- Both digests are the ones GitHub reports for the published assets

| Check | Result | Evidence |
|---|---|---|
| Update in place, twice | PASS | both installs over the previous release; sessions, the Auto JB choice and the chosen route all survived |
| The daemon on the phone is 0.1.5 | PASS | `Copy diagnostics` on 1.9.3 read `"version": "0.1.5"`, which is the engine 1.9.3 pins, not the `0.1.4` of every earlier release |
| Panel reads the new daemon | PASS | `URnetwork connected`, `Exit IP 158.46.196.212`, `Auto-rotate off`, `Engine link connected` on the first open after the upgrade |
| `POST /mode NONE` on 1.9.3 | PASS | `ok:true`, `mode:NONE`, `ip:""`, `msg:"No proxy (NONE)."` |
| The doctor on a direct connection | **PASS (was FAIL)** | `POST /fix` answered `ok:true` with `2401:4900:88b1:60ee:17ae:b827:6707:b158` and the change history stayed at ten rows. On 0.1.4 the same call wrote a `NONE ok:true` row |
| `POST /mode WARP` keeps the reason | **PASS (was FAIL)** | `ok:false` and `note` = `The WARP tunnel stopped as soon as it started: Interface state was Down, requested Up, now Down / permission denied`. On 0.1.4 this sentence existed only in the notification |
| The card during a WARP switch, 1.9.4 | **PASS (was FAIL)** | `WARP: checking the exit` at every sample from `t+6s` to `t+81s`, then `WARP did not answer` with a **Last step** row carrying the sentence above. 1.9.3 said `WARP connected` for the same two minutes |
| Restoring URnetwork | PASS | `POST /mode URNETWORK` answered `ok:true`; final state `mode=URNETWORK ip=192.210.142.122`, `engine=true` |

## WARP's actual failure, now on the record

It is not the network and it is not the route list. The userspace WireGuard
interface is refused on this device: `Interface state was Down, requested Up, now
Down / permission denied`. That is the tunnel code on Android 17, which is why
1.9.3 can only report it and the next engine tag has to fix it. The
addressless-switch probe is unit-tested; on this phone WARP fails before it
reaches that path, so the probe was not exercised on hardware.

## What this pass found in the app

The engine did its job on the first tap and the card lied anyway. `routeHeadline`
returned `"<mode> connected"` for any mode that was not `NONE`, so a failed WARP
switch read `WARP connected` next to `not checked yet`. 1.9.4 makes the address
the proof: no address and a reason means `did not answer`, no address and no
reason means `checking the exit`, and **Last step** shows whenever there is no
address. `docs/evidence/oneplus-11r-194/` holds the failed card and a connected
one.

## Owed to the next engine tag

- A successful switch does not clear the previous failure note, so `Last step`
  keeps the last failure even after a later route connects. Hidden while the
  route has an address, visible with Full status detail.
- The history keeps duplicates: four `URNETWORK ok:true` rows for the same
  address. A row per action is honest, but identical consecutive rows are noise.
- WARP, as above.

## Not run on this release

Proxy, SOCKS5, Download a list, Tor through Orbot, and the Psiphon/Lantern/
Mullvad/Windscribe rows still cannot run here: no proxy server, no list URL, no
Orbot, no VPN apps installed. Battery-per-hour and storage growth are not
measurable on a USB-powered, non-debuggable release build.

## 1.9.5 through 1.9.7 on hardware - WARP binds

The same phone (OnePlus 11R, CPH2487, Android 17 / SDK 37), the same USB
session, three releases and one piece of real work: make WARP come up on a phone
that refuses it.

### 1.9.5 - the root guess, rejected by the phone

`infinite-v0.1.6` spawned the tunnel through `su` with `exec`. Installed over
1.9.4 in 5,277 ms (`versionCode=19`). The tap on **WARP** produced
`ok:false` and the same tunnel line as before:

> Unable to update bind: permission denied

The phone has no KernelSU manager installed, so the grant prompt had no UI and
could never be answered; the probe timed out and the tunnel ran as the app uid.
The "WARP needs root" message was therefore wrong, and 1.9.6 removed it.

### 1.9.6 - what the audit log said all along

`infinite-v0.1.7` builds the tunnel with `-tags wg_android`, so wg-go's
sticky-socket listener (the only thing that binds a `NETLINK_ROUTE` socket) is
linked out. Installed over 1.9.5 in 5,177 ms (`versionCode=20`). No root was
granted at any point.

| Check | Result | Evidence |
|---|---|---|
| WARP comes up | PASS - **1,259 ms** | `POST /mode WARP` -> `{"ok":true,"ip":"2a09:bac5:3aff:2c5a::46b:4f","message":"WARP active (built in)"}` |
| It carries traffic | PASS | through the tunnel proxy, `cdn-cgi/trace` reads `warp=on`, `colo=MRS`, `loc=IN` |
| WireGuard handshake | PASS | `warp-direct.log`: `Sending handshake initiation` then `Received handshake response` |
| Stop takes it down | PASS | `POST /mode NONE` -> `ok:true`; `ps` shows no `wireproxy`; direct `trace` reads `warp=off` and the carrier address |
| The app tap, not just the API | PASS | tapping **WARP** reached `WARP connected` in 1.5 s; **URnetwork** and back again also reached it |
| The card | PASS | `WARP connected`, `Mode WARP`, `Exit IP 2a09:bac1:36a0:18::3b6:23`, `Engine link connected` ([screenshot](evidence/oneplus-11r-196/warp-connected.png)) |
| A new address on WARP | PASS - **24.6 s** | `POST /new-ip` -> `ok:true`, ip changed, a new `WARP ok:true` row |
| The success note retires the failure | PASS | `note` reads `WARP connected: <address>` |
| One row per change | PASS | two `WARP ok:true` rows for two addresses; identical repeats were not written |
| A stale progress note (found) | FAIL on 1.9.6 | after `new-ip`, **Last step** kept `Changing WARP IP - attempt 1/15.` |

### 1.9.7 - the progress-line fix

`infinite-v0.1.8` writes the connected line from `/new-ip` as well. Installed
over 1.9.6 in 5,145 ms (`versionCode=21`). The WARP switch works as above, and
after `new-ip` the daemon reports `ip 2a09:bac5:3af9:2c5a::46b:25` with
`note` = `WARP connected: 2a09:bac5:3af9:2c5a::46b:25` - the progress line is
gone. The card read `WARP connected` with that address
([evidence](evidence/oneplus-11r-197/warp-connected-198.png)).

### 1.9.8 - 1.9.12 - the app channel, proved on the phone

Every one of these came down the app's own channel, not by `adb install`:
the phone was left on the previous release, the release was published, and the
app found it, verified it and handed it to Android's installer.

| Release | Installed | How it arrived |
|---|---|---|
| 1.9.8 | 4,757 ms, `versionCode=22` | `adb install -r` - 1.9.7 had no updater, so this one is the last hand install |
| 1.9.9 | sheet at 3 s, `versionCode=23` | announced by 1.9.8, downloaded in-app, `Update this app?` |
| 1.9.10 | `versionCode=24` | announced by 1.9.9 as `1.9.10 is available` - the first proof the version compare is numeric |
| 1.9.11 | `versionCode=25` | announced by 1.9.10, and this one reached `Update this app?` with **no chooser**: 1.9.10 is the build that names the installer |
| 1.9.12 | `versionCode=26` | announced by 1.9.11 |

Sessions survived every hop: the same `Untitled session` and the same
`127.0.0.1:4096` server config were on screen after each install, and the
runtime panel read `App v1.9.9 (23)` from the package itself rather than from a
constant baked into the build.

**Later, proved.** On 1.9.9 with 1.9.10 published the sheet announced it;
**Later** closed it; `am force-stop` and a relaunch did not announce it again.
The Update row in the runtime panel is the deliberate way back.

**The cache.** `du -sk /data/data/ai.ocinfinity.mobile/cache` read 193,169 KB
with two stale APKs in it, then 289,245 KB after the third arrived - 1.9.11's
age rule deleted nothing, because both files were less than an hour old. 1.9.12
prunes by version instead, and the start after that install read **97,101 KB
holding exactly one file**, `update-1.9.12.apk` at 98,280,832 B. Two APKs that
Android could never install again (196 MB) were gone on the first start, while
the APK matching the running version was kept for the installer.

The 1.9.11 -> 1.9.12 hop also reached `Update this app?` at 598 s with **no
chooser**, so the installer handoff is proven twice on two different builds.

### 1.9.13 - 1.9.17 - stop, continue, and what a dismissal means

| Release | The channel said | Installed |
|---|---|---|
| 1.9.13 | `1.9.13 is available` at 3 s from 1.9.12; **Later**; force-stop and relaunch did not announce it again | no - dismissed |
| 1.9.14 | `1.9.14 is available` at 3 s from 1.9.12 | yes - installer prompt at 663 s, `Update this app?`, no chooser, `versionCode=28` |
| 1.9.15 | `1.9.15 is available` at 3 s from 1.9.14, with `app-v1.9.13` already dismissed | no - dismissed |
| 1.9.16 | `1.9.16 is available` at 3 s from 1.9.14, with 1.9.15 dismissed | yes - prompt at 419 s, `versionCode=30` |
| 1.9.17 | `1.9.17 is available` at 3 s from 1.9.16 | yes - `versionCode=31` |

**The dismissal matrix, on hardware.** 1.9.13 was dismissed while on 1.9.12.
1.9.14 and 1.9.15 were still announced. 1.9.15 was dismissed while on 1.9.14, and
1.9.16 was announced anyway. That is the rule working in both directions: a
dismissed release stays quiet, the next one is announced - and the tag carried
across the 1.9.8 single-field upgrade did not silence anything.

**Stop and continue, measured on 1.9.16 while updating to 1.9.17.** The sheet
read

```
8% - 7.5 MB of 93.7 MB at 261 KB/s - 5 min left
```

at `update-1.9.17.apk.part = 8,359 KB`. **Stop** then read
`Download stopped. 8.4 MB is kept, so Download continues from there.` with
`part = 9,031 KB`, and ten seconds later it was **still 9,031 KB** - the transfer
really stopped. The button read **Continue download**. Tapping it took the file
to 14,047 KB and the line to

```
14% - 13.1 MB of 93.7 MB at 777 KB/s - 1 min left
```

which is a resume, not a restart, and the installer prompt followed at 383 s.

**The rate was wrong there, and 1.9.18 fixes it.** 777 KB/s was computed over the
resumed prefix as well as the moved bytes, so a resumed transfer looked faster the
more of it had been resumed. `transferRate(written, baseline, elapsed)` counts
only bytes moved in this attempt.

**Cache, every hop:** the start after each install left exactly one APK, the one
matching the running version - `du -sk` read 97,101 KB / 97,105 KB with one file
at each of 1.9.12, 1.9.16 and 1.9.17.

### 1.9.18 and 1.9.19 - the rate, measured, and a transfer that went quiet

| Release | The channel said | Installed |
|---|---|---|
| 1.9.18 | `1.9.18 is available` at 3 s from 1.9.17 | yes - prompt after continue, `versionCode=32` |
| 1.9.19 | `1.9.19 is available` at 3 s from 1.9.18, Silenced row on the sheet | **no** - the resumed transfer went quiet at `0% - 0 B of 93.7 MB` and never finished |
| 1.9.20 | never announced - the phone was not on USB for this hop | no - untagged, folded into 1.9.21 |
| 1.9.21 | not measured - `adb devices` was empty for the whole hop | no |

**Resume, proved byte by byte.** On 1.9.18 going to 1.9.19: 27% at
`25.3 MB of 93.7 MB`, **Stop** at `part = 27,666,752 B`, **Continue download**,
and the next fourteen samples never went below 27,666,752 - they read
`27,699,502, 28,300,581, 28,628,261, 28,885,285, 29,245,751`. A restart would have
dropped to zero. That is the resume, on hardware, after a stop the person asked
for.

**The burst, caught.** Half a second later the line read

```
31% - 29.1 MB of 93.7 MB at 2.6 MB/s - under a minute left
```

while the file moved 2.93 MB in the next 10 s - 286 KB/s. The number was ten times
the link because the first half second is a burst. That measurement is what 1.9.19
fixed: no rate at all until three seconds of the attempt exist.

**The stall, caught.** The next attempt was Stop, then `am force-stop` and a
relaunch. The sheet re-announced at 6 s, the button read **Continue download**,
and tapping it produced `0% - 0 B of 93.7 MB` with the part frozen at 2,700,800 B
for two minutes. Nothing said the transfer was dead and nothing could be tapped.
That is what 1.9.20 fixed - a 30 s read timeout and a watchdog that says
`No data for 30 s, so the transfer was stopped. 2.6 MB is kept - Continue download
resumes.`

Because 1.9.19 never installed, the phone is on **1.9.18** and the cache holds
`update-1.9.18.apk` plus the stale `update-1.9.19.apk.part` at 2,700,800 B. The
version-aware pruner reads `.part` names, so the next start on a tagged build
should drop that part and keep only the APK for the running version - unproven
until the phone is back on USB.

### Owed, honestly

- The 1.9.5 `su` path was never exercised with a grant (no manager app on this
  phone). It is gone in 1.9.6, so nothing is owed.
- The addressless-switch probe (`needs_exit_probe`) is still unit-tested only:
  WARP now answers with an address, so the probe path never runs on this phone.
- WARP across a real mobile-data handoff (Wi-Fi to cellular mid-session) is not
  measured. Sticky sockets are what that costs, and this build has them off.
- Proxy, SOCKS5, Download a list, Tor through Orbot, Psiphon/Lantern/Mullvad/
  Windscribe still cannot run here: no server, no list URL, no Orbot, no VPN
  apps. Battery-per-hour stays unmeasurable (USB-powered, non-debuggable
  release).
- Storage is measurable after all: `adb shell du -sk
  /data/data/ai.ocinfinity.mobile/cache` reads the app's own cache without root,
  which is how the update-APK growth was found and then shown to be pruned. The
  earlier "storage growth is unmeasurable" line was wrong.
- The dismissed set holding **two** tags at once is unit-tested only. On hardware
  the set always carried one live tag plus whatever the 1.9.8 field was migrated
  from, and the behaviour proved was the one that matters: a dismissed release is
  quiet, the next is announced. A second dismissal never being forgotten cannot
  show itself on a phone without re-publishing a tag.
- `ConnectScreenTest`'s 60 s budget was proven on `49273283970` (both emulators
  green), but the *timeout message* - the one that names the screen - has never
  fired on hardware, so its text is unproven until a run fails again.
- The 1.9.20 stall watchdog and the 1.9.19 three-second rate floor are compiled,
  unit-tested and green on both emulators, but neither has run on this phone: a
  fix can only be seen on the build that runs it next, and the phone has not
  installed anything since 1.9.18. Their first real test is the 1.9.18 -> 1.9.21
  hop.
- Pruning a `.part` by version is the same story: `versionOf` reads `.part` names
  and `AppUpdaterTest` covers it, but the 2,700,800 B `update-1.9.19.apk.part`
  sitting in the cache right now has never been through a start on a newer build.
- `InfiniteDaemonTest`'s new `@Before` isolation is proven only by
  `49283720976` (both emulators green). The failure it isolates -
  `route engine not running: null` - is order-dependent, so a green run is
  evidence that the isolation does not break anything, not that the leak is gone
  from every order.
