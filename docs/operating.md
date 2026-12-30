# Operating

## The screens

- **Decode**: decoded messages and your own transmissions, grouped by slot, with SNR,
  time offset, audio frequency and the sender's country and distance. **All** shows every
  message. **Callable** shows stations you could call now, which are calling CQ or ending a
  contact with RR73 or 73, and everything to or from you and the stations you track.
  Swipe a station left to call it, or right to hide it; press and hold for more.
  The list stays at the newest message until you scroll up; the arrow leads back to it.
  The message list on the Map tab follows the same All or Callable choice.
- **Spectrum**: spectrum and waterfall with decoded messages drawn on the traces.
  Tap or drag to tune; the mode button switches between *MGM FT8*, *MGM FT4* and
  *Phone*.
- **QSO Logs**: your log. See [Logging](logging.md).
- **Settings**: station, radio, automation and upload options.

## Receiving

Decoding runs when the app is listening; each slot's decodes appear when the slot
ends. For good reception:

- Use USB or data USB, never LSB, AM or FM. In MGM mode the app selects data USB for you.
- Keep receive audio out of clipping. Lower the radio's or phone's audio level if
  the waterfall is saturated.
- Keep the clock in sync (Settings → **Sync**). Decodes with large time offsets mean
  your clock is off.

## Making a contact

The easiest first contact is answering a CQ:

1. On **Decode**, swipe left on a station calling CQ.
2. The app runs the standard exchange (grid, report, RR73 or 73) in the following
   slots and logs the QSO when it completes.
3. If the station stops answering, the app gives up after the **No reply** count
   and returns to CQ, or to listening when Hunt is set to **Pounce**.

FT8YL chooses each message when your slot starts, from everything heard so far. If
the last decode is still running it waits for it up to 0.8 seconds.

To call a station you cannot see in the list, tap the keyboard next to **TO** under **TX**, type
its callsign and press Enter. TX turns on. **Free text…**, in the list of messages (**TX1** to
**TX6**), is typed the same way and is sent once you press Enter and TX is on. **✕** leaves
everything as it was, and so does using another control or going back.

The transmit tone (**Audio**) and the RX and TX frequency are typed in place too: tap the keyboard
next to them, then the tick or Enter. Type frequencies in MHz, such as 14.074. The line below shows
the value in use until then, or why yours was not taken.

After a contact, transmitting stops and you start the next one yourself. FT8YL first makes
sure that the other station heard the end: it stays silent and listens, and sends its final
RR73 or 73 again each time the station still asks. TX turns off when the station sends 73,
calls CQ or works somebody else, or after two of its turns without a message to you. A
station that called you in the last 75 seconds is answered when you turn TX on.

You need not wait for TX to turn off. **Go on**, shown under **TX** during the wait, starts
the next contact as Enable TX would; tapping a station or **CQ** works too. It goes out in
your next slot, unless the finished station asks again: then that station gets its last message
first. A station that sends in the other slot is called without that check, because FT8YL
cannot listen to the finished one meanwhile.

To keep answering stations that call you, set **After a contact** to **Go on**, under
**TX** and **Limits**. FT8YL then sends its final RR73 or 73 once and moves on to the next
caller or CQ. If the other station missed it and repeats RRR, RR73 or a report within three
minutes on the same band and mode, FT8YL answers again, for as long as the station keeps
asking. While others wait, repeats take at most every other turn. The contact is
logged once.

A station that sends you RRR or RR73 while you work another also gets its 73. It goes out as
soon as that other contact has nothing new to answer.

FT8YL keeps two short waiting lists, and the station that has waited longest goes
first:

- **Stations calling you.** They are answered in turn after the current contact,
  as long as they are still calling.
- **Stations you picked.** If one starts working somebody else, FT8YL turns to
  another station or CQ. When it sends 73 or RR73, or calls CQ, FT8YL calls it again,
  for up to five minutes after you picked it. It is forgotten when you choose CQ or
  stop transmitting.

A station you did not pick is not called back: if it answers you and then starts
working somebody else, FT8YL leaves it until it calls you again, or until it calls CQ
with **Hunt** on. An RR73 or 73 that comes late still completes the contact, as long as
FT8YL kept hearing the station.

A station you pick yourself is called at least once before a waiting caller is
answered. If it has already answered you in the last three minutes, FT8YL continues
that contact with the next message instead of starting over with your grid.

The **No reply** count includes only calls that were really sent, and does not start
again when the station works somebody else in between. **Hunt** leaves a station
that did not answer alone for five minutes.

Changing the band or mode clears both lists and the current target, and FT8YL goes
back to CQ. Changing the transmit slot does the same, but a contact you started can
still be continued by calling the station again.

To call CQ yourself, tap **TX** beside the tabs and enable transmitting with no target
selected.

**Call 1st**, under **TX** and **Hunt**, decides who chooses among the stations that call you.
It works independently of Hunt.

