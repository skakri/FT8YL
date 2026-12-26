# Logging

Completed QSOs are logged automatically. The **QSO Logs** tab lists them by day,
with the reports, band and distance. **QSOs** and **Callsigns** above the list switch
between every contact and the stations you worked, and show how many match.

- The magnifier searches callsigns. **✕** closes the search and clears it.
- The filter shows all, confirmed or unconfirmed contacts. It is coloured while active.
- The pin draws the listed contacts on the map.
- **⋮** has statistics, sharing and export.
- Swipe a contact left to confirm it by hand or undo that, right to delete it.

## When a contact is logged

FT8YL needs both a signal report received from a station and a report sent to
it during this contact. Opening a message preview or selecting
73 by hand cannot supply a missing report.

| What happens after the reports | What FT8YL does |
| --- | --- |
| The station sends you RRR, RR73 or 73 | Logs once. A failed courtesy 73 leaves the log intact. |
| You receive an R-report and successfully send RR73 | Logs once without waiting for another 73. A repeated R-report can prompt another RR73. |
| You send plain RRR | Waits for the station's acknowledgment, normally 73. |
| A slot is missed, a send is cancelled, or playback fails | Leaves the send unconfirmed. Check the exchange before adding a contact manually. |
| You move to another station, call CQ or stop transmitting first | Still logs once when the station's RRR, RR73 or 73 arrives. With transmit on, RRR and RR73 also get their 73. |
| Three minutes pass without a message between you | The next message starts a new contact with new reports, except an RRR, RR73 or 73, which still completes this one. |
| You change band or mode | Forgets the contact. |

For USB and Bluetooth, success requires a full audio write and the playback
end marker. Digibrig must finish the send without error. Network audio
requires successful local socket writes for the whole waveform. None of these
can prove the other station heard you. Unconfirmed network transmissions
appear in the diagnostic log.

These are FT8YL's automatic logging choices. For the operating conventions,
see the [WSJT-X User Guide, Making QSOs](https://wsjt.sourceforge.io/wsjtx-doc/wsjtx-main-2.7.0.html)
and the [FT8 Operating Guide, section 9.16](https://k0pir.us/wp-content/uploads/2018/04/FT8_Hinson_tips_for_HF_DXers.pdf#page=23).

## Export and import

Export and import go through the app's built-in web page. Tap **⋮**, then **Export** in
the QSO Logs tab; the app shows a local address (port 7050). Open it in a browser on a
device on the same Wi-Fi.

- **Export** to ADIF, or to SOTA CSV for a summit reference you enter.
- **Import** ADIF from other software (WSJT-X, JTDX, LoTW and others) to merge your
  history, so already-worked stations are recognised.

You can also share the log as an ADIF file through Android's share menu:
tap **⋮**, then **Share logs**.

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
