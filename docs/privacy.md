# Privacy

FT8YL has no accounts, no analytics and no advertising. Data stays on the phone
unless you turn on a feature that sends it.

| Data | Used for | Leaves the phone |
|---|---|---|
| Microphone audio | Decoding, when the phone's microphone is the receive input | Never |
| Location | Filling in your grid locator and GPS time | Only as your grid in transmitted messages and enabled uploads |
| Callsign, grid, QSOs, decodes | Operating and the log | Only to services you enable: QRZ.com, Wavelog, PSKReporter |
| Transmit log: time, frequency, mode and text of each transmission | Comparing what you sent with where you were heard | Never; also kept out of Google backups |
| Digibrig pairing (certificate, token) | Connecting to your router | Only to that router; stored encrypted with the Android Keystore |

While the Map tab is open, MUF checks services.swpc.noaa.gov for the
monthly solar flux prediction daily and D-RAP every five minutes. It checks
`https://propo.yl3ask.radio/api/kp` for Kp every 15 minutes. Aurora checks
NOAA separately every ten minutes.

MUF and Sporadic E share a global ten-minute snapshot from
`https://propo.yl3ask.radio/api/ion/<UTC-milliseconds>`. Only the time slot
appears in the snapshot request. Neither weather service receives your callsign, grid,
GPS coordinates or frequency. The services can see your IP address. Disable
both MUF and Sporadic E in Map settings to stop Propotrack downloads.
The app keeps the latest usable snapshot in its private cache.

PSK Reporter spots on the map come from mqtt.pskreporter.info. While the app is
running it connects there (encrypted), names itself with your callsign as the
feed asks, and subscribes to spots of your callsign and of senders in and around
your grid square on the current band. Turn off "Keep PSK Reporter spots up to
date" in App settings to connect only while the map is open, or turn spots off in
Map settings to stop it.

## Local web servers

While running, the app serves its log (port 7050) and a live event page (port
7051) to devices on the same network, without a password. Anyone on that network
can read your log and decodes. Avoid running it on untrusted Wi-Fi.

## Removing data

Uninstalling the app, or clearing its storage in Android settings, deletes
everything it stored. QSOs already uploaded to an online service have to be removed
there.
