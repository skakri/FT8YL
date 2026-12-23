# Troubleshooting

## No decodes

- Check the clock: tap **Sync** in Settings. Most FT8 decoding failures are timing.
- Check the radio is in USB or data USB, on an FT8 frequency, with the band open.
- On the Spectrum tab you should see FT8 signals as short vertical traces. A flat
  waterfall means no audio reaches the app. Check the audio path or the Digibrig
  connection. A saturated one means the level is too high.
- "Waiting for receive audio…" over the waterfall means the Digibrig router is
  not sending audio.

## Cannot connect to the radio

- **USB:** the phone must support USB OTG. Grant the USB permission prompt. Try another
  cable or adapter. Check that the radio model, baud rate and CI-V address match the
  radio's menu.
- **Digibrig:** the phone and router must be on the same network. If discovery fails,
  enter the router's IP address and port. If the router's address changed, pair again.
- **Network radios:** select the matching Icom, Flex or X6100 model.
- **Bluetooth:** pair the adapter in Android settings first.

## No transmission

- Enter a valid callsign. The app does not transmit without one.
- With CAT PTT, the radio must accept PTT commands. With RTS/DTR, choose the line your
  cable uses.
- Transmit is refused if the radio is not in USB or data USB, if its split route
  cannot be read, or if the transmit frequency would fall in the WSPR segment.
- If transmission stops after some minutes, the **TX watchdog** ended it: tap the countdown
  beside **Stop TX** now and then to show you are there.
- Transmission also stops when the phone stays locked for a minute or the radio connection
  is lost. Turn it on again with **Enable TX**.

## Reporting a problem

Open an issue at https://github.com/skakri/FT8YL/issues. Include:

- the app version (top right of any help dialog);
- the phone model and Android version;
- the radio and connection type;
- what you did, what happened, and the time (UTC).

Debug builds keep a private log on the phone
(`no_backup/debug-logs/logcat.*.txt`, readable with `adb shell run-as radio.yl3ask.ft8yl`).
Nothing is sent anywhere automatically.
