//! Authenticated Digibrig transport. Audio is 48 kHz mono S16LE in 10 ms frames.

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};

use anyhow::{Context, Result, bail};
use digirig_bridge::{self as protocol, Control};
use quinn::{self, rustls::pki_types::CertificateDer};
use tokio::time;

// Generated snapshot of digirig_bridge::wire. Update with scripts/sync-digibrig-wire.sh.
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
        // Ask to send TX audio ahead of air time; older routers ignore it and answer 0.
        let handshake =
            protocol::transport::authenticate_client_with_options(&connection, token, true).await?;
        let cat_ptt_watchdog = handshake.cat_ptt_watchdog;
        let teardown_watchdog = handshake.teardown_watchdog;
        let tx_lead_ms = handshake.tx_lead_ms;
        let send = handshake.send;
        let receive = handshake.receive;
        Ok(Self {
            _endpoint: endpoint,
            connection: connection.clone(),
            control_send: ControlSender {
                stream: send,
                cat_ptt_watchdog,
                teardown_watchdog,
                tx_lead_ms,
            },
            control_receive: ControlReceiver(receive),
            audio_send: AudioSender {
                connection: connection.clone(),
                sequence: 0,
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

pub struct ControlSender {
    stream: quinn::SendStream,
    cat_ptt_watchdog: bool,
    teardown_watchdog: bool,
    tx_lead_ms: u32,
}
pub struct ControlReceiver(quinn::RecvStream);
pub struct AudioSender {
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
        protocol::write_control(&mut self.stream, &Control::TeardownArm).await?;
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
        protocol::write_control(&mut self.stream, &Control::TeardownRun).await?;
        Ok(())
    }
}

impl AudioSender {
    pub fn send(&mut self, pcm: &[u8]) -> Result<()> {
        let packet =
            protocol::encode_audio(self.sequence, pcm).context("expected one 10 ms PCM frame")?;
        self.connection.send_datagram(packet.into())?;
        self.sequence = self.sequence.wrapping_add(1);
        Ok(())
    }
}

impl AudioReceiver {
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
