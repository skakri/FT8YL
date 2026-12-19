//! Authenticated Digibrig transport. Audio is 48 kHz mono S16LE in 10 ms frames.

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::atomic::Ordering;

use anyhow::{Context, Result, bail};
use ciborium::cbor;
use digirig_bridge::{self as protocol, Control};
use quinn::{self, rustls::pki_types::CertificateDer};
use tokio::time;

mod handshake;
// Generated snapshots of digirig_bridge modules. Update with scripts/sync-digibrig-wire.sh.
pub mod rice;
pub mod tx_rice;
pub mod wire;

/// One low-priority IQ02 subscription. Dropping this closes both directions.
pub struct Spectrum {
    send: quinn::SendStream,
    recv: quinn::RecvStream,
}

impl Spectrum {
    pub async fn open(connection: &quinn::Connection) -> Result<Self> {
        let (mut send, recv) = connection.open_bi().await?;
        send.set_priority(wire::SPECTRUM_PRIORITY)?;
        // Prime two requests to hide Wi-Fi latency. read_row adds the third.
        let mut start = [wire::ROW_REQUEST; 6];
        start[..wire::IQ02.len()].copy_from_slice(&wire::IQ02);
        send.write_all(&start).await?;
        Ok(Self { send, recv })
    }

    pub async fn read_row(&mut self) -> Result<Vec<u8>> {
        let mut row = vec![0; wire::IQ02_BINS];
        self.send.write_all(&[wire::ROW_REQUEST]).await?;
        self.recv.read_exact(&mut row).await?;
        Ok(row)
    }
}

// Mirror the router's private limits in digibrig-bridge's cat_ptt.rs.
pub const MAX_COMMAND_BYTES: usize = 256;
pub const MAX_TEARDOWN_COMMANDS: usize = 8;
pub const MAX_TEARDOWN_BYTES: usize = 2048;

/// Owns the endpoint as well as the connection: dropping the endpoint closes QUIC.
pub struct Session {
    _endpoint: quinn::Endpoint,
    connection: quinn::Connection,
    pub control_send: ControlSender,
    pub control_receive: ControlReceiver,
    pub audio_send: AudioSender,
    pub audio_receive: AudioReceiver,
}

impl Session {
    /// The caller must obtain the certificate and token through a trusted pairing path.
    pub async fn connect(
        address: SocketAddr,
        certificate: CertificateDer<'static>,
        token: &str,
    ) -> Result<Self> {
        let bind = match address.ip() {
            IpAddr::V4(_) => SocketAddr::new(Ipv4Addr::UNSPECIFIED.into(), 0),
            IpAddr::V6(_) => SocketAddr::new(Ipv6Addr::UNSPECIFIED.into(), 0),
        };
        let endpoint = wire::client_endpoint_with_spectrum(bind, certificate, false)?;
        let connecting = endpoint.connect(address, "digibrig")?;
        let connection = time::timeout(wire::CONNECTION_TIMEOUT, connecting)
            .await
            .context("QUIC connection timed out")??;
        let (send, receive, ready) = handshake::authenticate(&connection, token).await?;
        let epoch = ready
            .reliable_tx
            .then(|| std::sync::Arc::new(std::sync::atomic::AtomicU64::new(0)));
        Ok(Self {
            _endpoint: endpoint,
            connection: connection.clone(),
            control_send: ControlSender {
                stream: send,
                cat_ptt_watchdog: ready.cat_ptt_watchdog,
                teardown_watchdog: ready.teardown_watchdog,
                tx_lead_ms: ready.tx_lead_ms,
                epoch: epoch.clone(),
            },
            control_receive: ControlReceiver(receive),
            audio_send: AudioSender {
                connection: connection.clone(),
                sequence: 0,
                tx_rice: ready.reliable_tx && ready.tx_rice,
                staged_tx: ready.staged_tx
                    && ready.reliable_tx
                    && ready.tx_lead_ms >= wire::TX_PREFIX_FRAMES as u32 * 10,
                pending: None,
                epoch,
                stream: None,
            },
            audio_receive: AudioReceiver(connection.clone()),
        })
    }

