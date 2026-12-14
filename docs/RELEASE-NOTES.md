# OC Infinite 1.9.21 - a start cannot adopt a corpse, and an adopted engine keeps its route engine

`emulator-34` failed `theRouteEngineStartsAndReportsItself` with
`route engine not running: null` while `emulator-36` passed the same build. The
logcat said why, in one line:

```
Long monitor contention with owner oc-engine at EngineRuntime.start(EmbeddedEngine.kt:139)
waiters=0 in EngineRuntime.start for 708ms
```

Two holes, both of them the same lie in different clothes:

- **`stop()` did not wait for its own kill.** `waitFor(3 s)` then
  `destroyForcibly()` and straight on: a process that answered HTTP while it was
  dying was still adopted by the next `start`, which reported success from a
  socket that was closing.
- **`start()` skipped the route engine when it adopted an engine.** Both early
  returns - a live child, and a port that answers as ours - returned before
  `InfiniteDaemon.start`. So an adopted engine came with whatever daemon happened
  to exist, including none. The class comment on `InfiniteDaemon.start` already
  promised the opposite: an engine adopted from a previous app process brings its
  daemon with it.

`stop()` now waits after a forcible kill as well, and `ensureRouteEngine` runs on
both early returns: if the daemon does not answer, it is started and the reason
kept in `infiniteError` when it cannot be.

`InfiniteDaemonTest` also stops the service, the engine and the daemon in
`@Before` and waits for the port to close. A class in the same instrumentation
process must not depend on what the class before it left running - that is what
made this look flaky instead of wrong.

---

# OC Infinite 1.9.20 - a silent transfer is stopped and named, not left at 0%

The phone sat on `0% - 0 B of 93.7 MB` for two minutes on a resumed transfer that
had simply gone quiet. Nothing on screen said the transfer was dead, the buttons
stayed disabled, and the only timeout was the socket's - set to two minutes,
which is exactly how long it looked frozen.

- the update client's read timeout is 30 s instead of 120 s
- the download runs a stall watchdog beside it: 30 s with no chunk and the
  transfer is cancelled with `No data for 30 s, so the transfer was stopped.
  2.6 MB is kept - Continue download resumes.`

The bytes are kept because a stalled transfer is not a wrong one, and the part
file is exactly what the resume needs. `stalled(lastChunkAt, now)` is pure and
tested.

---

# OC Infinite 1.9.19 - no rate from a burst, and a stop is ordered by when it was asked for

The 1.9.18 fix made the rate count only this attempt's bytes, and the phone
immediately showed the next way that number lies: half a second after a resume it
read `31% - 29.1 MB of 93.7 MB at 2.6 MB/s - under a minute left` on a link
measured at 286 KB/s. The first half second is a burst, and extrapolating it gave
an estimate ten times too fast.

Two changes, both from that measurement:

- `transferRate` reports nothing until three seconds of this attempt exist, so a
  young transfer shows `29.1 MB of 93.7 MB` and no speed or time. No number beats
  a wrong one.
- the sheet updates once a second as well as on every percent step. Between
  percent steps the byte count and the rate sat frozen for four seconds at a time,
  which reads as a stalled download.

**And the stop ordering fix from 1.9.18 was not enough.** That version gave a
queued stop a token and let the newest request win - but "newest" meant *newest
arrival*, and the intent arrives on the main thread while the stop runs on the
worker. A stop asked for before a start still landed after it and killed the
engine: `emulator-34` in run 49276061079 failed the same way `emulator-36` had.

The stop now carries the moment it was requested
(`EXTRA_STOP_AT`, `SystemClock.elapsedRealtime()`), and
`EngineRuntime.stopIfRequestedBefore` does nothing when a start happened after
that moment. Ordering is by when the person asked, not by when Android delivered.

---

# OC Infinite 1.9.18 - the rate counts only the bytes this attempt moved, and a start outranks a queued stop

Two things the phone and CI found on the same day.

**The rate.** A stopped-and-continued transfer read `at 777 KB/s` while the
connection was doing about a third of that. The prefix already on disk from the
stopped attempt was counted as if it had just arrived, so a resumed download
looked faster the more of it had been resumed. The measurement now starts at the
first chunk of this attempt and subtracts the resume point:
`transferRate(written, baseline, elapsed)`. The line is the one thing on that
sheet whose whole job is to be true, so it counts bytes that moved now.

