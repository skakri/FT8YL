# Privacy

FT8YL has no accounts, no analytics and no advertising. Data stays on the phone
unless you turn on a feature that sends it.

| Data | Used for | Leaves the phone |
|---|---|---|
| Microphone audio | Decoding, when the phone's microphone is the receive input | Never |
| Location | Filling in your grid locator and GPS time | Only as your grid in transmitted messages and enabled uploads |
| Callsign, grid, QSOs, decodes | Operating and the log | Only to services you enable: QRZ.com, Cloudlog, PSKReporter |
| Digibrig pairing (certificate, token) | Connecting to your router | Only to that router; stored encrypted with the Android Keystore |

## Local web servers

While running, the app serves its log (port 7050) and a live event page (port
7051) to devices on the same network, without a password. Anyone on that network
can read your log and decodes. Avoid running it on untrusted Wi-Fi.

## Removing data

Uninstalling the app, or clearing its storage in Android settings, deletes
everything it stored. QSOs already uploaded to an online service have to be removed
there.