    /// Separate the streams so CAT and audio can be serviced concurrently.
    pub fn split(self) -> SessionParts {
        SessionParts {
            endpoint: self._endpoint,
            connection: self.connection,
            control_send: self.control_send,
            control_receive: self.control_receive,
            audio_send: self.audio_send,
            audio_receive: self.audio_receive,
        }
    }

    /// Closing a session is not a substitute for releasing CAT-controlled PTT.
    pub fn close(&self) {
        self.connection.close(0_u32.into(), b"client disconnect");
    }
}

// Both ends advance once per arm and release. An odd value identifies an
// active window. A control write failure invalidates the entire connection.
type Epoch = std::sync::Arc<std::sync::atomic::AtomicU64>;

pub struct ControlSender {
    epoch: Option<Epoch>,
    stream: quinn::SendStream,
    cat_ptt_watchdog: bool,
    teardown_watchdog: bool,
    tx_lead_ms: u32,
}
pub struct ControlReceiver(quinn::RecvStream);
struct PendingAudio {
    confirmed: bool,
    epoch: u64,
    started: time::Instant,
    stream: quinn::SendStream,
}

pub struct AudioSender {
    tx_rice: bool,
    staged_tx: bool,
    pending: Option<PendingAudio>,
    epoch: Option<Epoch>,
    stream: Option<(u64, quinn::SendStream)>,
    connection: quinn::Connection,
    sequence: u32,
}
pub struct AudioReceiver(quinn::Connection);

#[derive(Debug, PartialEq, Eq)]
pub enum ControlEvent {
    Message(Control),
    TeardownState { armed: bool },
}

impl ControlReceiver {
    /// Do not cancel part-way through a frame; use a dedicated reader task.
    pub async fn read_event(&mut self) -> Result<ControlEvent> {
        match protocol::read_control(&mut self.0).await? {
            Control::TeardownState { armed } => Ok(ControlEvent::TeardownState { armed }),
            message => Ok(ControlEvent::Message(message)),
        }
    }

    /// Legacy consumers ignore PTT acknowledgments; new transmitters use `read_event`.
    pub async fn read(&mut self) -> Result<Control> {
        loop {
            if let ControlEvent::Message(message) = self.read_event().await? {
                return Ok(message);
            }
        }
    }
}

impl ControlSender {
    /// The pinned bridge predates the receive_rate command. Use the same
    /// control framing and serialization as the handshake.
    pub async fn receive_rate(&mut self, hz: u32) -> Result<()> {
        anyhow::ensure!(matches!(hz, 12000 | 48000), "invalid receive rate");
        let mut payload = Vec::new();
        let command = if hz == 12000 {
            cbor!({"type"=>"receive_rate","hz"=>hz,"rice"=>true})?
        } else {
            cbor!({"type"=>"receive_rate","hz"=>hz})?
        };
        ciborium::into_writer(&command, &mut payload)?;
        self.stream.write_all(&protocol::CONTROL_MAGIC).await?;
        self.stream.write_all(&[protocol::CONTROL_VERSION]).await?;
        self.stream
            .write_all(&(payload.len() as u32).to_be_bytes())
            .await?;
        self.stream.write_all(&payload).await?;
        Ok(())
    }

    /// Do not cancel a write mid-frame; close the connection on write failure.
    pub async fn send(&mut self, message: &Control) -> Result<()> {
        match message {
            Control::Serial { .. } | Control::SerialSettings { .. } | Control::SetLines { .. } => {}
            _ => bail!("invalid client control message"),
        }
        protocol::write_control(&mut self.stream, message).await?;
        Ok(())
    }

    /// CAT PTT must never be attempted against a router that lacks the watchdog.
    pub fn supports_cat_ptt(&self) -> bool {
        self.cat_ptt_watchdog
    }

