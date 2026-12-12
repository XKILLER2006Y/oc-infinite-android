# Native modules on bionic

Android's libc is bionic, not glibc. A `.node` file built against glibc cannot be
`dlopen`ed by the Node runtime the APK ships (Termux's `nodejs-lts`), so the
engine build makes one decision per native dependency instead of hoping.

The packaging step deletes every `*.node` from the bundle before shipping, then
adds back the one that was built for this platform:

```
find dist-node -name "*.node" -print -delete
# ... then the NDK-built pty addons are unpacked into dist-node/pty
```

That is why a missing binding degrades a feature instead of killing the server:
Node never gets the chance to hard-require a glibc binary at startup.

## The four names in the engine build

| Module | Kind | On the phone | What a user notices |
|---|---|---|---|
| `node-pty` | native C++ | **Built with the NDK** for arm64 and x86_64 from the same `nodejs-lts` version Termux ships; loaded through a wrapper that picks the architecture | The terminal works: bash, `vim`, `htop`, resize |
| `@parcel/watcher` | native C++ | **Absent.** The binding is loaded lazily; when it fails, `watcher()` is `undefined` | File-level and entries-level watches still use Node's `fs.watch`. Recursive directory watches log `watcher backend not supported` and end; that is the config/skill/instruction hot-reload path. Restarting the engine applies changes |
| `ffi-rs` | native Rust | **Absent.** The CLI build rewrites its loader to a stub that throws only when called | Nothing: the only consumer is the desktop app (`packages/desktop/.../attention.ts`, a Windows taskbar flash). The server never calls it |
| `photon` | **WASM**, not native | **Ships.** `assets/@silvia-odwyer/photon-node/photon_rs_bg.wasm` is in the bundle; `#photon-wasm` resolves to it and an empty path is what marks it unavailable | Image normalization is available. No bionic build exists or is needed, because WASM is architecture-independent |

Two of the three names earlier notes called "missing bionic builds" are not the
same kind of thing: `ffi-rs` is desktop-only, and photon is WASM. The one real
functional gap is recursive directory watching.

## Evidence

```
gh release download engine-v0.3.0 -p oc-engine-android-arm64.tar.gz
tar -tzf oc-engine-android-arm64.tar.gz | grep '\.node$'
# ./pty/arm64/build/Release/pty.node
# ./pty/x86_64/build/Release/pty.node

tar -tzf oc-engine-android-arm64.tar.gz | grep photon
# ./assets/@silvia-odwyer/photon-node/photon_rs_bg.wasm
```

No other `.node` file is in the published tarball. The build deletes them, and
`engine.yml` boots the bundle before publishing, so an addon that was required
at import time would have failed the release instead of the phone.

Upstream behaviour this relies on: `core/src/filesystem/watcher.ts` wraps the
binding in `lazy()` and falls back to `node:fs.watch` for file and entries
subscriptions; `cli/vite.node.config.ts` replaces the `ffi-rs` loader with a
throwing stub; `core/src/image/photon-normalize.ts` treats an empty
`#photon-wasm` path as "no resizer", which is not the case in this bundle.

## When this decision should change

- A feature that needs a live recursive file tree, or config hot-reload while the
  app is running, is the trigger to build `@parcel/watcher` with the NDK - the
  same pattern `engine.yml` already uses for `pty.cc`.
- `ffi-rs` only matters if a mobile feature starts calling native libraries.
- Photon needs nothing; it already ships as WASM.
