<p align="center"><img src="docs/logo.svg" width="128" height="128" alt="FT8YL logo"></p>
<h1 align="center">FT8YL</h1>
<p align="center">FT8 and FT4 on Android, for portable operation</p>
<p align="center">
  <a href="https://github.com/skakri/propotrack">Propotrack</a> ·
  <b>FT8YL</b> ·
  <a href="https://github.com/skakri/digibrig">Digibrig</a>
</p>

FT8YL is an Android app for FT8 and FT4 on the air, built for portable and
SOTA/POTA operation: a phone, a radio and as few cables as possible.

It started as a fork of [FT8TW](https://github.com/danleetw/FT8TW) (BV6LC), which
is itself a fork of [FT8CN](https://github.com/N0BOY/FT8CN) (BG7YOZ). The radio
layer has since been rewritten:

- **Radio control uses upstream [Hamlib](https://github.com/Hamlib/Hamlib)**, so
  FT8YL supports the rigs Hamlib supports. It builds a pinned Hamlib revision with
  four small Android patches (private socket and serial transports, a PTT write hook,
  an Icom VFO fallback). The patches ship with the app.
- **Split and TX dial planning** are shared by every connection type. Two TX
  policies: *Fixed dial* keeps the radio's TX dial, and *Center tone* moves the TX
  dial temporarily so the tone sits mid-passband.
- **[Digibrig](https://github.com/skakri/digibrig)** connects to the radio over the
  network through a Digibrig router. Receive audio, CAT and transmit all go over one
  authenticated QUIC session, and the router's watchdog releases PTT if the phone or
  the network goes away.

The project is under active development and has no release yet. Build it from
source (see below).

## Features

- FT8 (15 s) and FT4 (7.5 s) decode and transmit, with auto CQ response and the
  usual QSO sequence
- G90 panadapter over Digibrig with a second ICUSBAUDIO2D sound card.
  Pinch inward on the Spectrum waterfall or tap the span to widen the view
  up to 80 kHz. Drag and release to tune the RX dial, or use the −/+ buttons
  to step half a screen. Tap the band to select a preset. Disable TX before tuning.
  The view returns to the current audio range after eight idle seconds. Tap
  **Hold** to keep scanning or **AF** to return immediately. Zooming preserves
  the dial. FT8 continues to use the Digirig audio input.
  While Spectrum is open, bridges advertising `iq_cache` keep about 12 seconds
  of wide history in RAM. AF sends a heartbeat every 750 ms and receives only
  an acknowledgment. Zooming out retrieves that history. Leaving Spectrum,
  backgrounding the app and transmitting stop capture. Older IQ03 and IQ02
  bridges start a fresh waterfall on each return from AF.
- **Settings → App → Auto AF noise floor** adjusts audio waterfall contrast
  by default. Turn it off to hold the current reference. After a restart or
  FFT window change the first non-silent audio sets a new reference. The
  wide spectrum always adjusts independently. Display levels do not affect decoding.
- Phone (SSB) mode: spectrum and waterfall as a receive monitor
- Connections: Digibrig, USB serial CAT (CAT, RTS or DTR PTT), Bluetooth serial,
  Icom network (RS-BA1), FlexRadio, Xiegu X6100, and audio only (VOX)
- QSO log with ADIF import and export; QRZ.com, Wavelog and PSKReporter
- SOTA/POTA callers highlighted, SOTA CSV export
- Grid tracker map centred on your grid (azimuthal equidistant: true headings and
  distances), with day/night shading; works offline

## Documentation

See [docs/](docs/README.md): getting started, connecting a radio, operating,
logging and troubleshooting.

## Building

Run `./build-debug.sh` from the repository root. The APK is written to
`ft8yl/app/build/outputs/apk/debug/app-debug.apk`.

You need the Android SDK (platform 37.2), NDK r30 (`ft8yl/ndk-version.txt`), a JDK
(21 or 25) and Rust via rustup (`rust-toolchain.toml` selects the version and the
`aarch64-linux-android` target). The script expects the SDK in `~/Android/Sdk`; set
`ANDROID_HOME` to change that. The app targets arm64 Android 9 or later. Its ID is
`radio.yl3ask.ft8yl`, so it installs alongside FT8CN and FT8TW.

See [Android build instructions](ANDROID-BUILD.md) for native build prerequisites,
source provenance and verification steps.

## Related projects

- **[Propotrack](https://github.com/skakri/propotrack)** is an HF propagation map in the browser: where a band may be open, now or up to a day away.
- **[Digibrig](https://github.com/skakri/digibrig)** is a router that connects the radio to FT8YL or a computer over the network.

## Licence

FT8YL is MIT licensed; see [LICENSE](LICENSE). It includes FT8CN and FT8TW code,
both MIT. Third-party components and their licences are listed in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md), and the same notices ship
inside the app. Hamlib is LGPL-2.1-or-later and is dynamically linked.

Thanks to BG7YOZ and N0BOY for FT8CN, to BV6LC for FT8TW, and to the Hamlib
and ft8_lib authors.
