#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <hamlib/rig.h>
#include <hamlib/riglist.h>
#include <hamlib/port.h>
#include "mode_transaction.h"

static void fail(JNIEnv *env, const char *op, int rc) {
    if ((*env)->ExceptionCheck(env)) return;
    char msg[256];
    snprintf(msg, sizeof(msg), "%s: error %d: %.180s", op, rc, rigerror(rc));
    jclass error = (*env)->FindClass(env, "java/io/IOException");
    if (error) (*env)->ThrowNew(env, error, msg);
}
static RIG *get_rig(jlong handle) { return (RIG *)(uintptr_t)handle; }

struct serial_writer {
    JavaVM *vm;
    jobject writer;
    jmethodID write;
};

static int write_serial(const unsigned char *data, size_t count, void *opaque) {
    struct serial_writer *writer = opaque;
    JNIEnv *env = NULL;
    if ((*writer->vm)->GetEnv(writer->vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK ||
            (*env)->ExceptionCheck(env) || count > INT32_MAX)
        return -RIG_EIO;
    jbyteArray bytes = (*env)->NewByteArray(env, (jsize)count);
    if (!bytes) return -RIG_ENOMEM;
    (*env)->SetByteArrayRegion(env, bytes, 0, (jsize)count, (const jbyte *)data);
    if (!(*env)->ExceptionCheck(env))
        (*env)->CallVoidMethod(env, writer->writer, writer->write, bytes);
    (*env)->DeleteLocalRef(env, bytes);
    return (*env)->ExceptionCheck(env) ? -RIG_EIO : RIG_OK;
}

static void free_serial_writer(JNIEnv *env, struct serial_writer *writer) {
    if (!writer) return;
    if (writer->writer) (*env)->DeleteGlobalRef(env, writer->writer);
    free(writer);
}

JNIEXPORT jlong JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_openRig(
        JNIEnv *env, jclass cls, jint model, jstring endpoint, jint civ, jobject serial) {
    (void)cls;
    const char *path = (*env)->GetStringUTFChars(env, endpoint, NULL);
    if (!path) return 0;
    RIG *rig = rig_init((rig_model_t)model);
    if (!rig) {
        (*env)->ReleaseStringUTFChars(env, endpoint, path);
        fail(env, "rig_init", -RIG_EINTERNAL);
        return 0;
    }
    char address[12];
    snprintf(address, sizeof(address), "0x%02x", civ);
    int rc = rig_set_conf(rig, rig_token_lookup(rig, "rig_pathname"), path);
    struct serial_writer *writer = NULL;
    if (rc == RIG_OK && serial) {
        hamlib_port_t *port = HAMLIB_RIGPORT(rig);
        if (!port || port->type.rig != RIG_PORT_SERIAL || strncmp(path, "fd:", 3) != 0) {
            rc = -RIG_ENIMPL;
        } else {
            writer = calloc(1, sizeof(*writer));
            if (!writer) {
                rc = -RIG_ENOMEM;
            } else {
                jclass serial_type = (*env)->GetObjectClass(env, serial);
                writer->write = serial_type ? (*env)->GetMethodID(env, serial_type, "write", "([B)V") : NULL;
                if (writer->write) writer->writer = (*env)->NewGlobalRef(env, serial);
                if (!writer->writer || (*env)->GetJavaVM(env, &writer->vm) != JNI_OK) {
                    rc = -RIG_EIO;
                } else {
                    port->ft8yl_serial_writer = write_serial;
                    port->ft8yl_serial_context = writer;
                }
            }
        }
    }
    if (rc == RIG_OK && civ >= 0) {
        token_t token = rig_token_lookup(rig, "civaddr");
        if (token == RIG_CONF_END) rc = -RIG_EINVAL;
        else rc = rig_set_conf(rig, token, address);
    }
    if (rc == RIG_OK) {
        /* Match WSJT-X: avoid exchange operations when the backend exposes this option. */
        token_t no_xchg = rig_token_lookup(rig, "no_xchg");
        if (no_xchg != RIG_CONF_END) rc = rig_set_conf(rig, no_xchg, "1");
    }
    if (rc == RIG_OK) rc = rig_open(rig);
    int opened = rc == RIG_OK;
    // Safety checks must query the radio, not Hamlib's recently written cache.
    if (rc == RIG_OK) rc = rig_set_cache_timeout_ms(rig, HAMLIB_CACHE_ALL, 0);
    (*env)->ReleaseStringUTFChars(env, endpoint, path);
    if (rc != RIG_OK) {
        if (opened) rig_close(rig);
        rig_cleanup(rig);
        free_serial_writer(env, writer);
        fail(env, "rig_open", rc);
        return 0;
    }
    return (jlong)(uintptr_t)rig;
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_close(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    RIG *rig = get_rig(handle);
    if (rig) {
        hamlib_port_t *port = HAMLIB_RIGPORT(rig);
        struct serial_writer *writer = port ? port->ft8yl_serial_context : NULL;
        rig_close(rig);
        rig_cleanup(rig);
        free_serial_writer(env, writer);
    }
}
JNIEXPORT jlong JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_getFrequency(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    freq_t hz = 0;
    int rc = rig_get_freq(get_rig(handle), RIG_VFO_CURR, &hz);
    if (rc != RIG_OK) { fail(env, "rig_get_freq", rc); return 0; }
    return (jlong)hz;
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setFrequency(
        JNIEnv *env, jclass cls, jlong handle, jlong hz) {
    (void)cls;
    int rc = rig_set_freq(get_rig(handle), RIG_VFO_CURR, (freq_t)hz);
    if (rc != RIG_OK) fail(env, "rig_set_freq", rc);
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setSplitFrequency(
        JNIEnv *env, jclass cls, jlong handle, jlong hz) {
    (void)cls;
    int rc = rig_set_split_freq(get_rig(handle), RIG_VFO_CURR, (freq_t)hz);
    if (rc != RIG_OK) fail(env, "rig_set_split_freq", rc);
}
JNIEXPORT jlong JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_getSplitFrequency(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    freq_t hz = 0;
    int rc = rig_get_split_freq(get_rig(handle), RIG_VFO_CURR, &hz);
    if (rc != RIG_OK) { fail(env, "rig_get_split_freq", rc); return 0; }
    return (jlong)hz;
}
JNIEXPORT jlong JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_getSplitInfo(
        JNIEnv *env, jclass cls, jlong handle, jboolean retry_rejected) {
    (void)cls;
    split_t split = RIG_SPLIT_OFF;
    vfo_t tx = RIG_VFO_NONE;
    int rc = ft8yl_read_split(get_rig(handle), &split, &tx, retry_rejected);
    if (rc != RIG_OK) { fail(env, "rig_get_split_vfo", rc); return 0; }
    if (split != RIG_SPLIT_ON) return 0;
    if (!ft8yl_known_tx_vfo(tx) || tx == RIG_VFO_OTHER) tx = RIG_VFO_NONE;
    return (jlong)(((uint64_t)tx << 1) | 1);
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_enableSplit(
        JNIEnv *env, jclass cls, jlong handle, jlong tx) {
    (void)cls;
    int rc = ft8yl_restore_split(get_rig(handle), (vfo_t)tx);
    if (rc != RIG_OK) fail(env, "rig_set_split_vfo", rc);
}
JNIEXPORT jstring JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_getMode(
        JNIEnv *env, jclass cls, jlong handle, jboolean split) {
    (void)cls;
    RIG *rig = get_rig(handle);
    rmode_t mode = RIG_MODE_NONE;
    pbwidth_t width;
    int rc = split ? rig_get_split_mode(rig, RIG_VFO_CURR, &mode, &width)
                   : rig_get_mode(rig, RIG_VFO_CURR, &mode, &width);
    if (rc == -RIG_ENAVAIL || rc == -RIG_ENIMPL) return (*env)->NewStringUTF(env, "");
    if (rc != RIG_OK) { fail(env, "read radio mode", rc); return NULL; }
    return (*env)->NewStringUTF(env, rig_strrmode(mode));
}
JNIEXPORT jobjectArray JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_receiveModes(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    RIG *rig = get_rig(handle);
    const struct rig_state *state = rig_data_pointer(rig, RIG_PTRX_STATE);
    rmode_t allowed = 0;
    for (int i = 0; state && i < HAMLIB_FRQRANGESIZ; ++i) allowed |= state->rx_range_list[i].modes;
    const rmode_t modes[] = {RIG_MODE_USB, RIG_MODE_PKTUSB, RIG_MODE_LSB, RIG_MODE_PKTLSB,
                             RIG_MODE_AM, RIG_MODE_FM, RIG_MODE_FMN, RIG_MODE_CW, RIG_MODE_CWR, RIG_MODE_WFM};
    const char *names[sizeof(modes) / sizeof(modes[0])];
    int count = 0;
    if (rig->caps->set_mode) {
        for (size_t i = 0; i < sizeof(modes) / sizeof(modes[0]); ++i)
            if (allowed & modes[i]) names[count++] = rig_strrmode(modes[i]);
    }
    jobjectArray result = (*env)->NewObjectArray(env, count, (*env)->FindClass(env, "java/lang/String"), NULL);
    for (int i = 0; result && i < count; ++i)
        (*env)->SetObjectArrayElement(env, result, i, (*env)->NewStringUTF(env, names[i]));
    return result;
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setReceiveMode(
        JNIEnv *env, jclass cls, jlong handle, jstring name) {
    (void)cls;
    RIG *rig = get_rig(handle);
    const char *text = (*env)->GetStringUTFChars(env, name, NULL);
    if (!text) return;
    rmode_t mode = rig_parse_mode(text), actual = RIG_MODE_NONE;
    pbwidth_t width;
    (*env)->ReleaseStringUTFChars(env, name, text);
    int rc = mode == RIG_MODE_NONE ? -RIG_EINVAL
            : rig_set_mode(rig, RIG_VFO_CURR, mode, RIG_PASSBAND_NORMAL);
    if (rc == RIG_OK) rc = rig_get_mode(rig, RIG_VFO_CURR, &actual, &width);
    if (rc == RIG_OK && mode != actual) rc = -RIG_EPROTO;
    if (rc != RIG_OK) fail(env, "set receive mode", rc);
}
JNIEXPORT jobjectArray JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_agcOptions(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    RIG *rig = get_rig(handle);
    int count = 0;
    if (rig_has_set_level(rig, RIG_LEVEL_AGC)) {
        for (int i = 0; i < HAMLIB_MAX_AGC_LEVELS; ++i) {
            int value = rig->caps->agc_levels[i];
            if (value == RIG_AGC_LAST || value == RIG_AGC_NONE || (i > 0 && value == RIG_AGC_OFF)) break;
            ++count;
        }
        if (count == 1 && rig->caps->agc_levels[0] == RIG_AGC_OFF) count = 0;
    }
    jobjectArray result = (*env)->NewObjectArray(env, count, (*env)->FindClass(env, "java/lang/String"), NULL);
    for (int i = 0; result && i < count; ++i) {
        char label[32];
        int value = rig->caps->agc_levels[i];
        snprintf(label, sizeof(label), "%d=%s", value, rig_stragclevel(value));
        (*env)->SetObjectArrayElement(env, result, i, (*env)->NewStringUTF(env, label));
    }
    return result;
}
JNIEXPORT jdouble JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_receiveLevel(
        JNIEnv *env, jclass cls, jlong handle, jboolean gain) {
    (void)env; (void)cls;
    RIG *rig = get_rig(handle);
    setting_t level = gain ? RIG_LEVEL_RF : RIG_LEVEL_AGC;
    value_t value;
    if (!rig_has_get_level(rig, level) || rig_get_level(rig, RIG_VFO_CURR, level, &value) != RIG_OK) return -1;
    return gain ? value.f : value.i;
}
JNIEXPORT jboolean JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_canSetReceiveLevel(
        JNIEnv *env, jclass cls, jlong handle, jboolean gain) {
    (void)env; (void)cls;
    return rig_has_set_level(get_rig(handle), gain ? RIG_LEVEL_RF : RIG_LEVEL_AGC) != 0;
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setReceiveLevel(
        JNIEnv *env, jclass cls, jlong handle, jboolean gain, jdouble requested) {
    (void)cls;
    RIG *rig = get_rig(handle);
    value_t value;
    if (gain) {
        const struct rig_state *state = rig_data_pointer(rig, RIG_PTRX_STATE);
        if (!state) { fail(env, "set receiver level", -RIG_EINTERNAL); return; }
        const gran_t *gran = &state->level_gran[rig_setting2idx(RIG_LEVEL_RF)];
        double min = gran->min.f;
        double max = gran->max.f > min ? gran->max.f : 1.0;
        if (requested < min) requested = min;
        if (requested > max) requested = max;
        if (gran->step.f > 0.0f) {
            double steps = (requested - min) / gran->step.f;
            requested = min + (long)(steps + 0.5) * gran->step.f;
            if (requested > max) requested = max;
        }
        value.f = (float)requested;
    } else value.i = (int)requested;
    int rc = rig_set_level(rig, RIG_VFO_CURR, gain ? RIG_LEVEL_RF : RIG_LEVEL_AGC, value);
    if (rc != RIG_OK) fail(env, "set receiver level", rc);
}
JNIEXPORT jlong JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_getVfo(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    vfo_t vfo = RIG_VFO_NONE;
    int rc = rig_get_vfo(get_rig(handle), &vfo);
    if (rc == -RIG_ENAVAIL || rc == -RIG_ENIMPL) return 0;
    if (rc != RIG_OK) { fail(env, "rig_get_vfo", rc); return 0; }
    return vfo;
}
JNIEXPORT jlongArray JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_listVfos(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    RIG *rig = get_rig(handle);
    const struct rig_state *state = rig_data_pointer(rig, RIG_PTRX_STATE);
    const vfo_t candidates[] = {RIG_VFO_A, RIG_VFO_B, RIG_VFO_MAIN, RIG_VFO_SUB};
    jlong values[4];
    int count = 0;
    if (rig->caps->set_vfo && state) {
        for (size_t i = 0; i < sizeof(candidates) / sizeof(candidates[0]); ++i)
            if (state->vfo_list & candidates[i]) values[count++] = candidates[i];
    }
    jlongArray result = (*env)->NewLongArray(env, count);
    if (result && count) (*env)->SetLongArrayRegion(env, result, 0, count, values);
    return result;
}
JNIEXPORT jstring JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_vfoName(
        JNIEnv *env, jclass cls, jlong vfo) {
    (void)cls;
    return (*env)->NewStringUTF(env, rig_strvfo((vfo_t)vfo));
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_selectVfo(
        JNIEnv *env, jclass cls, jlong handle, jlong vfo) {
    (void)cls;
    int rc = rig_set_vfo(get_rig(handle), (vfo_t)vfo);
    if (rc != RIG_OK) fail(env, "rig_set_vfo", rc);
}
JNIEXPORT jboolean JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_directFrequency(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    const struct rig_state *state = rig_data_pointer(get_rig(handle), RIG_PTRX_STATE);
    return state && (state->targetable_vfo & RIG_TARGETABLE_FREQ) ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jint JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_splitCapabilities(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    const struct rig_caps *caps = get_rig(handle)->caps;
    return (caps->get_split_vfo ? 1 : 0) | (caps->set_split_vfo ? 2 : 0);
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setSplit(
        JNIEnv *env, jclass cls, jlong handle, jboolean enabled, jlong tx) {
    (void)cls;
    RIG *rig = get_rig(handle);
    split_t wanted = enabled ? RIG_SPLIT_ON : RIG_SPLIT_OFF;
    split_t actual;
    vfo_t routed;
    int rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &actual, &routed);
    if (rc == RIG_OK) rc = rig_set_split_vfo(rig, RIG_VFO_CURR, wanted, tx ? (vfo_t)tx : RIG_VFO_CURR);
    if (rc == RIG_OK) rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &actual, &routed);
    if (rc == RIG_OK && (actual != wanted || (enabled && routed != (vfo_t)tx))) rc = -RIG_EPROTO;
    if (rc != RIG_OK) fail(env, "set split route", rc);
}
struct model_list { JNIEnv *env; jobject list; jmethodID add; };
static int append_model(const struct rig_caps *caps, rig_ptr_t opaque) {
    struct model_list *ctx = (struct model_list *)opaque;
    if (!caps || !caps->model_name || !caps->mfg_name) return 1;
    char text[512];
    snprintf(text, sizeof(text), "%d\t%s\t%s", caps->rig_model, caps->mfg_name, caps->model_name);
    jstring entry = (*ctx->env)->NewStringUTF(ctx->env, text);
    if (!entry) return 0;
    (*ctx->env)->CallBooleanMethod(ctx->env, ctx->list, ctx->add, entry);
    (*ctx->env)->DeleteLocalRef(ctx->env, entry);
    return !(*ctx->env)->ExceptionCheck(ctx->env);
}
JNIEXPORT jobjectArray JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_listModels(
        JNIEnv *env, jclass cls) {
    (void)cls;
    jclass list_class = (*env)->FindClass(env, "java/util/ArrayList");
    if (!list_class) return NULL;
    jmethodID constructor = (*env)->GetMethodID(env, list_class, "<init>", "()V");
    jmethodID add = (*env)->GetMethodID(env, list_class, "add", "(Ljava/lang/Object;)Z");
    jmethodID size = (*env)->GetMethodID(env, list_class, "size", "()I");
    jmethodID get = (*env)->GetMethodID(env, list_class, "get", "(I)Ljava/lang/Object;");
    if (!constructor || !add || !size || !get) return NULL;
    jobject list = (*env)->NewObject(env, list_class, constructor);
    if (!list) return NULL;
    struct model_list context = {env, list, add};
    rig_load_all_backends();
    rig_list_foreach(append_model, &context);
    if ((*env)->ExceptionCheck(env)) return NULL;
    jint count = (*env)->CallIntMethod(env, list, size);
    jclass string_class = (*env)->FindClass(env, "java/lang/String");
    if (!string_class) return NULL;
    jobjectArray result = (*env)->NewObjectArray(env, count, string_class, NULL);
    if (!result) return NULL;
    for (jint i = 0; i < count; i++) {
        jobject entry = (*env)->CallObjectMethod(env, list, get, i);
        (*env)->SetObjectArrayElement(env, result, i, entry);
        (*env)->DeleteLocalRef(env, entry);
        if ((*env)->ExceptionCheck(env)) return NULL;
    }
    return result;
}

/* Capture one acknowledged Hamlib CAT release block for the router lease. */
typedef int (*ft8yl_write_hook_t)(hamlib_port_t *, const unsigned char *, size_t, void *);
extern void hamlib_ft8yl_set_write_hook(ft8yl_write_hook_t, void *);
extern int hamlib_ft8yl_write_unhooked(hamlib_port_t *, const unsigned char *, size_t);
struct ptt_capture { hamlib_port_t *port; unsigned char command[256]; size_t length; int calls; };
static int capture_off(hamlib_port_t *port, const unsigned char *data, size_t length, void *opaque) {
    struct ptt_capture *capture = opaque;
    if (++capture->calls != 1 || port != capture->port || !length ||
            length > sizeof(capture->command)) return -RIG_ENIMPL;
    memcpy(capture->command, data, length);
    capture->length = length;
    return hamlib_ft8yl_write_unhooked(port, data, length);
}
JNIEXPORT jbyteArray JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_capturePttOff(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    RIG *rig = get_rig(handle);
    hamlib_port_t *port = rig ? HAMLIB_RIGPORT(rig) : NULL;
    hamlib_port_t *ptt = rig ? HAMLIB_PTTPORT(rig) : NULL;
    if (!port || !port->ft8yl_serial_writer || !ptt ||
            (ptt->type.ptt != RIG_PTT_RIG && ptt->type.ptt != RIG_PTT_RIG_MICDATA)) {
        fail(env, "guarded PTT requires a private serial CAT port", -RIG_ENIMPL);
        return NULL;
    }
    struct ptt_capture capture = {.port = port};
    hamlib_ft8yl_set_write_hook(capture_off, &capture);
    int rc = rig_set_ptt(rig, RIG_VFO_CURR, RIG_PTT_OFF);
    hamlib_ft8yl_set_write_hook(NULL, NULL);
    if (rc != RIG_OK || capture.calls != 1 || !capture.length) {
        fail(env, "capture PTT release", rc == RIG_OK ? -RIG_ENIMPL : rc);
        return NULL;
    }
    jbyteArray result = (*env)->NewByteArray(env, (jsize)capture.length);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, (jsize)capture.length, (const jbyte *)capture.command);
    return result;
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setDirectPtt(
        JNIEnv *env, jclass cls, jlong handle, jboolean on) {
    (void)cls;
    RIG *rig = get_rig(handle);
    hamlib_port_t *port = rig ? rig_data_pointer(rig, RIG_PTRX_PTTPORT) : NULL;
    if (!port || (port->type.ptt != RIG_PTT_RIG && port->type.ptt != RIG_PTT_RIG_MICDATA)) {
        fail(env, "CAT PTT unavailable", -RIG_ENIMPL);
        return;
    }
    int rc = rig_set_ptt(rig, RIG_VFO_CURR, on ? RIG_PTT_ON : RIG_PTT_OFF);
    if (rc != RIG_OK) fail(env, on ? "CAT PTT on" : "CAT PTT off", rc);
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setUsbMode(
        JNIEnv *env, jclass cls, jlong handle, jboolean digital) {
    (void)cls;
    rmode_t mode = digital ? RIG_MODE_PKTUSB : RIG_MODE_USB;
    const char *stage = "set mode";
    int rc = ft8yl_set_usb_mode(get_rig(handle), mode, &stage);
    if (rc != RIG_OK) fail(env, stage, rc);
}
/* Exported by libhamlib but declared only in its private cache.h. */
extern void rig_set_cache_ptt(RIG *rig, ptt_t ptt);

/*
 * The Digibrig router sent the PTT release itself, so Hamlib's cache still says ON. While it
 * does, rig_set_mode, rig_set_split_mode and rig_set_split_vfo silently do nothing.
 */
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_pttReleasedExternally(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    RIG *rig = get_rig(handle);
    if (rig) rig_set_cache_ptt(rig, RIG_PTT_OFF);
}

/* Drop CAT input the app did not request, e.g. the echo and ACK of a PTT release the router sent itself. */
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_flushInput(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    RIG *rig = get_rig(handle);
    if (rig) rig_flush_force(HAMLIB_RIGPORT(rig), 1);
}

/* Exported by libhamlib's Icom backend; declared only in its private frame.h. */
extern int icom_transaction(RIG *rig, int cmd, int subcmd, const unsigned char *payload,
                            int payload_len, unsigned char *data, int *data_len);

/*
 * The G90 reads and writes the non-selected VFO with 0x25/0x26 0x01 (verified on hardware), but
 * echoes the sub-byte as 0x00. Hamlib's own direct-VFO path then discards the reply and times
 * out, so the 0x01 goes as payload here and the reply only has to match the command.
 */
JNIEXPORT jboolean JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_directOtherVfo(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    RIG *rig = get_rig(handle);
    return rig && rig->caps->rig_model == RIG_MODEL_G90 ? JNI_TRUE : JNI_FALSE;
}
static int other_vfo(RIG *rig, int cmd, const unsigned char *payload, int length,
                     unsigned char *reply, int *reply_length) {
    if (!rig || rig->caps->rig_model != RIG_MODEL_G90) return -RIG_ENIMPL;
    return icom_transaction(rig, cmd, -1, payload, length, reply, reply_length);
}
JNIEXPORT jlong JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_otherFrequency(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    const unsigned char other = 0x01;
    unsigned char reply[64];
    int length = 0;
    int rc = other_vfo(get_rig(handle), 0x25, &other, 1, reply, &length);
    if (rc == RIG_OK && (length != 7 || reply[0] != 0x25)) rc = -RIG_EPROTO;
    if (rc != RIG_OK) { fail(env, "read other VFO", rc); return 0; }
    jlong hz = 0;
    for (int i = 6; i >= 2; --i) hz = hz * 100 + (reply[i] >> 4) * 10 + (reply[i] & 0x0f);
    return hz;
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setOtherFrequency(
        JNIEnv *env, jclass cls, jlong handle, jlong hz) {
    (void)cls;
    unsigned char payload[6] = {0x01};
    jlong rest = hz;
    for (int i = 1; i < 6; ++i, rest /= 100)
        payload[i] = (unsigned char)(((rest % 100) / 10) << 4 | (rest % 10));
    unsigned char reply[64];
    int length = 0;
    int rc = hz <= 0 || rest ? -RIG_EINVAL
            : other_vfo(get_rig(handle), 0x25, payload, 6, reply, &length);
    if (rc == RIG_OK && (length != 1 || reply[0] != 0xfb)) rc = -RIG_ERJCTED;
    if (rc != RIG_OK) fail(env, "set other VFO", rc);
}
JNIEXPORT jstring JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_otherMode(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    const unsigned char other = 0x01;
    unsigned char reply[64];
    int length = 0;
    int rc = other_vfo(get_rig(handle), 0x26, &other, 1, reply, &length);
    if (rc == RIG_OK && (length < 4 || reply[0] != 0x26)) rc = -RIG_EPROTO;
    if (rc != RIG_OK) { fail(env, "read other VFO mode", rc); return NULL; }
    /* Reply: 26, VFO, mode, data, filter. Only modes FT8 can use are named. */
    rmode_t mode = reply[2] == 0x00 ? (reply[3] ? RIG_MODE_PKTLSB : RIG_MODE_LSB)
            : reply[2] == 0x01 ? (reply[3] ? RIG_MODE_PKTUSB : RIG_MODE_USB) : RIG_MODE_NONE;
    return (*env)->NewStringUTF(env, mode == RIG_MODE_NONE ? "OTHER" : rig_strrmode(mode));
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setOtherMode(
        JNIEnv *env, jclass cls, jlong handle, jstring name) {
    (void)cls;
    const char *text = (*env)->GetStringUTFChars(env, name, NULL);
    if (!text) return;
    rmode_t mode = rig_parse_mode(text);
    (*env)->ReleaseStringUTFChars(env, name, text);
    int usb = mode == RIG_MODE_USB || mode == RIG_MODE_PKTUSB;
    int data = mode == RIG_MODE_PKTUSB || mode == RIG_MODE_PKTLSB;
    if (!usb && mode != RIG_MODE_LSB && mode != RIG_MODE_PKTLSB) {
        fail(env, "set other VFO mode", -RIG_EINVAL);
        return;
    }
    RIG *rig = get_rig(handle);
    const unsigned char other = 0x01;
    unsigned char reply[64];
    int length = 0;
    int rc = other_vfo(rig, 0x26, &other, 1, reply, &length);
    if (rc == RIG_OK && (length < 5 || reply[0] != 0x26)) rc = -RIG_EPROTO;
    if (rc == RIG_OK) {
        /* VFO, mode, data, and the filter the VFO already uses. */
        const unsigned char payload[4] = {0x01, usb ? 0x01 : 0x00, data ? 0x01 : 0x00, reply[4]};
        rc = other_vfo(rig, 0x26, payload, 4, reply, &length);
        if (rc == RIG_OK && (length != 1 || reply[0] != 0xfb)) rc = -RIG_ERJCTED;
    }
    if (rc != RIG_OK) fail(env, "set other VFO mode", rc);
}
JNIEXPORT void JNICALL Java_radio_yl3ask_ft8yl_hamlib_HamlibNative_setSplitMode(
        JNIEnv *env, jclass cls, jlong handle, jstring name) {
    (void)cls;
    const char *text = (*env)->GetStringUTFChars(env, name, NULL);
    if (!text) return;
    rmode_t mode = rig_parse_mode(text);
    (*env)->ReleaseStringUTFChars(env, name, text);
    int rc = mode == RIG_MODE_NONE ? -RIG_EINVAL
            : rig_set_split_mode(get_rig(handle), RIG_VFO_CURR, mode, RIG_PASSBAND_NOCHANGE);
    if (rc != RIG_OK) fail(env, "set transmit mode", rc);
}
