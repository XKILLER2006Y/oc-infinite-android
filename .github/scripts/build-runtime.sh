#!/usr/bin/env bash
# Packages a Termux Node runtime plus the shell toolchain as Android native
# libraries, so the app can exec them from its own nativeLibraryDir — no Termux
# app, no Linux userland.
#
# Termux builds these against bionic with the NDK, which is exactly what Android
# needs. The only mismatch is naming: Android only extracts `lib*.so` from the
# APK's lib/<abi> folder, while the binaries link versioned sonames
# (libssl.so.3, libicuuc.so.79, libz.so.1). patchelf renames the needed
# libraries, points the search path at $ORIGIN, and rewrites each library's
# SONAME — bionic rejects a library whose SONAME disagrees with the name
# DT_VERNEED asks for.
#
# usage: build-runtime.sh <termux-arch: aarch64|x86_64> <out-dir>

set -euo pipefail

arch="$1"
out="$2"
root="$(mktemp -d)"
stage="$(mktemp -d)"
index="https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-$arch/Packages"

echo "arch=$arch"
curl -fsSL "$index" | tr -d '\r' > "$root/Packages"

fetch() {
  local pkg="$1" line filename
  line=$(grep -n "^Package: ${pkg}$" "$root/Packages" | head -1 | cut -d: -f1)
  if [ -z "$line" ]; then echo "package not found: $pkg"; exit 1; fi
  filename=$(sed -n "${line},$((line + 40))p" "$root/Packages" | awk -F": " '/^Filename: /{print $2; exit}')
  if [ -z "$filename" ]; then echo "no filename for $pkg"; exit 1; fi
  echo "  $pkg <- $filename"
  curl -fsSL -o "$root/$(basename "$filename")" "https://packages.termux.dev/apt/termux-main/$filename"
}

# Node and its libraries, then the tools the agent's shell needs: bash for the
# shell tool, rg for grep/glob (the engine otherwise downloads a glibc build
# that cannot exec on bionic), and git for repository work.
for pkg in \
  nodejs-lts libc++ openssl c-ares libicu libsqlite zlib \
  bash readline ncurses libandroid-support libiconv \
  ripgrep pcre2 \
  git libcurl libexpat libnghttp2 libnghttp3 libngtcp2 libssh2; do
  fetch "$pkg"
done

