# Port notes — OpenCode Infinite on Android

## The constraint that shapes everything

OpenCode Infinite is a Bun/TypeScript server with a Rust recovery engine. Neither runs on Android as shipped:

| Piece | Desktop build | Android reality |
|---|---|---|
| CLI + server (`packages/cli`) | Bun single-file binary, or Node SEA | Bun targets glibc; Android is bionic. Node SEA for `linux-arm64` is also glibc. |
| Web UI (`packages/app`) | bundled into the CLI | runs fine in a WebView, but the TUI needs a terminal |
| Engine (`crates/infinite-core`) | Rust, native | cross-compiles for `aarch64-linux-android` with the NDK |
| Native modules (`node-pty`, `@parcel/watcher`, `ffi-rs`, photon) | prebuilt, per platform | only `node-pty` has a bionic build; photon is WASM and ships; the other two are absent and degrade soft |

So a port is not "wrap the Electron app". It is: get a Node runtime on the phone, get the engine and its native modules running on that runtime, and build a UI that is honest about the size of a phone.

## Architecture of this app

```
┌─────────────────────────────── Android app ───────────────────────────────┐
│  Compose UI  ──  AppViewModel  ──  Api (OkHttp)  ──  SSE /api/event        │
│                        │                                                  │
│                        └──  EngineManager ── EngineRuntime (ProcessBuilder)│
│                                   │ forever-on foreground EngineService    │
│                                   ▼                                       │
│  nativeLibraryDir/libnode_exec.so  (Termux Node, sonames rewritten)        │
│  filesDir/engine/opencode.mjs + assets   (engine bundle from APK assets)   │
│                                   │ 127.0.0.1:4096                         │
└───────────────────────────────────┴───────────────────────────────────────┘
```

The app never proxies prompts. It talks to the server directly, the way the desktop window does, so sessions, permissions and tool calls are the same objects.

## How Node runs without Termux

Android forbids executing files from writable app storage, but still allows
executing the app's own native libraries, and the app's linker namespace already
searches `nativeLibraryDir` for dependencies. That is the whole trick:

1. `runtime` workflow fetches Termux's `nodejs-lts`, `bash`, `ripgrep`, `git`
   and their shared libraries (`openssl`, `c-ares`, `libicu`, `libsqlite`,
   `zlib`, `libc++`, `readline`, `ncurses`, `pcre2`, `libcurl`). Termux builds
   against bionic with the NDK, which is exactly Android's libc.
2. `patchelf` renames the versioned sonames (`libssl.so.3`, `libicuuc.so.79`,
   `libz.so.1`) to plain `lib*.so` — the only names an APK can carry — rewrites
   each library's RPATH to `$ORIGIN`, and verifies the dependency closure.
3. The runtime is published as `node-runtime-{aarch64,x86_64}.tar.gz`.
4. `fetch-engine.sh` stages those tarballs into `app/src/main/jniLibs/<abi>/`
   and the engine bundle into `app/src/main/assets/engine/`.
5. On first engine start the app copies the bundle to `filesDir/engine`, then
   runs `libnode_exec.so opencode.mjs serve --hostname 127.0.0.1 --port 4096`
   with `HOME`, `TMPDIR`, `OPENCODE_PASSWORD` and the bundled CA store.
6. A foreground service owns the process lifetime so Android does not reap it
   when the app is backgrounded. A watchdog restarts a dead engine with
   exponential backoff (5 s to 60 s) and updates the ongoing notification.
7. The app symlinks the shipped binaries into `filesDir/bin` and puts that
   directory first on the engine's `PATH`. `SHELL=$HOME/bin/bash` is what
   `packages/core/src/shell/select.ts` resolves, `rg` is what
   `packages/core/src/ripgrep/binary.ts` finds before it would otherwise
   download a glibc build that cannot exec on bionic, and `GIT_EXEC_PATH`
   points at the same directory so `git-remote-https` resolves. If bash is
   absent, the shell falls back to toybox `/system/bin/sh`.

OpenSSL has no system trust store on Android, so the APK ships Mozilla's roots
and the engine gets `SSL_CERT_FILE`. Without that, provider HTTPS fails with a
self-signed-certificate error even though the network is fine.

## Protocol used

Taken from `packages/protocol/openapi.json` in the upstream repository.

| Need | Endpoint |
|---|---|
| server identity | `GET /api/info` |
| sessions | `GET/POST /api/session`, `GET/PATCH/DELETE /api/session/{id}` |
| messages | `GET /api/session/{id}/message` |
| prompt | `POST /api/session/{id}/prompt` |
| stop | `POST /api/session/{id}/interrupt` |
| permissions | `GET /api/session/{id}/permission`, `POST .../permission/{requestID}/reply` |
| model / agent | `GET /api/model`, `GET /api/agent`, `POST /api/session/{id}/model`, `.../agent` |
| live events | `GET /api/event` (SSE) |
| usage limits | `GET /api/experimental/usage/limits` |
| pairing | `GET /auth/connect/{code}` → `{ token }` |

