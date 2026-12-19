// One 12 kHz mono slot per process. No Android, network, or radio dependencies.
#include <math.h>
#include <ft8/constants.h>
#include <ft8/encode.h>
#ifdef PCM_BENCH
#include "pcm.h"
#else
#include "roundtrip.h"
#endif
#include "signal.h"
#include "slot.h"

enum { MAX_RESULTS = 256 };
static float audio[MAX_SAMPLES], work[MAX_SAMPLES];

static void result(const char *kind, const ftx_message_t *msg, float snr, float time, float freq) {
    printf("%s ", kind);
    for (int i = 0; i < FTX_PAYLOAD_LENGTH_BYTES; ++i) printf("%02x", msg->payload[i]);
    printf(" %.4f %.5f %.3f\n", snr, time, freq);
}

static uint64_t state;
static double uniform(void) {
    state = state * 6364136223846793005ULL + 1442695040888963407ULL;
    return ((state >> 11) + 0.5) / 9007199254740992.0;
}

static void synthesize(int n, bool ft4, int seed) {
    state = seed;
    const double sigma = 0.03;
    for (int i = 0; i < n; i++) {
        double u = uniform();
        audio[i] = sigma * sqrt(-2 * log(u)) * cos(2 * M_PI * uniform());
    }
    const int count = ft4 ? FT4_NN : FT8_NN;
    const float period = ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD;
    const int length = count * lroundf(period * RATE);
    for (int i = 0; i < 8; ++i) {
        // Rotate levels through the passband, with an independent offset for each signal.
        const int levels[] = {-21, -19, -17, -15, -12, -9, -4, 6};
        int snr = levels[(i + seed) % 8];
        float f0 = 300 + 320 * i + 80 * uniform();
        int at = RATE * ((ft4 ? 0.12 : 0.35) + 0.28 * uniform());
        char text[32];
        snprintf(text, sizeof(text), "CQ K%dABC FN31", i + 1);
        ftx_message_t msg = {0};
        if (ftx_message_encode(&msg, NULL, text) != FTX_MESSAGE_RC_OK || at + length > n) exit(2);
        uint8_t tones[FT4_NN];
        if (ft4) ft4_encode(msg.payload, tones);
        else ft8_encode(msg.payload, tones);
        static float wave[MAX_SAMPLES];
        memset(wave, 0, sizeof(wave));
        synth_gfsk(tones, count, f0, ft4 ? 1 : 2, period, RATE, wave);
        double gain = sigma * sqrt(2 * 2500.0 / (RATE / 2) * pow(10, snr / 10.0));
        for (int j = 0; j < length; j++) audio[at + j] += gain * wave[j];
        result("truth", &msg, snr, (float)at / RATE, f0);
    }
    for (int i = 0; i < n; i++) {
        if (fabs(audio[i]) >= 1) exit(3);
        pcm[i] = lrintf(audio[i] * 32768);
    }
}

static void decode_slot(int n, bool ft4) {
    // Match FT8SignalListener's Fast preview and the JNI Balanced final pass.
    int osr = ft4 ? 4 : 2;
    monitor_config_t cfg = {.f_min = 100, .f_max = 3000, .sample_rate = RATE,
        .time_osr = osr, .freq_osr = osr, .protocol = ft4 ? FTX_PROTOCOL_FT4 : FTX_PROTOCOL_FT8};
    ftx_slot_params_t fast = {.passes = 1, .retry_iterations = 64, .retry_limit = 32,
        .min_score = 3, .crowded_min_score = 10};
    ftx_slot_params_t balanced = {.passes = 2, .retry_iterations = 60,
        .min_score = ft4 ? 2 : 3, .aligned_limit = 20};
    ftx_slot_decode_t early[MAX_RESULTS], final[MAX_RESULTS];
    for (int i = 0; i < n; i++) audio[i] = pcm[i] / 32768.f;
    monitor_t mon;
    monitor_init(&mon, &cfg);
    int known = 0;
    if (!ft4) {
        memcpy(work, audio, n * sizeof(float));
        known = ftx_decode_slot(&mon, work, 1130 * FRAME, RATE, false, &fast, NULL, 0, early, MAX_RESULTS);
        monitor_reset(&mon);
    }
    int total = ftx_decode_slot(&mon, audio, n, RATE, ft4, &balanced, early, known, final, MAX_RESULTS);
    monitor_free(&mon);
    for (int i = 0; i < total; ++i)
        result("found", &final[i].message, final[i].snr, final[i].time, final[i].freq);
}

int main(int argc, char **argv) {
#ifdef PCM_BENCH
    if (argc == 1) return puts(LZ4_versionString()) < 0;
#else
    if (argc == 1) return puts(opus_get_version_string()) < 0;
#endif
    if (argc != 5) return 1;
    bool ft4 = atoi(argv[1]);
    int n = ft4 ? 590 * FRAME : MAX_SAMPLES;
    int seed = atoi(argv[2]);
    if (seed) synthesize(n, ft4, seed);
    else if (fread(pcm, sizeof(short), n, stdin) != (size_t)n) return 1;
#ifdef PCM_BENCH
    replay(n, argv[3]);
#else
    int kbps = atoi(argv[4]);
    if (kbps) roundtrip(n, !strcmp(argv[3], "music") ? OPUS_APPLICATION_AUDIO :
                        OPUS_APPLICATION_RESTRICTED_LOWDELAY, kbps);
#endif
    decode_slot(n, ft4);
    return 0;
}
