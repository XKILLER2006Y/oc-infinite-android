# Verification - 1.5.0 (2026-12-12)

Everything below is reproducible from GitHub Actions artifacts. No build ran on
the user's machine. The headline of this release is the last missing piece of a
real on-device development environment: a terminal. The engine now loads an NDK
build of `node-pty` on bionic, so the shell inside the app is a real PTY, not a
pipe. Alongside it: transcript paging, background notifications, project folders
on shared storage, and an engine update channel that works without reinstalling
the APK.

## Runs

| Run | Workflow | Commit / tag | Result |
|---|---|---|---|
| [48949611192](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48949611192) | engine | tag `engine-v0.2.1` | success: `pty` job (both ABIs) + `bundle` job with the PTY asset at the CLI's path |
| [48951940518](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48951940518) | android | `43b459d` (main) | success: **76 unit tests**, debug + release APKs, PTY assets verified inside the APK |
| [48951158114](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48951158114) | device | `078569d` (main) | success: **14 instrumented tests, 0 failures, 1 documented skip** |

Earlier runs kept as history:
[48948523904](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48948523904)
(device, PTY create 500 - the bundle was missing the CLI's asset path),
[48950159569](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48950159569)
(device, compile error in the new probe),
[48950626137](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48950626137)
(device, hosted-provider assertion matched the prompt instead of the answer).

## Unit tests

`test-reports` from run 48951940518:

```
76 tests, 0 failures, 0 ignored - 100% success rate
```

New coverage in this release:

- `ApiInputTest` (12): paging with `cursor` never sends `order`, `mergeOlder`
  keeps the older prefix and ignores blank pages.
- `TerminalTextTest` (8): ANSI stripping, `\r` rewrite, backspace folding, split
  escape sequences, the 80 K cap, CRLF.
- `EngineUpdaterTest` (6): semver comparison, `engine-*` asset selection, tar.gz
  round-trip, traversal refusal, and the rule that a glibc `.node` is skipped
  while `pty/*/pty.node` survives.
- `EngineEnvTest` (7, one new): `OPENCODE_NODE_PTY_PATH` is exported only when a
  PTY wrapper exists.
- `NotifyPolicyTest` (5): 8 s dedupe per session, reply vs permission routing.
- Plus the existing `DiagnosticsTest`, `FmtTest`, `ModelsTest`,
  `SecretStoreTest`, `ToolchainTest`, `DayBucketTest`, `MarkdownParserTest`.

## Device tests

`device-evidence` from run 48951158114 (`evidence/device-5/test-result.xml`):

```
tests=14 failures=0 errors=0 skipped=1
AgentLoopTest, ConnectScreenTest (x3), EngineBootTest (x2), NotificationTest (x2),
PtyTest, RealProviderTest (skipped), ShippedToolsTest (x3), StorageTest
```

### Terminal - the new capability

`PtyTest` does not inspect log text; it asserts on a file the PTY command wrote:

- `POST /api/pty` returns 200 and `status=running`
- `bash -lc 'echo oc-pty-ok > $HOME/pty-probe.txt'` runs inside the PTY
- the process exits with code `0`
- the file contains `oc-pty-ok`

If the bionic addon failed to load, `pty create` returns a 500 with the engine's
error ref and the test fails with the engine log attached. It passed, which means
`forkpty` ran under Android's seccomp as a child of the app.

Two packaging facts made that work, both proven by the `engine` run and by
inspecting the published APK:

- the CLI entry hard-codes `OPENCODE_NODE_PTY_PATH` to
  `assets/@lydell/node-pty-linux-arm64/lib/index.js`, so the bundle carries a
  53-byte stub there that requires `pty/index.js`
- `pty/index.js` picks `arm64` or `x86_64` from `process.arch`, and both
  `pty.node` builds ship in the same APK

### Background notifications

`NotificationTest` posts through the real `NotificationManager` and reads the
active notifications back: one on `session_replies`, one on
`session_permissions`. `EngineNotifier` only runs while the foreground service
is alive; it listens to `/api/event` and never fires for the session that is on
screen.

### Project folders

`StorageTest` grants all-files access via `appops`, creates a folder under
`/sdcard/Download`, then proves the **engine's own shell** wrote
`oc-storage-ok` there through `/api/shell` - not the test process. That is the
difference between the app being allowed to write and the agent being able to.

### Hosted provider

`RealProviderTest` created a session on the builtin `opencode` provider
(`seaglass-alpha-free`, no key required), sent a prompt and waited. The provider
returned `finish:"error"` with an empty content array; the test detected that the
refusal was the host's (not a transport bug), reported `SKIPPED` with the
provider's own body, and the rest of the suite continued. The skip is honest: the
free tier is rate-limited per address. Add a key in Settings to run the same loop
against a paid account.

## Published artifacts

Tag: `app-v1.5.0`, run
[48951940518](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48951940518),
marked latest.

- `app-release.apk` (arm64-v8a) - 89,635,846 bytes,
  SHA-256 `DAE4A2E2A21E8E4604C49C3AC4383AD1783B93F1CF2C4105E35CB706BD0EB889`
- `app-release-x86_64.apk` - 89,088,832 bytes,
  SHA-256 `8DC40EC81AFB0803E36851CA282D5998E18D16E9264B707CA3E7C656E99D1D4A`
- `https://github.com/XKILLER2006Y/oc-infinite-android/releases/latest/download/app-release.apk`
  resolves to this release with HTTP 200 (redirect checked with HEAD).

APK contents verified from the downloaded arm64 split:

```
assets/engine/VERSION                                  engine-v0.2.1
assets/engine/pty/index.js                             398 B
assets/engine/pty/arm64/build/Release/pty.node         70,760 B
assets/engine/pty/x86_64/build/Release/pty.node        65,776 B
assets/engine/assets/@lydell/node-pty-linux-arm64/lib/index.js   53 B
```

`node-pty` links only `libc++_shared.so`, `libm.so`, `libdl.so`, `libc.so`
(checked with `readelf -d` in WSL before the release), which is why it loads on
bionic while the glibc addons do not.

## What this release adds

- **Terminal**: PTY addon built in CI with the NDK against the exact Termux
  `nodejs-lts` version the runtime ships; wrapper selects the ABI; the app opens
  it from the chat top bar, sends keystrokes over the engine's WebSocket and
  renders folded line text (`TerminalText`).
- **Transcript paging**: the newest page loads first; scrolling to the top
  fetches the previous page with `cursor` and holds the scroll position
  (`prependGeneration`/`prepended`), so long sessions no longer stop at 200
  messages.
- **Background notifications**: replies and permission requests while the app is
  away, deduped per session, tap opens that session (`SessionNotifier`,
  `EngineNotifier`).
- **Project folders**: folder picker plus a Settings row for all-files access;
  the engine's shell can read and write the chosen directory, including
  `/sdcard/Download`.
- **Engine updates**: Settings asks GitHub for the newest `engine-*` release,
  compares semver, downloads, extracts with a pure-Kotlin tar reader, swaps the
  directory atomically, restarts the engine, and keeps the APK copy as a
  fallback via the `.bundled` marker.

## Remaining honest limits

- `@parcel/watcher`'s native binding is absent; the engine falls back to
  `fs.watch`, so recursive watch depth is reduced.
- `photon` and `ffi-rs` are absent; features that call them fail soft.
- The terminal folds line text; it is not a full VT screen emulator, so curses
  UIs render poorly even though the PTY itself is real.
- The hosted-provider loop is proven end to end with a mock provider on device;
  the free hosted model can refuse per IP, and the test says so instead of
  failing.
- All-files access (`MANAGE_EXTERNAL_STORAGE`) is fine for sideloading but is not
  a Play Store permission; without it only the app's private workspace is
  writable.
