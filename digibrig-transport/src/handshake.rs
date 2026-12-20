//! Optional CBOR fields for TX01 until the pinned bridge exports reliable TX.
//! Only the initial exchange differs. All later messages use the pinned codec.
use crate::{protocol, wire};
use anyhow::{Result, ensure};
use serde::{Deserialize, Serialize};
use tokio::io::{AsyncReadExt, AsyncWriteExt};

#[derive(Serialize)]
#[serde(tag = "type", rename = "authenticate")]
struct Request<'a> {
    token: &'a str,
    tx_lead: bool,
    reliable_tx: bool,
}

#[derive(Deserialize)]
pub struct Ready {
    #[serde(rename = "type")]
    kind: String,
    version: u8,
    #[serde(default)]
    pub cat_ptt_watchdog: bool,
    #[serde(default)]
    pub teardown_watchdog: bool,
    #[serde(default)]
    pub tx_lead_ms: u32,
    #[serde(default)]
    pub reliable_tx: bool,
    #[serde(default)]
    pub staged_tx: bool,
    #[serde(default)]
    pub tx_rice: bool,
    #[serde(default)]
    pub iq03: bool,
    #[serde(default)]
    pub iq_cache: bool,
}

pub async fn authenticate(
    connection: &quinn::Connection,
    token: &str,
) -> Result<(quinn::SendStream, quinn::RecvStream, Ready)> {
    ensure!(token.len() >= 32, "authentication token too short");
    let (mut send, mut receive) = connection.open_bi().await?;
    let mut payload = Vec::new();
    ciborium::into_writer(
        &Request {
            token,
            tx_lead: true,
            reliable_tx: true,
        },
        &mut payload,
    )?;
    ensure!(
        payload.len() <= protocol::MAX_CONTROL_FRAME,
        "oversized authentication request"
    );
    send.write_all(&protocol::CONTROL_MAGIC).await?;
    send.write_u8(protocol::CONTROL_VERSION).await?;
    send.write_u32(payload.len() as u32).await?;
    send.write_all(&payload).await?;
    let ready = tokio::time::timeout(wire::CONNECTION_TIMEOUT, async {
        let mut magic = [0; 4];
        receive.read_exact(&mut magic).await?;
        ensure!(
            magic == protocol::CONTROL_MAGIC
                && receive.read_u8().await? == protocol::CONTROL_VERSION,
            "invalid handshake header"
        );
        let size = receive.read_u32().await? as usize;
        ensure!(
            (1..=protocol::MAX_CONTROL_FRAME).contains(&size),
            "invalid handshake size"
        );
        let mut data = vec![0; size];
        receive.read_exact(&mut data).await?;
        let mut reader = &data[..];
        let ready: Ready = ciborium::from_reader(&mut reader)?;
        ensure!(
            reader.is_empty()
                && ready.kind == "ready"
                && ready.version == protocol::PROTOCOL_VERSION,
            "invalid handshake"
        );
        ensure!(
            !ready.reliable_tx || (ready.teardown_watchdog && ready.tx_lead_ms > 0),
            "invalid reliable TX capabilities"
        );
        Ok::<_, anyhow::Error>(ready)
    })
    .await??;
    Ok((send, receive, ready))
}