**The queued stop.** `EngineService.stop()` is a fire-and-forget intent: Android
delivers `ACTION_STOP` on the main thread and the actual `EngineRuntime.stop()`
runs on the service worker. A caller that stopped the engine and then started it
again could therefore have its own stop arrive late and kill the engine it had
just brought up - which is exactly what the device job caught:

```
Long monitor contention with owner Instr at EngineRuntime.start-IoAF18A(...)
(EmbeddedEngine.kt:122) ... in EngineRuntime.stop() for 1.047s
```

`EngineRuntime` now carries a start/stop token. Every `start()` and every
`requestStop()` bumps it, and a stop that runs with a stale token does nothing.
Newest request wins, so the person's own start cannot be undone by the intent
they sent before it.

---

# OC Infinite 1.9.17 - the releases silenced with Later are visible, and can be un-silenced

**Later** is a one-way door in the code: a dismissed tag is never announced
again, and the only way back was the Update row in the runtime panel. Nothing on
the sheet said which releases had been silenced.

The sheet now carries a **Silenced** row naming them, oldest first - `1.9.13,
1.9.15` - and an **Announce them again** button that forgets every dismissal and
asks the channel once more. A dismissal the person cannot see or undo is a nag
with a muzzle on it.

---

# OC Infinite 1.9.16 - the APK has to be the version that was announced

The channel checked two things before the installer saw a file: the download
matched the published SHA-256, and the asset was the right ABI. Neither proves
the file is the *release*. A release published with the wrong APK attached
verifies perfectly and installs something nobody asked for, because the digest is
of whatever was attached.

The downloaded file is now read as an APK - `PackageManager.getPackageArchiveInfo`
for the file itself - and its `versionName`/`versionCode` are compared with what
is running. Not newer than the install means discarded and said so on the
screen, because Android refuses a downgrade anyway and a file that cannot install
is not a 98 MB promise. A file that cannot be read as an APK is discarded too.

The verified status now names what it verified: `Verified v1.9.16 (30)`.

---

# OC Infinite 1.9.15 - the download says how far it is, and can be stopped

A 98 MB transfer measured ten minutes on a slow relay here. The sheet showed a
percentage and nothing else, so a slow download and a dead one looked the same,
and the only way out of a running transfer was to kill the app.

The progress line now reads the way a transfer actually feels - `34.2 MB of 93.7
MB at 320 KB/s - 3 min left` - with the rate measured over the whole transfer
rather than the last chunk, because a chunk that lands after a relay switch is
not the speed. **Stop** cancels it: the loop checks for a stop between chunks, so
the bytes already written stay intact instead of a half-written tail, and the
button reads **Continue download** from then on because those bytes are what the
next attempt resumes from.

The estimate is left off entirely when the rate is unknown. A made-up time left
is worse than none.

---

# OC Infinite 1.9.14 - Later remembers every release, not just the last one

**Later** stored one tag. Dismiss 1.9.13, then dismiss 1.9.14, and the first was
forgotten - a release that was re-listed or republished after that would have
been announced again to someone who had already said no.

The dismissed releases are a set now, stored one per line, and the 1.9.8 field is
still read once so an upgrade keeps what was already dismissed.

---

# OC Infinite 1.9.13 - a cut-off update download resumes instead of starting over

The APK is 98 MB and the phone measured ten minutes for one transfer on a slow
relay. Until now the bytes went straight to the final file, so killing the app
mid-download - or losing the relay for a second - lost all of it.

The transfer now lands in `update-<version>.apk.part` and a retry asks the server
to continue with `Range: bytes=<n>-`. A `206` appends; a `200` means the server
ignored the range and the part starts over. The digest is still checked over the
assembled whole before the file is renamed and handed to the installer, so a
resumed download has exactly the same guarantee as a fresh one.

A part survives a cut-off - that is the case worth resuming - and is deleted when
the bytes are provably wrong, because resuming on top of those would only stay
wrong. Parts age out with their version: 1.9.12's rule treats
`update-1.9.9.apk.part` as garbage the moment 1.9.10 is installed.

## And the channel is asked again when you come back

The channel was asked once, on start. A phone left on a session for hours never
saw a release that landed meanwhile. Coming back to the app now asks again, at
most once every fifteen minutes, and a release dismissed with **Later** stays
quiet - the throttle is a throttle, not a nag.