Auth is HTTP Basic with username `opencode` and the server password as the password, which is what the server's own auth layer expects. For the on-device engine the app generates a 32-byte URL-safe credential on first run, stores it in `SharedPreferences`, exports it to the Node process as `OPENCODE_PASSWORD`, and uses it for HTTP and SSE. Localhost needs no pairing.

## Staged plan

**Stage 1 — shipped**
- Native client, on-device-first: default server `127.0.0.1:4096`.
- Engine manager: probe, start, stop, foreground-service lifetime, log tail.

**Stage 2 — engine bundle pipeline (CI)** — shipped
- `engine` workflow builds the CLI for Node on `linux-arm64`:
  - `bun install` the monorepo (all os/cpu optional deps)
  - `bun run build:node -- --bundle-only` → a single `dist-node/opencode.mjs`
  - glibc `.node` addons are stripped, because a hard `require` of a foreign ELF
    would kill the process; the bundle is smoke-tested after stripping
    (`--version`, `--help`) and booted once to answer `/api/info`
  - publishes `oc-engine-android-arm64.tar.gz` on `engine-*` tags

**Stage 2.5 — embedded Node runtime** — shipped
- `runtime` workflow repackages Termux's Node and shared libraries as Android
  native libraries and publishes them on `runtime-*` tags.
- The app execs Node from `nativeLibraryDir`; Termux is no longer a dependency.
- `EngineBootTest` proves it on a real Android device: the engine answers
  `/api/info`, lists sessions, and creates one, with no host and no Termux.

**Stage 3 — native addons that matter** — node-pty shipped
- `node-pty` is compiled for bionic in `engine.yml`: the `pty` job reads the
  `nodejs-lts` version from Termux's package index, builds `src/unix/pty.cc`
  with the NDK for arm64 and x86_64 (C++20, 16 KB pages), and asserts the addon
  links only bionic libraries.
- Both builds ride in the engine tarball under `pty/`; the app points
  `OPENCODE_NODE_PTY_PATH` at that wrapper. The CLI entry overwrites that
  variable with its own asset root, so the bundle also carries a stub at
  `assets/@lydell/node-pty-linux-arm64/lib/index.js` that hands control back to
  the wrapper, which picks the ABI at runtime.
- `PtyTest` proves it on the emulator: create a PTY, run bash inside it, exit 0
  and read the file the command wrote.
- `TerminalModel` interprets the stream xterm-style (CSI cursor/erase/scroll/
  insert, SGR including 256 and true colour, alternate screen, DEC graphics,
  wide cells, DSR/DA replies), and `TerminalFlowTest` proves it over the real
  socket: the engine clears the screen and paints `OC_VT_OK` on row 0.
- `@parcel/watcher` and `ffi-rs` have no bionic builds and stay lazy/absent;
  photon is WASM and ships. [`NATIVE-ADDONS.md`](NATIVE-ADDONS.md) has the
  per-module detail.

**Stage 4 - the route engine on the phone** - shipped
- `infinite-core` is the same crate the desktop app links. It is not a napi
  addon here: `native/oc-infinite` is a small daemon around it, cross-compiled
  for both ABIs in `infinite.yml` and shipped as `liboc_infinite_exec.so`.
- The daemon owns the proxy gate on `127.0.0.1:18120`, restores the saved mode
  with `prepare_mode()`, and runs the engine's own free-limit watch
  (`watch::start_background_watch`) against the engine's HTTP API. A limit
  event rotates the route and resumes the same chat; no PC, no second Node.
- The engine is started with `HTTP_PROXY` pointing at the gate and
  `NODE_USE_ENV_PROXY=1`, so a rotation applies to the running process. The
  gate holds a request while a tunnel restarts and goes direct only in NONE.
- WARP uses `wireproxy` v1.1.3, rebuilt statically for `linux-{arm64,amd64}`
  and shipped as `libwireproxy_exec.so`. `.github/scripts/patch-android-warp.py`
  teaches upstream's tunnel-name branch that Android is Linux.
