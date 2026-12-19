#!/bin/sh
# Keep standalone builds reproducible until the pinned bridge exports these modules.
set -eu
cd "$(dirname "$0")/.."
src="${DIGIBRIG_DIR:-../digibrig}/digibrig-bridge/src"
sync_module() {
    case "$1" in
        --check) diff -u "$src/$2.rs" "$3/src/$2.rs" ;;
        --update) cp "$src/$2.rs" "$3/src/$2.rs" ;;
        *) echo "usage: $0 [--check|--update]" >&2; exit 2 ;;
    esac
}
for module in wire rice tx_rice iq; do
    sync_module "${1:---check}" "$module" digibrig-transport
done
sync_module "${1:---check}" decimator digibrig-android
