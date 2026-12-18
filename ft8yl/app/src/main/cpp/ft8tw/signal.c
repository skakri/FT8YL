#include "signal.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>

#include <ft8/constants.h>
#include <ft8/decode.h>

#define GFSK_CONST_K 5.336446f

void gfsk_pulse(int n_spsym, float symbol_bt, float* pulse) {
    for (int i = 0; i < 3 * n_spsym; ++i) {
        float t = i / (float)n_spsym - 1.5f;
        float arg1 = GFSK_CONST_K * symbol_bt * (t + 0.5f);
        float arg2 = GFSK_CONST_K * symbol_bt * (t - 0.5f);
        pulse[i] = (erff(arg1) - erff(arg2)) / 2;
    }
}

void synth_gfsk(const uint8_t* symbols, int n_sym, float f0, float symbol_bt, float symbol_period, int signal_rate,
                float* signal) {
    int n_spsym = (int)(0.5f + signal_rate * symbol_period);
    int n_wave = n_sym * n_spsym;
    float dphi_peak = 2 * M_PI / n_spsym;

    float* dphi = calloc(n_wave + 2 * n_spsym, sizeof(float));
    if (dphi == NULL) return;
    for (int i = 0; i < n_wave + 2 * n_spsym; ++i) dphi[i] = 2 * M_PI * f0 / signal_rate;

    float* pulse = calloc(3 * n_spsym, sizeof(float));
    if (pulse == NULL) {
        free(dphi);
        return;
    }
    gfsk_pulse(n_spsym, symbol_bt, pulse);

    for (int i = 0; i < n_sym; ++i) {
        int ib = i * n_spsym;
        for (int j = 0; j < 3 * n_spsym; ++j) dphi[j + ib] += dphi_peak * symbols[i] * pulse[j];
    }
    for (int j = 0; j < 2 * n_spsym; ++j) {
        dphi[j] += dphi_peak * pulse[j + n_spsym] * symbols[0];
        dphi[j + n_sym * n_spsym] += dphi_peak * pulse[j] * symbols[n_sym - 1];
    }

    float phi = 0;
    for (int k = 0; k < n_wave; ++k) {
        signal[k] = sinf(phi);
        phi = fmodf(phi + dphi[k + n_spsym], 2 * M_PI);
    }

    int n_ramp = n_spsym / 8;
    for (int i = 0; i < n_ramp; ++i) {
        float env = (1 - cosf(2 * M_PI * i / (2 * n_ramp))) / 2;
        signal[i] *= env;
        signal[n_wave - 1 - i] *= env;
    }
    free(dphi);
    free(pulse);
}

// Goertzel power of x[0..n) at freq.
static int compare_floats(const void* a, const void* b) {
    float x = *(const float*)a, y = *(const float*)b;
    return (x > y) - (x < y);
}

// Goertzel powers of x[j][0..n) (times w, if given) at freq[j], j < count. Four independent
// recurrences per pass keep the CPU busy; one alone waits on each step's latency.
static void powers(const float* const* x, const float* w, int n, const float* freq, int count, int rate,
                   float* out) {
    for (int j = 0; j < count; j += 4) {
        int m = count - j < 4 ? count - j : 4;
        float c[4], s1[4] = {0}, s2[4] = {0};
        const float* in[4];
        for (int k = 0; k < 4; k++) {
            int q = j + (k < m ? k : 0);
            c[k] = 2 * cosf(2 * (float)M_PI * freq[q] / rate);
            in[k] = x[q];
        }
        for (int i = 0; i < n; i++) {
            float g = w ? w[i] : 1;
            for (int k = 0; k < 4; k++) {
                float s0 = in[k][i] * g + c[k] * s1[k] - s2[k];
                s2[k] = s1[k];
                s1[k] = s0;
            }
        }
        for (int k = 0; k < m; k++) out[j + k] = s1[k] * s1[k] + s2[k] * s2[k] - c[k] * s1[k] * s2[k];
    }
}

typedef struct {
    const float* samples;
    int num_samples, rate, sps, first, last;
    const uint8_t* tones;
    float spacing;
} symbols_t;

// The sync symbols: FT8's three Costas arrays of 7, FT4's four of 4 (after its ramp symbol).
static const uint8_t kFT8_sync[] = {0, 1, 2, 3, 4, 5, 6, 36, 37, 38, 39, 40, 41, 42, 72, 73, 74, 75, 76, 77, 78};
static const uint8_t kFT4_sync[] = {1, 2, 3, 4, 34, 35, 36, 37, 67, 68, 69, 70, 100, 101, 102, 103};

