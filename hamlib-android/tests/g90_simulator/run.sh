#!/bin/sh
# Build a pinned host Hamlib separately from the Android build and test it.
set -eu
here=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
repo=$(CDPATH= cd -- "$here/../../.." && pwd)
revision=49d0aeb3d6c6f2dd78623f973e057869ee8fa374
cache=${XDG_CACHE_HOME:-$HOME/.cache}
local_tools=$cache/ft8yl-build-tools/usr
if ! command -v libtoolize >/dev/null 2>&1 && [ -x "$local_tools/bin/libtoolize" ]; then
    PATH="$local_tools/bin:$PATH"; export PATH
    ACLOCAL_PATH="$local_tools/share/aclocal"; export ACLOCAL_PATH
    _lt_pkgdatadir="$local_tools/share/libtool"; export _lt_pkgdatadir
fi
for tool in git autoreconf automake libtoolize pkg-config make cc python3; do
    command -v "$tool" >/dev/null 2>&1 || { echo "Missing host build tool: $tool" >&2; exit 1; }
done
root=$(mktemp -d "${TMPDIR:-/tmp}/ft8yl-g90-host.XXXXXXXX")
cleanup() {
    status=$?
    if [ "$status" -ne 0 ]; then
        echo "G90 simulator build failed; recent build output:" >&2
        if [ -f "$root/build.log" ]; then tail -80 "$root/build.log" >&2; fi
    fi
    if [ "${HAMLIB_SIM_KEEP:-0}" = 1 ]; then
        echo "Simulator build retained at $root" >&2
    else
        rm -rf "$root"
    fi
}
trap cleanup EXIT HUP INT TERM
mkdir "$root/source" "$root/build"
git -C "$root/source" init -q
# Prefer the existing local object store. Fetching a commit never copies its
# working tree or changes the Android checkout and its applied patches.
origin=${HAMLIB_SIM_ORIGIN:-https://github.com/Hamlib/Hamlib.git}
local_source=$cache/ft8yl-hamlib/source
if [ -z "${HAMLIB_SIM_ORIGIN:-}" ] && git -C "$local_source" cat-file -e "$revision^{commit}" 2>/dev/null; then
    origin=$local_source
fi
printf 'Fetching pinned Hamlib revision %s from %s\n' "$revision" "$origin"
git -C "$root/source" fetch -q --update-shallow --no-tags "$origin" "$revision"
git -C "$root/source" checkout -q --detach FETCH_HEAD
git -C "$root/source" apply "$repo/hamlib-android/icom-direct-vfo-fallback.patch"
printf 'Building isolated host Hamlib for the simulator\n'
(cd "$root/source" && ./bootstrap) > "$root/build.log" 2>&1
(cd "$root/build" && "$root/source/configure" --without-libusb --disable-static && make -j "${HAMLIB_JOBS:-4}") >> "$root/build.log" 2>&1
cc -Wall -Wextra -Werror -I "$root/source/include" -I "$root/build/include" \
    "$repo/hamlib-android/tests/mode/test_mode.c" -o "$root/mode-test"
"$root/mode-test"
HAMLIB_SIM_EXPECT_FALLBACK=1 HAMLIB_SOURCE="$root/source" HAMLIB_BUILD="$root/build" python3 "$here/test_split.py"
