# The route engine on the phone

`ai.ocinfinity.mobile` runs two processes of its own:

| process | binary (in `jniLibs/`) | what it is |
| --- | --- | --- |
| OpenCode engine | `libnode_exec.so` | Node 24 + `opencode.mjs` |
| route engine | `liboc_infinite_exec.so` | `infinite-core`, the same crate the desktop app links |
| WARP tunnel | `libwireproxy_exec.so` | userspace WireGuard → HTTP proxy |

There is no PC, no Termux, no server and no second Node process. Android 10+
only lets an app exec files that shipped in its native library directory, so
every binary is packaged as `lib*_exec.so` (`useLegacyPackaging = true`) and
exposed to the engine through symlinks in `$HOME/bin`.

## Why the app talks to a daemon

`infinite-core` is the engine behind the desktop's modes, WARP tunnel, IP watch
and free-limit recovery. It was written for Electron's main process and Rune.
On Android it runs as `oc-infinite`, a small daemon that:

- installs the host paths (`$HOME/.config/OpenCode`, `$HOME/.local/...`);
- starts the loopback proxy gate on `127.0.0.1:18120`;
- restores the saved mode with `prepare_mode()`;
- starts `watch::start_background_watch` against the engine's HTTP API, which is
  what turns a `session.step.failed` free-limit event into a rotation and a
  resume of the same chat;
- answers a JSON API on `127.0.0.1:18121` for the app.

```
app ──starts──▶ oc-infinite ──spawns──▶ wireproxy (WARP)
                    │
                    ├─ gate 127.0.0.1:18120 ──▶ the route in use
                    └─ HTTP 127.0.0.1:18121 (control)

app ──starts──▶ libnode_exec.so opencode.mjs
                    └─ HTTP_PROXY=http://127.0.0.1:18120 (NODE_USE_ENV_PROXY=1)
```

The gate holds a request for up to 75 s while a tunnel restarts and goes direct
only in NONE. That is why a rotation needs no engine restart: the engine's
proxy is always the gate, and the gate reads the saved mode on every connection.

## Control API

Every call carries `Authorization: Bearer <token>`; the token is generated once
and kept in `Prefs.infiniteToken`.

| method | path | meaning |
| --- | --- | --- |
| GET | `/health` | daemon up, `gate` says the proxy port is bound |
| GET | `/state` | mode, exit IP, `auto`/`autoRoute`, the saved options, token totals, rotating, note |
| POST | `/mode` | `{"mode":"AUTO\|WARP\|URNETWORK\|PROXY\|SOCKS\|NONE"}`; a route that answers without an exit address is probed, and a probe that fails turns the switch into a failure |
| POST | `/new-ip` | rotate the route in use and test the new address; a failure leaves its reason in `note` |
| POST | `/recover` | `{"sessionID":"..."}` - hand a chat that stopped on the free limit to the watcher |
| POST | `/options` | merge keys into `infinite.json` (`auto`, `fast`, `attempts`, `country`, `custom`, `socks`, `rotateUrl`, `warpEngine`, `warpStable`, `rotateForever`, `autoResumeGoal`) |
| POST | `/clear-burned` | forget the addresses a rotation already used |
| POST | `/fix` | the doctor: check the exit address, rebuild the route only when nothing answers, and record it as a route change only when a route was in use |
| POST | `/fetch-list` | `{"url":"https://..."}` - download a plain-text proxy list |
| GET | `/agents-md` | Auto JB: whether it is on, the content, the presets, the file the engine reads |
| POST | `/agents-md` | `{"action":"enabled\|content\|reset\|preset\|save\|delete"}` - every change answers the whole state |
| GET | `/providers` | the DeepAI and OmniRoute lanes and whether their keys are saved |
| POST | `/providers` | `{"deepaiKey":"…","omnirouteUrl":"…","omnirouteKey":"…"}` - empty fields keep what is saved |
| GET | `/diagnostics` | state, options, history, the last status lines, both provider lanes, paths |
| POST | `/stop` | cancel a rotation or a switch in flight |
| POST | `/shutdown` | stop children and exit |

`/state` carries every key the panel edits, and the daemon's host tests assert
that: a control whose key stops arriving would silently show its default (an
empty proxy list, Auto-rotate looking off while it is armed).

`auto` is the switch that arms recovery; the watcher refuses to rotate without
it. `autoRoute` only records that Auto picked the route in use, which is why the
panel shows it as the Auto chip rather than as a toggle.