    pub fn supports_teardown(&self) -> bool {
        self.teardown_watchdog
    }

    /// How far ahead of air time the router accepts TX audio; 0 means real time.
    pub fn tx_lead_ms(&self) -> u32 {
        self.tx_lead_ms
    }

    pub async fn register_teardown(&mut self, steps: &[Vec<u8>]) -> Result<()> {
        if !self.teardown_watchdog {
            bail!("router does not support teardown watchdog");
        }
        if steps.is_empty()
            || steps.len() > MAX_TEARDOWN_COMMANDS
            || steps
                .iter()
                .any(|step| step.is_empty() || step.len() > MAX_COMMAND_BYTES)
            || steps.iter().map(Vec::len).sum::<usize>() > MAX_TEARDOWN_BYTES
        {
            bail!("invalid teardown instructions");
        }
        protocol::write_control(
            &mut self.stream,
            &Control::TeardownRegister {
                steps: steps.to_vec(),
            },
        )
        .await?;
        Ok(())
    }

    pub async fn arm_teardown(&mut self) -> Result<()> {
        if !self.teardown_watchdog {
            bail!("router does not support teardown watchdog");
        }
        if let Some(epoch) = &self.epoch {
            anyhow::ensure!(epoch.load(Ordering::Acquire) % 2 == 0, "TX already active");
        }
        protocol::write_control(&mut self.stream, &Control::TeardownArm).await?;
        if let Some(epoch) = &self.epoch {
            epoch.fetch_add(1, Ordering::Release);
        }
        Ok(())
    }

    pub async fn refresh_teardown(&mut self) -> Result<()> {
        if !self.teardown_watchdog {
            bail!("router does not support teardown watchdog");
        }
        protocol::write_control(&mut self.stream, &Control::TeardownKeepalive).await?;
        Ok(())
    }

    pub async fn run_teardown(&mut self) -> Result<()> {
        if !self.teardown_watchdog {
            bail!("router does not support teardown watchdog");
        }
        if let Some(epoch) = &self.epoch {
            anyhow::ensure!(epoch.load(Ordering::Acquire) % 2 == 1, "TX inactive");
            epoch.fetch_add(1, Ordering::Release);
        }
        protocol::write_control(&mut self.stream, &Control::TeardownRun).await?;
        Ok(())
    }
}

impl AudioSender {
    /// Queue a fixed inactive PCM prefix while CAT verification is in progress.
    /// No control messages or lease changes are made here.
    pub async fn stage(&mut self, pcm: &[u8]) -> Result<()> {
        anyhow::ensure!(self.staged_tx, "router does not advertise staged TX");
        anyhow::ensure!(
            pcm.len() == wire::TX_PREFIX_FRAMES * protocol::PCM_BYTES,
            "invalid prefix"
        );
        let current = self
            .epoch
            .as_ref()
            .context("missing epoch")?
            .load(Ordering::Acquire);
        anyhow::ensure!(
            current % 2 == 0 && self.pending.is_none(),
            "TX already pending or active"
        );
        self.finish_inactive();
        let started = time::Instant::now();
        let epoch = current.wrapping_add(1);
        let stream = time::timeout(std::time::Duration::from_millis(300), async {
            let mut out = self.connection.open_uni().await?;
            out.set_priority(-1)?;
            let magic = if self.tx_rice {
                tx_rice::STAGED
            } else {
                wire::TX_STAGED
            };
            out.write_all(&magic).await?;
            out.write_all(&epoch.to_be_bytes()).await?;
            if self.tx_rice {
                // Batch the prefix into one write. It stays private until receipt and GO.
                let mut prefix = Vec::with_capacity(wire::TX_PREFIX_FRAMES * 192);
                let mut buf = [0; tx_rice::MAX_PACKET];
                for (i, frame) in pcm
                    .as_chunks::<{ protocol::PCM_BYTES }>()
                    .0
                    .iter()
                    .enumerate()
                {
                    let packet = tx_rice::encode(i as u32, frame, &mut buf);
                    prefix.extend_from_slice(&(packet.len() as u16).to_be_bytes());
                    prefix.extend_from_slice(packet);
                }
                out.write_all(&prefix).await?;
            } else {
                out.write_all(pcm).await?;
            }
            Ok::<_, anyhow::Error>(out)
        })
        .await??;
        self.pending = Some(PendingAudio {
            confirmed: false,
            epoch,
            started,
            stream,
        });
        Ok(())
    }

