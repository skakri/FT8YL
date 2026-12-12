# Privacy

FT8YL has no accounts, no analytics and no advertising. Data stays on the phone
unless you turn on a feature that sends it.

| Data | Used for | Leaves the phone |
|---|---|---|
| Microphone audio | Decoding, when the phone's microphone is the receive input | Never |
| Location | Filling in your grid locator and GPS time | Only as your grid in transmitted messages and enabled uploads |
| Callsign, grid, QSOs, decodes | Operating and the log | Only to services you enable: QRZ.com, Wavelog, PSKReporter |
| Digibrig pairing (certificate, token) | Connecting to your router | Only to that router; stored encrypted with the Android Keystore |

The grid tracker's MUF overlay downloads NOAA's solar cycle forecast (once a day)
and D-region absorption data (every 10 minutes while the map is open) from
services.swpc.noaa.gov. Nothing about you is sent; turn the overlay off in the
map's Map menu to stop it.

PSK Reporter spots on the map come from mqtt.pskreporter.info. While the map is
open the app connects there (encrypted), names itself with your callsign as the
feed asks, and subscribes to spots of your callsign and of senders in and around
your grid square on the current band. Turn spots off in the Map menu to stop it.

## Local web servers

While running, the app serves its log (port 7050) and a live event page (port
7051) to devices on the same network, without a password. Anyone on that network
can read your log and decodes. Avoid running it on untrusted Wi-Fi.

## Removing data

Uninstalling the app, or clearing its storage in Android settings, deletes
everything it stored. QSOs already uploaded to an online service have to be removed
there.
