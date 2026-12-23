#!/bin/sh
# Sets up what port/tools/android32.py needs, in port/build/android32-toolchain (or $BT3_TOOLCHAIN):
#   llvm/   the NDK's own LLVM (clang, clang++, lld, llvm-nm, llvm-strip): no separate LLVM download on 32-bit
#   ndk/    the NDK's sysroot and glslc
#   sdl3/   SDL3 built for armeabi-v7a (headers, libSDL3.so, its Java side), with Dragon Rage's SDL patches
# Needs: ANDROID_NDK_HOME (r26 or newer), cmake, ninja, curl, tar, patch.
set -e
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to the NDK folder (r26 or newer)}"
ROOT=$(cd "$(dirname "$0")/../.." && pwd)          # the repository
TC=${BT3_TOOLCHAIN:-$ROOT/port/build/android32-toolchain}
V=${BT3_SDL_VERSION:-3.4.12}
case "$(uname -s)" in Darwin) HOST=darwin-x86_64 ;; *) HOST=linux-x86_64 ;; esac
NTC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST"
[ -d "$NTC" ] || { echo "not an NDK: $ANDROID_NDK_HOME"; exit 1; }
mkdir -p "$TC/ndk/bin"
cd "$TC"
ln -sfn "$NTC" llvm
ln -sfn "$NTC/sysroot" ndk/sysroot
ln -sfn "$ANDROID_NDK_HOME/shader-tools/$HOST/glslc" ndk/bin/glslc
if [ ! -f sdl3/lib/libSDL3.so ]; then
    echo "== SDL3 $V for armeabi-v7a"
    curl -fsSL -o sdl.tar.gz "https://github.com/libsdl-org/SDL/releases/download/release-$V/SDL3-$V.tar.gz"
    rm -rf "SDL3-$V" sdl-build && tar -xzf sdl.tar.gz
    for p in "$ROOT"/port/third_party/sdl3-patches/*.patch; do [ -f "$p" ] && patch -d "SDL3-$V" -p1 < "$p"; done
    cmake -S "SDL3-$V" -B sdl-build -G Ninja -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" -DANDROID_ABI=armeabi-v7a -DANDROID_PLATFORM=android-29 \
        -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST_LIBRARY=OFF -DSDL_TESTS=OFF -DSDL_EXAMPLES=OFF
    cmake --build sdl-build
    mkdir -p sdl3/lib sdl3/java
    cp sdl-build/libSDL3.so sdl3/lib/
    cp -a "SDL3-$V/include" sdl3/
    cp -a "SDL3-$V/android-project/app/src/main/java/org" sdl3/java/
fi
echo "toolchain ready in $TC"
"$TC/llvm/bin/clang" --version | head -1
