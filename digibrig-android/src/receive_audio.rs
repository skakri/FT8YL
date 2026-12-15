//! Network RX with clock recovery at the selected wire rate.
pub use crate::decimator::Decimator;
use digirig_bridge::{
    FRAME_SAMPLES, PCM_BYTES, clock_recovery::ClockRecovery, jitter::JitterBuffer,
};

/// RX is a continuous numbered stream. The shared TX playout forgets its sequence
/// after 30 refill ticks. Freeze it while waiting for packets so it can conceal
/// each actual hole once, including after a long network stall.
pub struct Receiver {
    inner: JitterBuffer,
    clock: ClockRecovery,
    frame: [u8; PCM_BYTES],
    position: usize,
    pub samples: usize,
    pub monitor: Vec<f32>,
    pub monitoring: bool,
    waiting: bool,
    waits: u64,
    lookahead: usize,
    stalled: bool,
}

impl Receiver {
    pub fn with_capacity(correct: bool, capacity: usize) -> Self {
        Self {
            inner: JitterBuffer::with_capacity(capacity),
            clock: ClockRecovery::default(),
            frame: [0; PCM_BYTES],
            position: FRAME_SAMPLES,
            samples: FRAME_SAMPLES,
            monitor: Vec::new(),
            monitoring: false,
            waiting: true,
            waits: 0,
            lookahead: usize::from(correct),
            stalled: false,
        }
    }

    pub fn set_rate(&mut self, hz: usize) {
        if self.samples == hz / 100 {
            return;
        }
        self.samples = hz / 100;
        self.inner.reset();
        self.clock = ClockRecovery::default();
        self.position = self.samples;
        self.waiting = true;
        self.stalled = false;
    }

    pub fn push(&mut self, sequence: u32, pcm: &[u8]) {
        let before = self.inner.stats().resyncs;
        self.inner.push(sequence, pcm);
        if self.inner.stats().resyncs != before {
            self.position = self.samples;
            self.clock = ClockRecovery::default();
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

// A stalled receiver can recover into 40 ms packet bursts. After the first
// render leave three ticks plus one lookahead packet for the next burst.
// Keep the usual two-frame margin on regular ticks and avoid an extra
// margin on top of a large adaptive target during catch-up.
pub fn render_tick(
    rx: &mut Receiver,
    decimator: &mut Decimator,
    output: &mut Vec<f32>,
    limit: usize,
) {
    rx.monitor.clear();
    let margin = if rx.stalled {
        (3 + rx.lookahead).saturating_sub(rx.target_frames()).min(2)
    } else {
        2
    };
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
    let size = rx.samples;
    if rx.lookahead == 0 {
        let frame = playout.next_frame().unwrap_or([0; PCM_BYTES]);
        for (out, pair) in samples.iter_mut().zip(frame.chunks_exact(2)) {
            *out = i16::from_le_bytes([pair[0], pair[1]]);
        }
    } else {
        // The controller measures drift in 48 kHz sample units. Keep the
        // physical buffer duration identical at both negotiated rates.
        let queued = queued * FRAME_SAMPLES + (size - rx.position) * (FRAME_SAMPLES / size);
        rx.clock
            .update(queued, playout.target_frames() * FRAME_SAMPLES);
        rx.clock.render(&mut samples[..size], || {
            if rx.position == size {
                rx.frame = playout.next_frame().unwrap_or([0; PCM_BYTES]);
                rx.position = 0;
            }
            let i = rx.position * 2;
            rx.position += 1;
            i16::from_le_bytes([rx.frame[i], rx.frame[i + 1]])
        });
    }
    rx.waiting = playout.stats().missing != missing || playout.stats().rebuffering != refills;
    if playout.stats().rebuffering != refills {
        return false;
    }
    if size == FRAME_SAMPLES {
        if rx.monitoring {
            rx.monitor
                .extend(samples.iter().map(|&s| s as f32 / 32768.0));
        }
        decimator.process(&samples, output);
    } else {
        output.extend(samples[..size].iter().map(|&s| s as f32 / 32768.0));
    }
    true
}

#[cfg(test)]
mod tests {
    use super::Decimator;
    use std::f64::consts::PI;

    #[test]
    fn four_frame_bursts_recover_at_both_capture_rates() {
        for hz in [12_000, 48_000] {
            let mut rx = super::Receiver::with_capacity(true, 512);
            rx.set_rate(hz);
            let mut filter = Decimator::default();
            let mut out = Vec::new();
            // The adaptive target falls to two after 60 seconds without loss.
            // Delay one burst, then deliver four consecutive packets every 40 ms.
            let mut sequence = 0;
            let mut baseline = 0;
            let mut paused = 0;
            let mut delivered: usize = 0;
            for tick in 0..18300 {
                if tick < 6100 || (tick >= 6108 && tick % 4 == 0) {
                    while sequence <= tick {
                        rx.push(sequence, &[1; digirig_bridge::PCM_BYTES]);
                        sequence += 1;
                    }
                }
                out.clear();
                super::render_tick(&mut rx, &mut filter, &mut out, 100);
                if tick >= 6300 {
                    delivered += out.len();
                }
                if tick == 6299 {
                    baseline = rx.stats().rebuffering;
                } else if tick >= 6300 && out.is_empty() {
                    paused += 1;
                }
            }
            // Allow one frame of clock correction across two minutes.
            assert!(paused <= 1, "{hz} Hz paused for {paused} ticks");
            assert!(rx.stats().rebuffering - baseline <= 1);
            assert!(delivered.abs_diff(120 * 12_000) <= 120);
            assert_eq!(rx.stats().resyncs, 0);
            assert_eq!(rx.stats().late, 0);
            assert_eq!(rx.stats().missing, 0);
        }
    }

    #[test]
    fn rate_switch_drops_old_queue_and_keeps_real_time() {
        let mut rx = super::Receiver::with_capacity(true, 512);
        let mut output = Vec::new();
        let mut filter = Decimator::default();
        for seq in 0..4 {
            rx.push(seq, &[0; 960]);
        }
        rx.set_rate(12000);
        assert_eq!(rx.buffered_frames(), 0);
        let mut frame = [0; 960];
        for pair in frame[..240].chunks_exact_mut(2) {
            pair.copy_from_slice(&16384i16.to_le_bytes());
        }
        for seq in 4..8 {
            rx.push(seq, &frame);
        }
        super::render_tick(&mut rx, &mut filter, &mut output, 1);
        assert_eq!(output, vec![0.5; 120]);
        rx.set_rate(48000);
        rx.monitoring = true;
        for seq in 8..12 {
            rx.push(seq, &[0; 960]);
        }
        super::render_tick(&mut rx, &mut filter, &mut output, 1);
        assert_eq!(output.len(), 240);
        assert_eq!(rx.monitor, vec![0.0; 480]);
    }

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