mkdir -p "$root/extract"
for deb in "$root"/*.deb; do
  ar p "$deb" data.tar.xz > "$root/deb.tar.xz"
  tar xf "$root/deb.tar.xz" -C "$root/extract"
done
libs="$root/extract/data/data/com.termux/files/usr/lib"
bin="$root/extract/data/data/com.termux/files/usr/bin"
exec="$root/extract/data/data/com.termux/files/usr/libexec/git-core"

[ -f "$bin/node" ] || { echo "node binary missing"; exit 1; }
[ -f "$bin/bash" ] || { echo "bash binary missing"; exit 1; }
[ -f "$bin/rg" ] || { echo "ripgrep binary missing"; exit 1; }
[ -f "$bin/git" ] || { echo "git binary missing"; exit 1; }
[ -f "$exec/git-remote-http" ] || { echo "git-remote-http missing"; exit 1; }

cp -L "$bin/node" "$stage/libnode_exec.so"
cp -L "$bin/bash" "$stage/libbash_exec.so"
cp -L "$bin/rg" "$stage/librg_exec.so"
cp -L "$bin/git" "$stage/libgit_exec.so"
cp -L "$exec/git-remote-http" "$stage/libgit_remote_http_exec.so"

# A soname's version suffix cannot survive in an APK; collapse libX.so.N(.M)
# to libX.so. System libraries resolve from /system/lib64 and are not shipped.
collapse() { printf '%s\n' "$1" | sed 's/\(\.so\)\..*$/\1/'; }
is_system() {
  case "$1" in
    libc.so|libm.so|libdl.so|liblog.so|libandroid.so) return 0 ;;
  esac
  return 1
}

declare -A staged=()
for base in libnode_exec.so libbash_exec.so librg_exec.so libgit_exec.so libgit_remote_http_exec.so; do
  staged[$base]=1
done

# Walk the dependency closure of every executable and library, copying each
# non-system dependency once under its collapsed name.
queue=(libnode_exec.so libbash_exec.so librg_exec.so libgit_exec.so libgit_remote_http_exec.so)
while [ ${#queue[@]} -gt 0 ]; do
  file="${queue[0]}"
  queue=("${queue[@]:1}")
  while read -r needed; do
    [ -n "$needed" ] || continue
    if is_system "$needed"; then continue; fi
    target=$(collapse "$needed")
    if [ -n "${staged[$target]:-}" ]; then continue; fi
    source_name=$(find "$libs" -maxdepth 1 -type f -name "$target*" -printf '%f\n' | sort -V | tail -1)
    if [ -z "$source_name" ]; then
      echo "missing library: $needed (wanted $target) required by $file"
      exit 1
    fi
    cp -L "$libs/$source_name" "$stage/$target"
    staged[$target]=1
    queue+=("$target")
  done < <(readelf -d "$stage/$file" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')
done

# Rename every versioned NEEDED entry to the collapsed name the stage uses.
for file in "$stage"/*.so; do
  while read -r needed; do
    [ -n "$needed" ] || continue
    if is_system "$needed"; then continue; fi
    target=$(collapse "$needed")
    if [ "$needed" != "$target" ]; then
      patchelf --replace-needed "$needed" "$target" "$file"
    fi
  done < <(readelf -d "$file" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')
done

# bionic checks DT_VERNEED against the loaded library's SONAME, not its file
# name. A file renamed to libcrypto.so that still calls itself libcrypto.so.3
# is rejected with `cannot find "libcrypto.so" from verneed[0] in DT_NEEDED
# list`, so the SONAME has to move with the file name.
for file in "$stage"/*.so; do
  patchelf --set-soname "$(basename "$file")" "$file"
  patchelf --set-rpath '$ORIGIN' "$file"
done

# Verify the closure and the names bionic will check.
missing=0
for file in "$stage"/*.so; do
  while read -r needed; do
    if is_system "$needed"; then continue; fi
    if [ ! -f "$stage/$needed" ]; then
      echo "missing dependency: $needed (required by $(basename "$file"))"
      missing=1
    fi
  done < <(readelf -d "$file" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')

  soname=$(readelf -d "$file" | sed -n 's/.*(SONAME).*\[\(.*\)\]/\1/p')
  if [ -n "$soname" ] && [ "$soname" != "$(basename "$file")" ]; then
    echo "soname mismatch: $(basename "$file") advertises $soname"
    missing=1
  fi
done
[ "$missing" = 0 ] || exit 1

# Sanity: every tool that must exist is present, and the executable entry
# points at bionic's linker rather than a glibc interpreter.
for tool in \
  libnode_exec.so libbash_exec.so librg_exec.so libgit_exec.so libgit_remote_http_exec.so \
  libc++_shared.so libreadline.so libncursesw.so libpcre2-8.so libcurl.so \
  libssl.so libcrypto.so libz.so libiconv.so libandroid-support.so \
  libnghttp2.so libnghttp3.so libngtcp2.so libngtcp2_crypto_ossl.so libssh2.so; do
  [ -f "$stage/$tool" ] || { echo "toolchain incomplete: $tool"; exit 1; }
done
for exec_file in libnode_exec.so libbash_exec.so librg_exec.so libgit_exec.so libgit_remote_http_exec.so; do
  interp=$(patchelf --print-interpreter "$stage/$exec_file")
  case "$interp" in
    /system/bin/linker64|/system/bin/linker) ;;
    *) echo "unexpected interpreter for $exec_file: $interp"; exit 1 ;;
  esac
done

mkdir -p "$out"
tar -czf "$out/node-runtime-$arch.tar.gz" -C "$stage" .
ls -lh "$out/node-runtime-$arch.tar.gz"
echo "=== staged libraries ==="
ls -1 "$stage" | sort
