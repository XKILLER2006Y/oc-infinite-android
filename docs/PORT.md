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

Auth is HTTP Basic with username `opencode` and the server password as the password, which is what the server's own auth layer expects.

## Staged plan

**Stage 1 — shipped in this repo**
- Native client, on-device-first: default server `127.0.0.1:4096`.
- Engine manager: probe, start, stop, bootstrap script, Termux permission flow.
- Engine bundle is downloaded once by the bootstrap script; Node is installed by Termux.

**Stage 2 — engine bundle pipeline (CI)**
- `engine` workflow builds the CLI for Node on `linux-arm64`:
  - `bun install` the monorepo
  - `bun run build:node -- --bundle-only` to get a JS bundle instead of a SEA
  - rebuild native modules against Termux' Node ABI with the NDK
  - publish `oc-engine-android-arm64.tar.gz` as a release asset
- The app then points at the released bundle; no compilation happens on the phone.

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
.github/workflows/android.yml    → debug APK artifact
```

Local builds are possible with JDK 17, Android SDK 36 and Gradle 9.4.1, but they are not the supported path.
