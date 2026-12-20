//! IQ03 peak projection and history. IQ02 clients can run the same code locally.
use crate::wire::IQ02_BINS;
use anyhow::{Result, ensure};
use std::collections::VecDeque;

pub const MAGIC: [u8; 4] = *b"IQ03";
pub const REQUEST: usize = 19;
pub const ROWS: usize = 384;
const BATCH: usize = 8;

/// Negotiated IQ03 cache-only request. No spectrum payload, just an ACK.
pub const CACHE: u8 = 2;

pub fn cache_request(dial: u64) -> [u8; REQUEST] {
    let mut data = [0; REQUEST];
    data[..8].copy_from_slice(&dial.to_be_bytes());
    data[18] = CACHE;
    data
}

pub fn cache_dial(data: &[u8; REQUEST]) -> Result<u64> {
    let dial = u64::from_be_bytes(data[..8].try_into()?);
    ensure!(dial > 0 && *data == cache_request(dial), "invalid IQ cache request");
    Ok(dial)
}

#[derive(Clone, Copy, PartialEq, Debug)]
pub struct View {
    dial: u64,
    width: u16,
    span: u32,
    center: f32,
}

impl View {
    pub fn new(dial: u64, width: u16, span: u32, center: f32) -> Result<Self> {
        ensure!((1..=2048).contains(&width), "invalid IQ width");
        ensure!((2500..=80000).contains(&span), "invalid IQ span");
        ensure!(
            center.abs() <= (80000 - span) as f32 * 0.5,
            "invalid IQ center"
        );
        Ok(Self {
            dial,
            width,
            span,
            center,
        })
    }

    pub fn request(self, restore: bool) -> [u8; REQUEST] {
        let mut data = [0; REQUEST];
        data[..8].copy_from_slice(&self.dial.to_be_bytes());
        data[8..10].copy_from_slice(&self.width.to_be_bytes());
        data[10..14].copy_from_slice(&self.span.to_be_bytes());
        data[14..18].copy_from_slice(&self.center.to_be_bytes());
        data[18] = restore.into();
        data
    }

    pub fn parse(data: [u8; REQUEST]) -> Result<(Self, bool)> {
        let dial = u64::from_be_bytes(data[..8].try_into()?);
        let width = u16::from_be_bytes(data[8..10].try_into()?);
        let span = u32::from_be_bytes(data[10..14].try_into()?);
        let center = f32::from_be_bytes(data[14..18].try_into()?);
        ensure!(data[18] <= 1, "invalid IQ flags");
        Ok((Self::new(dial, width, span, center)?, data[18] != 0))
    }

    // Preserve the Android renderer's floating point evaluation order.
    fn edge(self, x: u16) -> usize {
        let first = IQ02_BINS as f32 * (0.5 + (self.center - self.span as f32 * 0.5) / 96000.);
        let step = self.span as f32 * IQ02_BINS as f32 / (96000. * f32::from(self.width));
        (first + f32::from(x) * step) as usize
    }

    fn cropped(self) -> bool {
        self.span * IQ02_BINS as u32 <= 96000 * u32::from(self.width)
    }

    fn size(self) -> usize {
        if self.cropped() {
            self.edge(self.width - 1) - self.edge(0) + 1
        } else {
            self.width as usize
        }
    }

    fn project(self, row: &[u8], out: &mut Vec<u8>) {
        if self.cropped() {
            out.extend_from_slice(&row[self.edge(0)..=self.edge(self.width - 1)]);
        } else {
            for x in 0..self.width {
                let start = self.edge(x);
                let end = self.edge(x + 1).max(start + 1);
                out.push(*row[start..end].iter().max().unwrap());
            }
        }
    }

    pub fn payload_len(self, header: [u8; 4]) -> Result<usize> {
        let age = u16::from_be_bytes([header[0], header[1]]) as usize;
        let count = u16::from_be_bytes([header[2], header[3]]) as usize;
        ensure!(
            count <= BATCH && (age == 0) == (count == 0) && age + count <= ROWS,
            "invalid IQ history"
        );
        Ok((count + 1) * self.size())
    }

    /// The UI always consumes one unsigned byte per screen column.
    pub fn expand(self, data: Vec<u8>) -> Vec<u8> {
        if !self.cropped() {
            return data;
        }
        let mut out = Vec::with_capacity(4 + (data.len() - 4) / self.size() * self.width as usize);
        out.extend_from_slice(&data[..4]);
        for row in data[4..].chunks_exact(self.size()) {
            for x in 0..self.width {
                out.push(row[self.edge(x) - self.edge(0)]);
            }
        }
        out
    }
}

#[derive(Default)]
pub struct History {
    rows: VecDeque<Vec<u8>>,
    dial: u64,
    view: Option<View>,
    next: usize,
}

