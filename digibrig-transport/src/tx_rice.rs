//! Independent 10 ms, 48 kHz mono TX blocks. All sample arithmetic is integer.
//! A tone satisfies x[n] = 2 cos(omega) x[n-1] - x[n-2].
pub const STAGED: [u8; 4] = *b"TX04";
pub const STREAM: [u8; 4] = *b"TX05";
const SAMPLES: usize = 480;
const PCM: usize = SAMPLES * 2;
const HEADER: usize = 11; // sequence, control, two seeds and signed Q14 coefficient
pub const MAX_PACKET: usize = 5 + PCM; // sequence, raw tag and PCM

fn predict(older: i32, last: i32, coefficient: i32) -> i32 {
    ((coefficient * last + 8192) >> 14) - older
}

/// Return sequence and payload, excluding the stream's u16 length.
pub fn encode<'a>(seq: u32, pcm: &[u8; PCM], out: &'a mut [u8; MAX_PACKET]) -> &'a [u8] {
    out[..4].copy_from_slice(&seq.to_be_bytes());
    let samples = pcm.as_chunks::<2>().0;
    let x = std::array::from_fn::<_, SAMPLES, _>(|i| i32::from(i16::from_le_bytes(samples[i])));
    // Least squares over this frame. Only the accumulated products need i64.
    let mut numerator = 0i64;
    let mut denominator = 0i64;
    for w in x.windows(3) {
        numerator += i64::from(w[0] + w[2]) * i64::from(w[1]);
        denominator += i64::from(w[1]) * i64::from(w[1]);
    }
    let coef = ((numerator << 14) / denominator.max(1)).clamp(-32768, 32767) as i16;
    let mut values = [0u32; SAMPLES - 2];
    for (v, w) in values.iter_mut().zip(x.windows(3)) {
        let residual = w[2] - predict(w[0], w[1], coef.into());
        *v = ((residual << 1) ^ (residual >> 31)) as u32;
    }
    let mut best = u32::MAX;
    let mut k = 0u8;
    for width in 0..=14u8 {
        let bits = values.len() as u32 * (1 + u32::from(width))
            + values.iter().map(|v| v >> width).sum::<u32>();
        // Unary savings decrease monotonically as the remainder grows.
        if bits >= best {
            break;
        }
        best = bits;
        k = width;
    }
    let len = HEADER + (best as usize).div_ceil(8);
    if len >= MAX_PACKET {
        out[4] = 0;
        out[5..].copy_from_slice(pcm);
        return out;
    }
    out[4] = 0x10 | k;
    out[5..9].copy_from_slice(&pcm[..4]);
    out[9..11].copy_from_slice(&coef.to_le_bytes());
    out[HEADER..len].fill(0);
    let mut bit = HEADER * 8;
    for v in values {
        bit += (v >> k) as usize;
        let code = (v << 1) | 1;
        for shift in 0..=k {
            out[bit / 8] |= (((code >> shift) & 1) as u8) << (bit % 8);
            bit += 1;
        }
    }
    &out[..len]
}

pub fn decode(packet: &[u8]) -> Option<(u32, [u8; PCM])> {
    let seq = u32::from_be_bytes(packet.get(..4)?.try_into().ok()?);
    let control = *packet.get(4)?;
    if control == 0 {
        return Some((seq, packet[5..].try_into().ok()?));
    }
    if !(0x10..=0x1e).contains(&control) || !(HEADER..MAX_PACKET).contains(&packet.len()) {
        return None;
    }
    let k = control & 15;
    let sample = |i| i32::from(i16::from_le_bytes([packet[i], packet[i + 1]]));
    let (mut older, mut last, coef) = (sample(5), sample(7), sample(9));
    let mut pcm = [0; PCM];
    pcm[..4].copy_from_slice(&packet[5..9]);
    let mut bits = packet[HEADER..]
        .iter()
        .flat_map(|b| (0..8).map(move |i| (b >> i) & 1));
    for pair in pcm[4..].as_chunks_mut::<2>().0 {
        // The size limit bounds the quotient to fewer than 8,000 bits.
        let mut q = 0i32;
        while bits.next()? == 0 {
            q += 1;
        }
        let mut value = q << k;
        for i in 0..k {
            value |= i32::from(bits.next()?) << i;
        }
        let residual = (value >> 1) ^ -(value & 1);
        let x = predict(older, last, coef) + residual;
        *pair = i16::try_from(x).ok()?.to_le_bytes();
        (older, last) = (last, x);
    }
    if bits.enumerate().any(|(i, b)| i >= 7 || b != 0) {
        return None;
    }
    Some((seq, pcm))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn exact_tones_and_raw_fallback() {
        let mut out = [255; MAX_PACKET];
        let mut pcm = [0; PCM];
        for hz in [200., 1500., 3000.] {
            for (i, p) in pcm.as_chunks_mut::<2>().0.iter_mut().enumerate() {
                let phase = i as f64 * hz * std::f64::consts::TAU / 48000.;
                *p = ((phase.sin() * 32768.).round() as i16).to_le_bytes();
            }
            let packet = encode(u32::MAX, &pcm, &mut out);
            assert!(packet.len() < PCM / 2);
            assert_eq!(decode(packet), Some((u32::MAX, pcm)));
        }
        let mut seed = 42u32;
        for byte in &mut pcm {
            seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
            *byte = (seed >> 24) as u8;
        }
        let raw = encode(0, &pcm, &mut out);
        assert_eq!(raw.len(), MAX_PACKET);
        assert_eq!(decode(raw), Some((0, pcm)));
        assert!(decode(&raw[..raw.len() - 1]).is_none());
    }

    #[test]
    fn reject_invalid_frames() {
        let mut out = [0; MAX_PACKET];
        let mut packet = encode(1, &[0; PCM], &mut out).to_vec();
        assert_eq!(packet.len(), 71);
        assert_eq!(decode(&packet), Some((1, [0; PCM])));
        for n in 0..packet.len() {
            assert!(decode(&packet[..n]).is_none());
        }
        packet.push(0);
        assert!(decode(&packet).is_none());
        packet.pop();
        *packet.last_mut().unwrap() |= 128;
        assert!(decode(&packet).is_none());
        *packet.last_mut().unwrap() &= 63;
        for control in [0, 1, 15, 31, 32, 255] {
            packet[4] = control;
            assert!(decode(&packet).is_none());
        }
        packet[4] = 16;
        packet[5..7].copy_from_slice(&i16::MIN.to_le_bytes());
        assert!(decode(&packet).is_none()); // first prediction is +32768
    }
}
