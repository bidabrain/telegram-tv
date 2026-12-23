#!/usr/bin/env bash
# Builds TDLib (Java interface, arm64-v8a) on Linux / WSL without root and puts the result in
# tdlib/. Downloads into WORK (default ~/tgtv-build): CMake 3.31 (~50 MB),
# Android NDK r23c (~1 GB), TDLib at the commit pinned in .github/workflows/build.yml,
# OpenSSL 1.1.1w. Needs: git curl unzip tar make perl g++ gperf (Ubuntu 24.04 has them all but gperf).
# Takes ~10 minutes on 16 cores.
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="${1:-$HOME/tgtv-build}"
JOBS="${JOBS:-$(( $(nproc) > 10 ? 10 : $(nproc) ))}" # TDLib needs ~1.5 GB RAM per job
COMMIT=$(sed -n 's/^ *TDLIB_COMMIT: *\([0-9a-f]*\).*/\1/p' "$HERE/.github/workflows/build.yml")
[ -n "$COMMIT" ] || { echo "TDLIB_COMMIT not found"; exit 1; }
for t in git curl unzip tar make perl g++ gperf; do which $t >/dev/null || { echo "missing tool: $t"; exit 1; }; done

mkdir -p "$WORK"; cd "$WORK"
[ -d cmake ] || { curl -sfL -o cmake.tgz https://github.com/Kitware/CMake/releases/download/v3.31.6/cmake-3.31.6-linux-x86_64.tar.gz \
  && mkdir cmake && tar xzf cmake.tgz -C cmake --strip-components=1 && rm cmake.tgz; }
[ -d ndk ] || { curl -sfL -o ndk.zip https://dl.google.com/android/repository/android-ndk-r23c-linux.zip \
  && unzip -q ndk.zip && mv android-ndk-r23c ndk && rm ndk.zip; }
[ -f openssl.tgz ] || curl -sfL -o openssl.tgz https://github.com/openssl/openssl/archive/refs/tags/OpenSSL_1_1_1w.tar.gz
if [ "$(git -C td rev-parse HEAD 2>/dev/null)" != "$COMMIT" ]; then
  rm -rf td; git init -q td
  git -C td fetch -q --depth 1 https://github.com/tdlib/td.git "$COMMIT"; git -C td checkout -q FETCH_HEAD
fi
NDK="$WORK/ndk"; export PATH="$WORK/cmake/bin:$PATH"

if [ ! -f openssl/arm64-v8a/lib/libssl.a ]; then
  echo "== OpenSSL"
  rm -rf ossl-src; mkdir ossl-src; tar xzf openssl.tgz -C ossl-src --strip-components=1
  ( cd ossl-src
    export ANDROID_NDK_HOME="$NDK" PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
    LDFLAGS=-Wl,-z,max-page-size=16384 ./Configure android-arm64 no-shared -U__ANDROID_API__ -D__ANDROID_API__=21 >/dev/null
    sed -i.bak 's/-O3/-O3 -ffunction-sections -fdata-sections/g' Makefile
    make depend -s >/dev/null 2>&1; make -j"$JOBS" -s >/dev/null 2>&1
    mkdir -p ../openssl/arm64-v8a/lib; cp libcrypto.a libssl.a ../openssl/arm64-v8a/lib/; cp -r include ../openssl/arm64-v8a/ )
fi

echo "== TDLib: generate sources and Java bindings"
cd td/example/android
mkdir -p build-native; ( cd build-native
  cmake -DTD_GENERATE_SOURCE_FILES=ON .. >/dev/null
  cmake --build . -j"$JOBS" >/dev/null
  cmake --build . --target tl_generate_java >/dev/null )

echo "== TDLib: arm64-v8a"
mkdir -p build-arm64; ( cd build-arm64
  cmake -Wno-deprecated -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DOPENSSL_ROOT_DIR="$WORK/openssl/arm64-v8a" \
    -DCMAKE_BUILD_TYPE=RelWithDebInfo -DANDROID_ABI=arm64-v8a -DANDROID_STL=c++_static -DANDROID_PLATFORM=android-21 \
    -DTD_ENABLE_PCH:BOOL=ON .. >/dev/null
  cmake --build . --target tdjni -j"$JOBS" >/dev/null )

OUT="$HERE/tdlib"; rm -rf "$OUT"; mkdir -p "$OUT/java/org/drinkless/tdlib" "$OUT/libs/arm64-v8a"
cp org/drinkless/tdlib/TdApi.java ../java/org/drinkless/tdlib/Client.java "$OUT/java/org/drinkless/tdlib/"
cp build-arm64/libtdjni.so "$OUT/libs/arm64-v8a/"
echo "Done: $OUT"