- Android has no `curl`, and `infinite-core` checks its exit IP with one. The
  daemon installs `$HOME/bin/curl` as a symlink to itself (a script in app data
  cannot be exec'd on Android 10+) and answers those calls with reqwest.
- The Infinite sheet drives the daemon: Auto, WARP/Psiphon/Lantern/Tor/None,
  New IP, Stop, auto-rotate and keep-rotating, with the mode, exit IP and the
  last step. [`INFINITE.md`](INFINITE.md) has the API and the packaging.
- Still not on the phone: Psiphon, Lantern and Tor (their desktop clients are
  external binaries), URnetwork, the Mullvad/Windscribe clients and the free
  proxy list. Their desktop implementations spawn binaries or open `keyring`
  entries that Android does not have, so picking one reports that the client is
  missing. The routes that need no external client - Auto, WARP and None - are
  the ones this build can carry.
- Push notifications are in place for backgrounded replies and permission
  requests; a push service is only needed if the app process is gone entirely.
- Move the UI onto the shared `session-ui` package if upstream publishes a
  Compose Multiplatform surface.

## Known limits today

- Recursive directory watching is the one real gap: `@parcel/watcher` has no
  bionic build, so config/skill hot-reload does not fire on the phone; file-level
  watches use `fs.watch`, and the engine applies changes on restart. `ffi-rs` is
  desktop-only and stubbed. photon is WASM and ships.
- The terminal is not a pixel-perfect VT: sixel/kitty graphics, mouse reporting
  and a few double-width edge cases are out of scope. Text, cursor addressing,
  colours, scroll regions, the alternate screen and full-screen TUIs work.
- The engine is a child of the app process. If Android kills the process, the
  foreground service restarts it; the port and sessions recover from disk.
- Provider keys are environment variables read at engine start, so a change
  needs a restart. They are sealed with an Android Keystore AES-256-GCM key;
  only ciphertext sits in `SharedPreferences`, and the diagnostics bundle never
  includes a key or the local credential.
- Shared folders work through `MANAGE_EXTERNAL_STORAGE` (all-files access),
  which a sideloaded build can request but a Play Store build cannot. Without
  it only the app's private workspace is writable; the folder picker says so
  instead of showing an empty list.
- On Android 13+ the foreground-service and reply notifications need
  `POST_NOTIFICATIONS`; the engine starts either way, but a denied permission
  hides the notifications.
- The builtin `opencode` provider's free models are rate-limited per address;
  the hosted-provider test skips with the provider's message when the quota is
  gone.
- Image attachments go as data URLs. Large photos are downscaled to 1600 px /
  JPEG 82 before upload.
- The event stream is treated as a hint: on any relevant event the app refetches
  messages, throttled. That keeps the client correct across every event type
  without reimplementing the projection.

## Build

All builds happen in GitHub Actions, on purpose. Nothing is compiled on the developer machine.

```
.github/workflows/android.yml    → unit tests + staged engine/runtime + debug/release APKs
.github/workflows/infinite.yml   infinite-core daemon + wireproxy, per ABI
.github/workflows/device.yml     → emulator: UI, engine boot, tools, agent loop, storage, notifications, PTY, hosted provider
.github/workflows/engine.yml     → bionic PTY build + oc-engine-android-arm64.tar.gz
.github/workflows/runtime.yml    → node-runtime-{aarch64,x86_64}.tar.gz
```

Local builds are possible with JDK 17, Android SDK 36 and Gradle 8.14.3, but they are not the supported path.

## Verification

| Layer | What runs | Where |
|---|---|---|
| Pure logic | `ApiInputTest`, `ModelsTest`, `NotifyPolicyTest`, `TerminalModelTest`, `TerminalRunsTest`, `Utf8StreamTest`, `EngineUpdaterTest`, `TarGz`, `FmtTest`, `EngineEnvTest` | `gradle :app:testDebugUnitTest` in CI |
| Compilation | Kotlin + resource merge + DEX | `gradle :app:assembleDebug` in CI |
| APK content | runtime libs, `assets/engine/opencode.mjs`, `assets/engine/pty/*/pty.node`, `assets/cacert.pem` | `android.yml` |
| UI on a device | `ConnectScreenTest` (hero, engine card, loopback, controls) + screenshot | `device.yml` on an API 34 emulator |
| Engine on the device | `EngineBootTest`: starts Node from `nativeLibraryDir`, asserts `/api/info`, `/api/session`, creates a session | `device.yml` |
| Route engine | `InfiniteDaemonTest`: daemon answers `/health`, the gate tunnels a CONNECT to a loopback echo server, `wireproxy` is linked for the ABI, options round-trip | `device.yml` |
| Agent loop | `AgentLoopTest`: mock provider -> shell tool -> tool result -> final answer | `device.yml` |
| Storage | `StorageTest`: all-files appop, engine writes into `/sdcard/Download` through its shell | `device.yml` |
| Notifications | `NotificationTest`: the reply and permission channels actually post | `device.yml` |
| Terminal | `PtyTest`: bionic addon loads, `forkpty` runs bash, exit code 0, file written. `TerminalFlowTest`: the screen model receives the engine's clear+home sequence and paints the text | `device.yml` |
| Hosted provider | `RealProviderTest`: builtin `opencode` free model answers on device; skips when the free tier is exhausted | `device.yml` |
| Engine bundle | `node opencode.mjs --version` / `--help` after stripping, then a boot that answers HTTP | `engine.yml` |

The tests cover the parts that fail silently: exec of the runtime, the CA store,
markdown shapes models actually emit, formatting, and pairing/base-URL parsing. UI is
verified by compile plus on-device review.
