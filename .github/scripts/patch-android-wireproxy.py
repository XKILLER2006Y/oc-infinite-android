#!/usr/bin/env python3
"""Take the netlink route listener out of the tunnel's Android build.

`wireproxy` brings up a userspace WireGuard device, and wg-go starts a
NETLINK_ROUTE listener for its sticky-sockets feature. Android's
`untrusted_app` may not bind a netlink route socket, so the tunnel dies at
startup:

    Unable to update bind: permission denied

and the phone's audit log names it exactly:

    avc: denied { bind } ... tclass=netlink_route_socket comm="wireproxy"

Build with GOOS=android and wg-go's own tags remove the listener, but `go build`
refuses android/amd64 without cgo. So the module is vendored and given a tag of
our own instead: build GOOS=linux, static, with `-tags wg_android`, and the
sticky-socket files (the only thing that touches netlink) compile out on both
arches. Nothing else about the tunnel changes; sticky sockets are an
optimisation for roaming between networks, and wg-go itself does without them
on Windows and macOS.

Every edit is exact and counted. If upstream moves a tag, this fails instead of
building a tunnel that cannot come up on a phone.
"""

from __future__ import annotations

import json
import pathlib
import shutil
import subprocess
import sys

MODULE = "golang.zx2c4.com/wireguard"
# The module copy lives beside the tunnel source, which the build script clones
# fresh, so nothing vendored is committed.
VENDOR = "third_party/wireguard"

# file -> (old, new). Prepending a build tag needs its own handling below.
TAG_EDITS: dict[str, tuple[str, str]] = {
    "device/sticky_default.go": (
        "//go:build !linux\n",
        "//go:build !linux || wg_android\n",
    ),
    "conn/sticky_linux.go": (
        "//go:build linux && !android\n",
        "//go:build linux && !android && !wg_android\n",
    ),
    "conn/sticky_default.go": (
        "//go:build !linux || android\n",
        "//go:build !linux || android || wg_android\n",
    ),
}

# device/sticky_linux.go carries no build tag at all, so one is prepended.
UNTAGGED = "device/sticky_linux.go"
UNTAGGED_OLD = "/* SPDX-License-Identifier: MIT"
UNTAGGED_NEW = "//go:build !wg_android\n\n/* SPDX-License-Identifier: MIT"


def module_dir(src: pathlib.Path) -> pathlib.Path:
    out = subprocess.run(
        ["go", "mod", "download", "-json", MODULE],
        cwd=src,
        check=True,
        capture_output=True,
        text=True,
    )
    return pathlib.Path(json.loads(out.stdout)["Dir"])


def make_writable(root: pathlib.Path) -> None:
    # The module cache is read-only, and a copy keeps those modes on Windows.
    for path in root.rglob("*"):
        if path.is_file():
            path.chmod(0o644)


def main() -> int:
    src = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "native/wireproxy-src")
    vendor = src / VENDOR
    if not (vendor / "device/sticky_linux.go").exists():
        shutil.copytree(module_dir(src), vendor, dirs_exist_ok=True)
        print(f"vendored {MODULE} -> {VENDOR}")
    make_writable(vendor)

    for relative, (old, new) in TAG_EDITS.items():
        path = vendor / relative
        text = path.read_text(encoding="utf-8")
        if new in text:
            print(f"{relative}: already patched")
            continue
        if text.count(old) != 1:
            print(
                f"{relative}: expected one {old.strip()!r}, found {text.count(old)}. "
                "Upstream moved the sticky-socket tag; update patch-android-wireproxy.py.",
                file=sys.stderr,
            )
            return 1
        path.write_text(text.replace(old, new, 1), encoding="utf-8")
        print(f"patched {relative}")

    path = vendor / UNTAGGED
    text = path.read_text(encoding="utf-8")
    if UNTAGGED_NEW in text:
        print(f"{UNTAGGED}: already patched")
    else:
        if text.count(UNTAGGED_OLD) != 1:
            print(
                f"{UNTAGGED}: expected the SPDX header once, found {text.count(UNTAGGED_OLD)}. "
                "Upstream restructured the file; update patch-android-wireproxy.py.",
                file=sys.stderr,
            )
            return 1
        path.write_text(text.replace(UNTAGGED_OLD, UNTAGGED_NEW, 1), encoding="utf-8")
        print(f"patched {UNTAGGED}")

    # go.mod writes `module => path`; the flag form (`module=path`) is not what appears.
    replace = f"{MODULE} => ./{VENDOR}"
    gomod = (src / "go.mod").read_text(encoding="utf-8")
    if replace not in gomod:
        subprocess.run(
            ["go", "mod", "edit", "-replace", f"{MODULE}=./{VENDOR}"], cwd=src, check=True
        )
        print("go.mod: replace added")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