---

# OC Infinite 1.9.12 - the pruner knows which APKs can never be installed again

1.9.11 pruned by age: anything older than an hour. On the phone that deleted
nothing. Two updates landed inside one hour (1.9.9 at 13:28, 1.9.10 at 13:54),
so both files were still inside the grace when 1.9.11 started - 282 MB of APKs
that could never be installed again sitting in the cache, and the rule said keep
them.

An APK whose version is older than the installed one cannot be installed at all:
Android refuses a downgrade. That is the real test, and it does not depend on the
clock. The pruner now deletes those the moment the update succeeds, keeps the APK
matching the installed version for an hour in case Android's installer is still
reading it, and never touches one newer than the install, which is an update in
flight.

---

# OC Infinite 1.9.11 - the app stops hoarding old updates

Every verified APK is about 93 MiB, and nothing deleted one after the install.
The cache kept every update the phone had ever run: 1.9.9, 1.9.10, and the next
one, each still on disk.

A start now prunes `update-*.apk` from this app's own cache, with an hour of
grace so a file is never deleted under Android's installer while an already
verified install is being completed. Nothing outside that pattern is touched.
`prunable` is pure and tested; `prune` does the deleting and returns a count.

This release also carries 1.9.10's installer fix on the sending side, so the next
update is the one that skips the chooser.

---

# OC Infinite 1.9.10 - the update opens the installer, not a chooser

On this phone `ACTION_VIEW` for an APK is answered by nine apps: Termux, App
Manager, Explorer, Manifest viewer, and the package installer somewhere in the
list. 1.9.8 handed Android the bare intent, so the middle of an update became a
question with no answer - *Open with App Manager*, with the installer fourth
from the bottom.

The update now addresses the installer by name: `com.google.android.packageinstaller`
or `com.android.packageinstaller` when present, any package that calls itself a
package installer otherwise, and the chooser only when nothing claims to install.
A `<queries>` entry makes the installer visible to the app on API 30+. The
choice is a pure function with tests, not a guess made at runtime.

**Later** is now proved rather than asserted: a dismissed release is recorded by
tag, so it is never announced again, while the next release still is. The Update
row in the runtime panel is the way back to a release you dismissed.

---

# OC Infinite 1.9.9 - the update picks the APK your phone can actually run

`app-v1.9.8` introduced the app channel and hard-coded the arm64 asset. A phone
whose primary ABI is x86_64 would have been handed an APK the package manager
refuses, with a digest that verified perfectly.

The release publishes one APK per ABI (`app-release.apk` for arm64-v8a,
`app-release-x86_64.apk` for x86_64). The channel now reads the device's own
`SUPPORTED_ABIS`, best entry first, and offers the matching asset: its url, its
size and its digest, not another build's. The update sheet shows the chosen
build next to the SHA-256, so a wrong-ABI download is visible before Android
refuses it.

A release that carries only the other ABI still offers that one. A
present-but-other-ABI APK fails cleanly at the installer; a silently missing
update does not.

---

# OC Infinite 1.9.8 - the app updates itself, and a tap outranks housekeeping

Two things were adapted from ZappCode (a closed-source Android client in the
same problem space, analysed from its published behaviour, not its code).

## The app channel

Before this release the only updater in the app moved the **engine**. The APK
itself had to be fetched by hand. Now:

- The release channel is asked once per start. A newer `app-v*` release opens
  the update sheet **once**, with the version, the download size, the publish
  date and what changed.
- **Later** means that release is never announced again. The next one is.
- Nothing downloads until **Download and verify** is tapped, and nothing
  installs until Android's own installer asks. That confirmation cannot be
  skipped by any app, including this one.
- The download is checked against the SHA-256 the release published before the
  installer ever sees it. A cut-off or swapped file is discarded. If a release
  carries no digest, the button refuses to start rather than installing blind.
- The installer replaces the APK in place: sessions, settings and the engine
  stay exactly where they are.
- The installed version is read from the package and shown in the runtime panel
  with its version code, so the label cannot drift from the build. The update
  row sits next to it and shows `v<new> available •` when one is waiting.

## A tap is not refused by the engine's own housekeeping

