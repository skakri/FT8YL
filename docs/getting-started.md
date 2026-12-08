# Getting started

## Requirements

- An arm64 Android phone or tablet running Android 9 or later
- A radio, connected in one of the ways described in [Connecting a radio](connecting.md)
- An amateur radio licence to transmit. Receiving needs none.

## Installing

FT8YL has no release yet. Build the APK from source (see the
[README](../README.md#building)) and install it with
`adb install -r ft8yl/app/build/outputs/apk/debug/app-debug.apk`. The app ID is
`radio.yl3ask.ft8yl`, so it does not replace FT8CN or FT8TW.

On first start the app asks for microphone permission (for decoding) and location
permission (for your grid locator and GPS time). Both are optional: without them you
enter the grid by hand and sync time over the network.

## First setup

Open **Settings** and fill in the following.

1. **Callsign.** The app refuses to transmit without a valid callsign. Portable
   forms such as `YL3ASK/P` are accepted.
2. **Grid square.** Enter a 4- or 6-character locator, or tap the locate button to
   fill it from GPS.
3. **Time.** FT8 needs your clock within about one second. Tap **Sync** next to
   *Time offset*. The app uses an internet time server, or GPS when there is no
   network.
4. **Frequency** and **FT4/FT8 mode.** Pick a band; with CAT control the radio is
   tuned to the standard dial frequency for it.
5. **Radio and connection.** See [Connecting a radio](connecting.md).

Then go to the **Decode** tab. When the band is open, decodes appear at the end of
each 15-second (FT8) or 7.5-second (FT4) slot.