- **On**: FT8YL answers the one that has waited longest.
- **Off**: you choose. While someone is calling, CQ pauses and nothing is sent. The TX tab shows
  how many are calling, and the transmit controls list them with report, distance, and whether
  you have worked them or they are a new band or DXCC entity. Tap one and FT8YL completes the
  contact. The others stay listed, and your contact is not left for them.

A caller leaves the list 75 seconds after its last message to you. When the last one has gone,
CQ goes on by itself, as long as TX is on. **Continue CQ** goes on at once: those callers can
still be tapped, but only a new one pauses CQ again.

**Hunt**, under **TX**, looks for stations for you: when nobody is waiting, FT8YL picks a
station calling CQ and calls it. When it is **Off**, FT8YL works only stations that call you
or that you pick. **Pounce** sends nothing until a station calls CQ or calls you, and listens
in both slots, much like Wait and Pounce in WSJT-X. The **CQ** button still sends one CQ. **Call CQ** fills the wait
with your own CQ. The TX watchdog also runs while Hunt listens.

Hunt makes one contact each time you start it. When a contact that Hunt started is done,
transmitting always stops, also with **After a contact** set to **Go on**. Enable TX to look
for the next one.

**CQ method** chooses which station to prefer, and **Exclude QSOs** skips stations you
worked within the time you set.

