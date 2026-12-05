# G90 Hamlib split simulator

Run `./hamlib-android/tests/g90_simulator/run.sh` from any directory. The script
fetches Hamlib revision `49d0aeb3d6c6f2dd78623f973e057869ee8fa374` into a
fresh temporary checkout, applies the generic direct-VFO fallback patch, builds
Hamlib for the host, and runs its G90 backend against a local simulated
CI-V serial port. No physical radio is accessed and any PTT command fails the
test. It checks Hamlib split-frequency writes and readbacks, split state, and rejection
of an incorrect TX frequency readback. It also checks the split-mode read and
reproduces the observed failure where a non-selected VFO mode query receives
a response naming the selected VFO. A mismatched other-VFO response is rejected
rather than treated as the requested mode. An additional
single-VFO initialization scenario selects the other VFO, reads its mode, and
returns to the receive VFO. If the simulated radio drops split on selection,
the test demonstrates that Hamlib may suppress the split restore using stale
cached routing state. This is a simulator assumption, not a confirmed property
of every physical radio or firmware. A second scenario preserves split across
VFO selection, matching a receive-only CAT check on the connected G90; in that
scenario the other-VFO mode read succeeds despite the bad direct selector. The simulator
also exercises WSJT-X's combined `rig_set_split_freq_mode` call: with the
observed bad selector, it fails after the simulated TX frequency has already
changed. This case must be treated as a partially applied operation. The app's
single-VFO mode transaction is also tested with both direct selectors returning
the physical selected-VFO indicator, as observed on the connected radio.
The simulator rejects the first split query to check that preparation retries
once and that the strict read used before keying returns the rejection.
The simulator models CI-V responses; it cannot establish the behavior of any physical G90 or
firmware version.

The host needs Git, a C/C++ toolchain, Make, Python 3, Autoconf, Automake,
Libtool and pkg-config, plus their standard development dependencies. The script
uses `${XDG_CACHE_HOME:-$HOME/.cache}/ft8yl-hamlib/source` as a local Git object
source when it already contains the pinned commit; otherwise it fetches that
commit from upstream. `HAMLIB_SIM_ORIGIN` overrides the fetch source, allowing a
local Git repository or mirror. `HAMLIB_JOBS` controls build parallelism and
`HAMLIB_SIM_KEEP=1` retains the temporary checkout and build log for debugging.
The script never alters the existing Android Hamlib checkout or build.
