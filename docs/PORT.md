# Port notes — OpenCode Infinite on Android

## The constraint that shapes everything

OpenCode Infinite is a Bun/TypeScript server with a Rust recovery engine. Neither runs on Android as shipped:

| Piece | Desktop build | Android reality |
|---|---|---|
| CLI + server (`packages/cli`) | Bun single-file binary, or Node SEA | Bun targets glibc; Android is bionic. Node SEA for `linux-arm64` is also glibc. |
| Web UI (`packages/app`) | bundled into the CLI | runs fine in a WebView, but the TUI needs a terminal |
| Engine (`crates/infinite-core`) | Rust, native | cross-compiles for `aarch64-linux-android` with the NDK |
| Native modules (`node-pty`, `@parcel/watcher`, sqlite, photon) | prebuilt | must be rebuilt for android-arm64 |

So a port is not "wrap the Electron app". It is: get a Node runtime on the phone, get the engine and its native modules running on that runtime, and build a UI that is honest about the size of a phone.

## Architecture of this app

```
┌─────────────────────────────── Android app ───────────────────────────────┐
│  Compose UI  ──  AppViewModel  ──  Api (OkHttp)  ──  SSE /api/event        │
│                        │                                                  │
│                        └──  EngineManager  ──  Termux RUN_COMMAND bridge   │
└───────────────────────────────┬───────────────────────────────────────────┘
                                │  127.0.0.1:4096
┌───────────────────────────────▼───────────────────────────────────────────┐
│  Termux: Node + opencode serve + (later) infinite-core .so                 │
└───────────────────────────────────────────────────────────────────────────┘
```

The app never proxies prompts. It talks to the server directly, the way the desktop window does, so sessions, permissions and tool calls are the same objects.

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

Auth is HTTP Basic with username `opencode` and the server password as the password, which is what the server's own auth layer expects. For the on-device engine the app generates a 32-byte URL-safe credential on first run, stores it in `SharedPreferences`, exports it as `OPENCODE_PASSWORD` in the Termux launch script, and uses it for HTTP and SSE. Localhost needs no pairing.

## Staged plan

**Stage 1 — shipped in this repo**
- Native client, on-device-first: default server `127.0.0.1:4096`.
- Engine manager: probe, start, stop, bootstrap script, Termux permission flow.
- Engine bundle is downloaded once by the bootstrap script; Node is installed by Termux.

**Stage 2 — engine bundle pipeline (CI)** — wired, first artifact building
- `engine` workflow builds the CLI for Node on `linux-arm64`:
  - `bun install` the monorepo (all os/cpu optional deps)
  - `bun run build:node -- --bundle-only` → a single `dist-node/opencode.mjs` (~16 MB)
  - glibc `.node` addons are stripped, because Termux is bionic and a hard
    `require` of a foreign ELF would kill the process; the bundle is smoke-tested
    after stripping (`--version`, `--help`)
  - publishes `oc-engine-android-arm64.tar.gz` as a release asset on `engine-*` tags
- The app's bootstrap downloads that tarball into `~/.oc-infinite/app`, runs
  `node ~/.oc-infinite/app/opencode.mjs serve --hostname 127.0.0.1 --port 4096`
  from the Termux home (so the agent's project is the user's files, not the
  bundle), and adds `--experimental-sqlite` on Node lines that still gate
  `node:sqlite`.

**Stage 2.5 — native addons that matter**
- `node-pty`, `@parcel/watcher`, `photon` and `ffi-rs` have no bionic builds.
  The server starts without them; features that need a real terminal or a
  native watcher fall back or fail soft. Rebuilding them with the NDK is the
  next pipeline step, and the app does not depend on them to chat.

**Stage 3 — embedded runtime, no Termux**
- Ship Node as `libnode.so` in `jniLibs` (nodejs-mobile or a custom Node-for-Android build), spawn it from the app's own process, and drop the Termux dependency.
- Same for `infinite-core` as `libinfinite-core.so`, so proxy rotation runs on the phone.
- Bundle the JS with the APK. This is the end state: one APK, offline, no companion.

**Stage 4 — polish**
- Foreground service for the engine with a persistent notification and wake lock.
- Push notifications for permission requests when the app is backgrounded.
- Move the UI onto the shared `session-ui` package if the upstream project ever publishes a Compose Multiplatform surface.

## Known limits today

- Termux is a dependency in Stage 1. Without it there is no Node runtime on the phone.
- Starting the engine requires `allow-external-apps=true` in Termux; the app explains this and can copy the bootstrap script.
- Foregrounding the engine is manual. Stage 2 adds a service.
- Image attachments go as data URLs. Large photos are downscaled to 1600 px / JPEG 82 before upload.
- The event stream is treated as a hint: on any relevant event the app refetches messages, throttled. That keeps the client correct across every event type without reimplementing the projection.

## Build

All builds happen in GitHub Actions, on purpose. Nothing is compiled on the developer machine.

```
.github/workflows/android.yml    → unit tests + debug APK artifact
.github/workflows/device.yml     → emulator: Compose UI tests + screenshot
.github/workflows/engine.yml     → oc-engine-android-arm64.tar.gz for the phone
```

Local builds are possible with JDK 17, Android SDK 36 and Gradle 8.14.3, but they are not the supported path.

## Verification

| Layer | What runs | Where |
|---|---|---|
| Pure logic | `EngineScriptTest`, `MarkdownParserTest`, `FmtTest`, `ApiInputTest` | `gradle :app:testDebugUnitTest` in CI |
| Compilation | Kotlin + resource merge + DEX | `gradle :app:assembleDebug` in CI |
| UI on a device | `ConnectScreenTest` (hero, engine card, loopback, controls) + screenshot | `device.yml` on an API 34 emulator |
| Engine bundle | `node opencode.mjs --version` / `--help` after stripping native addons | `engine.yml` |
| Device | sideload, start engine, send a prompt | manual |

The tests cover the parts that fail silently: shell bootstrap drift, markdown
shapes models actually emit, formatting, and pairing/base-URL parsing. UI is
verified by compile plus on-device review.
