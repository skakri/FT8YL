// Source replacement for the prebuilt FT8TW libft8tw.so (beta 26.0406).
//
// The JNI names, Java field contract and numeric behaviour follow the shipped
// binary, reconstructed from its disassembly. It links unmodified
// kgoba/ft8_lib, built with -O3 -ffast-math like the original. Quirks Java can
// observe are kept; memory-safety bugs of the original are noted where fixed.
#include <common/common.h>
#include <common/monitor.h>
#include <fft/kiss_fft.h>
#include <fft/kiss_fftr.h>
#include <ft8/constants.h>
#include <ft8/decode.h>
#include <ft8/encode.h>
#include <ft8/message.h>
#include <ft8/text.h>

#include <android/log.h>
#include <jni.h>
#include <math.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define TAG "ft8tw"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// Exported data kept for symbol parity with the original library.
const int kMax_candidates = 300;
const int kMax_decoded_messages = 256;
const int kFreq_osr = 2;
const int kTime_osr = 2;
int sample_rate = 12000;

// ---------------------------------------------------------------------------
// Callsign hash table (ft8_lib demo/decode_ft8.c, enlarged to 550 entries).
// FT8YL's libft8yl_callsigns replaces hash_if's callbacks in its JNI_OnLoad.

#define CALLSIGN_HASHTABLE_SIZE 550

static struct {
    char callsign[12];
    uint32_t hash; // 8 MSBs: age, 22 LSBs: hash
} callsign_hashtable[CALLSIGN_HASHTABLE_SIZE];
static int callsign_hashtable_size;

void hashtable_init(void) {
    callsign_hashtable_size = 0;
    memset(callsign_hashtable, 0, sizeof(callsign_hashtable));
}

void hashtable_cleanup(uint8_t max_age) {
    for (int i = 0; i < CALLSIGN_HASHTABLE_SIZE; ++i) {
        if (callsign_hashtable[i].callsign[0] == '\0') continue;
        uint8_t age = (uint8_t)(callsign_hashtable[i].hash >> 24);
        if (age > max_age) {
            callsign_hashtable[i].callsign[0] = '\0';
            callsign_hashtable[i].hash = 0;
            callsign_hashtable_size--;
        } else {
            callsign_hashtable[i].hash = (((uint32_t)age + 1u) << 24) | (callsign_hashtable[i].hash & 0x3FFFFFu);
        }
    }
}

void hashtable_add(const char* callsign, uint32_t hash) {
    uint16_t hash10 = (hash >> 12) & 0x3FFu;
    int i = (hash10 * 23) % CALLSIGN_HASHTABLE_SIZE;
    while (callsign_hashtable[i].callsign[0] != '\0') {
        if ((callsign_hashtable[i].hash & 0x3FFFFFu) == hash && strcmp(callsign_hashtable[i].callsign, callsign) == 0) {
            callsign_hashtable[i].hash = hash; // reset age
            return;
        }
        i = (i + 1) % CALLSIGN_HASHTABLE_SIZE;
    }
    callsign_hashtable_size++;
    strncpy(callsign_hashtable[i].callsign, callsign, 11);
    callsign_hashtable[i].callsign[11] = '\0';
    callsign_hashtable[i].hash = hash;
}

bool hashtable_lookup(ftx_callsign_hash_type_t hash_type, uint32_t hash, char* callsign) {
    uint8_t shift = hash_type == FTX_CALLSIGN_HASH_10_BITS ? 12 : (hash_type == FTX_CALLSIGN_HASH_12_BITS ? 10 : 0);
    uint16_t hash10 = (hash >> (12 - shift)) & 0x3FFu;
    int i = (hash10 * 23) % CALLSIGN_HASHTABLE_SIZE;
    while (callsign_hashtable[i].callsign[0] != '\0') {
        if (((callsign_hashtable[i].hash & 0x3FFFFFu) >> shift) == hash) {
            strcpy(callsign, callsign_hashtable[i].callsign);
            return true;
        }
        i = (i + 1) % CALLSIGN_HASHTABLE_SIZE;
    }
    callsign[0] = '\0';
    return false;
}

ftx_callsign_hash_interface_t hash_if = {
    .lookup_hash = hashtable_lookup,
    .save_hash = hashtable_add,
};

// ---------------------------------------------------------------------------
// Callsign hashing helpers exported by the original library.

