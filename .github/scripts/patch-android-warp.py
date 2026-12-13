#!/usr/bin/env python3
"""Teach infinite-core's WARP path about Android's binary names.

`wireproxy` is a pure-Go binary, and Android runs the linux/arm64 and
linux/amd64 builds directly. The engine only has branches for Windows, Linux and
macOS, so on an Android target it looked for a `wireproxy-darwin-*` that no
phone ships. Two conditionals pick the binary name.

The rest of the Android story is not a patch, it is a build flag: wg-go's
sticky-socket route listener is tagged `linux && !android`, so the tunnel is
built with GOOS=android and never opens a netlink route socket -- which
`untrusted_app` is not allowed to bind. See build-infinite.sh.
"""

from __future__ import annotations

import pathlib
import sys

OLD = '} else if cfg!(target_os = "linux") {'
NEW = '} else if cfg!(any(target_os = "linux", target_os = "android")) {'

TARGETS = {
    "opencode-app/crates/infinite-core/src/engine/warp.rs": 1,
    "opencode-app/crates/infinite-core/src/warp_direct.rs": 1,
}


def main() -> int:
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "native/upstream")
    for relative, want in TARGETS.items():
        path = root / relative
        text = path.read_text(encoding="utf-8")
        if text.count(NEW) == want:
            print(f"{relative}: already patched")
            continue
        count = text.count(OLD)
        if count != want:
            print(
                f"{relative}: expected {want} occurrence(s) of the tunnel-name branch, found {count}. "
                "Upstream moved it; update patch-android-warp.py before building.",
                file=sys.stderr,
            )
            return 1
        path.write_text(text.replace(OLD, NEW), encoding="utf-8")
        print(f"patched {relative} ({count})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