`infinite-v0.1.9`. The daemon holds one action lock, and a switch or a new
address that arrived while the free-limit watcher, the proxy watchdog or
auto-rotate held it was answered with *another action is still running* — the
phone arguing with its owner about its own housekeeping.

`/mode`, `/new-ip` and `/fix` now take the lock through one rule: an automatic
holder is preempted, another user action still wins because two taps racing is
the person racing themselves. The automatic names are a named list with a test.

---

# OC Infinite 1.9.7 - a new address retires its progress line

Found on the phone while proving 1.9.6: a successful **new address** on WARP
left the panel saying

> Changing WARP IP - attempt 1/15.

The progress note was the newest thing written, so **Last step** kept showing it
after the address had already changed. `/mode` already wrote a connected line on
success; that line now has one helper, and `/new-ip` uses it too:

> WARP connected: 2a09:bac1:36a0:18::3b6:2c

`infinite-v0.1.8` carries the fix and nothing else.

---

# OC Infinite 1.9.6 - WARP binds, and 1.9.5's guess is retracted

1.9.5 said WARP needed root and routed the tunnel through `su`. On the phone
that was wrong twice over: no KernelSU manager is installed, so a grant prompt
could never be answered, and the tunnel still logged

> Unable to update bind: permission denied

The denial names it exactly, in the audit log 1.9.5 never read:

> avc: denied { bind } ... tclass=netlink_route_socket comm="wireproxy"

Not the network, not the endpoint, not root. wg-go starts a `NETLINK_ROUTE`
socket for its sticky-sockets feature, and Android's `untrusted_app` is not
allowed to bind one. Its `device` package keeps that listener in a file named
`sticky_linux.go` with no build tag, so it is compiled into an Android build
too.

## The listener is compiled out, and nothing else changes

`infinite-v0.1.7` vendors wg-go beside the tunnel source and gives it a tag of
our own. With `-tags wg_android` the sticky-socket files compile out on both
arches, the build stays static (`CGO_ENABLED=0`, `GOOS=linux`), and no netlink
socket is ever opened. Sticky sockets only help a tunnel that roams between
networks; wg-go itself does without them on Windows and macOS.

The build gate reads the linked binary: if `createNetlinkRouteSocket` survives,
the release fails rather than shipping a tunnel that cannot come up.

## What 1.9.5 keeps

- A successful switch notes `URNETWORK connected: <address>`, so **Last step**
  stops showing a failure the next route already retired.
- An identical repeat of the newest history row is no longer written.
- The "WARP needs root" message and its test are gone. They told a story the
  build no longer supports.

---

# OC Infinite 1.9.5 - WARP runs on the phone

1.9.4 made the card tell the truth, and the truth was one line in
`warp-direct.log`:

> Unable to update bind: permission denied

Not the network, not the endpoint, not the route list. Android refuses the
tunnel's UDP bind to an app uid, the interface goes `Down`, and WARP never
carries a byte. The same binary as root brings it `Up` and answers `warp=on`
through its proxy with an exit address in the phone's own country.

## The tunnel runs through root when the phone has it

`infinite-v0.1.6` asks `su` once per daemon process. When the phone grants it,
the tunnel is spawned through it with `exec`, so the process keeps the tunnel's
pid: **Stop** kills the tunnel rather than a wrapper, and the pid checks that
guard a double start still see the real process. An unanswered prompt is not
allowed to hang a switch — the probe gives up after four seconds, the grant
sticks once given, and the next tap takes the root path.

## A phone without root gets told what to do

The engine keeps the tunnel's own words and attaches the next step:

> WARP needs root on this phone: Android refuses the tunnel's network bind to an
> app (permission denied). Grant this app root, or pick another route. The
> tunnel said: `Unable to update bind: permission denied`

That is the honest shape of this release. WARP on Android is a root feature
until a `VpnService` implementation exists, and a `VpnService` routes the whole
phone through the app rather than only the engine, so it is a different feature
and not a patch to this one.

## Two findings from the 1.9.4 read, fixed here

- A successful switch now notes `URNETWORK connected: <address>`, so **Last
  step** stops showing a failure the next route already retired.
- An identical repeat of the newest history row is no longer written. Four
  `URNETWORK ok:true` rows for one address was noise, not a record.

---

# OC Infinite 1.9.4 - a mode is not a route