Every action that fails says why. `/mode`, `/new-ip` and `/fix` write the reason
into the daemon's `note` and into its status lines, so the panel's **Last step**
row shows it immediately and `/diagnostics` still carries it after the fact.
Two rules keep that honest: a switch that answers `ok` without an exit address is
probed, and a probe that does not answer makes the switch a failure instead of a
`connected` card next to `not checked yet`; and the doctor's probe only becomes a
history entry when a route was in use, so a direct connection cannot masquerade
as a route change.

### The routes this build can run

Auto, WARP, URnetwork, Proxy, SOCKS5 and None. Psiphon, Lantern, Tor, Mullvad
and Windscribe drive a separate tunnel program that the desktop installer ships;
an APK cannot exec a binary it does not carry. WARP is the route Auto finds on a
phone: `AUTO_ORDER` tries WARP first.

On Android the app is the tunnel program, so the panel offers what the phone
actually has instead of a choice that would fail after a wait:

- **Tor** is reachable when Orbot is installed and running. Orbot exposes SOCKS5
  on `127.0.0.1:9050`, and the SOCKS route already knows how to use one, so
  **Use Tor** writes that entry and switches to SOCKS. If Orbot is not
  listening the panel says to start it rather than switching to a dead route.
- **Psiphon, Lantern, Mullvad, Windscribe** are Android VPN apps. A VPN routes
  every app on the phone, this one included, so the engine follows it with no
  proxy of its own. The panel lists the ones installed, opens them, and says so
  when a VPN is active. The mode stays a direct route in that case: pointing the
  gate at a second tunnel would only make the phone slower.

### Auto JB, the instruction set every request carries

`infinite-core`'s `agents_md` is exposed rather than reimplemented. The daemon
writes `<data>/agents-md/AGENTS.md` and refreshes it when a preset file changes,
and `POST /agents-md` runs the same six actions the desktop dialog runs:
`enabled`, `content`, `reset`, `preset`, `save`, `delete`. Presets are the
bundled ones plus any `.md` dropped in `<data>/agents-md/custom/`.

The app half is two environment variables, exactly what the desktop's
`service_env()` sets for the same engine:

- `OPENCODE_INFINITE_AUTO_JB_FILE` names that file, so the engine's instruction
  loader drops the project and global `AGENTS.md` while the file has text;
- `OPENCODE_CONFIG_CONTENT` carries `{"instructions":[<file>], …}`, which is what
  puts the file in front of every request — plus the real context limits of the
  free hosted models, which the engine would otherwise underestimate and trim
  conversations it did not have to.

Neither needs a restart when the content changes: the engine reads the file per
request, and the daemon owns the file.

### The free provider lanes