impl History {
    pub fn record(&mut self, dial: u64, row: Vec<u8>) {
        assert_eq!(row.len(), IQ02_BINS);
        if self.dial != dial {
            self.rows.clear();
            self.dial = dial;
        }
        if self.rows.len() == ROWS {
            self.rows.pop_back();
        }
        self.rows.push_front(row);
    }

    /// Age zero is live. Send history newest first and advance its age by
    /// one extra slot on each request to account for the next live row.
    pub fn push(&mut self, view: View, restore: bool, row: Vec<u8>) -> Vec<u8> {
        if restore || self.view != Some(view) {
            self.next = 1;
        }
        self.view = Some(view);
        self.record(view.dial, row);
        let age = self.next;
        let count = self.rows.len().saturating_sub(age).min(BATCH);
        self.next = if age + count < self.rows.len() {
            age + count + 1
        } else {
            ROWS
        };
        let mut data = Vec::with_capacity(4 + (1 + count) * view.size());
        data.extend_from_slice(&(if count == 0 { 0 } else { age as u16 }).to_be_bytes());
        data.extend_from_slice(&(count as u16).to_be_bytes());
        view.project(&self.rows[0], &mut data);
        for past in self.rows.iter().skip(age).take(count) {
            view.project(past, &mut data);
        }
        data
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn peaks_match_full_resolution() {
        let row: Vec<_> = (0..IQ02_BINS).map(|i| (i * 37) as u8).collect();
        for (span, center) in [
            (80000, 0.),
            (20000, 13000.25),
            (5000, -25500.),
            (2500, 38750.),
        ] {
            for width in [1, 1080, 1440, 2048] {
                let view = View::new(1, width, span, center).unwrap();
                assert_eq!(View::parse(view.request(true)).unwrap(), (view, true));
                let data = History::default().push(view, false, row.clone());
                assert_eq!(data.len(), 4 + view.size());
                let pixels = view.expand(data);
                for x in 0..width {
                    let start = view.edge(x);
                    let end = view.edge(x + 1).max(start + 1);
                    assert_eq!(
                        pixels[4 + x as usize],
                        *row[start..end].iter().max().unwrap()
                    );
                }
            }
        }
    }
    #[test]
    fn ring_wrap_backfill_and_retune() {
        let mut history = History::default();
        let mut v = View::new(1, 1, 80000, 0.).unwrap();
        for i in 0..400 {
            assert_eq!(history.push(v, false, vec![i as u8; IQ02_BINS]).len(), 5);
        }
        v.span = 20000;
        let mut visible = VecDeque::new();
        for i in 400..450 {
            let data = history.push(v, false, vec![i as u8; IQ02_BINS]);
            let age = u16::from_be_bytes([data[0], data[1]]) as usize;
            visible.push_front(data[4]);
            if age != 0 {
                assert_eq!(age, visible.len());
            }
            visible.extend(&data[5..]);
            visible.truncate(ROWS);
        }
        assert_eq!(visible.len(), ROWS);
        for (age, value) in visible.iter().enumerate() {
            assert_eq!(*value, (449 - age) as u8);
        }
        assert_eq!(history.push(v, true, vec![0; IQ02_BINS]).len(), 13);
        v.dial = 2;
        assert_eq!(history.push(v, false, vec![1; IQ02_BINS]), [0, 0, 0, 0, 1]);
    }
    #[test]
    fn cache_tracks_elapsed_rows_and_rejects_old_dials() {
        let v = View::new(1, 1, 80000, 0.).unwrap();
        let mut history = History::default();
        for i in 0..500 {
            history.record(1, vec![i as u8; IQ02_BINS]);
        }
        assert_eq!(history.rows.len(), ROWS);
        let batch = history.push(v, true, vec![0; IQ02_BINS]);
        assert_eq!(&batch[..5], &[0, 1, 0, 8, 0]);
        for i in 0..8 {
            assert_eq!(batch[5 + i], (499 - i) as u8);
        }
        history.record(2, vec![99; IQ02_BINS]);
        assert_eq!(history.push(v, true, vec![42; IQ02_BINS]), [0, 0, 0, 0, 42]);
        assert!(cache_dial(&cache_request(0)).is_err());
    }

    #[test]
    fn reject_invalid_views_and_replies() {
        assert!(View::new(0, 0, 80000, 0.).is_err());
        assert!(View::new(0, 2049, 80000, 0.).is_err());
        assert!(View::new(0, 1, 80000, f32::NAN).is_err());
        assert!(View::new(0, 1, 80000, 1.).is_err());
        let v = View::new(1, 1, 80000, 0.).unwrap();
        for h in [[0, 0, 0, 1], [0, 1, 0, 9], [1, 128, 0, 1]] {
            assert!(v.payload_len(h).is_err());
        }
    }
}
