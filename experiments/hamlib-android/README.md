# Hamlib Android feasibility prototype

The Android build packages Hamlib for ARM64/API 28 with 16 KB ELF alignment,
no USB backend, and a pinned upstream revision. The Digibrig-connected G90
profile uses Hamlib; migration of other profiles and transports remains open.

Run `./scripts/build-hamlib-android.sh` on a Linux host with the Android NDK,
Git, GNU autotools, libtool and pkg-config installed. Set `ANDROID_NDK_HOME` to
use a different NDK and `HAMLIB_JOBS` for parallelism. Build artifacts and source
are cached outside the repository under `~/.cache/ft8yl-hamlib` by default.

At upstream revision `49d0aeb3d6c6f2dd78623f973e057869ee8fa374`, an NDK 27.1
build loaded on the connected S25 Ultra and `rig_init(RIG_MODEL_G90)` returned
its G90 backend. The stripped full library was about 12 MB and dynamically
requires Android's `libc++_shared.so` (which must also be packaged). ELF LOAD
segments were aligned to 16 KB. These figures are from one build, not optimized
APK download size. Subsequent tests used CAT against the radio, as described below.

A normal loopback TCP listener can be reached by other Android apps, so it is
not a suitable production boundary for CAT control. The Android-only Hamlib
patch adds `fd:<number>` support for a connected stream socket supplied by the
same process. An Android probe using a socket pair successfully read the G90's
receive frequency through Digibrig without transmitting. The earlier host-only loopback adapter was removed. `PrivateSerialBridge`
uses a process-private Android socket pair instead.

Digibrig CAT uses the private bridge and Hamlib; the router-side PTT lease
currently supports the G90. Other connection types still use the old CAT path.
A live G90 test confirmed lease release both normally and after killing the
client while keyed; complete integration and additional live testing remain.

## G90 live CAT observation

With the G90 on a dummy load, PTT off, Android Hamlib revision above connected
through the existing PC Digibrig serial bridge and read receive 21.074 MHz and
split enabled. A set of TX VFO to 21.0745 MHz and restore to 21.074 MHz returned
success; the operator confirmed the latter on the G90 display. Immediately
reading split frequency appeared successful with the default Hamlib cache.
After `rig_set_cache_timeout_ms(..., HAMLIB_CACHE_ALL, 0)`, `rig_get_split_freq`
returned `-RIG_ETIMEOUT`. Therefore the cached result is not independent proof
of the transmit dial, and the uncached failure needs investigation before the
Hamlib path can replace FT8YL's transmit-frequency safeguard. No PTT was issued.

An earlier experiment used a G90-specific fallback patch; that override has
been removed. The Android build now uses Hamlib's unmodified G90 backend.
The earlier physical uncached split-frequency timeout remains an unresolved
compatibility observation and must be retested with the stock backend before
transmitting. See `hamlib-android/tests/g90_simulator/README.md`.
