// Signal synthesis and measurement shared by the JNI codec and its host tests.
#pragma once

#include <stdbool.h>
#include <stdint.h>

#include <ft8/message.h>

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

/** Where a decoded signal sits: its first symbol's sample, and tone 0's frequency. */
typedef struct {
    int at;
    float f0;
} ftx_alignment_t;

/**
 * Refine the decoder's estimates ([start] seconds into [samples], tone 0 at [f0] Hz) for the
 * re-encoded [tones], from the sync symbols.
 */
ftx_alignment_t ftx_align(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, float start,
                          float f0);

/** ftx_snr at a known alignment. */
float ftx_snr_at(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, ftx_alignment_t a);

/** Remove a decoded signal from [samples], following its amplitude and phase as they drift. */
void ftx_subtract(float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, ftx_alignment_t a);

/**
 * Decode a candidate the waterfall could not: align on its sync tones near [start] s and [f0]
 * Hz, then measure each symbol's tones without the waterfall's smearing.
 */
bool ftx_decode_at(const float* samples, int num_samples, int rate, bool ft4, float start, float f0, int max_iterations,
                   ftx_message_t* message);
