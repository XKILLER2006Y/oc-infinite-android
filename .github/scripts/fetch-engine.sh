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

engine_tag="${1:-${ENGINE_TAG:-engine-v0.3.0}}"
runtime_tag="${2:-${RUNTIME_TAG:-runtime-v0.1.2}}"
infinite_tag="${INFINITE_TAG:-infinite-v0.1.0}"
repo="${REPO:-XKILLER2006Y/oc-infinite-android}"
base="https://github.com/$repo/releases/download"

# Pinned digests. A tag names a release; a digest names the bytes. Bumping a
# tag without updating its digest fails the build instead of trusting whatever
# the server returns.
engine_sha="${ENGINE_SHA256:-a766a4928c3c7ebf85e79428f9379b649db6d69b9ac0cbc53ba8c74526073682}"
runtime_arm64_sha="${RUNTIME_ARM64_SHA256:-d349160097fa91bce9ed2ed0d7701c7f33aa7dfd654749bb3d5168aedecb4e1e}"
runtime_x86_64_sha="${RUNTIME_X86_64_SHA256:-6a0c94396fac738ad285e2cd54b4c32d9ed649b3c0cb3601588059be2e332d5e}"
cacert_sha="${CACERT_SHA256:-e356a5219f234da64b8589947e3a6f1ed9fc0906358c8d354d804bf3c0ff2f12}"
infinite_arm64_sha="${INFINITE_ARM64_SHA256:-b6708782044b0c932e6f9f6f0e2e56e12ee40305b963feca23c0d770a69a1a27}"
infinite_x86_64_sha="${INFINITE_X86_64_SHA256:-bba8201a3220dc074618470dc816379c1cc178008600d00ca46e4669402e1581}"

verify_sha() {
  local file="$1" expected="$2" label="$3" actual
  actual="$(sha256sum "$file" | cut -d' ' -f1)"
  if [ "$actual" != "$expected" ]; then
    echo "checksum mismatch for $label"
    echo "  expected $expected"
    echo "  actual   $actual"
    exit 1
  fi
  echo "  ok $label sha256"
}

root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$root/app/src/main"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

echo "engine  <- $engine_tag"
curl -fsSL -o "$tmp/engine.tar.gz" "$base/$engine_tag/oc-engine-android-arm64.tar.gz"
verify_sha "$tmp/engine.tar.gz" "$engine_sha" "engine"
mkdir -p "$app/assets/engine"
tar -xzf "$tmp/engine.tar.gz" -C "$app/assets/engine"
# The app compares this stamp with the installed bundle, so an APK update
# carries a new engine instead of keeping the first one forever.
printf '%s\n' "$engine_tag" > "$app/assets/engine/VERSION"

# The CA bundle is vendored, not downloaded: curl.se rolls it whenever Mozilla
# updates the root store, so a pinned digest on a live URL would turn a routine
# Mozilla change into a red build. 189 KB is small enough to keep in git, and
# the digest below still catches an accidental or hostile edit.
echo "cacert  <- .github/cacert.pem"
cp "$root/.github/cacert.pem" "$app/assets/cacert.pem"
verify_sha "$app/assets/cacert.pem" "$cacert_sha" "cacert"

for pair in "arm64-v8a:aarch64" "x86_64:x86_64"; do
  abi="${pair%%:*}"
  arch="${pair##*:}"
  echo "runtime <- $abi ($arch)"
  mkdir -p "$app/jniLibs/$abi"
  curl -fsSL -o "$tmp/rt-$abi.tar.gz" "$base/$runtime_tag/node-runtime-$arch.tar.gz"
  if [ "$abi" = "arm64-v8a" ]; then
    verify_sha "$tmp/rt-$abi.tar.gz" "$runtime_arm64_sha" "runtime $abi"
  else
    verify_sha "$tmp/rt-$abi.tar.gz" "$runtime_x86_64_sha" "runtime $abi"
  fi
  tar -xzf "$tmp/rt-$abi.tar.gz" -C "$app/jniLibs/$abi"

  # The route engine and the WARP tunnel: infinite-core as an Android daemon,
  # plus the userspace WireGuard tunnel it starts. Both are exec'd from
  # jniLibs, which is the one place Android allows.
  echo "route engine <- $infinite_tag ($abi)"
  curl -fsSL -o "$tmp/infinite-$abi.tar.gz" "$base/$infinite_tag/oc-infinite-android-$arch.tar.gz"
  if [ "$abi" = "arm64-v8a" ]; then
    verify_sha "$tmp/infinite-$abi.tar.gz" "$infinite_arm64_sha" "route engine $abi"
  else
    verify_sha "$tmp/infinite-$abi.tar.gz" "$infinite_x86_64_sha" "route engine $abi"
  fi
  tar -xzf "$tmp/infinite-$abi.tar.gz" -C "$app/jniLibs/$abi"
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
  "$app/jniLibs/x86_64/libc++_shared.so" \
  "$app/jniLibs/arm64-v8a/liboc_infinite_exec.so" \
  "$app/jniLibs/arm64-v8a/libwireproxy_exec.so" \
  "$app/jniLibs/x86_64/liboc_infinite_exec.so" \
  "$app/jniLibs/x86_64/libwireproxy_exec.so"; do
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



