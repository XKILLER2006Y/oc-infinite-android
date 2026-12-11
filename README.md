# OC Infinite — Android

A native Android surface for [OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite), built so the engine runs **on the phone itself** — no laptop, no cable, no Termux.

The APK carries its own Node runtime (Termux's bionic build, repackaged as Android native libraries) and the OpenCode engine bundle. The app execs Node from its native library directory, the server binds `127.0.0.1:4096`, and the interface is a native Compose client of that local server. Everything — sessions, streaming, tools, permissions — stays on the device.

## What works

- Sessions: list, search, create, rename, delete, live busy state
- Chat: streaming replies, reasoning blocks, tool cards with input/output, cost per message
- Permissions: allow once / always / reject, inline above the composer
- Models and agents: browse and switch per session
- Attachments: images downscaled and sent as data URLs (max 20 MB per the server rule)
- Voice: system speech recognizer
- Engine: start, stop, probe, foreground-service lifetime, in-app log tail
- Connection: embedded `127.0.0.1:4096`, LAN server with token, or pairing link

## Install

1. Download the arm64 APK:
   https://github.com/XKILLER2006Y/oc-infinite-android/releases/latest
   (`app-release.apk`; `app-release-x86_64.apk` is the emulator split)
2. Allow install from unknown sources.
3. Install **OC Infinite**.

## Run the engine

1. Open the app → **Start engine**. The first start unpacks the engine bundle into
   app storage and boots Node; later starts take about a second.
2. The app connects itself to `127.0.0.1:4096` as soon as `/api/info` answers.
3. Add a model provider key once under **Settings → Model providers**
   (`ANTHROPIC_API_KEY`, `OPENAI_API_KEY`, `GOOGLE_GENERATIVE_AI_API_KEY`,
   `OPENROUTER_API_KEY`). Keys are handed to the engine as environment variables,
   so restart the engine after changing one.
4. **Settings → Workspace** sets the absolute directory new sessions run in; blank
   keeps the app's private workspace.

The engine runs inside a foreground service, so it survives app switches. Its log
stays in app storage and the engine sheet shows the tail when a start fails.

## Architecture in one paragraph

`runtime` workflow downloads Termux's `nodejs-lts` plus its shared libraries,
renames their sonames to `lib*.so` with `patchelf`, rewrites their search path to
`$ORIGIN`, and publishes `node-runtime-{aarch64,x86_64}.tar.gz`. `fetch-engine.sh`
stages those tarballs into `app/src/main/jniLibs/<abi>/` and the engine bundle into
`app/src/main/assets/engine/`. At runtime the app copies the bundle out of assets,
execs `libnode_exec.so opencode.mjs serve --hostname 127.0.0.1 --port 4096` from
`nativeLibraryDir`, and hands it a generated `OPENCODE_PASSWORD` plus the bundled
Mozilla CA store (`SSL_CERT_FILE`), because Android has no OpenSSL trust store.

## Build

Every build runs on GitHub Actions. Nothing compiles on your machine.

- `android.yml` — unit tests, staged engine + runtime, debug and release APKs, APK
  content assertions; tag `app-*` publishes both splits.
- `device.yml` — Pixel 6 emulator, Compose UI tests plus `EngineBootTest`, which
  boots the real engine on the device and calls `/api/info`, `/api/session`, and
  creates a session; screenshots and logcat kept as evidence.
- `runtime.yml` — rebuilds the Node runtime from Termux packages; tag `runtime-*`
  publishes it.
- `engine.yml` — builds the engine bundle from upstream, smoke-boots it, then
  publishes `engine-*`.

## Honest limits

Native addons compiled against glibc (`node-pty`, `@parcel/watcher`, `photon`,
`ffi-rs`) have no bionic build, so they are stripped from the bundle and loaded
lazily. The server, chat, sessions, tools and permissions work; features that need
a real terminal do not. Fixing that means cross-compiling those addons with the
NDK. See `docs/PORT.md`.

## Connect to a server instead

```
opencode serve --hostname 0.0.0.0 --port 4096
opencode service get password
```

Enter `192.168.x.x:4096` and the password, or paste a pairing link from `opencode pair`.

## Docs

- [`docs/PORT.md`](docs/PORT.md) — architecture, constraints and the roadmap.
- [`docs/UI.md`](docs/UI.md) — screens, states and design tokens.
