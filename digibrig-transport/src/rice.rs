//! Lossless 12 kHz receive audio. Every datagram resets its predictor so a
//! lost packet cannot affect the next frame.
use crate::wire::{RX12_BYTES, RX12_SAMPLES};

pub const MAGIC: [u8; 4] = *b"RX1R";
const DELTA: u8 = 0x10;
const HEADER: usize = 9;

/// Keep the RX12 sequence number. Fall back to the original packet unless
/// the compressed frame (including its control byte) is strictly smaller.
pub fn compress<'a>(raw: &'a [u8; RX12_BYTES], out: &'a mut [u8; RX12_BYTES]) -> &'a [u8] {
    let mut values = [[0u32; RX12_SAMPLES]; 2];
    let mut prev = 0;
    for (i, pair) in raw[8..].chunks_exact(2).enumerate() {
        let sample = i32::from(i16::from_le_bytes([pair[0], pair[1]]));
        for (row, x) in values.iter_mut().zip([sample, sample - prev]) {
            row[i] = ((x << 1) ^ (x >> 31)) as u32;
        }
        prev = sample;
    }

    let mut best = u32::MAX;
    let mut mode = 0;
    let mut k = 0u8;
    for (index, row) in values.iter().enumerate() {
        let mut last = u32::MAX;
        for width in 0..=14 {
            let bits = RX12_SAMPLES as u32 * (1 + u32::from(width))
                + row.iter().map(|v| v >> width).sum::<u32>();
            // Each extra remainder bit costs one bit per sample and saves
            // progressively fewer unary bits. Stop at the first minimum.
            if bits >= last {
                break;
            }
            last = bits;
            if bits < best {
                best = bits;
                mode = index;
                k = width;
            }
        }
    }
    let len = HEADER + (best as usize).div_ceil(8);
    if len >= RX12_BYTES {
        return raw;
    }
    out[..4].copy_from_slice(&MAGIC);
    out[4..8].copy_from_slice(&raw[4..8]);
    out[8] = (mode as u8 * DELTA) | k;
    out[HEADER..len].fill(0);
    let mut bit = HEADER * 8;
    for &value in &values[mode] {
        bit += (value >> k) as usize;
        // A one terminates the unary quotient, followed by k bits, LSB first.
        let code = 1 | (value << 1);
        for shift in 0..=k {
            out[bit / 8] |= (((code >> shift) & 1) as u8) << (bit % 8);
            bit += 1;
        }
    }
    &out[..len]
}

pub fn decode(packet: &[u8]) -> Option<(u32, [u8; RX12_SAMPLES * 2])> {
    if !packet.starts_with(&MAGIC) || packet.len() >= RX12_BYTES {
        return None;
    }
    let control = *packet.get(8)?;
    let k = control & 15;
    if control >= 32 || k == 15 {
        return None;
    }
    let sequence = u32::from_be_bytes(packet[4..8].try_into().ok()?);
    let mut bits = packet[HEADER..]
        .iter()
        .flat_map(|byte| (0..8).map(move |n| (byte >> n) & 1));
    let mut pcm = [0; RX12_SAMPLES * 2];
    let mut prev = 0;
    for pair in pcm.chunks_exact_mut(2) {
        let mut quotient = 0i32;
        while bits.next()? == 0 {
            quotient += 1;
        }
        let mut value = quotient << k;
        for shift in 0..k {
            value |= i32::from(bits.next()?) << shift;
        }
        let sample = prev + ((value >> 1) ^ -(value & 1));
        pair.copy_from_slice(&i16::try_from(sample).ok()?.to_le_bytes());
        if control & DELTA != 0 {
            prev = sample;
        }
    }
    // Only the unused high bits of the final byte may remain.
    for (i, bit) in bits.enumerate() {
        if i >= 7 || bit != 0 {
            return None;
        }
    }
    Some((sequence, pcm))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::wire::RX12;

    fn frame(mut sample: impl FnMut(usize) -> i16) -> [u8; RX12_BYTES] {
        let mut raw = [0; RX12_BYTES];
        raw[..4].copy_from_slice(&RX12);
        raw[4..8].copy_from_slice(&u32::MAX.to_be_bytes());
        for (i, pair) in raw[8..].chunks_exact_mut(2).enumerate() {
            pair.copy_from_slice(&sample(i).to_le_bytes());
        }
        raw
    }

    #[test]
    fn exact_samples_or_unmodified_pcm() {
        let mut buf = [255; RX12_BYTES];
        for raw in [
            frame(|i| i as i16 - 60),
            frame(|i| [i16::MIN, i16::MAX, 0].get(i).copied().unwrap_or(0)),
        ] {
            let packet = compress(&raw, &mut buf);
            let (seq, pcm) = decode(packet).unwrap();
            assert_eq!(seq, u32::MAX);
            assert_eq!(pcm, raw[8..]);
            assert!(packet.len() < raw.len());
        }
        let raw = frame(|i| if i % 2 == 0 { i16::MIN } else { i16::MAX });
        assert_eq!(compress(&raw, &mut buf), raw);
    }

    #[test]
    fn silence_and_invalid_packets() {
        let raw = frame(|_| 0);
        let mut buf = [0; RX12_BYTES];
        let packet = compress(&raw, &mut buf);
        assert_eq!(&packet[8..], &[&[0][..], &[255; 15]].concat());
        for n in 0..packet.len() {
            assert!(decode(&packet[..n]).is_none());
        }
        let mut bad = packet.to_vec();
        bad.push(0);
        assert!(decode(&bad).is_none());
        bad.pop();
        for control in [15, 32, 255] {
            bad[8] = control;
            assert!(decode(&bad).is_none());
        }
        bad[8] = 14;
        bad.resize(240, 0xff);
        bad[9] = 0xf0; // quotient 4 and k=14 exceed i16
        assert!(decode(&bad).is_none());
        let raw = frame(|i| i16::from(i == 119));
        let mut padded = compress(&raw, &mut buf).to_vec();
        assert!(decode(&padded).is_some());
        *padded.last_mut().unwrap() |= 128;
        assert!(decode(&padded).is_none());
    }
}