1.9.3 shipped the engine that refuses to lie: a switch that answers without an
exit address is probed, and a failure keeps its reason. The first tap on real
hardware showed the app still lying on top of it.

Tapping **WARP** on the OnePlus recorded three `WARP ok:false` rows and this note
in the daemon:

> The WARP tunnel stopped as soon as it started: Interface state was Down,
> requested Up, now Down / permission denied

The card read `WARP connected` next to `Exit IP: not checked yet` for the next
two minutes. The engine had done its job. The sentence on the screen was written
from the mode alone.

## The headline reads the address, not the mode

`routeHeadline` returned `"<mode> connected"` for any mode that was not `NONE`.
It now needs an address to say connected, and otherwise says what it knows:

| State | Headline |
|---|---|
| no address, a reason recorded | `WARP did not answer` |
| no address, nothing recorded yet | `WARP: checking the exit` |
| address present | `WARP connected` |

The status dot follows the same rule, so a route that carries nothing no longer
gets a green light.

## The reason is on the card, not behind a toggle

**Last step** used to be one of the verbose rows. It now shows whenever the route
has no address, verbose or not, because that is exactly the moment a person needs
it. The row carries the daemon's own sentence, which is what `Copy diagnostics`
has carried since 1.9.2.

## WARP's actual failure is now on the record

The note above is the first time the phone said why instead of `not checked yet`.
It is not a network condition: the userspace WireGuard interface is refused
(`Interface state was Down, requested Up, now Down / permission denied`). That is
the engine's tunnel code on Android 17, not the route list and not the APK, and
it is the next engine tag's problem rather than something this release can
pretend to fix.

---

# OC Infinite 1.9.3 - the route engine stops shrugging

The 1.9.1 pass on the phone produced two route findings that the app could not
fix, because they were not app defects. This release ships the engine that owns
them: `infinite-v0.1.5`, staged by the APK with both digests pinned.

## A failure now says why

`POST /mode`, `POST /new-ip` and `POST /fix` answered the caller with a message
and then dropped it. The daemon's own status lines stayed empty, which is why the
panel's **Last step** row was blank after WARP failed and only the notification
carried the reason, once, at the moment it happened. Every failure path now
writes the reason into the note and into the lines, so the panel shows it and
`Copy diagnostics` still carries it afterwards.

## `ok` without an address is not connected

WARP on that phone answered `ok:true` with no exit address and the panel sat on
`connected` next to `Exit IP: not checked yet` until the route was changed by
hand. A switch that answers `ok` and hands back no address is now probed: if the
exit answers, its address is the result; if it does not, the switch is a failure
with that reason. A tunnel that comes up and carries nothing can no longer be
drawn as a working route.

## The doctor stops inventing route changes

`POST /fix` on a direct connection recorded `NONE ok:true` in the change history,
so a phone that had just lost its tunnel showed a successful route change at the
top of the list. The doctor now records a change only when a route was in use.

## The tests answer the same way twice

`infinite-v0.1.5`'s first tag run failed `auto_jb_writes_the_file_the_engine_reads`
minutes after the same commit passed on `main`. Two Auto JB tests write the same
instruction file and `cargo test` runs them in parallel. Every test that touches
the shared home now takes one lock. The tag was deleted rather than published
over a red run, and the release below is the second attempt.

## What this does not fix

WARP did not reach the internet on that network on either attempt. That is a
network condition, not a boolean the daemon can set: what changed is that the
engine now reports it instead of drawing a connected card, and the failure
reaches the panel. The same goes for Auto: when the chosen route dies, the reason
is visible instead of only being pushed to a notification.

---

# OC Infinite 1.9.2 - the hardware pass pays for itself

1.9.1 was the first build of the route engine to run on a phone. It worked: the
panel read the daemon, URnetwork changed the exit address, a real free-limit
answer rotated the address and resumed the same chat, the tile and the
notification action both fired. It also had four defects that no emulator row
was going to show, and this release fixes them.

## Copy diagnostics actually copied an exception

The bundle is fetched from the daemon over HTTP. 1.9.1 did that on the click
thread, so Android answered with `NetworkOnMainThreadException` and that was the
text on the clipboard. The fetch now runs on `Dispatchers.IO`, and the clipboard
write follows it. The bundle is unchanged: state, options, change history, the
daemon's status lines, both provider lanes and the tails of both logs.

