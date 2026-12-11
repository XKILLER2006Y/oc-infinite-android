#!/usr/bin/env bash
# Packages a Termux Node runtime as Android native libraries so the app can
# exec it from its own nativeLibraryDir — no Termux app, no Linux userland.
#
# Termux builds Node against bionic with the NDK, which is exactly what Android
# needs. The only mismatch is naming: Android only extracts `lib*.so` from the
# APK's lib/<abi> folder, while Node links versioned sonames
# (libssl.so.3, libicuuc.so.79, libz.so.1). patchelf renames the needed
# libraries and points the search path at $ORIGIN, so everything resolves from
# the native lib directory at runtime.
#
# usage: build-runtime.sh <termux-arch: aarch64|x86_64> <out-dir>

set -euo pipefail

arch="$1"
out="$2"
root="$(mktemp -d)"
stage="$(mktemp -d)"
index="https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-$arch/Packages"

echo "arch=$arch"
curl -sSL "$index" | tr -d '\r' > "$root/Packages"

fetch() {
  local pkg="$1" line filename
  line=$(grep -n "^Package: ${pkg}$" "$root/Packages" | head -1 | cut -d: -f1)
  if [ -z "$line" ]; then echo "package not found: $pkg"; exit 1; fi
  filename=$(sed -n "${line},$((line + 25))p" "$root/Packages" | awk -F": " '/^Filename: /{print $2; exit}')
  if [ -z "$filename" ]; then echo "no filename for $pkg"; exit 1; fi
  echo "  $pkg <- $filename"
  curl -sSL -o "$root/$(basename "$filename")" "https://packages.termux.dev/apt/termux-main/$filename"
}

# Everything Node links at runtime. libicudata is the big one (~34 MB).
for pkg in nodejs-lts libc++ openssl c-ares libicu libsqlite zlib; do fetch "$pkg"; done

mkdir -p "$root/extract"
for deb in "$root"/*.deb; do
  ar p "$deb" data.tar.xz > "$root/deb.tar.xz"
  tar xf "$root/deb.tar.xz" -C "$root/extract"
done
libs="$root/extract/data/data/com.termux/files/usr/lib"
bin="$root/extract/data/data/com.termux/files/usr/bin/node"
[ -f "$bin" ] || { echo "node binary missing"; exit 1; }

cp -L "$bin" "$stage/libnode_exec.so"

copy() { # copy <glob prefix> <target name>
  local src
  src=$(find "$libs" -maxdepth 1 -name "$1*" -print -quit)
  [ -n "$src" ] || { echo "library missing: $1"; exit 1; }
  cp -L "$src" "$stage/$2"
}
copy 'libc++_shared.so' libc++_shared.so
copy 'libcares.so' libcares.so
copy 'libz.so.1*' libz.so
copy 'libssl.so.3*' libssl.so
copy 'libcrypto.so.3*' libcrypto.so
copy 'libsqlite3.so.3*' libsqlite3.so
copy 'libicudata.so.79*' libicudata.so
copy 'libicuuc.so.79*' libicuuc.so
copy 'libicui18n.so.79*' libicui18n.so

# Rename the sonames Node and its libraries ask for to the lib*.so names the
# APK can carry, and resolve everything next to the executable.
for f in "$stage"/*.so; do
  patchelf --set-rpath '$ORIGIN' "$f"
  for pair in \
    'libz.so.1 libz.so' \
    'libcrypto.so.3 libcrypto.so' \
    'libssl.so.3 libssl.so' \
    'libicuuc.so.79 libicuuc.so' \
    'libicui18n.so.79 libicui18n.so' \
    'libicudata.so.79 libicudata.so'; do
    read -r from to <<< "$pair"
    patchelf --replace-needed "$from" "$to" "$f" 2>/dev/null || true
  done
done

# bionic checks DT_VERNEED against the loaded library's SONAME, not its file
# name. A file renamed to libcrypto.so that still calls itself libcrypto.so.3
# is rejected with `cannot find "libcrypto.so" from verneed[0] in DT_NEEDED
# list`, so the SONAME has to move with the file name.
for f in "$stage"/*.so; do
  patchelf --set-soname "$(basename "$f")" "$f"
done

# Verify the closure: every non-system NEEDED must exist in the stage, and every
# library must advertise the name it is stored under.
missing=0
for f in "$stage"/*.so; do
  while read -r needed; do
    case "$needed" in
      libc.so|libm.so|libdl.so|liblog.so|libandroid.so) continue ;;
    esac
    if [ ! -f "$stage/$needed" ]; then
      echo "missing dependency: $needed (required by $(basename "$f"))"
      missing=1
    fi
  done < <(readelf -d "$f" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')

  soname=$(readelf -d "$f" | sed -n 's/.*(SONAME).*\[\(.*\)\]/\1/p')
  if [ -n "$soname" ] && [ "$soname" != "$(basename "$f")" ]; then
    echo "soname mismatch: $(basename "$f") advertises $soname"
    missing=1
  fi
done
[ "$missing" = 0 ] || exit 1

mkdir -p "$out"
tar -czf "$out/node-runtime-$arch.tar.gz" -C "$stage" .
ls -lh "$out/node-runtime-$arch.tar.gz"
tar -tzf "$out/node-runtime-$arch.tar.gz" | sort