// Power at the sent tone of the sync symbols, with symbol 0 at sample [at].
static float sync_power(const symbols_t* s, bool ft4, int at, float f0) {
    const uint8_t* sync = ft4 ? kFT4_sync : kFT8_sync;
    int n = ft4 ? (int)sizeof(kFT4_sync) : (int)sizeof(kFT8_sync);
    const float* x[sizeof(kFT8_sync)];
    float freq[sizeof(kFT8_sync)], out[sizeof(kFT8_sync)];
    int count = 0;
    for (int j = 0; j < n; j++) {
        int i = sync[j], from = at + i * s->sps;
        if (from < 0 || from + s->sps > s->num_samples) continue;
        x[count] = s->samples + from;
        freq[count++] = f0 + s->tones[i] * s->spacing;
    }
    powers(x, NULL, s->sps, freq, count, s->rate, out);
    float sum = 0;
    for (int j = 0; j < count; j++) sum += out[j];
    return sum;
}

static symbols_t symbols(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4) {
    float period = ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD;
    return (symbols_t){
        .samples = samples, .num_samples = num_samples, .rate = rate,
        .sps = (int)(0.5f + rate * period),
        // FT4's first and last symbols are amplitude ramps.
        .first = ft4 ? 1 : 0, .last = ft4 ? FT4_NN - 2 : FT8_NN - 1,
        .tones = tones, .spacing = 1.0f / period,
    };
}

// Refine to 1/[time_steps] of a symbol and 1/[freq_steps] of a tone.
static ftx_alignment_t align(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, float start,
                             float f0, int time_steps, int freq_steps) {
    symbols_t s = symbols(samples, num_samples, rate, tones, ft4);
    // The waterfall reports a candidate one symbol late for FT8 and two for FT4, to the
    // nearest half (FT4: quarter) symbol and half (quarter) tone. Find the alignment where the
    // sync tones are strongest, coarse to fine: misplaced windows leak into the other tones.
    int best = (int)lroundf(start * rate) - (ft4 ? 2 : 1) * s.sps;
    for (int step = s.sps / 8, span = s.sps / 2; step >= s.sps / time_steps; span = step, step /= 4) {
        int center = best;
        float peak = -1;
        for (int offset = -span; offset <= span; offset += step) {
            float p = sync_power(&s, ft4, center + offset, f0);
            if (p > peak) { peak = p; best = center + offset; }
        }
    }
    float best_f0 = f0;
    for (float step = s.spacing / 8, span = s.spacing / 4; step >= s.spacing / freq_steps; span = step, step /= 4) {
        float center = best_f0, peak = -1;
        for (float offset = -span; offset <= span + step / 2; offset += step) {
            float p = sync_power(&s, ft4, best, center + offset);
            if (p > peak) { peak = p; best_f0 = center + offset; }
        }
    }
    return (ftx_alignment_t){.at = best, .f0 = best_f0};
}

ftx_alignment_t ftx_align(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, float start,
                          float f0) {
    return align(samples, num_samples, rate, tones, ft4, start, f0, 128, 64);
}