That matters beyond the bug: the status lines are the daemon's own account of
what a failed rotation did, which is what the next engine fix needs.

## The first-run page shows the engine it has

The page said `Route engine: missing` while the daemon was running, because
opening it refreshed the tunnel rows and never asked the daemon for state. It
now refreshes on open and keeps refreshing while it is open, so the row reports
what is there.

## Use Auto sets Auto

`Use Auto` armed Auto-rotate, which takes the panel's busy flag, and the
`setInfiniteMode("AUTO")` that followed returned at its own guard: the mode was
never set. Both daemon calls now run in one coroutine, and the panel opens so
the route is visible while it connects. A failed switch says what the daemon
said instead of a cheerful message.

## Stop works while something is happening

The daemon budgets a mode switch or a rotation at 240 seconds, and `/stop`
cancels it and releases the lock. 1.9.1 greyed the button out whenever the panel
was busy and returned early in the view model, so the one control that exists to
interrupt a slow action was unavailable for exactly that long. It is enabled
while busy or while the daemon reports rotating or recovering.

## What is still true on this phone

WARP does not connect on this network: every attempt recorded `WARP failed` with
no exit address, and Auto could not hold it. URnetwork connects and then the
relay answers something unexpected, which leaves the engine on a direct
connection. Both are network-side as far as this pass can tell, the panel and the
notification name the reason, and the next engine tag gets the diagnostics that
say more. The device page records every row, including the ones that were not
run.

---
# OC Infinite 1.9.1 - Change IP from the shade

1.9.0 copied the desktop's Infinite panel onto the phone. This release puts the
one button a person reaches for while another app is in front where Android
keeps those buttons: the Quick Settings shade, and the engine's own
notification.

## The tile

Pull down, tap **Change IP**, and the route engine runs the same `POST /new-ip`
the panel runs. The tile reads `/state` on every pull-down, so its subtitle is
the mode and the exit address, or "Changing the address" while a rotation is in
flight, or "Recovering a limit" while the watcher owns the route.

It is deliberately a view, not a supervisor. A build whose route engine is
missing says "No route engine in this build"; one whose engine is stopped says
"Open the app to start it". A tile that spawned a process would leave a daemon
nothing watches, so the tile never starts one - the foreground service already
does that every 30 seconds.

## The notification action

The engine's ongoing notification now carries **New IP** beside **Stop**. Tapping
it runs the same call and then shows what answered in the notification body for
ten seconds ("New address 198.51.100.7"), so the answer is visible without
opening the app.

If the action arrives when the service is not supervising an engine, it still
does the work and leaves a low-importance **Route** notification with the answer,
then stops: a started service must not outlive its job.

## What keeps it honest

`InfiniteActions` is the shared half - the two action ids, the words the tile
shows for a given `/state`, and the sentence a daemon answer becomes. All of it
is a pure function of JSON, so eight JVM tests pin it: a missing engine, a
stopped engine, a rotation, a recovery, the mode/address line, and a refusal
staying a refusal rather than being dressed as success.

## What is not here, and why

- **A home-screen widget** - a widget can only redraw while a process is alive,
  and this app's state lives in a daemon that is stopped when the app is. A
  widget would show a stale route and a stale address. The tile is refreshed by
  the system on every pull-down, which is why it is the right surface for this.
- **A launcher shortcut** - **Change IP** needs the panel's state to be worth a
  long-press menu; the tile is two gestures fewer.

## What is pinned

- route engine release `infinite-v0.1.4`
  (arm64 `90ce03cc49403f84a37a537a42d1216090da582719c71eee7466846a1b7e0eb6`,
  x86_64 `d9ef5b52d3f36b6e23b8e736ce82f279f7236dce6351ac299720fb6ceace6461`)
- `infinite-core` at commit `d73724065723d054428375c37ca5acfce412f0b2`

Package `1.9.1`, versionCode 15. Install over 1.9.0; the signing key is unchanged
and no uninstall is needed.

## Not hardware-verified

The tile and the notification action have never been tapped on a phone: the
OnePlus 11R is detached. They compile, the manifest declares them and the eight
JVM tests pin their words, but the tile's behaviour at 200% font, in the shade's
collapsed layout, and against a real rotation is recorded in
`docs/DEVICE-CHECKLIST.md` as owed.