**Contacts that Hunt started may not count for awards and contests.**
[DXCC](https://www.arrl.org/dxcc-rules) and ARRL contests ask that both operators start each
contact themselves. The WW Digi contest wants at least one operator action for each contact;
[its FAQ](https://ww-digi.com/rules/rules_faq.htm) names Enable TX as one when several
stations are worked at once, but does not rule on software that picks a single station. The
safe choice is to pick each station yourself. Check the rules of the award or contest first.

**Contest**, under **TX** and **Hunt**, makes sure that you start every contact:

- FT8YL does not hunt, and answers a caller only when you tap it.
- It still repeats your CQ until someone calls, repeats messages up to the **No reply** count,
  and does the rest of the exchange.
- Transmitting stops when the contact is done, when the station does not answer, and when it
  starts working somebody else. If **No reply** is set to **Ignore**, only the watchdog ends
  calls without an answer.

Hunt, Call 1st and After a contact cannot be changed meanwhile, and are as before when you
turn Contest off. Contest does not send or log contest exchanges yet: FT8YL still exchanges
signal reports.

Safety limits:

- **TX watchdog** checks that you are still there. It stops transmitting, also in the
  middle of a message, when you have done nothing deliberate for the set time: 1, 2, 3,
  5, 10 or 15 minutes, 3 by default. It cannot be turned off. See below.
- **Locking the phone** or turning its screen off leaves at most one minute of transmitting.
  Unlock it within that minute and FT8YL goes on as before; after it the phone counts as
  unattended, and only receiving goes on.
- **Losing or changing the radio connection** stops transmitting. FT8YL does not turn it
  on again by itself after reconnecting or restarting.
- **Stop TX**, under **TX** beside the tabs, ends the current transmission at once.
- Do not leave the radio unattended. If the phone fails while transmitting, only a
  Digibrig router can release PTT on its own.

### TX watchdog

The time starts when you enable TX. It starts again when you call or answer a station,
choose CQ, change the slot, the message or the transmit tone, or tap the countdown.
Scrolling, switching tabs and other touches do not count, and neither do decodes or the
contacts FT8YL works for you. A new timeout applies from the next of these actions; a
shorter one applies at once.

In the transmit controls (tap **TX** on the tab bar), the colour of **Stop TX** drains as
the time runs out. The countdown beside it is a button: tap it to show you are there. It
turns red for the last 30 seconds. The notification shows the same time. The pin keeps
these controls open while you use the rest of the app; closing them unpins them.

When the time is up, **TX** on the tab bar turns red, the controls say **Watchdog
expired** and receiving goes on. Only you can turn TX on again.

The watchdog is a safeguard that helps you supervise your station. It does not make
unattended transmission permitted, and it does not ensure that you meet the rules of
your licence. You remain the operator in control.

## Phone mode

Choose *Phone* with the Spectrum mode button to use the app as a receive monitor for
SSB: the waterfall stays live and decoding stops. The radio's mode is left as it is.
Switching back to *MGM FT8* or *MGM FT4* resumes decoding.

## Grid tracker

The **Map** tab shows the grid tracker: worked and heard grids, QSO paths and CQ
stations on a map centred on your grid. It is an azimuthal equidistant map: a
straight line from the centre is the great-circle path, its direction the beam
heading and its length the distance, with the far side of the world around the
rim. Rings mark distance and spokes mark headings; night and twilight are shaded.

- Pinch to zoom, drag to pan, double-tap to zoom in; the locate button brings your
  grid back to the middle.
- Long-press anywhere for the heading, distance and grid of that point.
- Tap a CQ station, a path or a grid square for its details; a CQ popup can call
  the station.
- The gear button opens Map settings. It picks outlines (land and borders) or plain
  (rings only), and turns day/night shading, MUF and Aurora on or off.
- In QSO Logs, the pin button draws all the contacts of the current search on this map,
  and a contact's long-press menu draws that one. A banner names what is shown, and new
  decodes wait until you close it with ✕.

Enable **Aurora** in Map settings for the [NOAA OVATION forecast](https://www.swpc.noaa.gov/products/aurora-30-minute-forecast)
in both hemispheres. Violet marks weaker activity and pink marks stronger activity.
The legend gives the forecast time in UTC. The layer shows auroral activity
even in daylight. Local visibility also depends on darkness and cloud cover.
This layer leaves the MUF estimate unchanged.

Aurora starts off. While enabled on the open map it checks for updates every
ten minutes. Cached data expires 15 minutes after the forecast time or 90
minutes after the observation, whichever comes first.

The MUF overlay estimates short-path support from your grid at the dial
frequency: how likely the F2 layer is to carry it. Green means the path is
likely open, amber less likely. Clear areas are probably closed. Open does not
mean a strong signal. Distance, power and noise are left out, and absorption
counts only above 30 dB. The colors cannot tell you the probability of decoding
a signal.

Tap **Map info** or the notice text to collapse or expand it. The app remembers
your choice. When MUF or Sporadic E is on, tap **Propotrack ↗** in the expanded
notice to open its homepage in your browser. The link leaves out your station
and dial frequency. Propotrack opens with the chance of being heard, which also
counts power and distance and shows less green. Choose **Path support** there to
compare it with this map.

The map can render offline using bundled CCIR tables. While MUF or Sporadic E
is enabled, FT8YL checks [Propotrack](https://propo.yl3ask.radio/) for a
global snapshot in ten-minute slots. If the newest slot is missing it tries
up to two earlier slots. The legend names the inputs in use and their UTC
times. KC2G effective flux takes priority for up to 72 hours after its
measurement. The fallback is NOAA's monthly prediction, then an assumed 120.
GloTEC adjusts foF2 according to data coverage. GIRO ionosonde regions
then correct nearby foF2 and M(3000)F2 estimates. These corrections fade
as the snapshot ages and end after 24 hours.

**Sporadic E** is an independent switch in Map settings, off by default.
Circles mark reporting regions. Cyan means the estimated MUF for a 2,000 km
hop reaches the dial frequency, violet means it falls short. Long-press a
destination to see a single-hop Es estimate if a region is within 200 km of
the path midpoint and the path fits a 110 km reflection height. Reports
disappear 20 minutes after the snapshot. Es does not affect the F2 colors.

The model compares up to eight equal-length F2 hops and shows the strongest
configuration. It uses the CCIR median ionosphere for the month, hour and
solar flux. The [ITU-R P.533 section 3.6](https://www.itu.int/dms_pubrec/itu-r/rec/p/R-REC-P.533-14-201908-I%21%21PDF-E.pdf)
probability curve uses [P.1239](https://www.itu.int/rec/R-REC-P.1239/en)
deciles for the path midpoint's latitude, local time, season and solar activity.
The midpoint ionosphere limits the length of each hop to at most 4,000 km.
A change in the minimum hop count can produce a visible arc on the map.

Each hop samples daylight and available NOAA D-RAP absorption at both
90 km crossings. Each intermediate ground reflection adds 2 dB of loss.
The map uses the same simplified F2 model even beyond 9,000 km, where
P.533 uses a separate field-strength model. Elevated Kp reduces support most at high magnetic latitudes.
The storm and loss weights are estimates. Missing or stale Kp leaves the
estimate unadjusted. Sporadic E is outside the model.

PSK Reporter spots show what is actually being heard right now on your band and
mode: a cyan dot where a station reported hearing you, a grey dot where a
station in or around your grid square was heard. Dots fade over 15 minutes. Zoom
in to see the reported strength in dB beside them. Turn them off in Map
settings. The app collects spots while the map is closed too, using about 1 to 3 MB
an hour; turn that off in App settings. Spots come live from PSK Reporter by
Philip Gladstone, through the mqtt.pskreporter.info feed by Tom Fanning M0LTE.

The map works offline.

### Unattended listening

After 30 minutes with the screen off, FT8YL asks whether to keep listening.
Choose **Continue 30 min** or **Keep listening overnight** for this session.
You can also turn on **Settings → App → Keep listening overnight** before
locking the phone. Without a response or an overnight setting the radio
session closes five minutes after the prompt. If the battery
falls to 15% or less while unplugged with the screen off, the five-minute
warning applies even during overnight listening. Unlock the phone or connect
power to clear the low-battery warning. Allow notifications to see the prompts.

### Digibrig receive audio

In **Settings → Radio → Digibrig receive audio**, select 12 kHz (default)
or 48 kHz for FT8 and FT4. The preference is sent to the router on connection,
reconnection and live changes. Switching rates clears queued audio and may
interrupt the current decode. The router filters before reducing the sample
rate. The 12 kHz stream sends 120 samples every 10 ms instead of 480.
Phone mode always requests 48 kHz and uses full-rate audio for listening.
Returning to digital mode restores the saved selection. The decoder and
waterfall always receive 12 kHz audio. Transmit audio is unchanged.
