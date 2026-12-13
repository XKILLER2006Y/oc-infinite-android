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

## 1.8.0 through 1.9.1 are not in this pass

1.8.0 adds the route engine (WARP, the proxy gate, IP rotation, free-limit
recovery), 1.8.1 adds the recovery path for a limit the app missed, 1.8.2
exposes the desktop's controls and moves Auto-rotate onto the switch that arms
recovery, 1.8.3 adds the connection doctor, the change history and a proxy list
downloaded from a URL, 1.9.0 adds Auto JB with its presets, the free provider
lanes, route diagnostics, the first-run page, the desktop's health pass and the
phone's tunnel-app rows, and 1.9.1 adds the Quick Settings tile and the
notification's **New IP** action. None of that existed when the phone was last
attached, so this page does not cover it and no row above should be read as
covering it. The first things to run when the phone is back are the checklist
rows **Route rotation**, **Limit after a freeze**, **Auto-rotate off**, **Proxy
and SOCKS5**, **URnetwork**, **Fix connection**, **Download a list**, **Change
history**, **Auto JB**, **Provider lanes**, **Route diagnostics**, **First run**,
**Health pass**, **Tunnel apps**, **Quick Settings tile** and **Notification
action**; until they are recorded here, those releases are emulator- and
host-tested only.

## What this does and does not claim

It claims 1.7.1 installs, starts in about 2.3 seconds, follows the app's theme
and font settings, keeps its engine alive with the screen off, and runs real
commands in a real PTY on a real OnePlus 11R.

It does not claim battery efficiency, notification delivery or an agent
conversation on this device. Those need credentials and instrumentation the run
did not have, and the checklist says so rather than turning a green matrix into a
broader claim.
