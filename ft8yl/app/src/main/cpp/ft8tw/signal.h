// Signal synthesis and measurement shared by the JNI codec and its host tests.
#pragma once

#include <stdbool.h>
#include <stdint.h>

void gfsk_pulse(int n_spsym, float symbol_bt, float* pulse);
void synth_gfsk(const uint8_t* symbols, int n_sym, float f0, float symbol_bt, float symbol_period, int signal_rate,
                float* signal);

/**
 * SNR referred to 2500 Hz of noise, the convention FT8 reports use: the power in each symbol's
 * sent tone against the mean of its other tones, from symbol-aligned DFTs of the audio.
 * [start] (seconds into [samples]) and [f0] (tone 0, Hz) are the decoder's estimates; both are
 * refined here. [tones] are the decoded message re-encoded.
 */
float ftx_snr(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, float start, float f0);
