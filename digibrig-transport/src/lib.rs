//! Authenticated Digibrig transport. Audio is 48 kHz mono S16LE in 10 ms frames.

use std::{
    net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr},
    time::Duration,
};

use anyhow::{Context, Result, bail};
use digirig_bridge::{self as protocol, Control};
use quinn::{self, rustls::pki_types::CertificateDer};
use serde::{Deserialize, Serialize};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    time,
};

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
        let (send, receive, cat_ptt_watchdog) = authenticate(&connection, token).await?;
        Ok(Self {
            _endpoint: endpoint,
            connection: connection.clone(),
            control_send: ControlSender {
                stream: send,
                cat_ptt_watchdog,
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
    CatPttState { keyed: bool },
}

impl ControlReceiver {
    /// Do not cancel part-way through a frame; use a dedicated reader task.
    pub async fn read_event(&mut self) -> Result<ControlEvent> {
        let len = self.0.read_u32().await? as usize;
        if len == 0 || len > protocol::MAX_CONTROL_FRAME {
            bail!("invalid control frame size");
        }
        let mut payload = vec![0; len];
        self.0.read_exact(&mut payload).await?;
        let message: serde_json::Value = serde_json::from_slice(&payload)?;
        if message.get("type").and_then(|kind| kind.as_str()) == Some("cat_ptt_state") {
            let keyed = message
                .get("keyed")
                .and_then(|value| value.as_bool())
                .context("invalid CAT PTT state")?;
            Ok(ControlEvent::CatPttState { keyed })
        } else {
            Ok(ControlEvent::Message(serde_json::from_value(message)?))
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

    pub async fn start_cat_ptt(&mut self, on: &[u8], off: &[u8]) -> Result<()> {
        if !self.cat_ptt_watchdog {
            bail!("router does not support the CAT PTT watchdog");
        }
        if on.is_empty() || on.len() > 256 || off.is_empty() || off.len() > 256 {
            bail!("invalid CAT PTT command length");
        }
        self.write_extension(&CatPttControl::CatPttStart { on, off })
            .await
    }

    pub async fn refresh_cat_ptt(&mut self) -> Result<()> {
        if !self.cat_ptt_watchdog {
            bail!("router does not support the CAT PTT watchdog");
        }
        self.write_extension(&CatPttControl::CatPttKeepalive).await
    }

    pub async fn stop_cat_ptt(&mut self) -> Result<()> {
        if !self.cat_ptt_watchdog {
            bail!("router does not support the CAT PTT watchdog");
        }
        self.write_extension(&CatPttControl::CatPttStop).await
    }

    async fn write_extension(&mut self, message: &CatPttControl<'_>) -> Result<()> {
        let payload = serde_json::to_vec(message)?;
        if payload.len() > protocol::MAX_CONTROL_FRAME {
            bail!("control message too large");
        }
        self.stream.write_u32(payload.len() as u32).await?;
        self.stream.write_all(&payload).await?;
        self.stream.flush().await?;
        Ok(())
    }
}

// The CAT PTT extension is mirrored here until the shared bridge revision is published.
#[derive(Serialize)]
#[allow(clippy::enum_variant_names)] // Variant names define the existing wire format.
#[serde(tag = "type", rename_all = "snake_case")]
enum CatPttControl<'a> {
    CatPttStart { on: &'a [u8], off: &'a [u8] },
    CatPttKeepalive,
    CatPttStop,
}

#[derive(Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum ReadyMessage {
    Ready {
        version: u8,
        #[serde(default)]
        cat_ptt_watchdog: bool,
    },
}

async fn authenticate(
    connection: &quinn::Connection,
    token: &str,
) -> Result<(quinn::SendStream, quinn::RecvStream, bool)> {
    if token.len() < 32 {
        bail!("authentication token must contain at least 32 bytes");
    }
    let (mut send, mut receive) = connection.open_bi().await?;
    protocol::write_control(
        &mut send,
        &Control::Authenticate {
            token: token.to_owned(),
        },
    )
    .await?;
    let ready = time::timeout(CONNECT_TIMEOUT, async {
        let len = receive.read_u32().await? as usize;
        if len == 0 || len > protocol::MAX_CONTROL_FRAME {
            bail!("invalid control frame size");
        }
        let mut payload = vec![0; len];
        receive.read_exact(&mut payload).await?;
        Ok::<_, anyhow::Error>(serde_json::from_slice::<ReadyMessage>(&payload)?)
    })
    .await
    .context("authentication timed out")??;
    match ready {
        ReadyMessage::Ready {
            version,
            cat_ptt_watchdog,
        } if version == protocol::PROTOCOL_VERSION => Ok((send, receive, cat_ptt_watchdog)),
        _ => bail!("server rejected authentication or protocol version"),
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
