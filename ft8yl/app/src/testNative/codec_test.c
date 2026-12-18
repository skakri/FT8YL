// Host test of the slot decoder on synthesized FT8 and FT4 in white noise: reported SNRs (referred
// to 2500 Hz, the FT8 convention) within 2 dB, a station under a stronger one found once the
// stronger is subtracted, and weak signals decoded from the audio when the waterfall fails.
// Built and run by digibrig-android/tests/ft8_codec.rs.
#include <math.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <common/monitor.h>
#include <ft8/constants.h>
#include <ft8/decode.h>
#include <ft8/encode.h>
#include <ft8/message.h>

#include "signal.h"
#include "slot.h"

enum { RATE = 12000, SLOT = 15 * RATE };

static unsigned long long seed = 0x9E3779B97F4A7C15ull;
static double uniform(void) {
    seed = seed * 6364136223846793005ull + 1442695040888963407ull;
    return ((seed >> 11) + 0.5) / 9007199254740992.0;
}
static double gaussian(void) { return sqrt(-2 * log(uniform())) * cos(2 * M_PI * uniform()); }

static bool lookup(ftx_callsign_hash_type_t type, uint32_t hash, char* callsign) {
    (void)type; (void)hash; (void)callsign;
    return false;
}
static void save(const char* callsign, uint32_t n22) { (void)callsign; (void)n22; }
static ftx_callsign_hash_interface_t hashes = {.lookup_hash = lookup, .save_hash = save};

typedef struct {
    bool ft4;
    uint8_t tones[FT4_NN];
    int num_tones, sps;
    float* wave;
} signal_t;

// Decode [samples] through the slot decoder, given [num_known] earlier decodes; return how many
// messages (kept in [out]), and store [text]'s SNR.
static ftx_slot_decode_t out[64];
static int decode_known(bool ft4, float* samples, const ftx_slot_params_t* params, const ftx_slot_decode_t* known,
                        int num_known, const char* text, bool* found, float* snr) {
    int osr = ft4 ? 4 : 2;
    monitor_config_t cfg = {.f_min = 100, .f_max = 3000, .sample_rate = RATE, .time_osr = osr, .freq_osr = osr,
                            .protocol = ft4 ? FTX_PROTOCOL_FT4 : FTX_PROTOCOL_FT8};
    monitor_t mon;
    monitor_init(&mon, &cfg);
    int n = ftx_decode_slot(&mon, samples, SLOT, RATE, ft4, params, known, num_known, out, 64);
    monitor_free(&mon);
    *found = false;
    for (int i = 0; i < n; i++) {
        char decoded[FTX_MAX_MESSAGE_LENGTH];
        ftx_message_offsets_t offsets;
        if (ftx_message_decode(&out[i].message, &hashes, decoded, &offsets) != FTX_MESSAGE_RC_OK || strcmp(decoded, text))
            continue;
        *found = true;
        *snr = out[i].snr;
    }
    return n;
}

static int decode(bool ft4, float* samples, const ftx_slot_params_t* params, const char* text, bool* found, float* snr) {
    return decode_known(ft4, samples, params, NULL, 0, text, found, snr);
}

// The app's Balanced depth, one pass: SNR is measured on the audio as received.
static const ftx_slot_params_t kOnePass = {.passes = 1, .retry_iterations = 60, .retry_limit = 0, .min_score = 3,
                                           .aligned_limit = 20};

static bool reported(const signal_t* m, const float* samples, const char* text, float* snr) {
    static float copy[SLOT];
    memcpy(copy, samples, sizeof(copy));
    ftx_slot_params_t params = kOnePass;
    params.min_score = m->ft4 ? 2 : 3;
    bool found;
    decode(m->ft4, copy, &params, text, &found, snr);
    return found;
}

