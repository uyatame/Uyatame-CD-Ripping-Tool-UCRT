#!/usr/bin/env bash
# 周波数の変換(リサンプル)に使う libsoxr(SoX Resampler Library)を、Android 向けに作る。
# GitHub Actions(.github/workflows/soxr.yml)で動かし、できたものをこのリポジトリのリリースに置く。
# アプリのビルドは、そのリリースから取ってきて SHA-256 を確かめ、APK の lib/<ABI>/libsoxr.so に入れる
# (取れなかったときは入れずにビルドし、アプリは内蔵の変換を使う)。
#
# - 対応: armeabi-v7a・arm64-v8a・x86_64、Android 5.0(API 21)から。16 KB のページにも対応
# - 入れるもの: float の入出力の変換だけ(最高品質(VHQ)の計算に使う 64 bit の精度の部品は入れる。AVX・OpenMP・libsamplerate 互換の部分は入れない)
# - arm64 は soxr 0.1.3 の NEON の部品が 32 bit ARM 用なので、SIMD を使わない部品で作る(速さは足りる)
# - ライセンス: LGPL-2.1 以降(別のファイル(.so)として入れ、アプリから呼ぶ)
#
# 使い方: ANDROID_NDK_HOME=<NDK> tools/soxr/build.sh <出力先>
set -euo pipefail

SOXR_VER=0.1.3
SOXR_SHA256=b111c15fdc8c029989330ff559184198c161100a59312f5dc19ddeb9b5a15889
API=21

OUT=$(realpath -m "${1:?出力先を指定してください}")
NDK=${ANDROID_NDK_HOME:?ANDROID_NDK_HOME を指定してください}
WORK=$(mktemp -d)
JOBS=$(nproc)
mkdir -p "$OUT"

echo "== ソースの取得"
curl -fsSL -o "$WORK/soxr.tar.xz" "https://downloads.sourceforge.net/project/soxr/soxr-$SOXR_VER-Source.tar.xz"
echo "$SOXR_SHA256  $WORK/soxr.tar.xz" | sha256sum -c -
tar -xJf "$WORK/soxr.tar.xz" -C "$WORK"
SRC=$WORK/soxr-$SOXR_VER-Source

for abi in arm64-v8a armeabi-v7a x86_64; do
    echo "== libsoxr ($abi)"
    b=$WORK/build-$abi
    cmake -S "$SRC" -B "$b" -G "Unix Makefiles" \
        -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" -DANDROID_PLATFORM="android-$API" \
        -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
        -DBUILD_TESTS=OFF -DBUILD_EXAMPLES=OFF -DWITH_OPENMP=OFF -DWITH_LSR_BINDINGS=OFF \
        -DWITH_CR64=ON -DWITH_CR64S=OFF -DWITH_VR32=OFF \
        -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 -Wl,--build-id=none" \
        -DCMAKE_C_FLAGS="-ffile-prefix-map=$WORK=." > "$WORK/cmake-$abi.log"
    cmake --build "$b" -j "$JOBS" > "$WORK/make-$abi.log"
    mkdir -p "$OUT/lib/$abi"
    "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
        -o "$OUT/lib/$abi/libsoxr.so" "$(readlink -f "$b/src/libsoxr.so")"
done
cp "$SRC/LICENCE" "$OUT/LICENCE.soxr"
cp "$SRC/COPYING.LGPL" "$OUT/COPYING.LGPL"
ls -l "$OUT"/lib/*/libsoxr.so
