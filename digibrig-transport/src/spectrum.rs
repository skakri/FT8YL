use crate::{iq, wire};
use anyhow::Result;
use quinn::{Connection, RecvStream, SendStream};

pub struct Spectrum {
    adaptive: bool,
    active: Option<Stream>,
    // Only allocated on IQ02 connections. Hold across a short TX pause.
    legacy: iq::History,
}

struct Stream {
    send: SendStream,
    recv: RecvStream,
    view: Option<iq::View>,
}

impl Spectrum {
    pub fn new(adaptive: bool) -> Self {
        Self {
            adaptive,
            active: None,
            legacy: iq::History::default(),
        }
    }

    pub fn close(&mut self) {
        self.active = None;
    }

    /// Take the stream out during reads. A timeout or partial frame must drop it.
    pub async fn read(
        &mut self,
        connection: &Connection,
        view: iq::View,
        restore: bool,
    ) -> Result<Vec<u8>> {
        let mut stream = match self.active.take() {
            Some(stream) => stream,
            None => {
                let (mut send, recv) = connection.open_bi().await?;
                send.set_priority(wire::SPECTRUM_PRIORITY)?;
                send.write_all(if self.adaptive {
                    &iq::MAGIC
                } else {
                    &wire::IQ02
                })
                .await?;
                Stream {
                    send,
                    recv,
                    view: None,
                }
            }
        };
        let row = if self.adaptive {
            stream.read_view(view, restore).await?
        } else {
            let mut row = vec![0; wire::IQ02_BINS];
            let requests = if stream.view.is_none() { 3 } else { 1 };
            stream
                .send
                .write_all(&[wire::ROW_REQUEST; 3][..requests])
                .await?;
            stream.recv.read_exact(&mut row).await?;
            self.legacy
                .push(view, restore && stream.view.is_none(), row)
        };
        stream.view = Some(view);
        self.active = Some(stream);
        Ok(view.expand(row))
    }
}

impl Stream {
    async fn read_view(&mut self, view: iq::View, restore: bool) -> Result<Vec<u8>> {
        // Keep two requests in flight to cover Wi-Fi latency. On a change,
        // consume both replies using the previous geometry before switching.
        if self.view != Some(view) {
            self.send
                .write_all(&view.request(restore && self.view.is_none()))
                .await?;
            self.send.write_all(&view.request(false)).await?;
            if let Some(old) = self.view {
                self.receive(old).await?;
                self.receive(old).await?;
            }
        }
        self.send.write_all(&view.request(false)).await?;
        self.receive(view).await
    }

    async fn receive(&mut self, view: iq::View) -> Result<Vec<u8>> {
        let mut header = [0; 4];
        self.recv.read_exact(&mut header).await?;
        let mut result = vec![0; 4 + view.payload_len(header)?];
        result[..4].copy_from_slice(&header);
        self.recv.read_exact(&mut result[4..]).await?;
        Ok(result)
    }
}
