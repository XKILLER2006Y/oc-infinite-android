#!/usr/bin/env python3
"""Teach infinite-core about Android: the tunnel binary name, and root.

Two patches, both narrow and both fatal when upstream moves:

1. `wireproxy` is a Go binary built for linux/arm64 and linux/amd64, and Android
   runs those exact binaries. The engine only has branches for Windows, Linux
   and macOS, so on an Android target it looked for a `wireproxy-darwin-*` that
   no phone ships. Two conditionals pick the binary name.

2. Android refuses the tunnel its UDP bind when the child runs as the app uid.
   The phone's log says `Unable to update bind: permission denied`, the
   interface goes Down, and WARP never carries a byte. The same binary as root
   brings the interface Up and answers `warp=on` through its proxy, so the spawn
   goes through `su` when the phone grants one. `exec` keeps the pid, which is
   what makes `stop()` kill the tunnel rather than a wrapper.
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

WARP_DIRECT = "opencode-app/crates/infinite-core/src/warp_direct.rs"

SPAWN_OLD = """        let mut cmd = Command::new(exe);
        cmd.args(["-c", &cpath.to_string_lossy()])
            .stdin(Stdio::null());"""

SPAWN_NEW = """        let mut cmd = tunnel_command(exe, &cpath);
        cmd.stdin(Stdio::null());"""

HELPER = '''/// Android refuses the tunnel its UDP bind when the child runs as the app uid:
/// `Unable to update bind: permission denied`, the interface goes Down, and the
/// proxy never answers. A rooted phone runs the same binary fine, so this asks
/// `su` once per process and runs the tunnel through it when the phone answers.
/// `exec` keeps the pid, so `stop()` kills the tunnel and not a wrapper.
fn tunnel_command(exe: &str, conf: &std::path::Path) -> Command {
    #[cfg(target_os = "android")]
    {
        if let Some(su) = root_shell() {
            let line = format!(
                "exec {} -c {}",
                shell_quote(exe),
                shell_quote(&conf.to_string_lossy())
            );
            let mut cmd = Command::new(su);
            cmd.args(["-c", &line]);
            return cmd;
        }
    }
    let mut cmd = Command::new(exe);
    cmd.args(["-c", &conf.to_string_lossy()]);
    cmd
}

/// The `su` this phone grants, resolved once: `None` when there is no root or
/// the prompt was not answered inside four seconds.
#[cfg(target_os = "android")]
fn root_shell() -> Option<String> {
    static SU: OnceLock<Option<String>> = OnceLock::new();
    SU.get_or_init(|| {
        let su = if std::path::Path::new("/system/bin/su").exists() {
            "/system/bin/su".to_string()
        } else {
            "su".to_string()
        };
        let Ok(mut child) = Command::new(&su)
            .args(["-c", "id"])
            .stdin(Stdio::null())
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .spawn()
        else {
            return None;
        };
        // An unanswered prompt must not hang a switch that has a budget. The
        // grant sticks once given, so the next attempt takes this path.
        let deadline = Instant::now() + Duration::from_secs(4);
        while Instant::now() < deadline {
            match child.try_wait() {
                Ok(Some(status)) if status.success() => return Some(su),
                Ok(Some(_)) => return None,
                Ok(None) => std::thread::sleep(Duration::from_millis(100)),
                Err(_) => return None,
            }
        }
        let _ = child.kill();
        None
    })
    .clone()
}

#[cfg(target_os = "android")]
fn shell_quote(text: &str) -> String {
    format!("'{}'", text.replace('\\'', r"'\\''"))
}

'''

MODULE_ANCHOR = "#[cfg(test)]\nmod tests {"


def patch_names(root: pathlib.Path) -> int:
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


def patch_root_spawn(root: pathlib.Path) -> int:
    path = root / WARP_DIRECT
    text = path.read_text(encoding="utf-8")
    if "fn tunnel_command(" in text:
        print(f"{WARP_DIRECT}: root spawn already patched")
        return 0
    if text.count(SPAWN_OLD) != 1:
        print(
            f"{WARP_DIRECT}: expected one tunnel spawn block, found {text.count(SPAWN_OLD)}. "
            "Upstream moved it; update patch-android-warp.py before building.",
            file=sys.stderr,
        )
        return 1
    if text.count(MODULE_ANCHOR) != 1:
        print(
            f"{WARP_DIRECT}: expected one test module, found {text.count(MODULE_ANCHOR)}. "
            "Upstream moved it; update patch-android-warp.py before building.",
            file=sys.stderr,
        )
        return 1
    text = text.replace(SPAWN_OLD, SPAWN_NEW)
    text = text.replace(MODULE_ANCHOR, HELPER + MODULE_ANCHOR)
    path.write_text(text, encoding="utf-8")
    print(f"patched {WARP_DIRECT} (root spawn)")
    return 0


def main() -> int:
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "native/upstream")
    if patch_names(root) != 0:
        return 1
    return patch_root_spawn(root)


if __name__ == "__main__":
    raise SystemExit(main())