    /// Only this connection's server-initiated bidirectional streams carry
    /// receipts. Consume stale receipts from cancelled attempts within the
    /// same absolute budget. Wait before acquiring the PTT lease.
    pub async fn confirm_prefix(&mut self) -> Result<()> {
        let pending = self.pending.as_mut().context("no staged TX audio")?;
        let limit = pending.started + std::time::Duration::from_millis(1500);
        anyhow::ensure!(
            time::Instant::now() < limit,
            "staged audio confirmation expired"
        );
        time::timeout_at(limit, async {
            loop {
                let (_, mut ack) = self.connection.accept_bi().await?;
                let mut receipt = [0; 12];
                ack.read_exact(&mut receipt).await?;
                anyhow::ensure!(receipt[..4] == wire::TX_READY, "invalid staged TX receipt");
                if receipt[4..] == pending.stream.id().index().to_be_bytes() {
                    pending.confirmed = true;
                    return Ok(());
                }
            }
        })
        .await
        .context("staged audio not confirmed before keying")?
    }

    pub fn discard_pending(&mut self) {
        if let Some(mut pending) = self.pending.take() {
            let _ = pending.stream.reset(1u32.into());
        }
    }

    /// The caller has verified PTT and waited its configured audio delay.
    pub async fn activate(&mut self) -> Result<()> {
        let current = self
            .epoch
            .as_ref()
            .context("missing epoch")?
            .load(Ordering::Acquire);
        let mut pending = self.pending.take().context("no staged TX audio")?;
        anyhow::ensure!(pending.confirmed, "unconfirmed TX prefix");
        anyhow::ensure!(current == pending.epoch, "staged TX window changed");
        let limit = pending.started + std::time::Duration::from_millis(2500);
        anyhow::ensure!(time::Instant::now() < limit, "staged TX expired");
        time::timeout_at(
            limit.min(time::Instant::now() + std::time::Duration::from_millis(300)),
            pending.stream.write_all(&wire::TX_ACTIVATE),
        )
        .await??;
        self.sequence = wire::TX_PREFIX_FRAMES as u32;
        self.stream = Some((current, pending.stream));
        Ok(())
    }

    /// Release QUIC stream credit promptly. Never wait for an audio write
    /// on the control path. The next send also discards a stale stream.
    pub fn finish_inactive(&mut self) {
        if let Some((id, _)) = &self.stream {
            if self
                .epoch
                .as_ref()
                .is_some_and(|epoch| epoch.load(Ordering::Acquire) != *id)
            {
                self.stream.take();
            }
        }
    }

    pub async fn send(&mut self, pcm: &[u8]) -> Result<()> {
        anyhow::ensure!(self.pending.is_none(), "staged TX requires activation");
        anyhow::ensure!(
            pcm.len() == protocol::PCM_BYTES,
            "expected one 10 ms PCM frame"
        );
        if let Some(epoch) = &self.epoch {
            let current = epoch.load(Ordering::Acquire);
            anyhow::ensure!(current % 2 == 1, "no active TX window");
            // Discard a partial write on timeout. Never resume its framing or
            // switch to datagrams in the middle of a transmission.
            let result = time::timeout(
                std::time::Duration::from_millis(300),
                self.write_stream(current, pcm),
            )
            .await;
            if !matches!(result, Ok(Ok(()))) {
                if let Some((_, mut out)) = self.stream.take() {
                    let _ = out.reset(1u32.into());
                }
            }
            return result?;
        }
        let packet =
            protocol::encode_audio(self.sequence, pcm).context("expected one 10 ms PCM frame")?;
        self.connection.send_datagram(packet.into())?;
        self.sequence = self.sequence.wrapping_add(1);
        Ok(())
    }

