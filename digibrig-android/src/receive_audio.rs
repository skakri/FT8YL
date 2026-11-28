//! Fixed-ratio, streaming 48 kHz to 12 kHz decimation for the FT8 decoder.
//! The low-pass filter removes frequencies that would alias into the FT8 band.

use std::f64::consts::PI;

const TAPS: usize = 127;
const RATIO: usize = 4;
const CUTOFF_HZ: f64 = 4_800.0;
const INPUT_HZ: f64 = 48_000.0;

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
        let cutoff = CUTOFF_HZ / INPUT_HZ;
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
}
