#!/usr/bin/env bash
# Builds node-pty against bionic so the engine can open a real terminal on the
# phone. Android has openpty/forkpty in libc since API 23; the missing piece is
# a `.node` compiled by the NDK against the Node that the runtime ships.
#
# usage: build-pty.sh <aarch64|x86_64> [out]

set -euo pipefail

arch="${1:?usage: build-pty.sh <aarch64|x86_64> [out]}"
out="${2:-out}"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
case "$arch" in
  aarch64) pty_dir=arm64; triple=aarch64-linux-android ;;
  x86_64) pty_dir=x86_64; triple=x86_64-linux-android ;;
  *) echo "unknown arch: $arch"; exit 1 ;;
esac

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"

# The runtime is Termux' nodejs-lts; the addon must match its
# NODE_MODULE_VERSION, so read the exact version the phone will run.
index="https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-$arch/Packages"
# Download first: awk exits at the first match, and a pipe would make curl
# report a write failure (exit 23) instead of a version.
curl -fsSL -o termux-packages "$index"
version="$(awk '
  /^Package: nodejs-lts$/ { found=1; next }
  found && /^Version:/ { print $2; exit }
' termux-packages | cut -d- -f1)"
if [ -z "${version:-}" ]; then
  echo "could not read nodejs-lts from Termux; falling back to the runner's node"
  version="$(node -p 'process.versions.node')"
fi
echo "target node: $version"

npm init -y >/dev/null
npm install --no-audit --no-fund --silent node-pty@1.0.0 nan >/dev/null

curl -fsSL -o headers.tar.gz "https://nodejs.org/dist/v$version/node-v$version-headers.tar.gz"
tar -xzf headers.tar.gz
headers="$work/node-v$version/include/node"
[ -f "$headers/node.h" ] || { echo "node headers missing"; exit 1; }

ndk="${ANDROID_NDK_LATEST_HOME:-}"
if [ -z "$ndk" ] || [ ! -d "$ndk" ]; then
  ndk="$(find "${ANDROID_HOME:-/usr/local/lib/android/sdk}/ndk" -maxdepth 1 -mindepth 1 -type d \
    | sort -V | tail -1)"
fi
[ -d "$ndk" ] || { echo "no Android NDK found"; exit 1; }
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
cxx="$toolchain/${triple}26-clang++"
[ -x "$cxx" ] || { echo "no compiler at $cxx"; exit 1; }

"$cxx" -shared -fPIC -O2 -std=gnu++20 \
  -include assert.h \
  -I"$headers" -I"$work/node_modules/nan" \
  -DNODE_GYP_MODULE_NAME=pty -DBUILDING_NODE_EXTENSION=1 -DUSING_UV_SHARED=1 -DUSING_V8_SHARED=1 \
  "$work/node_modules/node-pty/src/unix/pty.cc" \
  -o "$work/pty.node" \
  -Wl,-z,max-page-size=16384

# Prove the addon is bionic, not a glibc build that would fail to load.
needed=$(readelf -d "$work/pty.node" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')
echo "NEEDED: $needed"
if printf '%s\n' "$needed" | grep -Eq 'libc\.so\.6|libstdc\+\+|libgcc_s'; then
  echo "the addon links against a glibc runtime"
  exit 1
fi

pkg="$work/pkg"
mkdir -p "$pkg/$pty_dir/build/Release"
cp -r "$work/node_modules/node-pty/lib" "$pkg/$pty_dir/lib"
cp "$work/node_modules/node-pty/package.json" "$pkg/$pty_dir/package.json"
cp "$work/pty.node" "$pkg/$pty_dir/build/Release/pty.node"
find "$pkg/$pty_dir/lib" -name '*.test.js' -delete
find "$pkg/$pty_dir/lib" -name '*.map' -delete

cat > "$pkg/package.json" <<'JSON'
{
  "name": "oc-pty-android",
  "version": "1.0.0",
  "private": true,
  "main": "index.js"
}
JSON
cat > "$pkg/index.js" <<'JS'
// The engine loads this through OPENCODE_NODE_PTY_PATH. Node cannot choose a
// bionic binary by itself, and one APK carries both phone and emulator builds.
const path = require("path")
const abi = process.arch === "arm64" ? "arm64" : process.arch === "x64" ? "x86_64" : null
if (!abi) throw new Error("no bionic PTY build for " + process.arch)
module.exports = require(path.join(__dirname, abi))
JS

mkdir -p "$out"
tar -czf "$out/oc-pty-android-$arch.tar.gz" -C "$pkg" .
ls -lh "$out/oc-pty-android-$arch.tar.gz"
