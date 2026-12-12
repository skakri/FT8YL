# Logging

Completed QSOs are logged automatically. The **QSO Logs** tab lists them with
filters, and lets you edit and delete entries.

## Export and import

Export and import go through the app's built-in web page. Open the log export in the
QSO Logs tab; the app shows a local address (port 7050). Open it in a browser on a
device on the same Wi-Fi.

- **Export** to ADIF, or to SOTA CSV for a summit reference you enter.
- **Import** ADIF from other software (WSJT-X, JTDX, LoTW and others) to merge your
  history, so already-worked stations are recognised.

You can also share the log as an ADIF file through Android's share menu.

## Online services

Under **Settings → Upload to third-party**:

- **QRZ.com**: uploads each QSO to your QRZ logbook (needs your logbook API key).
- **Wavelog**: uploads each QSO to your Wavelog instance (URL, API key and station
  ID). **Test** checks the connection and the key.
- **PSKReporter**: reports the stations you decode.

Uploads only happen for services you enable. QSOs wait in a queue until they are
sent, so nothing is lost without a connection: the app retries on its own and as
soon as the network returns, and **Upload now** retries at once. A QSO already in
the online log counts as sent, so none is uploaded twice. **Upload** sends QSOs
already in the local log (today, this month, this year or all).

## SOTA and POTA

Stations calling `CQ SOTA` or `CQ POTA` are marked in the decode list and can be
prioritised by auto CQ. For an activation, export the log as SOTA CSV with your
summit reference.
