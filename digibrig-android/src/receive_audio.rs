//! Fixed-ratio, streaming 48 kHz to 12 kHz decimation for the FT8 decoder.
//! The low-pass filter removes frequencies that would alias into the FT8 band.

use std::f64::consts::PI;

use digirig_bridge::{FRAME_SAMPLES, playout::Playout};

const TAPS: usize = 127;
const RATIO: usize = 4;
const CUTOFF_HZ: f64 = 4_800.0;

pub struct Decimator {
    coefficients: [f32; TAPS],
    history: [f32; TAPS],
    position: usize,
    phase: usize,
}

impl Default for Decimator {
    fn default() -> Self {
        let mut coefficients = [0.0; TAPS];
        let center = (TAPS - 1) as f64 / 2.0;
        let cutoff = CUTOFF_HZ / f64::from(digirig_bridge::SAMPLE_RATE);
        for (i, coefficient) in coefficients.iter_mut().enumerate() {
            let offset = i as f64 - center;
            let ideal = if offset == 0.0 {
                2.0 * cutoff
            } else {
                (2.0 * PI * cutoff * offset).sin() / (PI * offset)
            };
            let phase = 2.0 * PI * i as f64 / (TAPS - 1) as f64;
            let blackman = 0.42 - 0.5 * phase.cos() + 0.08 * (2.0 * phase).cos();
            *coefficient = (ideal * blackman) as f32;
        }
        let sum: f32 = coefficients.iter().sum();
        for coefficient in &mut coefficients {
            *coefficient /= sum;
        }
        Self {
            coefficients,
            history: [0.0; TAPS],
            position: 0,
            phase: 0,
        }
    }
}

impl Decimator {
    pub fn process(&mut self, samples: &[i16], output: &mut Vec<f32>) {
        for &sample in samples {
            self.history[self.position] = sample as f32 / 32768.0;
            self.position = (self.position + 1) % TAPS;
            self.phase = (self.phase + 1) % RATIO;
            if self.phase != 0 {
                continue;
            }
            let mut sum = 0.0;
            let mut index = self.position;
            for &coefficient in &self.coefficients {
                index = (index + TAPS - 1) % TAPS;
                sum += coefficient * self.history[index];
            }
            output.push(sum);
        }
    }
}

/// RX is a continuous numbered stream. The shared TX playout forgets its sequence
/// after 30 refill ticks. Freeze it while waiting for packets so it can conceal
/// each actual hole once, including after a long network stall.
pub struct Receiver {
    inner: Playout,
    waiting: bool,
    waits: u64,
    lookahead: usize,
    stalled: bool,
}

impl Receiver {
    pub fn with_capacity(correct: bool, capacity: usize) -> Self {
        Self {
            inner: Playout::with_capacity(correct, capacity),
            waiting: true,
            waits: 0,
            lookahead: usize::from(correct),
            stalled: false,
        }
    }

    pub fn push(&mut self, sequence: u32, pcm: &[u8]) {
        let before = self.inner.stats().resyncs;
        self.inner.push(sequence, pcm);
        if self.inner.stats().resyncs != before {
            self.waiting = true;
        }
    }

    pub fn stats(&self) -> digirig_bridge::jitter::JitterStats {
        let mut stats = self.inner.stats();
        stats.rebuffering += self.waits;
        stats
    }

    pub fn buffered_frames(&self) -> usize {
        self.inner.buffered_frames()
    }
    pub fn target_frames(&self) -> usize {
        self.inner.target_frames()
    }
}

// After a delayed burst, drain to the target on this tick. Keeping the
// normal two-frame margin then makes the drift controller speed up even
// when both devices have exactly the same sample rate.
pub fn render_tick(
    rx: &mut Receiver,
    decimator: &mut Decimator,
    output: &mut Vec<f32>,
    limit: usize,
) {
    let margin = if rx.stalled { 0 } else { 2 };
    for _ in 0..limit {
        if !render_frame(rx, decimator, output) {
            break;
        }
        if rx.buffered_frames() <= rx.target_frames() + margin {
            break;
        }
    }
}

fn render_frame(rx: &mut Receiver, decimator: &mut Decimator, output: &mut Vec<f32>) -> bool {
    // With no later packet there is no evidence of loss. Wait for sequence
    // numbers to distinguish a delayed burst from a hole. The resampler can
    // fetch a second frame in one tick, so reserve one packet for lookahead.
    let queued = rx.buffered_frames();
    if queued <= rx.lookahead || (rx.waiting && queued < rx.target_frames()) {
        rx.stalled = true;
        rx.waits += 1;
        return false;
    }
    rx.stalled = false;
    let playout = &mut rx.inner;
    let missing = playout.stats().missing;
    let mut samples = [0_i16; FRAME_SAMPLES];
    let refills = playout.stats().rebuffering;
    playout.render(&mut samples);
    rx.waiting = playout.stats().missing != missing || playout.stats().rebuffering != refills;
    if playout.stats().rebuffering != refills {
        return false;
    }
    decimator.process(&samples, output);
    true
}