float ftx_snr_at(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, ftx_alignment_t a) {
    float period = ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD;
    symbols_t s = symbols(samples, num_samples, rate, tones, ft4);
    int best = a.at;
    float best_f0 = a.f0;
    // In-band noise: unused tones of each symbol (FT8: the two three and five tones away; FT4:
    // all three). GFSK transitions inside a symbol spread a little of a strong signal over its
    // whole band, so this alone stops near +4 dB.
    int num_tones = ft4 ? 4 : 8;
    double signal = 0, inband = 0;
    int measured = 0;
    for (int i = s.first; i <= s.last; i++) {
        int from = best + i * s.sps;
        if (from < 0 || from + s.sps > num_samples) continue;
        measured++;
        int t = tones[i];
        const float* x[4] = {samples + from, samples + from, samples + from, samples + from};
        float freq[4] = {best_f0 + t * s.spacing}, out[4];
        int count = 1;
        for (int k = 0; k < num_tones; k++) {
            if (k == t || (!ft4 && k != (t + 3) % 8 && k != (t + 5) % 8)) continue;
            freq[count++] = best_f0 + k * s.spacing;
        }
        powers(x, NULL, s.sps, freq, count, rate, out);
        signal += out[0];
        float other = 0;
        for (int k = 1; k < count; k++) other += out[k];
        inband += other / (count - 1);
    }
    // Out-of-band noise: bins below and above the signal, each side as a median so that a few
    // other stations do not count, and the quieter side, so that a strong station on one side
    // does not either. A median of noise power is ln 2 of its mean. A Hann window keeps the
    // signal's own sidelobes out; dividing by its mean square (3/8) restores the scale. The bins
    // start three tone widths out and span 75 Hz in either mode: near a filter edge the quieter
    // side is the rolled-off one, and staying close keeps that from overstating the signal.
    enum { SIDE = 12 };
    float below[(FT4_NN / 8 + 1) * SIDE], above[(FT4_NN / 8 + 1) * SIDE];
    int count = 0;
    float* hann = malloc(s.sps * sizeof(float));
    for (int i = 0; hann && i < s.sps; i++) hann[i] = 0.5f - 0.5f * cosf(2 * (float)M_PI * i / s.sps);
    for (int i = s.first; hann && i <= s.last; i += 8) {
        int from = best + i * s.sps;
        if (from < 0 || from + s.sps > num_samples) continue;
        const float* x[2 * SIDE];
        float freq[2 * SIDE], out[2 * SIDE];
        for (int k = 0; k < SIDE; k++) {
            x[k] = x[SIDE + k] = samples + from;
            freq[k] = best_f0 - 3 * s.spacing - k * 6.25f;
            freq[SIDE + k] = best_f0 + (num_tones + 2) * s.spacing + k * 6.25f;
        }
        powers(x, hann, s.sps, freq, 2 * SIDE, rate, out);
        for (int k = 0; k < SIDE; k++, count++) {
            below[count] = out[k] / 0.375f;
            above[count] = out[SIDE + k] / 0.375f;
        }
    }
    free(hann);
    // Per symbol, from whichever estimate is cleanest: in-band for a weak signal, out-of-band
    // for a strong one.
    double noise = measured ? inband / measured : 0;
    if (count > 0) {
        qsort(below, count, sizeof(float), compare_floats);
        qsort(above, count, sizeof(float), compare_floats);
        noise = fmin(noise, fmin(below[count / 2], above[count / 2]) / 0.6931);
    }
    noise *= measured;
    // The sent tone's bin holds signal plus one bin of noise.
    double ratio = noise > 0 ? signal / noise - 1 : 0;
    // A tone bin is 1/period wide; the report refers the signal to 2500 Hz of noise.
    float snr = 10 * log10f((float)fmax(ratio, 1e-3)) - 10 * log10f(2500 * period);
    return snr < -30 ? -30 : snr;
}

float ftx_snr(const float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, float start, float f0) {
    return ftx_snr_at(samples, num_samples, rate, tones, ft4, ftx_align(samples, num_samples, rate, tones, ft4, start, f0));
}

// Centred moving average of x[0..n) over L samples, averaging only the samples that exist.
static void smooth(float* x, float* tmp, int n, int L) {
    double sum = 0;
    int lo = 0, hi = 0; // window [lo, hi)
    for (int i = 0; i < n; i++) {
        while (hi < n && hi <= i + L / 2) sum += x[hi++];
        while (lo < i - L / 2) sum -= x[lo++];
        tmp[i] = (float)(sum / (hi - lo));
    }
    for (int i = 0; i < n; i++) x[i] = tmp[i];
}

