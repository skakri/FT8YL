use crate::{iq, wire};
use anyhow::Result;
use quinn::{Connection, RecvStream, SendStream};

pub struct Spectrum {
    adaptive: bool,
    cache_supported: bool,
    active: Option<Stream>,
    // Only allocated on IQ02 connections.
    legacy: iq::History,
}

struct Stream {
    send: SendStream,
    recv: RecvStream,
    view: Option<iq::View>,
}

impl Spectrum {
    pub fn new(adaptive: bool, cache_supported: bool) -> Self {
        Self {
            adaptive,
            cache_supported: adaptive && cache_supported,
            active: None,
            legacy: iq::History::default(),
        }
    }

    pub fn close(&mut self) {
        self.active = None;
        self.legacy = iq::History::default();
    }

    // A timeout or partial frame must drop the stream, including during an AF transition.
    async fn take_stream(&mut self, connection: &Connection) -> Result<Stream> {
        Ok(match self.active.take() {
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
        })
    }

    /// Keep a rolling history on the bridge without downloading spectrum rows.
    pub async fn cache(&mut self, connection: &Connection, dial: u64) -> Result<bool> {
        if !self.cache_supported {
            self.close();
            return Ok(false);
        }
        let mut stream = self.take_stream(connection).await?;
        stream.send.write_all(&iq::cache_request(dial)).await?;
        if let Some(old) = stream.view.take() {
            // Both pipeline slots precede the cache ACK on the ordered stream.
            stream.receive(old).await?;
            stream.receive(old).await?;
        }
        let mut ack = [0];
        stream.recv.read_exact(&mut ack).await?;
        anyhow::ensure!(ack == [iq::CACHE], "invalid spectrum cache ACK");
        self.active = Some(stream);
        Ok(true)
    }

    pub async fn read(
        &mut self,
        connection: &Connection,
        view: iq::View,
        restore: bool,
    ) -> Result<Vec<u8>> {
        let mut stream = self.take_stream(connection).await?;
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
