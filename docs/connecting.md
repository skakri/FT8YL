# Connecting a radio

Choose the link under **Settings → Connection type**, and the radio under **Radio**.
Once a connection is set up, the app reconnects by itself on the next start.

Radio control (CAT) uses [Hamlib](https://github.com/Hamlib/Hamlib): the **Radio**
list is Hamlib's model list, so any rig Hamlib supports can be used. Set the
**CI-V** address (Icom and Xiegu) and the **Baud rate** to match the radio's menu.

## Digibrig

A [Digibrig](https://github.com/skakri/digibrig) router sits at the radio and
connects to the phone over Wi-Fi. Receive audio, CAT and transmit all go over one
encrypted session, so the phone needs no cable at all.

1. Select CAT, a Hamlib radio model, then **Digibrig** as the connection type.
2. The app looks for the router on the local network (`_digibrig._udp`). If it is not
   found, enter the router's IP address and port.
3. Import the router's certificate and token with the file picker. The app checks
   both on connection, then stores the pairing encrypted in the Android Keystore.

Transmit uses CAT PTT under the router's watchdog lease. If the phone, the app or the
network fails while transmitting, the router releases PTT within about two seconds.
Receive audio is 48 kHz from the router's sound card; the phone's microphone is not used.

### Digibrig away from home

Pair on a trusted network first. With a VPN that routes to your home LAN, enter
the router's LAN address and UDP port manually, for example `192.168.1.158:7443`.
Local discovery may be unavailable across the VPN. Leave both file pickers empty
to reuse the saved certificate and token. FT8YL saves the last successful address,
so you can switch back by entering the LAN address again.

For direct access over IPv4, FT8YL currently needs a numeric IP address and port.
The gateway must have a reachable public address and a UDP forward to the
Digibrig router's reserved LAN address on port 7443. The router's own firewall
must also allow the remote source. Keep management ports and discovery private.
Restrict sources where possible and keep the VPN available as a fallback.
The bridge handles one session at a time, including authentication, so public
traffic can delay reconnects even when credentials remain private.

Test from a separate network with the VPN off, then verify the LAN and VPN paths
still work. To roll back, disable the gateway forward first and remove only the
additional remote firewall rule.

## USB serial (CAT)

Connect the radio's CAT port or USB with a USB OTG adapter, and grant access when
Android asks. Choose how PTT is keyed with **Control**:

- **CAT**: PTT by command. Use this when the radio supports it.
- **RTS** or **DTR**: PTT on a serial control line, e.g. a Digirig cable.
- **VOX**: the radio keys itself on audio. No PTT from the app.

Audio goes through the phone's audio path. With a USB sound card (such as a Digirig),
Android routes recording and playback to it when it is plugged in.

## Bluetooth

Pair a Bluetooth serial (SPP) adapter on the radio's CAT port in Android's Bluetooth
settings first, then select it in FT8YL. It works like the USB serial connection.

## Network radios

Tap **Network** to show the radio model list. Choose the model, then tap **Network**
again to open login or discovery. FlexRadio uses SmartSDR discovery.
Once it is connected, **FlexRadio meters and power** appears below the connection type. For Icom
and Xiegu login, enter the address and credentials of a compatible server on
the same network as the phone.

Use **Network** for a radio with its own network server: the Icom IC-705,
IC-7610, IC-7850/7851, IC-9700 and IC-R8600, the Xiegu X6100 and X6200
through WFSERVER, and FlexRadio. WFSERVER needs X6100 firmware 1.1.7 or later
and a password, and accepts one client at a time. The X6200 needs a static IP
address.

For any other radio, use **Digibrig**. It carries CAT and audio over Wi-Fi
without a computer at the radio.

## Audio only (VOX)

The phone's microphone listens to the radio's speaker and the phone's audio output
feeds the radio's microphone input, with the radio on VOX. There is no frequency
control. It is useful for a first test or a handheld.

## Radio settings while connected

Tap the frequency to open the **Radio** dialog: VFOs, split and these two settings:

- **TX policy.** *Fixed dial* transmits on the radio's TX dial as set. *Center tone*
  (split only) moves the TX dial for each transmission so the tone sits mid-passband,
  then restores it.
- **Set USB mode** puts the radio in USB, or data USB for FT8.

In FT8/FT4 (MGM) mode the app selects data USB (`PKTUSB` by default) itself on
connect and after band changes. In phone mode it leaves the radio's mode alone.