static void make(signal_t* m, bool ft4, const char* text, float f0) {
    ftx_message_t msg;
    ftx_message_encode(&msg, &hashes, text);
    m->ft4 = ft4;
    m->num_tones = ft4 ? FT4_NN : FT8_NN;
    m->sps = (int)(0.5f + RATE * (ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD));
    if (ft4) ft4_encode(msg.payload, m->tones);
    else ft8_encode(msg.payload, m->tones);
    m->wave = calloc((m->num_tones + 2) * m->sps, sizeof(float));
    synth_gfsk(m->tones, m->num_tones, f0, ft4 ? 1.0f : 2.0f, ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD, RATE, m->wave);
}

// Add [m] at [snr] dB (2500 Hz reference) to noise of deviation sigma.
static void add(float* samples, const signal_t* m, float sigma, float snr, float at) {
    // Signal power a²/2, noise σ² over 6000 Hz: SNR = (a²/2) / (σ²·2500/6000).
    float a = sqrtf(2 * sigma * sigma * 2500.0f / 6000.0f * powf(10, snr / 10.0f));
    int from = (int)(at * RATE);
    for (int i = 0; i < m->num_tones * m->sps; i++) samples[from + i] += a * m->wave[i];
}

// A 4th-order Butterworth low-pass, as an SSB filter's upper edge: two biquads.
static void lowpass(float* x, int n, float cutoff) {
    const double q[2] = {0.5411961, 1.3065630};
    for (int stage = 0; stage < 2; stage++) {
        double w = 2 * M_PI * cutoff / RATE, alpha = sin(w) / (2 * q[stage]), cw = cos(w);
        double b0 = (1 - cw) / 2, b1 = 1 - cw, b2 = b0, a0 = 1 + alpha, a1 = -2 * cw, a2 = 1 - alpha;
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < n; i++) {
            double y = (b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0;
            x2 = x1; x1 = x[i]; y2 = y1; y1 = y;
            x[i] = (float)y;
        }
    }
}

static int check(const char* label, const signal_t* m, const char* text, const float* samples, int target,
                 float tolerance) {
    float snr = 0;
    bool decoded = reported(m, samples, text, &snr);
    bool ok = decoded && fabsf(snr - target) <= tolerance;
    printf("%-14s true %+3d dB  reported %+6.1f dB  %s\n", label, target, snr, decoded ? (ok ? "ok" : "WRONG") : "not decoded");
    return ok ? 0 : 1;
}

