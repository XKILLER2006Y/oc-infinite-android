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
| GET | `/state` | mode, exit IP, auto/autoRoute/rotateForever, rotating, note |
| POST | `/mode` | `{"mode":"AUTO\|WARP\|PSIPHON\|LANTERN\|TOR\|PROXY\|SOCKS\|NONE"}` |
| POST | `/new-ip` | rotate the route in use and test the new address |
| POST | `/options` | merge keys into `infinite.json` (`autoRoute`, `rotateForever`, ...) |
| POST | `/stop` | cancel a rotation or a switch in flight |
| POST | `/shutdown` | stop children and exit |

## The curl shim

`infinite-core` checks the exit IP by running `curl`. Android has no curl, so
the daemon installs `$HOME/bin/curl` as a **symlink to itself**:

```
$HOME/bin/curl -> /data/app/.../lib/arm64/liboc_infinite_exec.so
```

A script would not work: Android 10+ refuses to exec a file in the app's data
directory. The symlink target is in the native library directory, which is
allowed. The daemon sees the name it was called by (`curl`) and answers
`-s -m N [-x proxy] URL` with reqwest, then exits.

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

1. clones `opencode-infinite` at `INFINITE_REF` (pinned in the script);
2. applies the Android tunnel-name patch;
3. cross-compiles `native/oc-infinite` with the NDK (both ABIs);
4. builds `wireproxy` v1.1.3 with `CGO_ENABLED=0 GOOS=linux` for the same arch;
5. strips the daemon, asserts the ELF machine and that `NEEDED` is bionic-only;
6. publishes `oc-infinite-android-{aarch64,x86_64}.tar.gz` on `infinite-*` tags.

`app` proves the result: `fetch-engine.sh` pins the tarball digests, and
`android.yml` asserts the APK contains both `liboc_infinite_exec.so` and
`libwireproxy_exec.so`.