`ensure_providers()` runs at daemon start. The provider profile is compiled into
the binary (`include_str!` of the desktop's `provider-profile.json`), so no asset
has to ride along: the DeepAI and OmniRoute models are written into
`$HOME/.config/opencode.json` on first start and kept across runs. `/providers`
reports what is there and saves the keys the desktop dialog edits.

What is desktop-only is the DeepAI browser login: it opens a browser with
`xdg-open`/`rundll32`. On a phone the sheet takes a key or a router URL directly
and the models appear after an engine restart, which is what the desktop does
with the same file anyway.

### The health pass

The desktop checks its dot every 20 s and repairs a dead route at most every two
minutes, and only while Auto-rotate is off — during a limit recovery the watcher
owns the route, and a doctor switching modes would break it. The app's poll does
the same: every fourth five-second tick calls `POST /fix` under that rule.

### The doctor and the change history

`POST /fix` is the desktop's doctor: it checks the exit address, and a route that
answers keeps its tunnel. When nothing answers it takes the rotation lock and
repairs — Auto when `autoRoute` is set, otherwise the route picked by name, so a
working URnetwork login is not swapped for WARP because the Wi-Fi blinked.

Every switch, New IP and repair appends to
`$HOME/.local/state/opencode-infinite/history.json` (ten at most, newest first)
and `/state` carries the list. The daemon keeps it rather than the app because
Android can kill the app between a rotation and the next launch, and the daemon
is the party that performs the change.

### Outside the app

Two surfaces reach the route engine without opening it:

- **Quick Settings tile** (`InfiniteTileService`, "Change IP"): reads `/state` on
  `onStartListening`, shows the mode and exit address (or that a rotation or a
  recovery is in flight), and runs `POST /new-ip` on a tap on a worker thread.
  It never starts the daemon: `EngineService` is the supervisor, and a tile that
  spawned a process would leave one nothing watches.
- **The engine notification's New IP action**: the same call, handled by
  `EngineService`, which puts what answered into the notification body for ten
  seconds. When the service is not supervising an engine it still does the work,
  leaves a low-importance **Route** notification and stops.

Both go through `InfiniteActions`, which is a pure function of `/state` for the
words it shows, so a build with no route engine says so instead of looking
ready. There is no home-screen widget on purpose: it could only redraw while a
process is alive, and this app's state lives in a daemon that stops with it.

## The curl shim

`infinite-core` checks the exit IP by running `curl`. Android has no curl, so
the daemon installs `$HOME/bin/curl` as a **symlink to itself**:

```
$HOME/bin/curl -> /data/app/.../lib/arm64/liboc_infinite_exec.so
```

A script would not work: Android 10+ refuses to exec a file in the app's data
directory. The symlink target is in the native library directory, which is
allowed. The daemon sees the name it was called by (`curl`) and answers
`-s -m N [-x proxy] [-o path] [-w format] [-f] URL` with reqwest, then exits.
`-o`, `-w %{http_code}` and `-f` are part of the contract, not decoration:
`proxy_works` reads only the status line while sending the body to
`/dev/null`.

## The daemon is supervised

The engine is a child of the app process and is kept alive by a foreground
service. The daemon is a second child, and it is the one that owns rotation, so
the service checks it too: every 30 seconds, on the worker thread, a health call
to `127.0.0.1:18121`. If the daemon died while Node kept running, it is started
again and the engine is left alone - its proxy environment already points at
the gate.

## A limit the app missed

The watcher only acts on a live event. Android can freeze or kill the whole app
process, and the daemon with it, so the free-limit failure can be in the chat
before the watcher is back. On every transcript refresh the app then looks at
the newest message: if it is an assistant message with error type
`provider.free-limit` (or the engine's "Free usage limit reached" text), Auto
is on, the failure is under 30 minutes old, and this message has not been handed
over in the last 30 minutes, the app calls `POST /recover`.

The endpoint does not rotate anything itself. It gives the session to the
running watcher, which inserts it into the same pending set a stream event uses;
the watcher holds the lock, changes the route and posts the continue message.
The hand-over record is kept in SharedPreferences, so a restart does not rotate
for the same failure again.

## The WARP tunnel

`infinite-core` looks for `wireproxy-linux-arm64` (or `-x64`) in
`$HOME/bin` and then on `PATH`. `Toolchain.OPTIONAL` links:

```
$HOME/bin/wireproxy             -> libwireproxy_exec.so
$HOME/bin/wireproxy-linux-arm64 -> libwireproxy_exec.so
$HOME/bin/wireproxy-linux-x64   -> libwireproxy_exec.so
```

Upstream only recognised Linux and macOS when picking that name, so
`.github/scripts/patch-android-warp.py` extends those two branches to
`target_os = "android"`. The patch fails the build if upstream moves them.

WARP registration goes through Cloudflare's API (`warp_direct.rs`), which writes
`$HOME/.local/state/opencode-infinite/warp/...`, then starts the tunnel on
`127.0.0.1:40001` with a config that includes `DNS = 1.1.1.1`, so the tunnel
resolves names inside itself.

## Build

`.github/workflows/infinite.yml` → `.github/scripts/build-infinite.sh`:

1. checks out `opencode-infinite` at the commit pinned in
   `.github/scripts/prepare-infinite.sh` (the host tests use the same script);
2. applies the Android tunnel-name patch;
3. cross-compiles `native/oc-infinite` with the NDK (both ABIs);
4. builds `wireproxy` v1.1.3 with `CGO_ENABLED=0 GOOS=linux` for the same arch;
5. strips the daemon, asserts the ELF machine and that `NEEDED` is bionic-only;
6. publishes `oc-infinite-android-{aarch64,x86_64}.tar.gz` on `infinite-*` tags.

`app` proves the result: `fetch-engine.sh` pins the tarball digests, and
`android.yml` asserts the APK contains both `liboc_infinite_exec.so` and
`libwireproxy_exec.so`.