#[cfg(test)]
mod tests {
    use super::Decimator;
    use std::f64::consts::PI;

    fn tone(hz: f64) -> Vec<i16> {
        (0..4800)
            .map(|i| (12000.0 * (2.0 * PI * hz * i as f64 / 48000.0).sin()) as i16)
            .collect()
    }
    fn rms(samples: &[f32]) -> f32 {
        (samples.iter().map(|x| x * x).sum::<f32>() / samples.len() as f32).sqrt()
    }
    #[test]
    fn passes_ft8_tones_and_rejects_high_frequency_aliases() {
        let mut low = Vec::new();
        let mut high = Vec::new();
        Decimator::default().process(&tone(1500.0), &mut low);
        Decimator::default().process(&tone(10000.0), &mut high);
        assert_eq!(low.len(), 1200);
        assert!((rms(&low[40..]) - (12000.0 / 32768.0 / 2.0_f32.sqrt())).abs() < 0.005);
        assert!(rms(&high[40..]) < rms(&low[40..]) * 0.01);
    }
    #[test]
    fn processing_is_continuous_across_uneven_chunks() {
        let samples = tone(1500.0);
        let mut whole = Vec::new();
        let mut chunked = Vec::new();
        Decimator::default().process(&samples, &mut whole);
        let mut filter = Decimator::default();
        for part in samples.chunks(97) {
            filter.process(part, &mut chunked);
        }
        assert_eq!(whole, chunked);
    }

    #[test]
    fn refill_silence_is_dropped_but_a_missing_frame_keeps_its_place() {
        use super::Receiver as Playout;
        use digirig_bridge::{FRAME_SAMPLES, PCM_BYTES};
        let mut playout = Playout::with_capacity(false, 300);
        let mut decimator = Decimator::default();
        let mut output = Vec::new();
        let frame = [0x10_u8; PCM_BYTES];
        for sequence in 0..10 {
            playout.push(sequence, &frame);
        }
        let mut refills = 0;
        let mut render = |playout: &mut Playout, output: &mut Vec<f32>| {
            refills += usize::from(!super::render_frame(playout, &mut decimator, output));
        };
        // The empty tick waits for evidence. Packet 11 confirms the loss of 10.
        for _ in 0..11 {
            render(&mut playout, &mut output);
        }
        // Later frames arrive one per tick, as on the air, while the playout refills.
        for sequence in 11..40 {
            playout.push(sequence, &frame);
            render(&mut playout, &mut output);
        }
        while playout.buffered_frames() > 0 {
            render(&mut playout, &mut output);
        }
        assert!(refills > 0, "the lost frame should have caused a refill");
        // 39 received frames and the lost one: exactly one frame per sequence number.
        assert_eq!(output.len(), 40 * FRAME_SAMPLES / 4);
    }

    #[test]
    fn delayed_bursts_never_consume_unarrived_audio() {
        let mut rx = super::Receiver::with_capacity(true, 512);
        let mut filter = Decimator::default();
        let mut out = Vec::new();
        for tick in 0u32..6000 {
            let frame = [32; digirig_bridge::PCM_BYTES];
            match tick % 100 {
                60..=69 => (),
                70 => {
                    for seq in tick - 10..=tick {
                        rx.push(seq, &frame);
                    }
                }
                _ => rx.push(tick, &frame),
            }
            super::render_tick(&mut rx, &mut filter, &mut out, 100);
        }
        assert_eq!(rx.stats().missing, 0);
        assert_eq!(rx.stats().late, 0);
        assert_eq!(rx.stats().resyncs, 0);
        assert!((out.len() / 120 + rx.buffered_frames()).abs_diff(6000) <= 1);
    }

    #[test]
    fn long_gaps_preserve_radio_time() {
        for gap in [1, 30, 50, 100, 450] {
            let mut rx = super::Receiver::with_capacity(true, 512);
            let mut filter = Decimator::default();
            let mut out = Vec::new();
            for tick in 0..gap + 120 {
                if !(60..60 + gap).contains(&tick) {
                    rx.push(tick, &[12; digirig_bridge::PCM_BYTES]);
                }
                super::render_tick(&mut rx, &mut filter, &mut out, 100);
            }
            assert_eq!(rx.stats().missing, u64::from(gap));
            assert!((out.len() / 120 + rx.buffered_frames()).abs_diff(gap as usize + 120) <= 1);
        }
    }
}
