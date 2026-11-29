use mfsk_core::prelude::*;
use std::{env, fs, time::Instant};

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let path = env::args().nth(1).ok_or("missing 12 kHz PCM file")?;
    let mode = if env::args().nth(2).as_deref() == Some("ft4") {
        Mode::Ft4
    } else {
        Mode::Ft8
    };
    if path == "generate" {
        let tx = encode(mode, "CQ K1ABC FN20")?;
        let frame = tx.synthesize_i16(&TxAudio::new(12_000, 1500.0), 16_000);
        let mut samples = vec![0i16; 90_000];
        let start = tx.tx_buffer_start(12_000);
        let end = (start + frame.len()).min(samples.len());
        samples[start..end].copy_from_slice(&frame[..end - start]);
        let mut out = Vec::with_capacity(samples.len() * 2);
        for sample in samples {
            out.extend_from_slice(&sample.to_le_bytes());
        }
        fs::write("ft4-clean.pcm", out)?;
        return Ok(());
    }
    let bytes = fs::read(path)?;
    let (words, remainder) = bytes.as_chunks::<2>();
    if !remainder.is_empty() {
        return Err("PCM input has a partial sample".into());
    }
    let samples: Vec<i16> = words.iter().map(|word| i16::from_le_bytes(*word)).collect();
    let mut decoder = AnyDecoder::with_defaults(mode);
    for run in 0..3 {
        let start = Instant::now();
        let result = decoder.decode(&SlotInput::i16(&samples));
        println!(
            "run={run} ms={} rows={}",
            start.elapsed().as_millis(),
            result.rows.len()
        );
        for row in result.rows {
            let d = row.decoded;
            println!(
                "  {} freq={:.1} dt={:.2} snr={:.0}",
                d.text, d.freq_hz, d.dt_sec, d.snr_db
            );
        }
    }
    Ok(())
}