static bool callsign_n58(const char* callsign, uint64_t* n58_out) {
    uint64_t n58 = 0;
    int i = 0;
    while (callsign[i] != '\0' && i < 11) {
        int j = nchar(callsign[i], FT8_CHAR_TABLE_ALPHANUM_SPACE_SLASH);
        if (j < 0) return false;
        n58 = 38 * n58 + j;
        i++;
    }
    for (; i < 11; i++) n58 *= 38;
    *n58_out = n58 * 47055833459ull;
    return true;
}

// ft8_lib's static save_callsign(), without the n22/n12/n10 outputs.
bool ftx_callsign_save(const ftx_callsign_hash_interface_t* hif, const char* callsign) {
    uint64_t n;
    if (!callsign_n58(callsign, &n)) return false;
    if (hif != NULL) hif->save_hash(callsign, (uint32_t)(n >> 42));
    return true;
}

// The same hash without a callback. On a bad character n12 and n10 become 0
// and n22 is left alone, as in the original.
bool call_save_callsign_for_jni(const char* callsign, uint32_t* n22, uint32_t* n12, uint32_t* n10) {
    uint64_t n;
    if (!callsign_n58(callsign, &n)) {
        *n12 = 0;
        *n10 = 0;
        return false;
    }
    if (n22 != NULL) *n22 = (uint32_t)(n >> 42);
    *n12 = (uint32_t)(n >> 52);
    *n10 = (uint32_t)(n >> 54);
    return true;
}

// Unused string hashes (h = h * 31 + c) exported by the original library.
static uint32_t string_hash(const char* s) {
    uint32_t h = 0;
    for (; *s; s++) h = h * 31 + (uint8_t)*s;
    return h;
}
uint32_t ftx_hash_callsign_22(const char* s) { return string_hash(s) & 0x3FFFFF; }
uint32_t ftx_hash_callsign_12(const char* s) { return string_hash(s) & 0xFFF; }
uint32_t ftx_hash_callsign_10(const char* s) { return string_hash(s) & 0x3FF; }