int main(void) {
    const char* text = "CQ YL3ASK KO26";
    const float sigma = 0.01f;
    static float samples[SLOT];
    int failures = 0;
    for (int ft4 = 0; ft4 <= 1; ft4++) {
        signal_t m;
        make(&m, ft4, text, 1503.3f);
        for (int target = ft4 ? -10 : -16; target <= 20; target += 2) {
            for (int i = 0; i < SLOT; i++) samples[i] = sigma * (float)gaussian();
            add(samples, &m, sigma, target, 0.537f);
            failures += check(ft4 ? "FT4" : "FT8", &m, text, samples, target, 2);
        }
        // A strong station just above (70 Hz for FT8, 120 Hz for the wider FT4) sits in the
        // bins the noise is taken from.
        signal_t other;
        make(&other, ft4, "CQ DL1ABC JO62", ft4 ? 1623.3f : 1573.3f);
        for (int i = 0; i < SLOT; i++) samples[i] = sigma * (float)gaussian();
        add(samples, &m, sigma, 0, 0.537f);
        add(samples, &other, sigma, 20, 0.612f);
        failures += check(ft4 ? "FT4 neighbour" : "FT8 neighbour", &m, text, samples, 0, 2);
        // Near the receiver's upper filter edge the noise falls off across the signal's
        // neighbourhood; the filter shapes signal and noise at its own frequency alike. Noise
        // measured beside the signal, on the slope, reads low there: up to 2.2 dB for FT4,
        // whose tones reach 62 Hz further into the roll-off.
        signal_t edge;
        make(&edge, ft4, text, 2700.0f);
        for (int target = 0; target <= 20; target += 10) {
            for (int i = 0; i < SLOT; i++) samples[i] = sigma * (float)gaussian();
            add(samples, &edge, sigma, target, 0.537f);
            lowpass(samples, SLOT, 2800.0f);
            failures += check(ft4 ? "FT4 band edge" : "FT8 band edge", &edge, text, samples, target, 3);
        }
        free(edge.wave);
        free(m.wave);
        free(other.wave);
    }

    // A station 20 Hz above a 20 dB stronger one, overlapping it: the waterfall cannot separate
    // them; once the strong one is decoded and subtracted, the second pass can.
    {
        signal_t strong, weak;
        make(&strong, false, "CQ DL1ABC JO62", 1500.0f);
        make(&weak, false, text, 1520.0f);
        for (int passes = 1; passes <= 2; passes++) {
            seed = 7;
            for (int i = 0; i < SLOT; i++) samples[i] = sigma * (float)gaussian();
            add(samples, &strong, sigma, 10, 0.5f);
            add(samples, &weak, sigma, -10, 0.62f);
            ftx_slot_params_t params = kOnePass;
            params.passes = passes;
            bool found;
            float snr;
            int n = decode(false, samples, &params, text, &found, &snr);
            bool ok = passes == 1 ? !found && n == 1 : found && n == 2;
            printf("masked station, %d pass%s: %d decoded, weak %s  %s\n", passes, passes == 1 ? "" : "es", n,
                   found ? "found" : "missed", ok ? "ok" : "WRONG");
            failures += !ok;
        }
        free(strong.wave);
        free(weak.wave);
    }

    // The app decodes the first 11.3 s early (Fast, the rest zero) and the whole slot at the end.
    // Given the early decodes, the final measures and subtracts them before its first pass, so
    // one pass finds the station masked by the strong one, which one pass alone cannot.
    {
        signal_t strong, weak;
        make(&strong, false, "CQ DL1ABC JO62", 1500.0f);
        make(&weak, false, text, 1520.0f);
        static float audio[SLOT];
        seed = 7;
        for (int i = 0; i < SLOT; i++) audio[i] = sigma * (float)gaussian();
        add(audio, &strong, sigma, 10, 0.5f);
        add(audio, &weak, sigma, -10, 0.62f);
        memcpy(samples, audio, sizeof(audio));
        memset(samples + 11300 * RATE / 1000, 0, (SLOT - 11300 * RATE / 1000) * sizeof(float));
        ftx_slot_params_t fast = {.passes = 1, .retry_iterations = 64, .retry_limit = 32, .min_score = 3};
        bool found;
        float snr;
        int early = decode(false, samples, &fast, text, &found, &snr);
        static ftx_slot_decode_t known[64];
        memcpy(known, out, early * sizeof(known[0]));
        memcpy(samples, audio, sizeof(audio));
        int n = decode_known(false, samples, &kOnePass, known, early, text, &found, &snr);
        bool ok = early == 1 && n == 2 && found && fabsf(snr + 10) <= 2;
        printf("early decode %d, final with it: %d decoded, masked station %s at %+.1f dB  %s\n", early, n,
               found ? "found" : "missed", snr, ok ? "ok" : "WRONG");
        failures += !ok;
        free(strong.wave);
        free(weak.wave);
    }

    // At -19 dB, off the waterfall's time and frequency grid: decoding from the audio at the
    // signal's own alignment finds more than the waterfall's smeared symbols do.
    {
        signal_t m;
        make(&m, false, text, 1503.1f);
        int got[2] = {0};
        for (int trial = 0; trial < 20; trial++)
            for (int aligned = 0; aligned <= 1; aligned++) {
                seed = 1000 + trial;
                for (int i = 0; i < SLOT; i++) samples[i] = sigma * (float)gaussian();
                add(samples, &m, sigma, -19, 0.5f + 37.0f * trial / RATE);
                ftx_slot_params_t params = kOnePass;
                params.aligned_limit = aligned ? 20 : 0;
                bool found;
                float snr;
                decode(false, samples, &params, text, &found, &snr);
                got[aligned] += found;
            }
        bool ok = got[1] >= got[0] + 5;
        printf("-19 dB: waterfall %d/20, with retries from the audio %d/20  %s\n", got[0], got[1], ok ? "ok" : "WRONG");
        failures += !ok;
        free(m.wave);
    }
    return failures ? 1 : 0;
}