---

# OC Infinite 1.9.0 - the desktop surfaces that fit in a phone

1.8.3 closed the gap around the route itself. This release copies the rest of
the desktop's Infinite bar: the instruction set the desktop calls Auto JB, the
free provider lanes, the diagnostics bundle, the first-run page, the health pass
and the advanced status switches. Where the desktop depends on a program the APK
cannot carry, the phone uses the app that replaces it.

## Auto JB

The desktop's `agents_md` dialog, with its presets. The daemon writes
`<data>/agents-md/AGENTS.md` and refreshes it when a preset file changes;
`/agents-md` runs the same six actions the dialog does, and every change answers
the whole state so the panel never keeps its own copy. Bundled presets plus any
`.md` dropped in `<data>/agents-md/custom/`, a save/remove pair, and the
character counter the desktop shows.

The app half is the part the desktop got for free from `service_env()`: the
engine is started with `OPENCODE_INFINITE_AUTO_JB_FILE` and the same
`OPENCODE_CONFIG_CONTENT`. The first makes the engine stop adding the project and
global `AGENTS.md` while the file has text; the second is what puts the file in
front of every request — and it carries the free hosted models' real context
windows (262k, 490k, 305k), which the engine would otherwise underestimate and
trim against. Neither needs a restart when the content changes.

## The free provider lanes

