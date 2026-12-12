# OC Infinite 1.8.0 - the phone rotates its own IP

On a PC, OpenCode Infinite notices when a free model answers "limit reached",
changes the exit IP and continues the same chat. On the phone it did not: the
engine bundle in 1.7.1 had no route code at all. The rotation lives in the
desktop's Electron main process and in `infinite-rs`, a native addon that was
never built for Android. So the phone ran the engine, the engine hit the free
limit, and there was nothing underneath it to rotate anything.

This release puts that engine on the phone.

## `infinite-core` runs as a daemon

`infinite-core` is the crate the desktop app links for modes, the WARP tunnel,
the IP watch and free-limit recovery. It was written for a desktop process, so
this build wraps it in a small Android daemon instead of a Node addon:

| process | binary | what it is |
| --- | --- | --- |
| route engine | `liboc_infinite_exec.so` | the daemon around `infinite-core` |
| WARP tunnel | `libwireproxy_exec.so` | userspace WireGuard, v1.1.3 |

Both ship in the APK's native library directory, because Android 10+ only lets
an app execute files that shipped there. The daemon starts before Node, owns a
loopback proxy gate on `127.0.0.1:18120`, restores the saved mode with
`prepare_mode()`, and starts the engine's own background watch.

That watch is the part that recovers. It watches the engine's event stream, sees
the free-limit failure, rotates the route, and resumes the same chat - the same
code path the desktop runs. The app only displays it and offers the switches.

## The engine talks through the gate

The engine process is started with:

```
HTTP_PROXY=http://127.0.0.1:18120   HTTPS_PROXY=...   ALL_PROXY=...
NO_PROXY=127.0.0.1,localhost,::1    NODE_USE_ENV_PROXY=1
```

Node 24 honours those variables, so every model request leaves through the
gate. The gate reads the saved mode on each connection and can hold a request
for up to 75 seconds while a tunnel restarts, then resume it. That is why a
rotation needs no engine restart and a model switch does not drop the stream:
the process never learns that the route changed.

## Android has no curl, so the daemon is curl

`infinite-core` checks the exit IP by running `curl`. Android ships no curl and
refuses to execute a script in app data. The daemon therefore installs
`$HOME/bin/curl` as a **symlink to itself**, from the native library directory,
and answers `-s -m N [-x proxy] URL` with reqwest. A shell script would fail here
- the restriction is on execution, not on reading.

## WARP is real, not proxied through a client

`wireproxy` is rebuilt statically for both ABIs and linked into `$HOME/bin` under
the names `infinite-core` looks for. Upstream only treated Linux and macOS as
"has wireproxy" when choosing that name, so
`.github/scripts/patch-android-warp.py` extends the same branch to
`target_os = "android"`; the patch fails the build if upstream moves those
lines. Registration writes the WARP profile under `$HOME/.local/state/...` and
the tunnel comes up on `127.0.0.1:40001` with DNS inside the tunnel.

## What the sheet does

Settings -> Infinite now reads the daemon instead of guessing:

- the live mode, the exit IP, and whether the tunnel is ready;
- **Auto** and the concrete routes: WARP, Psiphon, Lantern, Tor, None;
- **New IP** (rotate now) and **Stop** (cancel a rotation in flight);
- auto-rotate when a route is spent, and keep rotating for a long session.

Psiphon, Lantern and Tor are wired to the same core code, but their desktop
clients are external binaries this APK does not ship, so choosing one reports
that the client is missing instead of pretending. WARP, Auto and None need no
external client and are the routes this build can actually carry. Mullvad,
Windscribe, URnetwork and the free proxy list are not here for the same reason.

## Verification

Nothing was compiled on a user machine.

- Route engine: [48988004846](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48988004846)
  cross-compiled `infinite-core` and `wireproxy` for both ABIs, asserted the ELF
  machine and that the daemon needs only bionic, and published
  `oc-infinite-android-{aarch64,x86_64}.tar.gz`.
  [48988304337](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48988304337)
  published them on `infinite-v0.1.0`.
- The APK: [48990814579](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48990814579)
  pins those tarballs by SHA-256 and fails unless the APK contains both
  `liboc_infinite_exec.so` and `libwireproxy_exec.so`.
- Device: [48990814552](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48990814552)
  - **31 tests per API, 0 failures, 1 documented skip**. The new
  `InfiniteDaemonTest` starts the real engine, proves the daemon answers
  `/health`, tunnels a `CONNECT` through the gate to a loopback echo server,
  proves both `wireproxy` names are executable, and round-trips the options.

The OnePlus 11R was not attached for this release, so rotation has not yet been
run on hardware. That pass is listed in `docs/DEVICE-CHECKLIST.md` and is the
first thing to do when the phone is back. Run IDs and the APK digest are in
`docs/VERIFICATION.md`; the architecture is in `docs/INFINITE.md`.

## Installing

This build keeps the project signature from 1.7.1, so it installs over it
without an uninstall and without touching your data. `versionCode` is 10.