    async fn write_stream(&mut self, current: u64, pcm: &[u8]) -> Result<()> {
        if self.stream.as_ref().map(|(id, _)| *id) != Some(current) {
            self.stream.take();
            let mut out = self.connection.open_uni().await?;
            out.set_priority(-1)?; // Control stays ahead of audio.
            let mut header = [0; 12];
            let magic = if self.tx_rice {
                tx_rice::STREAM
            } else {
                wire::TX_STREAM
            };
            header[..4].copy_from_slice(&magic);
            header[4..].copy_from_slice(&current.to_be_bytes());
            out.write_all(&header).await?;
            self.stream = Some((current, out));
            self.sequence = 0;
        }
        let mut buf = [0; tx_rice::MAX_PACKET];
        let legacy;
        let packet = if self.tx_rice {
            tx_rice::encode(self.sequence, pcm.try_into()?, &mut buf)
        } else {
            legacy = protocol::encode_audio(self.sequence, pcm).context("invalid PCM")?;
            &legacy[..]
        };
        let (_, out) = self.stream.as_mut().context("missing TX stream")?;
        out.write_all(&(packet.len() as u16).to_be_bytes()).await?;
        out.write_all(packet).await?;
        self.sequence += 1;
        Ok(())
    }
}

fn decode_capture(packet: &[u8]) -> Option<(u32, [u8; protocol::PCM_BYTES], usize)> {
    if packet.starts_with(&rice::MAGIC) {
        let (sequence, pcm) = rice::decode(packet)?;
        let mut data = [0; protocol::PCM_BYTES];
        data[..pcm.len()].copy_from_slice(&pcm);
        Some((sequence, data, wire::RX12_SAMPLES))
    } else if packet.len() == wire::RX12_BYTES && packet.starts_with(&wire::RX12) {
        let sequence = u32::from_be_bytes(packet[4..8].try_into().ok()?);
        let mut data = [0; protocol::PCM_BYTES];
        data[..wire::RX12_SAMPLES * 2].copy_from_slice(&packet[8..]);
        Some((sequence, data, wire::RX12_SAMPLES))
    } else {
        protocol::decode_audio(packet).map(|(seq, pcm)| (seq, pcm, protocol::FRAME_SAMPLES))
    }
}

#[test]
fn compact_and_full_rate_datagrams_are_self_describing() {
    let mut packet = vec![0; wire::RX12_BYTES];
    packet[..4].copy_from_slice(b"RX12");
    packet[4..8].copy_from_slice(&123u32.to_be_bytes());
    packet[247] = 81;
    let (seq, data, count) = decode_capture(&packet).unwrap();
    assert_eq!((seq, count, data[239]), (123, 120, 81));
    assert!(decode_capture(&packet[..247]).is_none());
    let full = protocol::encode_audio(124, &[7; protocol::PCM_BYTES]).unwrap();
    assert_eq!(decode_capture(&full).unwrap().2, 480);
}

impl AudioReceiver {
    pub async fn receive_capture(&self) -> Result<Option<(u32, [u8; protocol::PCM_BYTES], usize)>> {
        let packet = self.0.read_datagram().await?;
        Ok(decode_capture(&packet))
    }

    pub async fn receive(&self) -> Result<Option<(u32, [u8; protocol::PCM_BYTES])>> {
        let packet = self.0.read_datagram().await?;
        Ok(protocol::decode_audio(&packet))
    }
}

/// Keep `endpoint` alive for as long as any stream is in use.
pub struct SessionParts {
    pub endpoint: quinn::Endpoint,
    pub connection: quinn::Connection,
    pub control_send: ControlSender,
    pub control_receive: ControlReceiver,
    pub audio_send: AudioSender,
    pub audio_receive: AudioReceiver,
}
