#!/usr/bin/env bash
# Stages everything the APK needs to run the engine on the phone:
#
#   app/src/main/assets/engine/**        the OpenCode bundle (opencode.mjs + assets)
#   app/src/main/assets/cacert.pem       Mozilla roots; Android has no OpenSSL store
#   app/src/main/jniLibs/<abi>/lib*.so   Termux Node, bash, ripgrep, git + libraries
#
# Both archives are release assets, so the app repository never stores 130 MB of
# binaries. Called by android.yml and device.yml before Gradle runs.
#
# usage: fetch-engine.sh [engine-tag] [runtime-tag]

set -euo pipefail

engine_tag="${1:-${ENGINE_TAG:-engine-v0.2.1}}"
runtime_tag="${2:-${RUNTIME_TAG:-runtime-v0.1.2}}"
repo="${REPO:-XKILLER2006Y/oc-infinite-android}"
base="https://github.com/$repo/releases/download"

root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$root/app/src/main"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

echo "engine  <- $engine_tag"
curl -fsSL -o "$tmp/engine.tar.gz" "$base/$engine_tag/oc-engine-android-arm64.tar.gz"
mkdir -p "$app/assets/engine"
tar -xzf "$tmp/engine.tar.gz" -C "$app/assets/engine"
# The app compares this stamp with the installed bundle, so an APK update
# carries a new engine instead of keeping the first one forever.
printf '%s\n' "$engine_tag" > "$app/assets/engine/VERSION"

echo "cacert  <- curl.se"
curl -fsSL -o "$app/assets/cacert.pem" https://curl.se/ca/cacert.pem

for pair in "arm64-v8a:aarch64" "x86_64:x86_64"; do
  abi="${pair%%:*}"
  arch="${pair##*:}"
  echo "runtime <- $abi ($arch)"
  mkdir -p "$app/jniLibs/$abi"
  curl -fsSL -o "$tmp/rt-$abi.tar.gz" "$base/$runtime_tag/node-runtime-$arch.tar.gz"
  tar -xzf "$tmp/rt-$abi.tar.gz" -C "$app/jniLibs/$abi"
done

echo "=== checks ==="
for required in \
  "$app/assets/engine/opencode.mjs" \
  "$app/assets/engine/VERSION" \
  "$app/assets/engine/pty/index.js" \
  "$app/assets/engine/pty/arm64/build/Release/pty.node" \
  "$app/assets/engine/pty/x86_64/build/Release/pty.node" \
  "$app/assets/cacert.pem" \
  "$app/jniLibs/arm64-v8a/libnode_exec.so" \
  "$app/jniLibs/x86_64/libnode_exec.so" \
  "$app/jniLibs/arm64-v8a/libc++_shared.so" \
  "$app/jniLibs/x86_64/libc++_shared.so"; do
  [ -f "$required" ] || { echo "missing: $required"; exit 1; }
  printf '  ok %s (%s)\n' "${required#"$root"/}" "$(du -h "$required" | cut -f1)"
done

# The shell, grep/glob and git tools depend on these; a runtime release that
# forgot one would still boot the engine, so fail the build here instead.
for abi in arm64-v8a x86_64; do
  for tool in libbash_exec.so librg_exec.so libgit_exec.so libgit_remote_http_exec.so \
    libreadline.so libncursesw.so libpcre2-8.so libcurl.so libssl.so libcrypto.so; do
    [ -f "$app/jniLibs/$abi/$tool" ] || { echo "missing: jniLibs/$abi/$tool"; exit 1; }
  done
  echo "  ok $abi toolchain"
done

echo "engine assets: $(find "$app/assets/engine" -type f | wc -l) files, $(du -sh "$app/assets/engine" | cut -f1)"
echo "native libs:   $(
  find "$app/jniLibs" -name '*.so' | wc -l
) files, $(du -sh "$app/jniLibs" | cut -f1)"


