#!/bin/sh
# The pinned bridge predates IQ02. Keep standalone builds reproducible until
# the published Cargo dependency exports digirig_bridge::wire directly.
set -eu
cd "$(dirname "$0")/.."
src="${DIGIBRIG_DIR:-../digibrig}/digibrig-bridge/src/wire.rs"
dest=digibrig-transport/src/wire.rs
filter="${DIGIBRIG_DIR:-../digibrig}/digibrig-bridge/src/decimator.rs"
android_filter=digibrig-android/src/decimator.rs
rice="$(dirname "$src")/rice.rs"
codec=digibrig-transport/src/rice.rs
case "${1:---check}" in
    --check) diff -u "$rice" "$codec"; diff -u "$src" "$dest"; diff -u "$filter" "$android_filter" ;;
    --update) cp "$rice" "$codec"; cp "$src" "$dest"; cp "$filter" "$android_filter" ;;
    *) echo "usage: $0 [--check|--update]" >&2; exit 2 ;;
esac
