# OC Infinite — Android

A native Android surface for [OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite), built so the engine can run **on the phone itself** — no laptop, no cable.

The app is a Material 3 client for the OpenCode server protocol, plus an engine manager that provisions and runs the real engine on-device through Termux.

## What works

- Sessions: list, search, create, rename, delete, live busy state
- Chat: streaming replies, reasoning blocks, tool cards with input/output, cost per message
- Permissions: allow once / always / reject, inline above the composer
- Models and agents: browse and switch per session
- Attachments: images downscaled and sent as data URLs (max 20 MB per the server rule)
- Voice: system speech recognizer
- Engine: probe, start, stop, bootstrap script, Termux bridge
- Connection: on-device `127.0.0.1:4096`, LAN server with token, or pairing link

## Build

Every build runs on GitHub Actions. Nothing compiles on your machine.

```
Actions → android → Run workflow
```

The job runs the unit tests, assembles both variants, and uploads
`oc-infinite-mobile-debug` and `oc-infinite-mobile-release`. The release APK is
non-debuggable and signed with the debug key so it installs without a keystore;
use it for daily driving, keep debug for logs.

## Install

1. Download the APK:
   https://github.com/XKILLER2006Y/oc-infinite-android/releases/download/app-v0.1.0/app-release.apk
   (or open **Releases** and take the newest `app-*` APK).
2. Allow install from unknown sources.
3. Install `OC Infinite`.

## Engine on the phone

The engine is the OpenCode Infinite CLI, bundled as a single Node module by the
`engine` workflow (`dist-node/opencode.mjs`, ~16 MB). Android cannot run the
glibc build, so it runs under Termux' Node runtime:

1. Install [Termux](https://f-droid.org/packages/com.termux/) (F-Droid, not Play Store).
2. In Termux: `echo "allow-external-apps=true" >> ~/.termux/termux.properties` then restart Termux.
3. Allow Termux to keep running: Android settings → Apps → Termux → Battery → Unrestricted.
4. Add a model provider key once, inside Termux:
   ```
   cd ~/.oc-infinite/app
   node ./opencode.mjs auth login
   ```
   (run this after the first **Start engine**, which is what downloads the bundle)
5. Open the app → **Start engine**.
6. The app installs Node, downloads the engine bundle once, and starts
   `node ./opencode.mjs serve` on loopback.

The app generates a device-local HTTP credential, passes it to the engine through
the launch script, and uses it for every request. Loopback needs no pairing.
Workspace paths: **Settings → Workspace** sets the absolute directory new sessions
run in (blank keeps Termux home).

The log lives at `~/.oc-infinite/engine.log` inside Termux. If you would rather
drive it by hand, the engine sheet can show and copy the exact bootstrap script.

Known limit: native addons (`node-pty`, `@parcel/watcher`, `photon`) have no
bionic builds, so they are stripped from the bundle. The server starts and the
chat works; features that need a native terminal do not. See `docs/PORT.md`.

## Connect to a server instead

```
opencode serve --hostname 0.0.0.0 --port 4096
opencode service get password
```

Enter `192.168.x.x:4096` and the password, or paste a pairing link from `opencode pair`.

## Docs

- [`docs/PORT.md`](docs/PORT.md) — architecture, constraints, and the roadmap to a fully embedded runtime.
- [`docs/UI.md`](docs/UI.md) — screens, states and design tokens.