`ensure_providers()` now runs at daemon start. The provider profile is compiled
into `infinite-core` (`include_str!` of the desktop's `provider-profile.json`),
so the DeepAI and OmniRoute models are written into `opencode.json` on first
start with no extra asset, and they survive the next run — there is a host test
for exactly that. `/providers` reports both lanes and saves their keys.

The DeepAI browser login stays desktop-only: it shells out to `xdg-open` or
`rundll32`. The sheet takes a key or a router URL directly, and the models appear
after **Restart engine**, which is what the desktop does with the same file.

## Diagnostics, one tap

`GET /diagnostics` answers the live state, every saved option, the ten-entry
change history, the last status lines the daemon kept, both provider lanes and
the host paths. **Copy diagnostics** puts that plus the tails of `infinite.log`
and `engine.log` on the clipboard — the bundle the checklist asks for when a
route fails.

The daemon keeps its own 24-line ring of status notes, deduplicated, so the
bundle still says what happened when the app that watched it is gone.

## The first-run page, the health pass and the switches

- **First run** opens the desktop's ConnectionDialog as one page: what this
  phone can route through, and **Use Auto**, which arms Auto-rotate and picks
  Auto. Settings reopens it.
- **Health pass**: the desktop checks every 20 s and repairs a dead route at most
  every two minutes, and only while Auto-rotate is off. The app's poll does the
  same, so a tunnel that died overnight no longer waits for a tap.
- **Full status detail** and **Advanced** are now saved settings rather than a
  local toggle, which is what the desktop's two switches are.

## Tor and the VPN apps

The desktop ships Psiphon, Lantern, Tor, Mullvad and Windscribe as programs. On a
phone the app *is* the program:

- **Tor** works when Orbot is running. Orbot exposes SOCKS5 on `127.0.0.1:9050`,
  and the SOCKS route already knows how to use it, so **Use Tor** writes that
  entry and switches. With Orbot stopped the panel says to start it instead of
  switching to a dead route.
- **Psiphon, Lantern, Mullvad, Windscribe** route every app on the phone, this one
  included. The panel lists the ones installed, opens them, and says when a VPN
  is active — at which point the engine needs no proxy of its own.

## What is still not here, and why

- **Dictation** — the desktop hooks Win+H. A phone keyboard already has voice
  input, and an in-app recognizer would ask for a microphone permission to
  duplicate it.
- **Tool install** — the desktop's `toolPlan` offers to install missing CLI
  tools. The app already probes and reports them in Settings; on Android it ships
  them, so there is nothing to install.
- **Look** — rainbow bar, background image, composer box, dialog opacity, window
  size. Those are desktop window decorations.

## What keeps it honest

Ten daemon host tests, four of them new: Auto JB writing the file the engine
reads, the preset round trip, `/diagnostics` carrying the state, the changes and
the lines, and the provider lanes surviving a second run. On the JVM side,
`EngineEnvTest` parses `OPENCODE_CONFIG_CONTENT` as JSON and asserts the
instruction path and the three context limits, and `InfiniteStateTest` reads
Auto JB's presets and both lanes back through their parsers.

## What is pinned

- route engine release `infinite-v0.1.4`
  (arm64 `90ce03cc49403f84a37a537a42d1216090da582719c71eee7466846a1b7e0eb6`,
  x86_64 `d9ef5b52d3f36b6e23b8e736ce82f279f7236dce6351ac299720fb6ceace6461`)
- `infinite-core` at commit `d73724065723d054428375c37ca5acfce412f0b2`

Package `1.9.0`, versionCode 14. Install over 1.8.3; the signing key is unchanged
and no uninstall is needed.

## Not hardware-verified

The OnePlus 11R is still detached. The emulator matrix, the JVM tests and the ten
daemon host tests are green, but Auto JB reaching a real model, a real DeepAI or
OmniRoute answer, a real Orbot SOCKS5 connection, the health pass against a
dropped Wi-Fi and the provider lanes after a restart have not been run on a
phone. `docs/DEVICE-CHECKLIST.md` carries the six rows.

---

# OC Infinite 1.8.3 - what a phone actually needs from the desktop

1.8.2 made the panel honest. This release adds the three things from the desktop
that a phone can run and would miss, and leaves out the ones that only make sense
with a keyboard or a second app.

## Fix connection

The desktop's doctor, as a button. It checks the exit address first, and a route
that answers is left exactly as it is: `check_ip` restarts only a tunnel that is
gone (Tor, Psiphon, Lantern, URnetwork), never one that is merely slow. When
nothing answers it takes the rotation lock and repairs.

The desktop's dialog always runs Auto. Here the repair follows what the person
chose: Auto when Auto is on, and otherwise the route picked by name. A phone that
lost Wi-Fi for a minute should not silently swap a working URnetwork login for
WARP.

## Recent changes, kept where the change happens

The desktop keeps its last ten changes in the renderer's local storage. Android
can kill the app between a rotation and the next launch, and the daemon is the
party that performs the change, so the daemon keeps them:
`$HOME/.local/state/opencode-infinite/history.json`, ten at most, newest first,
each `{at, mode, ok, ip}`. Every switch, **New IP**, **Fix connection** and a
doctor check that found the route healthy is recorded; `/state` carries the list
and the panel shows it with the time and the address that answered.

## Download a list

The desktop's Advanced tab can pull a proxy list from a URL. `POST /fetch-list`
hands the URL to the engine's `fetch_list`, which accepts only `http`/`https`,
caps the body at 2 MB and gives up after 10 s. What arrives is appended to the
proxy box, shown before it is saved, and saved with it — the panel never writes a
list the person has not seen.

## What is still not here, and why

- **Psiphon, Lantern, Tor, Mullvad, Windscribe** — a route that needs a tunnel
  program an APK cannot carry. The panel names them instead of failing at them.
- **A setup wizard** — the panel is the wizard: Auto is one tap and it reports
  what it found.
- **The AGENTS.md editor** — a long instruction file on a phone keyboard is worse
  than the default the daemon already syncs.
- **A token readout in the chat header** — the panel shows the totals, and the
  header on a phone has no room for a second number.

## What keeps it honest

Six daemon host tests, including the ring that keeps the newest ten changes and
`/state` carrying them, and `fetch_list` refusing a `file://` URL. The JVM test
reads a full payload — history included — back through `InfiniteState.fromJson`.

## What is pinned

- route engine release `infinite-v0.1.3`
  (arm64 `02bbd500b004f4f2b1ba71f398d8fbbe81d6494ecdc3c250096f0780f530b407`,
  x86_64 `e4bb868279a878050a0fa7fb4170df6fee91fcd6a6c78902cfd550d62c1366c4`)
- `infinite-core` at commit `d73724065723d054428375c37ca5acfce412f0b2`

Package `1.8.3`, versionCode 13. Install over 1.8.2; the signing key is
unchanged and no uninstall is needed.

## Not hardware-verified

The OnePlus 11R is still detached. The emulator matrix (166 unit tests), the JVM
tests and the six daemon host tests are green, but **Fix connection** against a
real dropped Wi-Fi, a real list download and the history across a process kill
have not been run on a phone. `docs/DEVICE-CHECKLIST.md` carries the rows.
