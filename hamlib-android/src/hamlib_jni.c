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
