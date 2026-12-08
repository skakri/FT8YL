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
- **Cloudlog**: uploads each QSO to your Cloudlog instance (URL and API key).
- **PSKReporter**: reports the stations you decode.

Uploads only happen for services you enable.

## SOTA and POTA

Stations calling `CQ SOTA` or `CQ POTA` are marked in the decode list and can be
prioritised by auto CQ. For an activation, export the log as SOTA CSV with your
summit reference.
