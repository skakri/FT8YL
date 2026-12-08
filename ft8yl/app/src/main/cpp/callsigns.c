#include "callsign_callbacks.h"
#include <jni.h>
#include <pthread.h>
#include <string.h>

enum { CAPACITY = 550, CALLSIGN_BYTES = 12 };
struct entry {
    uint32_t hash;
    char callsign[CALLSIGN_BYTES];
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct entry recent[CAPACITY]; // Most recently heard first.
static size_t used;

static void save(const char *callsign, uint32_t hash) {
    size_t length = strnlen(callsign, CALLSIGN_BYTES);
    if (length == 0 || length == CALLSIGN_BYTES) return;

    pthread_mutex_lock(&lock);
    size_t i = 0;
    while (i < used && (recent[i].hash != hash || strcmp(recent[i].callsign, callsign) != 0)) {
        ++i;
    }
    if (i == CAPACITY) i = CAPACITY - 1; // Evict the oldest entry.
    else if (i == used) ++used;
    memmove(recent + 1, recent, i * sizeof(*recent));
    recent[0].hash = hash;
    memcpy(recent[0].callsign, callsign, length + 1);
    pthread_mutex_unlock(&lock);
}

static bool lookup(enum hash_width width, uint32_t hash, char *callsign) {
    unsigned shift;
    switch (width) {
        case HASH_22: shift = 0; break;
        case HASH_12: shift = 10; break;
        case HASH_10: shift = 12; break;
        default: callsign[0] = '\0'; return false;
    }

    callsign[0] = '\0';
    pthread_mutex_lock(&lock);
    for (size_t i = 0; i < used; ++i) {
        if ((recent[i].hash >> shift) == hash) {
            strcpy(callsign, recent[i].callsign);
            break;
        }
    }
    pthread_mutex_unlock(&lock);
    return callsign[0] != '\0';
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)vm;
    (void)reserved;
    hash_if.lookup = lookup;
    hash_if.save = save;
    return JNI_VERSION_1_6;
}
