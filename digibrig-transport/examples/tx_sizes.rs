//! Offline TX benchmark. Read whole 10 ms frames of signed LE PCM on stdin.
use digirig_bridge as protocol;
use ft8yl_digibrig_transport::{rice, tx_rice, wire};
use std::io::{self, Read};

// Round-trip an experimental independent second-order Rice block.
// Two verbatim samples seed the predictor. A tone obeys x[n] =
// 2 cos(omega) x[n-1] - x[n-2]. Fit the coefficient per frame in Q14.
fn predicted(pcm: &[u8], adaptive: bool) -> usize {
    let x: Vec<_> = pcm
        .as_chunks::<2>()
        .0
        .iter()
        .map(|p| i64::from(i16::from_le_bytes(*p)))
        .collect();
    let coefficient = if adaptive {
        let numerator: i64 = x.windows(3).map(|w| (w[0] + w[2]) * w[1]).sum();
        let denominator: i64 = x.windows(3).map(|w| w[1] * w[1]).sum();
        ((numerator << 14) / denominator.max(1)).clamp(-32768, 32767)
    } else {
        2 << 14
    };
    let mut bits = [0usize; 15];
    for w in x.windows(3) {
        let folded = zigzag(w[2] - predict(w[0], w[1], coefficient));
        for (k, count) in bits.iter_mut().enumerate() {
            *count += 1 + k + (folded >> k);
        }
    }
    let (k, &length) = bits.iter().enumerate().min_by_key(|(_, n)| **n).unwrap();
    let header = 5 + 2 * usize::from(adaptive);
    let bytes = header + length.div_ceil(8);
    if bytes >= pcm.len() {
        return pcm.len();
    }
    // Internal experiment only. A payload as long as PCM signals raw fallback.
    let mut packet = vec![0u8; bytes];
    packet[0] = k as u8 | if adaptive { 16 } else { 0 };
    packet[1..5].copy_from_slice(&pcm[..4]);
    if adaptive {
        packet[5..7].copy_from_slice(&(coefficient as i16).to_le_bytes());
    }
    let mut pos = header * 8;
    for w in x.windows(3) {
        let residual = w[2] - predict(w[0], w[1], coefficient);
        let value = zigzag(residual);
        pos += value >> k;
        for shift in 0..=k {
            packet[pos / 8] |= ((((value << 1) | 1) >> shift) as u8 & 1) << (pos % 8);
            pos += 1;
        }
    }
    assert_eq!(pos, header * 8 + length);
    verify(&packet, pcm);
    packet.len()
}

fn predict(older: i64, last: i64, coefficient: i64) -> i64 {
    ((coefficient * last + 8192) >> 14) - older
}

fn zigzag(x: i64) -> usize {
    ((x << 1) ^ (x >> 63)) as usize
}

// Only reads packets generated above. Reconstruct from decoded history.
fn verify(packet: &[u8], pcm: &[u8]) {
    let k = packet[0] & 15;
    let mut decoded = packet[1..5].to_vec();
    let (coef, payload) = if packet[0] & 16 != 0 {
        (
            i16::from_le_bytes([packet[5], packet[6]]) as i64,
            &packet[7..],
        )
    } else {
        (2 << 14, &packet[5..])
    };
    let mut bits = payload
        .iter()
        .flat_map(|b| (0..8).map(move |i| (b >> i) & 1));
    while decoded.len() < pcm.len() {
        let mut q = 0i64;
        while bits.next().unwrap() == 0 {
            q += 1;
        }
        let mut v = q << k;
        for j in 0..k {
            v |= i64::from(bits.next().unwrap()) << j;
        }
        let error = (v >> 1) ^ -(v & 1);
        let tail = &decoded[decoded.len() - 4..];
        let older = i16::from_le_bytes([tail[0], tail[1]]);
        let last = i16::from_le_bytes([tail[2], tail[3]]);
        let sample = predict(older.into(), last.into(), coef) + error;
        decoded.extend_from_slice(&i16::try_from(sample).unwrap().to_le_bytes());
    }
    assert_eq!(decoded, pcm);
}

fn main() {
    let mut audio = Vec::new();
    io::stdin().read_to_end(&mut audio).unwrap();
    let size = match std::env::args().nth(1).as_deref() {
        Some("48000") => protocol::PCM_BYTES,
        Some("12000") => wire::RX12_SAMPLES * 2,
        _ => panic!("expected 12000 or 48000"),
    };
    assert_eq!(audio.len() % size, 0);
    let mut totals = [0usize; 4];
    for (i, frame) in audio.chunks_exact(size).enumerate() {
        // Count payload only. The staged TX prefix is uncompressed today.
        if size == protocol::PCM_BYTES {
            let packet = protocol::encode_audio(i as u32, frame).unwrap();
            assert_eq!(protocol::decode_audio(&packet).unwrap().1, frame);
            let len = packet.len() - protocol::AUDIO_HEADER_BYTES;
            totals[0] += len;
            totals[1] += if i < wire::TX_PREFIX_FRAMES {
                size
            } else {
                len
            };
        } else {
            let mut raw = [0; wire::RX12_BYTES];
            raw[..4].copy_from_slice(&wire::RX12);
            raw[8..].copy_from_slice(frame);
            let mut buf = [0; wire::RX12_BYTES];
            let packet = rice::compress(&raw, &mut buf);
            if packet.starts_with(&rice::MAGIC) {
                assert_eq!(rice::decode(packet).unwrap().1, frame);
            } else {
                assert_eq!(packet, raw);
            }
            totals[0] += packet.len() - 8;
        }
        totals[2] += predicted(frame, false);
        totals[3] += if size == protocol::PCM_BYTES {
            let mut buf = [0; tx_rice::MAX_PACKET];
            let packet = tx_rice::encode(i as u32, frame.try_into().unwrap(), &mut buf);
            let (seq, decoded) = tx_rice::decode(packet).unwrap();
            assert_eq!(seq, i as u32);
            assert_eq!(decoded, frame);
            packet.len() - 4 // Strip the sequence, keep the codec tag.
        } else {
            predicted(frame, true)
        };
    }
    for n in totals {
        print!("{n} ");
    }
}
