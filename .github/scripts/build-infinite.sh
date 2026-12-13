#!/usr/bin/env bash
# Builds the two Android binaries that give the phone its own route engine:
#
#   oc-infinite   the infinite-core daemon (the same crate the desktop links)
#   wireproxy     the userspace WireGuard tunnel WARP needs
#
# Both are APK native libraries (see docs/INFINITE.md): Android only lets an app
# exec a binary that shipped in its nativeLibraryDir, so the app packages them as
# liboc_infinite_exec.so and libwireproxy_exec.so.
#
# usage: build-infinite.sh <aarch64|x86_64> <out-dir>
# Env:   ANDROID_NDK_LATEST_HOME (or ANDROID_NDK_HOME / ANDROID_HOME/ndk/*)
#        INFINITE_REF (upstream commit; pinned in prepare-infinite.sh)

set -euo pipefail

arch="${1:?arch is required}"
out="${2:?out dir is required}"

root="$(cd "$(dirname "$0")/../.." && pwd)"
upstream="${UPSTREAM_DIR:-$root/native/upstream}"
wireproxy_src="${WIREPROXY_DIR:-$root/native/wireproxy-src}"
wireproxy_ref="${WIREPROXY_REF:-v1.1.3}"
wireproxy_url="https://github.com/windtf/wireproxy.git"

case "$arch" in
  aarch64)
    target="aarch64-linux-android"
    goarch="arm64"
    clang="aarch64-linux-android26-clang"
    machine="AArch64"
    env_suffix="aarch64_linux_android"
    ;;
  x86_64)
    target="x86_64-linux-android"
    goarch="amd64"
    clang="x86_64-linux-android26-clang"
    machine="X86-64"
    env_suffix="x86_64_linux_android"
    ;;
  *)
    echo "unknown arch: $arch" >&2
    exit 2
    ;;
esac

ndk="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
if [ -z "$ndk" ] || [ ! -d "$ndk" ]; then
  ndk="$(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
fi
[ -n "$ndk" ] && [ -d "$ndk" ] || { echo "Android NDK not found" >&2; exit 2; }
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -x "$toolchain/$clang" ] || { echo "missing NDK clang: $toolchain/$clang" >&2; exit 2; }

bash "$root/.github/scripts/prepare-infinite.sh" "$upstream"

if [ ! -d "$wireproxy_src/cmd/wireproxy" ]; then
  rm -rf "$wireproxy_src"
  git clone --quiet --depth 1 --branch "$wireproxy_ref" "$wireproxy_url" "$wireproxy_src"
fi

echo "=== oc-infinite ($target) ==="
export CARGO_TARGET_DIR="$root/native/target"
upper="$(echo "$target" | tr 'a-z-' 'A-Z_')"
export "CARGO_TARGET_${upper}_LINKER=$toolchain/$clang"
export "CC_${env_suffix}=$toolchain/$clang"
export "CXX_${env_suffix}=$toolchain/${clang}++"
export "AR_${env_suffix}=$toolchain/llvm-ar"
export "CFLAGS_${env_suffix}=--sysroot=$ndk/toolchains/llvm/prebuilt/linux-x86_64/sysroot"

cargo build --release --manifest-path "$root/native/oc-infinite/Cargo.toml" --target "$target"

built="$CARGO_TARGET_DIR/$target/release/oc-infinite"
[ -f "$built" ] || { echo "daemon did not build" >&2; exit 1; }

echo "=== wireproxy (linux/$goarch, no netlink) ==="
(
  cd "$wireproxy_src"
  # The sticky-socket route listener binds a NETLINK_ROUTE socket, which
  # Android's untrusted_app is not allowed to do: the tunnel dies with
  # "Unable to update bind: permission denied". wg-go's own android tag removes
  # it, but go refuses android/amd64 without cgo, so the module is vendored
  # under our own tag and the build stays static.
  python3 "$root/.github/scripts/patch-android-wireproxy.py" "$wireproxy_src"
  gate="$CARGO_TARGET_DIR/wireproxy-$arch.gate"
  CGO_ENABLED=0 GOOS=linux GOARCH="$goarch" \
    go build -tags wg_android -trimpath -o "$gate" ./cmd/wireproxy
  # The binary is the truth: if the listener survived, the tunnel cannot come up.
  if ! symbols="$(go tool nm "$gate")"; then
    echo "wireproxy: go tool nm failed; cannot prove the android build is clean" >&2
    exit 1
  fi
  if printf '%s\n' "$symbols" | grep -q createNetlinkRouteSocket; then
    echo "wireproxy: wg-go's netlink route listener survived the wg_android build;" >&2
    echo "the tunnel would fail with 'permission denied'. Upstream changed." >&2
    exit 1
  fi
  rm -f "$gate"
  CGO_ENABLED=0 GOOS=linux GOARCH="$goarch" \
    go build -tags wg_android -trimpath -ldflags "-s -w -buildid=" \
      -o "$CARGO_TARGET_DIR/wireproxy-$arch" ./cmd/wireproxy
)

stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT
cp "$built" "$stage/liboc_infinite_exec.so"
cp "$CARGO_TARGET_DIR/wireproxy-$arch" "$stage/libwireproxy_exec.so"
"$toolchain/llvm-strip" --strip-unneeded "$stage/liboc_infinite_exec.so"

echo "=== checks ==="
echo "ndk: $ndk"
ls -l "$toolchain/llvm-readelf" || true
header="$("$toolchain/llvm-readelf" -h "$stage/liboc_infinite_exec.so")"
echo "$header" | sed -n '1,12p'
echo "$header" | grep -q "$machine" \
  || { echo "daemon is not $machine"; exit 1; }
"$toolchain/llvm-readelf" -h "$stage/libwireproxy_exec.so" | grep -q "$machine" \
  || { echo "wireproxy is not $machine"; exit 1; }

needed="$("$toolchain/llvm-readelf" -d "$stage/liboc_infinite_exec.so" | awk '/NEEDED/{print $NF}' | tr -d '[]')"
echo "daemon NEEDED: $needed"
for lib in $needed; do
  case "$lib" in
    libc.so|libdl.so|libm.so|liblog.so|libandroid.so|libunwind.so|libc++_shared.so) ;;
    *) echo "unexpected dependency: $lib" >&2; exit 1 ;;
  esac
done

mkdir -p "$out"
tar -czf "$out/oc-infinite-android-$arch.tar.gz" -C "$stage" .
ls -lh "$out/oc-infinite-android-$arch.tar.gz"
tar -tzf "$out/oc-infinite-android-$arch.tar.gz"