// ---------------------------------------------------------------------------
// GFSK synthesis (ft8_lib demo/gen_ft8.c with heap buffers).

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
    LOGD("synthesising at %d Hz", signal_rate);

    float* dphi = calloc(n_wave + 2 * n_spsym, sizeof(float));
    if (dphi == NULL) {
        fprintf(stderr, "calloc failed for dphi!\n");
        return;
    }
    for (int i = 0; i < n_wave + 2 * n_spsym; ++i) dphi[i] = 2 * M_PI * f0 / signal_rate;

    float* pulse = calloc(3 * n_spsym, sizeof(float));
    if (pulse == NULL) {
        fprintf(stderr, "calloc failed for pulse!\n");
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

// ---------------------------------------------------------------------------
// Linear resampling. The channels argument of the JNI wrappers is ignored.

static float lerp_at(float pos, float a, float b) { return a + (b - a) * (pos - truncf(pos)); }

float* linear_resample(const int16_t* in, int n_in, int in_rate, int out_rate, int* n_out) {
    float ratio = (float)out_rate / (float)in_rate;
    int n = (int)(ratio * n_in);
    *n_out = n;
    float* out = malloc((size_t)n * sizeof(float));
    for (int i = 0; i < n; i++) {
        float pos = i / ratio;
        int idx = (int)pos;
        float a = idx < n_in ? in[idx] : 0;
        float b = idx + 1 < n_in ? in[idx + 1] : 0;
        out[i] = lerp_at(pos, a, b) * (1.0f / 32768.0f);
    }
    return out;
}

JNIEXPORT jfloatArray JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_get32Resample16(
    JNIEnv* env, jclass cls, jshortArray data, jint in_rate, jint out_rate, jint channels) {
    (void)cls;
    (void)channels;
    jsize n_in = (*env)->GetArrayLength(env, data);
    jshort* in = (*env)->GetShortArrayElements(env, data, NULL);
    int n;
    float* out = linear_resample(in, n_in, in_rate, out_rate, &n);
    (*env)->ReleaseShortArrayElements(env, data, in, 0);
    jfloatArray result = (*env)->NewFloatArray(env, n);
    (*env)->SetFloatArrayRegion(env, result, 0, n, out);
    free(out);
    return result;
}

JNIEXPORT jbyteArray JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_get8Resample32(
    JNIEnv* env, jclass cls, jfloatArray data, jint in_rate, jint out_rate, jint channels) {
    (void)cls;
    (void)channels;
    jsize n_in = (*env)->GetArrayLength(env, data);
    jfloat* in = (*env)->GetFloatArrayElements(env, data, NULL);
    float ratio = (float)out_rate / (float)in_rate;
    int n = (int)(ratio * n_in);
    uint8_t* out = malloc((size_t)n);
    for (int i = 0; i < n; i++) {
        float pos = i / ratio;
        int idx = (int)pos;
        float a = idx < n_in ? in[idx] : 0;
        float b = idx + 1 < n_in ? in[idx + 1] : 0;
        float v = fmaxf(fminf(lerp_at(pos, a, b), 1.0f), -1.0f);
        int s = (int)(v * 127.5f + 127.5f);
        out[i] = (uint8_t)(s < 255 ? (s > 0 ? s : 0) : 255);
    }
    (*env)->ReleaseFloatArrayElements(env, data, in, 0);
    jbyteArray result = (*env)->NewByteArray(env, n);
    (*env)->SetByteArrayRegion(env, result, 0, n, (const jbyte*)out);
    free(out);
    return result;
}

// ---------------------------------------------------------------------------
// Spectrum for the waterfall view. State persists between calls.

static struct {
    int n;
    float* window;
    float* frame;
    kiss_fftr_cfg cfg;
    kiss_fft_cpx* spectrum;
    float* db;
    float* floor; // per-bin noise floor for denoise mode
} fft_state;
static float fft_peak = -60.0f;

static float fast_db(float re, float im) {
    float p = 1e-12f + re * re + im * im;
    uint32_t bits;
    memcpy(&bits, &p, sizeof(bits));
    return (float)bits * 0x1.815182p-22f + -0x1.7e22b6p+8f; // about 10*log10(p)
}

static bool fft_state_alloc(int n) {
    free(fft_state.cfg);
    free(fft_state.frame);
    free(fft_state.spectrum);
    free(fft_state.db);
    free(fft_state.floor);
    free(fft_state.window);
    int half = n / 2;
    fft_state.cfg = kiss_fftr_alloc(n, 0, NULL, NULL);
    fft_state.frame = malloc((size_t)n * sizeof(float));
    fft_state.spectrum = malloc((size_t)(half + 1) * sizeof(kiss_fft_cpx));
    fft_state.db = malloc((size_t)half * sizeof(float));
    fft_state.floor = malloc((size_t)half * sizeof(float));
    fft_state.window = malloc((size_t)n * sizeof(float));
    if (!fft_state.cfg || !fft_state.frame || !fft_state.spectrum || !fft_state.db || !fft_state.floor || !fft_state.window)
        return false;
    for (int k = 0; k < half; k++) fft_state.floor[k] = -90.0f;
    for (int i = 0; i < n; i++) fft_state.window[i] = 0.5f - 0.5f * cosf(2 * (float)M_PI * i / (float)(n - 1));
    fft_state.n = n;
    fft_peak = -60.0f;
    return true;
}

JNIEXPORT void JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_getFFTDataInt(
    JNIEnv* env, jclass cls, jfloatArray data, jintArray fft, jboolean denoise) {
    (void)cls;
    if (data == NULL || fft == NULL) return;
    jsize n = (*env)->GetArrayLength(env, data);
    jsize n_out = (*env)->GetArrayLength(env, fft);
    int half = n / 2;
    if (n < 1 || n_out < half) return;
    float* in = (*env)->GetPrimitiveArrayCritical(env, data, NULL);
    jint* out = (*env)->GetPrimitiveArrayCritical(env, fft, NULL);
    if (in == NULL || out == NULL) {
        if (in != NULL) (*env)->ReleasePrimitiveArrayCritical(env, data, in, 0);
        if (out != NULL) (*env)->ReleasePrimitiveArrayCritical(env, fft, out, 0);
        return;
    }
    if ((fft_state.window == NULL || fft_state.n != n) && !fft_state_alloc(n)) goto done;

    for (int i = 0; i < n; i++) fft_state.frame[i] = in[i] * fft_state.window[i];
    kiss_fftr(fft_state.cfg, fft_state.frame, fft_state.spectrum);

    float max_db = -1e9f;
    for (int k = 0; k < half; k++) {
        float db = fast_db(fft_state.spectrum[k].r, fft_state.spectrum[k].i);
        fft_state.db[k] = db;
        max_db = fmaxf(db, max_db);
    }
    fft_peak = max_db > fft_peak ? max_db : fft_peak * 0.9f + max_db * 0.1f;
    if (n < 2) goto done;

    float lo = fft_peak + -36.0f;
    const float scale = 254.0f / 36.0f;
    if (denoise) {
        float suppressed = fft_peak + -136.0f;
        for (int k = 0; k < half; k++) {
            float db = fft_state.db[k];
            float nf = fft_state.floor[k];
            nf = db < nf ? nf * 0.8f + db * 0.2f : nf * 0.99f + db * 0.01f;
            fft_state.floor[k] = nf;
            if (db < nf + 8.0f) db = suppressed;
            float v = (db - lo) * scale;
            if (v < 100.0f) v = 0;
            out[k] = (jint)fminf(v, 254.0f);
        }
    } else {
        for (int k = 0; k < half; k++) {
            float v = (fft_state.db[k] - lo) * scale;
            if (v < 15.0f) v = 0;
            out[k] = (jint)fminf(v, 254.0f);
        }
    }
done:
    (*env)->ReleasePrimitiveArrayCritical(env, data, in, 0);
    (*env)->ReleasePrimitiveArrayCritical(env, fft, out, 0);
}

// No Java declaration binds this export; it is kept for symbol parity.
JNIEXPORT void JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_getFFTDataIntDeNoisex(
    JNIEnv* env, jclass cls, jfloatArray data, jintArray fft) {
    (void)cls;
    jsize n = (*env)->GetArrayLength(env, data);
    jfloat* in = (*env)->GetFloatArrayElements(env, data, NULL);
    jint* out = (*env)->GetIntArrayElements(env, fft, NULL);
    if (in == NULL || out == NULL) return;
    kiss_fft_cfg cfg = kiss_fft_alloc(n, 0, NULL, NULL);
    if (cfg != NULL) {
        kiss_fft_cpx* cin = malloc((size_t)n * sizeof(kiss_fft_cpx));
        kiss_fft_cpx* cout = malloc((size_t)n * sizeof(kiss_fft_cpx));
        for (int i = 0; i < n; i++) cin[i] = (kiss_fft_cpx){ in[i], 0 };
        kiss_fft(cfg, cin, cout);
        int half = n / 2;
        float* mag = malloc((size_t)(half > 0 ? half : 1) * sizeof(float));
        float sum = 0;
        for (int k = 0; k < half; k++) {
            mag[k] = sqrtf(cout[k].r * cout[k].r + cout[k].i * cout[k].i);
            sum += mag[k];
        }
        if (n >= 2) {
            float threshold = 2 * sum / half;
            for (int k = 0; k < half; k++) {
                float v = mag[k] < threshold ? 0 : fminf(fmaxf(log10f(mag[k] + 1e-6f) * 200.0f + -100.0f, 0), 254.0f);
                out[k] = (jint)v * 10;
            }
        }
        free(mag);
        free(cin);
        free(cout);
        free(cfg);
    }
    (*env)->ReleaseFloatArrayElements(env, data, in, 0);
    (*env)->ReleaseIntArrayElements(env, fft, out, 0);
}

// ---------------------------------------------------------------------------
// Message helpers.

static bool is_callsign(const char* s) {
    for (int i = 0; i < 12; i++) {
        char c = s[i];
        if (c == '\0') return i >= 3;
        if (!((c >= 'A' && c <= 'Z') || c == '-' || (c >= '/' && c <= '9'))) return false;
    }
    return s[12] == '\0';
}

static bool is_grid(const char* s) {
    size_t len = strlen(s);
    if (len != 4 && len != 6) return false;
    if (s[0] < 'A' || s[0] > 'R' || s[1] < 'A' || s[1] > 'R') return false;
    if (s[2] < '0' || s[2] > '9' || s[3] < '0' || s[3] > '9') return false;
    return len == 4 || (s[4] >= 'A' && s[4] <= 'X' && s[5] >= 'A' && s[5] <= 'X');
}

// Splits decoded text for message types without field decoding. Outside the
// CQ/QRZ case the first callsign goes to the second output, as before.
static void split_text(const char* text, char* first, char* second, char* extra) {
    char buf[35];
    char* tokens[16];
    int n = 0;
    extra[0] = second[0] = first[0] = '\0';
    strncpy(buf, text, 34);
    buf[34] = '\0';
    for (char* p = buf; *p; p++)
        if (*p >= 'a' && *p <= 'z') *p ^= 0x20;
    char* save;
    for (char* t = strtok_r(buf, " ", &save); t != NULL && n < 16; t = strtok_r(NULL, " ", &save)) tokens[n++] = t;
    if (n == 0) return;

    if (strcmp(tokens[0], "CQ") == 0 || strcmp(tokens[0], "QRZ") == 0) {
        strcpy(first, tokens[0]);
        for (int i = 1; i < n; i++) {
            if (is_callsign(tokens[i]) && second[0] == '\0') strcpy(second, tokens[i]);
            if (is_grid(tokens[i]) && extra[0] == '\0') strcpy(extra, tokens[i]);
        }
        return;
    }
    char calls[2][16] = { { 0 } };
    int found = 0;
    for (int i = 0; i < n; i++) {
        if (is_grid(tokens[i]) && extra[0] == '\0') strcpy(extra, tokens[i]);
        if (is_callsign(tokens[i]) && found < 2) strcpy(calls[found++], tokens[i]);
    }
    if (found > 0) strcpy(second, calls[0]);
    if (found > 1) strcpy(first, calls[1]);
}

// ---------------------------------------------------------------------------
// FT8/FT4 decoding.

typedef struct {
    int i3, n3;
    char to[14];
    char from[14];
    char extra[8 + 18]; // telemetry hex overflowed into snr in the original
    float snr, freq, time;
    int rc; // only rc == 0 is returned to Java
} decode_result_t;

enum { MAX_RESULTS = 256, DECODED_SLOTS = 256, RC_HIDDEN = 6 };

static pthread_mutex_t decode_lock = PTHREAD_MUTEX_INITIALIZER;
static jclass result_class;
static jmethodID result_ctor;
static jfieldID f_i3, f_n3, f_to, f_from, f_grid, f_snr, f_time, f_freq;
static monitor_t mon;
static monitor_config_t mon_cfg;
static bool mon_ready, hashtable_ready;
static int decode_calls;

// Start-time hypotheses in seconds, one decoding pass each.
static const float kFT8_fast[] = { 0.7f };
static const float kFT8_normal[] = { 0.5f, 0.7f, 0.9f };
static const float kFT8_deep[] = { 0.3f, 0.5f, 0.7f, 0.9f, 1.1f, 1.3f };
static const float kFT4_fast[] = { 0.25f, 0.35f, 0.45f };
static const float kFT4_normal[] = { 0.1f, 0.2f, 0.3f, 0.4f, 0.5f };
static const float kFT4_deep[] = { 0.0f, 0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f };

static void cache_fields(JNIEnv* env) {
    jclass local = (*env)->FindClass(env, "com/bg7yoz/ft8cn/Ft8DecodedMessage");
    result_class = (*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);
    result_ctor = (*env)->GetMethodID(env, result_class, "<init>", "()V");
    f_i3 = (*env)->GetFieldID(env, result_class, "i3", "I");
    f_n3 = (*env)->GetFieldID(env, result_class, "n3", "I");
    f_time = (*env)->GetFieldID(env, result_class, "time_sec", "F");
    f_to = (*env)->GetFieldID(env, result_class, "callsignTo", "Ljava/lang/String;");
    f_from = (*env)->GetFieldID(env, result_class, "callsignFrom", "Ljava/lang/String;");
    f_grid = (*env)->GetFieldID(env, result_class, "maidenGrid", "Ljava/lang/String;");
    f_snr = (*env)->GetFieldID(env, result_class, "snr", "I");
    f_freq = (*env)->GetFieldID(env, result_class, "freq_hz", "F");
}

static void save_split_calls(decode_result_t* r) {
    if (is_callsign(r->to)) ftx_callsign_save(&hash_if, r->to);
    if (is_callsign(r->from)) ftx_callsign_save(&hash_if, r->from);
}

// Fills r and returns its rc. Only standard and nonstandard-call messages
// reach Java; other types still feed the callsign hash table.
static int unpack_result(const ftx_message_t* msg, decode_result_t* r) {
    char text[FTX_MAX_MESSAGE_LENGTH];
    ftx_message_offsets_t offsets;
    ftx_field_t fields[FTX_MAX_MESSAGE_FIELDS];
    int rc;

    r->to[0] = r->from[0] = r->extra[0] = '\0';
    r->i3 = r->n3 = 0;
    switch (ftx_message_get_type(msg)) {
        case FTX_MESSAGE_TYPE_TELEMETRY:
            ftx_message_decode_telemetry_hex(msg, r->extra);
            return RC_HIDDEN;
        case FTX_MESSAGE_TYPE_STANDARD:
            r->i3 = 1;
            rc = ftx_message_decode_std(msg, &hash_if, r->to, r->from, r->extra, fields);
            if (rc == 0) return 0;
            LOGD("standard message did not unpack (rc=%d); trying non-standard call", rc);
            // fall through
        case FTX_MESSAGE_TYPE_NONSTD_CALL:
            r->i3 = 4;
            r->n3 = 0;
            rc = ftx_message_decode_nonstd(msg, &hash_if, r->to, r->from, r->extra, fields);
            if (rc == 0) return 0;
            r->i3 = r->n3 = 0;
            if (ftx_message_decode(msg, &hash_if, text, &offsets) == FTX_MESSAGE_RC_OK) {
                split_text(text, r->to, r->from, r->extra);
                save_split_calls(r);
            }
            return rc;
        default:
            if (ftx_message_decode(msg, &hash_if, text, &offsets) == FTX_MESSAGE_RC_OK) {
                split_text(text, r->to, r->from, r->extra);
                save_split_calls(r);
            }
            return RC_HIDDEN;
    }
}

static jstring new_string(JNIEnv* env, const char* s) { return (*env)->NewStringUTF(env, s[0] ? s : ""); }

JNIEXPORT jobjectArray JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_decodeFromVoice(
    JNIEnv* env, jclass cls, jobject voice, jint max, jint mode, jboolean is_ft4) {
    (void)cls;
    pthread_mutex_lock(&decode_lock);
    const float* samples = (*env)->GetDirectBufferAddress(env, voice);
    jlong capacity = (*env)->GetDirectBufferCapacity(env, voice);
    if (samples == NULL || capacity <= 0) {
        LOGD("addr == NULL || capBytes <= 0");
        pthread_mutex_unlock(&decode_lock);
        return NULL;
    }
    if (result_class == NULL) cache_fields(env);
    if (max > MAX_RESULTS) max = MAX_RESULTS; // the original overflowed here

    bool ft4 = is_ft4 == JNI_TRUE;
    int num_samples = (int)(capacity / 4);
    int osr = ft4 ? 4 : 2;
    monitor_config_t cfg = {
        .f_min = 100,
        .f_max = 3000,
        .sample_rate = sample_rate,
        .time_osr = osr,
        .freq_osr = osr,
        .protocol = ft4 ? FTX_PROTOCOL_FT4 : FTX_PROTOCOL_FT8,
    };
    if (mon_ready && memcmp(&cfg, &mon_cfg, sizeof(cfg)) == 0) {
        monitor_reset(&mon);
    } else {
        if (mon_ready) monitor_free(&mon);
        monitor_init(&mon, &cfg);
        mon_cfg = cfg;
        mon_ready = true;
    }
    if (!hashtable_ready) {
        hashtable_init();
        hashtable_ready = true;
    }
    for (int pos = 0; pos + mon.block_size <= num_samples; pos += mon.block_size) monitor_process(&mon, samples + pos);

    const float* offsets;
    int passes, retry_iterations, retry_limit;
    int min_score = ft4 ? 2 : 3;
    if (mode == 0) {
        offsets = ft4 ? kFT4_fast : kFT8_fast;
        passes = ft4 ? 3 : 1;
        retry_iterations = ft4 ? 80 : 64;
        retry_limit = ft4 ? 64 : 32;
        min_score = ft4 ? 1 : 3;
    } else if (mode == 2) {
        offsets = ft4 ? kFT4_deep : kFT8_deep;
        passes = ft4 ? 7 : 6;
        retry_iterations = 160;
        retry_limit = 48;
    } else {
        offsets = ft4 ? kFT4_normal : kFT8_normal;
        passes = ft4 ? 5 : 3;
        retry_iterations = 160;
        retry_limit = 96;
    }
    int crowded_min_score = ft4 ? 4 : 10;

    ftx_candidate_t* candidates = malloc(kMax_candidates * sizeof(ftx_candidate_t));
    decode_result_t* results = malloc(MAX_RESULTS * sizeof(decode_result_t));
    int num_results = 0;
    for (int pass = 0; pass < passes; pass++) {
        float start_offset = offsets[pass];
        int n = ftx_find_candidates(&mon.wf, kMax_candidates, candidates, min_score);
        if (mode == 0 && n > 80) n = ftx_find_candidates(&mon.wf, kMax_candidates, candidates, crowded_min_score);

        ftx_message_t decoded[DECODED_SLOTS];
        ftx_message_t* slots[DECODED_SLOTS] = { NULL };
        for (int i = 0; i < n && num_results < max; i++) {
            const ftx_candidate_t* cand = &candidates[i];
            ftx_message_t msg;
            ftx_decode_status_t status;
            if (!ftx_decode_candidate(&mon.wf, cand, 12, &msg, &status)) {
                if (i >= retry_limit && cand->score < 30) continue;
                if (!ftx_decode_candidate(&mon.wf, cand, retry_iterations, &msg, &status)) continue;
            }
            int slot = msg.hash & 0xFF;
            bool duplicate = false;
            while (slots[slot] != NULL) {
                if (slots[slot]->hash == msg.hash && memcmp(slots[slot]->payload, msg.payload, sizeof(msg.payload)) == 0) {
                    duplicate = true;
                    break;
                }
                slot = (slot + 1) & 0xFF;
            }
            if (duplicate || ftx_message_get_type(&msg) == FTX_MESSAGE_TYPE_UNKNOWN) continue;
            decoded[slot] = msg;
            slots[slot] = &decoded[slot];

            float snr = cand->score >= 1 ? fmaxf(fminf(logf(cand->score) * 0x1.d6008p+2f + -0x1.ee8e0cp+4f, 15.0f), -30.0f) : -30.0f;
            decode_result_t* r = &results[num_results++];
            r->rc = unpack_result(&msg, r);
            r->snr = snr;
            r->freq = ((float)cand->freq_sub / mon.wf.freq_osr + (float)(mon.min_bin + cand->freq_offset)) / mon.symbol_period;
            r->time = ((float)cand->time_sub / mon.wf.time_osr + (float)cand->time_offset) * mon.symbol_period - start_offset;
        }
    }

    int visible = 0;
    for (int i = 0; i < num_results; i++)
        if (results[i].rc == 0) visible++;
    jobjectArray array = (*env)->NewObjectArray(env, visible, result_class, NULL);
    int out = 0;
    for (int i = 0; array != NULL && i < num_results; i++) {
        const decode_result_t* r = &results[i];
        if (r->rc != 0) continue; // hidden message types
        jobject obj = (*env)->NewObject(env, result_class, result_ctor);
        if (obj == NULL) {
            LOGE("could not allocate a decoded message object");
            continue;
        }
        jstring to = new_string(env, r->to);
        jstring from = new_string(env, r->from);
        jstring grid = new_string(env, r->extra);
        (*env)->SetIntField(env, obj, f_i3, r->i3);
        (*env)->SetIntField(env, obj, f_n3, r->n3);
        (*env)->SetObjectField(env, obj, f_to, to);
        (*env)->SetObjectField(env, obj, f_from, from);
        (*env)->SetObjectField(env, obj, f_grid, grid);
        (*env)->SetIntField(env, obj, f_snr, (jint)r->snr);
        (*env)->SetFloatField(env, obj, f_time, r->time);
        (*env)->SetFloatField(env, obj, f_freq, r->freq);
        (*env)->SetObjectArrayElement(env, array, out++, obj);
        (*env)->DeleteLocalRef(env, from);
        (*env)->DeleteLocalRef(env, to);
        (*env)->DeleteLocalRef(env, grid);
        (*env)->DeleteLocalRef(env, obj);
    }

    if (++decode_calls >= 100) {
        hashtable_cleanup(255); // ages entries; 255 never expires them
        decode_calls = 0;
    }
    if (array == NULL) LOGE("JNI failed to allocate message array!");
    free(candidates);
    free(results);
    pthread_mutex_unlock(&decode_lock); // the original kept the lock on this failure
    return array;
}

// ---------------------------------------------------------------------------
// Encoding.

JNIEXPORT jfloatArray JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_generateFt8(
    JNIEnv* env, jclass cls, jobject message, jfloat frequency, jint rate, jboolean is_ft4) {
    (void)cls;
    jclass msg_class = (*env)->GetObjectClass(env, message);
    if (msg_class == NULL || rate < 1 || !(frequency > 0)) return NULL;
    // Looked up but unused, as in the original: the class must declare them.
    (*env)->GetFieldID(env, msg_class, "callsignFrom", "Ljava/lang/String;");
    (*env)->GetFieldID(env, msg_class, "callsignTo", "Ljava/lang/String;");
    (*env)->GetFieldID(env, msg_class, "maidenGrid", "Ljava/lang/String;");
    jfieldID f_msg_i3 = (*env)->GetFieldID(env, msg_class, "i3", "I");
    jfieldID f_msg_n3 = (*env)->GetFieldID(env, msg_class, "n3", "I");
    jmethodID get_text = (*env)->GetMethodID(env, msg_class, "getMessageText", "()Ljava/lang/String;");
    if (get_text == NULL) return NULL;
    jint i3 = (*env)->GetIntField(env, message, f_msg_i3);
    jint n3 = (*env)->GetIntField(env, message, f_msg_n3);
    jstring jtext = (*env)->CallObjectMethod(env, message, get_text);
    if (jtext == NULL) return NULL;
    const char* text = (*env)->GetStringUTFChars(env, jtext, NULL);
    if (text == NULL) return NULL;

    ftx_message_t msg;
    ftx_message_init(&msg);
    bool free_text = (i3 | n3) == 0;
    int rc = free_text ? ftx_message_encode_free(&msg, text) : ftx_message_encode(&msg, NULL, text);
    jfloatArray result = NULL;
    if (rc != FTX_MESSAGE_RC_OK) {
        LOGD("Cannot parse message! RC = %d", rc);
        if (!free_text) printf("Cannot parse message!\nRC = %d\n", rc); // stdout, as the original
        goto done;
    }

    bool ft4 = is_ft4 == JNI_TRUE;
    int num_tones = ft4 ? FT4_NN : FT8_NN;
    float symbol_period = ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD;
    float symbol_bt = ft4 ? 1.0f : 2.0f;
    uint8_t tones[FT4_NN];
    if (ft4)
        ft4_encode(msg.payload, tones);
    else
        ft8_encode(msg.payload, tones);

    int n = (int)(symbol_period * rate * num_tones + 0.5f);
    if (n < 1) goto done;
    // synth_gfsk writes num_tones * round(rate * period) samples, which can
    // exceed n; the original under-allocated in that case.
    int n_synth = num_tones * (int)(0.5f + rate * symbol_period);
    float* signal = calloc(n > n_synth ? n : n_synth, sizeof(float));
    if (signal == NULL) goto done;
    synth_gfsk(tones, num_tones, frequency, symbol_bt, symbol_period, rate, signal);
    result = (*env)->NewFloatArray(env, n);
    if (result != NULL) (*env)->SetFloatArrayRegion(env, result, 0, n, signal);
    free(signal);
done:
    (*env)->ReleaseStringUTFChars(env, jtext, text);
    return result;
}

JNIEXPORT jint JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_packFreeTextTo77(
    JNIEnv* env, jclass cls, jstring jtext, jbyteArray output) {
    (void)cls;
    const char* text = (*env)->GetStringUTFChars(env, jtext, NULL);
    if ((*env)->GetArrayLength(env, output) < 12) {
        (*env)->ReleaseStringUTFChars(env, jtext, text);
        return -2;
    }
    ftx_message_t msg;
    ftx_message_init(&msg); // the original left the two hash bytes uninitialised
    int rc = ftx_message_encode_free(&msg, text);
    if (rc == FTX_MESSAGE_RC_OK) (*env)->SetByteArrayRegion(env, output, 0, 12, (const jbyte*)&msg);
    (*env)->ReleaseStringUTFChars(env, jtext, text);
    return rc;
}

JNIEXPORT jintArray JNICALL Java_com_bg7yoz_ft8cn_Ft8DecodedMessage_computeHashes(
    JNIEnv* env, jclass cls, jstring jcallsign) {
    (void)cls;
    const char* callsign = (*env)->GetStringUTFChars(env, jcallsign, NULL);
    if (callsign == NULL) return NULL;
    uint32_t n22 = 0, n12 = 0, n10 = 0;
    call_save_callsign_for_jni(callsign, &n22, &n12, &n10);
    jintArray result = (*env)->NewIntArray(env, 3);
    if (result != NULL) {
        jint hashes[3] = { (jint)n22, (jint)n12, (jint)n10 };
        (*env)->SetIntArrayRegion(env, result, 0, 3, hashes);
    }
    (*env)->ReleaseStringUTFChars(env, jcallsign, callsign);
    return result;
}