void ftx_subtract(float* samples, int num_samples, int rate, const uint8_t* tones, bool ft4, ftx_alignment_t a) {
    float period = ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD;
    int n_sym = ft4 ? FT4_NN : FT8_NN, sps = (int)(0.5f + rate * period);
    int from = a.at < 0 ? 0 : a.at, to = a.at + n_sym * sps;
    if (to > num_samples) to = num_samples;
    int n = to - from;
    if (n <= 0) return;
    // The GFSK frequency deviation from tone 0, in radians per sample (as synth_gfsk shapes it).
    float* dev = calloc(n_sym * sps + 2 * sps, sizeof(float));
    float* pulse = calloc(3 * sps, sizeof(float));
    float* re = malloc(n * sizeof(float));
    float* im = malloc(n * sizeof(float));
    float* tmp = malloc(n * sizeof(float));
    float* cr = malloc(n * sizeof(float));
    float* ci = malloc(n * sizeof(float));
    if (dev && pulse && re && im && tmp && cr && ci) {
        float peak = 2 * (float)M_PI / sps;
        gfsk_pulse(sps, ft4 ? 1.0f : 2.0f, pulse);
        for (int i = 0; i < n_sym; i++)
            for (int j = 0; j < 3 * sps; j++) dev[j + i * sps] += peak * tones[i] * pulse[j];
        for (int j = 0; j < 2 * sps; j++) {
            dev[j] += peak * pulse[j + sps] * tones[0];
            dev[j + n_sym * sps] += peak * pulse[j] * tones[n_sym - 1];
        }
        // Reference c = exp(i·phase), advanced each sample by tone 0's carrier and by the
        // deviation. Rotations rather than sin/cos per sample; the deviation step is at most
        // 0.023 rad, where a short Taylor series is exact to 1e-10. Renormalized now and then.
        double carrier = 2 * M_PI * a.f0 / rate, wr = cos(carrier), wi = sin(carrier);
        double start = carrier * (from - a.at);
        for (int k = a.at; k < from; k++) start += dev[k - a.at + sps];
        double pr = cos(start), pi = sin(start);
        for (int k = 0; k < n; k++) {
            if ((k & 1023) == 0) { double m = sqrt(pr * pr + pi * pi); pr /= m; pi /= m; }
            cr[k] = (float)pr;
            ci[k] = (float)pi;
            double d = dev[from - a.at + k + sps], d2 = d * d;
            double dr = 1 - d2 / 2 + d2 * d2 / 24, di = d - d * d2 / 6;
            double rr = wr * dr - wi * di, ri = wr * di + wi * dr;
            double t = pr * rr - pi * ri;
            pi = pr * ri + pi * rr;
            pr = t;
        }
        // The signal is Re(B(t)·c(t)) with B slowly varying: mixing by conj(c) and low-passing
        // leaves B/2. Two moving averages of a symbol reject the 2·f0 image.
        for (int k = 0; k < n; k++) {
            re[k] = samples[from + k] * cr[k];
            im[k] = -samples[from + k] * ci[k];
        }
        for (int pass = 0; pass < 2; pass++) {
            smooth(re, tmp, n, sps);
            smooth(im, tmp, n, sps);
        }
        for (int k = 0; k < n; k++) samples[from + k] -= 2 * (re[k] * cr[k] - im[k] * ci[k]);
    }
    free(dev); free(pulse); free(re); free(im); free(tmp); free(cr); free(ci);
}

bool ftx_decode_at(const float* samples, int num_samples, int rate, bool ft4, float start, float f0, int max_iterations,
                   ftx_message_t* message) {
    int n_sym = ft4 ? FT4_NN : FT8_NN, num_tones = ft4 ? 4 : 8;
    // Only the sync tones are known before decoding; align on those.
    uint8_t tones[FT4_NN] = {0};
    if (ft4) {
        for (int b = 0; b < 4; b++)
            for (int j = 0; j < 4; j++) tones[1 + 33 * b + j] = kFT4_Costas_pattern[b][j];
    } else {
        for (int b = 0; b < 3; b++)
            for (int j = 0; j < 7; j++) tones[36 * b + j] = kFT8_Costas_pattern[j];
    }
    // Decoding needs less precision than subtraction.
    ftx_alignment_t a = align(samples, num_samples, rate, tones, ft4, start, f0, 32, 32);
    symbols_t s = symbols(samples, num_samples, rate, tones, ft4);
    // Every tone of every symbol, unwindowed and symbol-aligned, so neighbours do not leak in.
    static float level[FT4_NN * 8];
    float top = -1e30f;
    for (int i = 0; i < n_sym; i++) {
        int from = a.at + i * s.sps;
        if (from < 0 || from + s.sps > num_samples) {
            for (int k = 0; k < num_tones; k++) level[i * num_tones + k] = -1e30f;
            continue;
        }
        const float* x[8];
        float freq[8], out[8];
        for (int k = 0; k < num_tones; k++) {
            x[k] = samples + from;
            freq[k] = a.f0 + k * s.spacing;
        }
        powers(x, NULL, s.sps, freq, num_tones, rate, out);
        for (int k = 0; k < num_tones; k++) {
            level[i * num_tones + k] = 10 * log10f(out[k] + 1e-30f);
            if (level[i * num_tones + k] > top) top = level[i * num_tones + k];
        }
    }
    // As a waterfall of one block per symbol and one bin per tone, in ft8_lib's 0.5 dB steps
    // with the strongest at 240, for its likelihoods, LDPC and CRC. Missing symbols are flat.
    static uint8_t mag[FT4_NN * 8];
    for (int i = 0; i < n_sym * num_tones; i++) {
        float v = level[i] < -1e29f ? 0 : 2 * (level[i] - top) + 240;
        mag[i] = v < 0 ? 0 : (uint8_t)v;
    }
    ftx_waterfall_t wf = {
        .max_blocks = n_sym, .num_blocks = n_sym, .num_bins = num_tones, .time_osr = 1, .freq_osr = 1,
        .mag = mag, .block_stride = num_tones, .protocol = ft4 ? FTX_PROTOCOL_FT4 : FTX_PROTOCOL_FT8,
    };
    ftx_candidate_t cand = {0};
    ftx_decode_status_t status;
    return ftx_decode_candidate(&wf, &cand, max_iterations, message, &status);
}
