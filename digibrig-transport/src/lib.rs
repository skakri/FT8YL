//! Digibrig transport foundation. Audio is 48 kHz mono S16LE in 10 ms frames.
//! This crate is not yet connected to FT8YL's Android UI or audio pipeline.

use std::{
    net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr},
    time::Duration,
};

use anyhow::{Context, Result, bail};
use digirig_bridge::{self as protocol, Control};
use quinn::{self, rustls::pki_types::CertificateDer};
use tokio::time;

const CONNECT_TIMEOUT: Duration = Duration::from_secs(5);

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
        let endpoint = protocol::transport::client_endpoint(bind, certificate)?;
        let connecting = endpoint.connect(address, "digibrig")?;
        let connection = time::timeout(CONNECT_TIMEOUT, connecting)
            .await
            .context("QUIC connection timed out")??;
        let (send, receive) = protocol::transport::authenticate_client(&connection, token).await?;
        Ok(Self {
            _endpoint: endpoint,
            connection: connection.clone(),
            control_send: ControlSender(send),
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

pub struct ControlSender(quinn::SendStream);
pub struct ControlReceiver(quinn::RecvStream);
pub struct AudioSender {
    connection: quinn::Connection,
    sequence: u32,
}
pub struct AudioReceiver(quinn::Connection);

impl ControlReceiver {
    /// Do not cancel part-way through a frame; use a dedicated reader task.
    pub async fn read(&mut self) -> Result<Control> {
        Ok(protocol::read_control(&mut self.0).await?)
    }
}

impl ControlSender {
    /// Do not cancel a write mid-frame; close the connection on write failure.
    pub async fn send(&mut self, message: &Control) -> Result<()> {
        match message {
            Control::Serial { .. } | Control::SerialSettings { .. } | Control::SetLines { .. } => {}
            _ => bail!("invalid client control message"),
        }
        protocol::write_control(&mut self.0, message).await?;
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
