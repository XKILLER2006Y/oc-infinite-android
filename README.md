# OC Infinite — Android

A native Android surface for [OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite), built so the engine runs **on the phone itself** — no laptop, no cable, no Termux.

The APK carries its own Node runtime (Termux's bionic build, repackaged as Android native libraries) and the OpenCode engine bundle. bash, ripgrep and git ship the same way, linked into `$HOME/bin` and put on the engine's `PATH`, so the agent's shell, grep, glob and git tools work on the phone. The app execs Node from its native library directory, the server binds `127.0.0.1:4096`, and the interface is a native Compose client of that local server. Everything - sessions, streaming, tools, permissions - stays on the device.

## What works

- Sessions: list, search, create, rename, delete, live busy state
- Chat: streaming replies, reasoning blocks, tool cards with input/output, cost per message
- Long transcripts: the newest page loads first, and scrolling to the top pulls the previous page with the scroll position held (`Api.messagesPage`, `ApiInputTest`)
- Agent loop: proven on the emulator with a mock provider - prompt, model streams a `shell` call, bash runs it, the result goes back to the model, the final answer lands, session idles `succeeded` (`AgentLoopTest`)
- Terminal: a real shell over the engine's PTY service, backed by an NDK build of `node-pty` for bionic that ships inside the engine bundle (`PtyTest`). It paints a cell grid, not a transcript: cursor addressing, scroll regions, the alternate screen, 256/true colour, wide characters and DEC line drawing, so `vim`, `htop` and `top` render (`TerminalModelTest`, `TerminalFlowTest`)
- Background: "reply ready" and "permission needed" notifications while the app is away; tapping opens that session (`EngineNotifier`, `NotificationTest`)
- Permissions: allow once / always / reject, inline above the composer
- Models and agents: browse and switch per session
- Workspaces: a folder picker plus all-files access, so the engine's own shell can read and write a real project folder on shared storage (`StorageTest`)
- Engine updates: Settings checks the `engine-v*` release channel, downloads the bundle, swaps it in atomically and restarts; the APK copy stays as the fallback (`EngineUpdater`, `EngineUpdaterTest`)
- Attachments: images downscaled and sent as data URLs (max 20 MB per the server rule)
- Voice: system speech recognizer
- Engine: start, stop, restart, probe, foreground-service lifetime, crash watchdog with backoff, in-app log tail
- Route rotation on the phone: `infinite-core` (the crate the desktop app links) runs as a daemon beside the engine, owns the loopback proxy gate and changes the exit IP when the free model answers "limit", then resumes the same chat. WARP via a bundled `wireproxy`, alongside Auto, URnetwork, Proxy, SOCKS5 and None. The Infinite sheet has Auto, New IP, Stop, auto-rotate, the connection doctor and the change history across a process kill (`InfiniteDaemonTest`, `InfiniteStateTest`). [`docs/INFINITE.md`](docs/INFINITE.md)
- The desktop's Infinite surfaces: Auto JB with its bundled and saved presets (the daemon writes the instruction file; the engine is started with `OPENCODE_INFINITE_AUTO_JB_FILE` and the same `OPENCODE_CONFIG_CONTENT` the desktop builds, context limits included), the free DeepAI and OmniRoute provider lanes, a one-tap route diagnostics bundle, the first-run page and the desktop's 20-second health pass (`EngineEnvTest`, `InfiniteStateTest`)
- Tunnel apps: Tor through Orbot's SOCKS5 port on demand, and the Android VPN apps (Psiphon, Lantern, Mullvad, Windscribe) listed, opened and explained rather than offered as modes an APK cannot run
- Outside the app: **Change IP** as a Quick Settings tile and as the engine notification's action, both reading `/state` and running the same call the panel runs (`InfiniteActionsTest`); no widget, because a widget would show a route the stopped daemon can no longer confirm
- Engine hardening: the agent's shell does not inherit provider keys or `OPENCODE_PASSWORD`, `engine.log` stays under 2 MB while the engine runs, and releases carry a stable project signature (`AgentLoopTest`, `EngineLogTest`)
- Toolchain: bundled bash, ripgrep and git, with a status row and a one-tap diagnostics bundle in Settings
- Connection: embedded `127.0.0.1:4096`, LAN server with token, or pairing link

## Install

1. Download the arm64 APK:
   https://github.com/XKILLER2006Y/oc-infinite-android/releases/latest
   (`app-release.apk`; `app-release-x86_64.apk` is the emulator split)
2. Allow install from unknown sources.
3. Install **OC Infinite**.

Updating from 1.7.0 or earlier needs one uninstall first: those builds were
debug-signed and Android refuses a signature change in place. From 1.7.1 on,
releases carry the same project key and install straight over each other.

## Run the engine

1. Open the app → **Start engine**. The first start unpacks the engine bundle into
   app storage and boots Node; later starts take about a second.
2. The app connects itself to `127.0.0.1:4096` as soon as `/api/info` answers.
3. Add a model provider key once under **Settings → Model providers**
   (`ANTHROPIC_API_KEY`, `OPENAI_API_KEY`, `GOOGLE_GENERATIVE_AI_API_KEY`,
   `OPENROUTER_API_KEY`). Keys are sealed with an Android Keystore key and handed
   to the engine as environment variables, so use **Restart engine** after
   changing one.
4. **Settings → Workspace** sets the absolute directory new sessions run in; blank
   keeps the app's private workspace.

The engine runs inside a foreground service, so it survives app switches, and a
watchdog restarts it with backoff if the process dies. Its log stays in app
storage, the engine sheet shows the tail when a start fails, and **Settings →
Copy diagnostics** produces a support bundle with the phone, engine and toolchain
state (never a provider key). On Android 13+ the app asks for notification
permission when you first start the engine; denying it only hides the ongoing
notification.

## Architecture in one paragraph

`runtime` workflow downloads Termux's `nodejs-lts`, `bash`, `ripgrep`, `git` and
their shared libraries, renames their sonames to `lib*.so` with `patchelf`,
rewrites their search path to `$ORIGIN`, and publishes
`node-runtime-{aarch64,x86_64}.tar.gz`. `fetch-engine.sh` stages those tarballs
into `app/src/main/jniLibs/<abi>/` and the engine bundle into
`app/src/main/assets/engine/`. At runtime the app copies the bundle out of
assets, links the shipped binaries into `$HOME/bin`, execs
`libnode_exec.so opencode.mjs serve --hostname 127.0.0.1 --port 4096` from
`nativeLibraryDir`, and hands it a generated `OPENCODE_PASSWORD`, a `PATH` that
starts with `$HOME/bin`, `SHELL=$HOME/bin/bash`, and the bundled Mozilla CA
store (`SSL_CERT_FILE`), because Android has no OpenSSL trust store.

## Build

Every build runs on GitHub Actions. Nothing compiles on your machine.

- `android.yml` — unit tests, staged engine + runtime, debug and release APKs, APK
  content assertions; tag `app-*` publishes both splits.
- `device.yml` - Pixel 6 emulator, Compose UI tests, `EngineBootTest` (the real
  engine answers `/api/info`, lists sessions, creates one), `ShippedToolsTest`
  (bash, ripgrep and git execute on bionic) and `AgentLoopTest` (mock
  OpenAI-compatible provider, a real `shell` tool round trip, a final answer);
  screenshots and logcat kept as evidence. Runs on main pushes and, through
  `device-tag.yml`, on every `app-*` tag so a release commit proves itself.
- `runtime.yml` — rebuilds the Node runtime from Termux packages; tag `runtime-*`
  publishes it.
- `engine.yml` - builds the engine bundle from upstream, strips credentials from
  the environment agent commands inherit, smoke-boots it, then publishes
  `engine-*`.

## Honest limits

`node-pty` is the one native addon that needs a bionic build, and it has one:
`engine.yml` reads the `nodejs-lts` version Termux ships, compiles `pty.cc` with
the NDK for arm64 and x86_64, and places it at the asset path the CLI entry
expects. `@parcel/watcher` and `ffi-rs` have no bionic builds: file-level watches
still use Node's `fs.watch`, so recursive directory watches - the config and
skill hot-reload path - log "watcher backend not supported" and apply on the next
engine restart; `ffi-rs` is stubbed and only the desktop app ever calls it.
Photon is WASM and ships, so it needs no bionic build at all (earlier notes said
otherwise). [`docs/NATIVE-ADDONS.md`](docs/NATIVE-ADDONS.md) has the per-module
detail and the commands that prove what is in the published bundle. The terminal interprets the VT stream the way
xterm does for everything a shell or TUI uses: cursor addressing, erase, scroll
regions, insert/delete, alternate screen, SGR colour, DEC line drawing and wide
characters. It is not a pixel-perfect emulator: sixel, kitty graphics, mouse
reporting and true double-width edge cases are out of scope.

The builtin `opencode` provider's free tier is rate-limited per address, so the
hosted-provider device test reports "skipped" with the provider's own message
when the quota is gone, instead of pretending the loop ran. Add a key in
Settings to run it against your own account.

## Connect to a server instead

```
opencode serve --hostname 0.0.0.0 --port 4096
opencode service get password
```

Enter `192.168.x.x:4096` and the password, or paste a pairing link from `opencode pair`.

## Docs

- [`docs/PORT.md`](docs/PORT.md) - architecture, constraints and the roadmap.
- [`docs/NATIVE-ADDONS.md`](docs/NATIVE-ADDONS.md) - which native modules compile
  for bionic, which ship as WASM, and what each absence costs.
- [`docs/UI.md`](docs/UI.md) - screens, states and design tokens.
- [`docs/VERIFICATION.md`](docs/VERIFICATION.md) - every release's runs, artifacts
  and SHA-256, with a machine-checked list of cited runs.
- [`docs/RELEASE-NOTES.md`](docs/RELEASE-NOTES.md) - what changed and why, latest
  first; older notes live in [`docs/releases/`](docs/releases).
- [`docs/DEVICE-CHECKLIST.md`](docs/DEVICE-CHECKLIST.md) - the ten-minute physical
  phone pass: install, font, landscape, terminal, background, battery, storage,
  reboot and update.
- [`docs/DEVICE-RESULTS.md`](docs/DEVICE-RESULTS.md) - the 1.7.1 run on a OnePlus
  11R: install, 2.3 s start, 200% font, landscape, themes, terminal, screen-off
  survival.
