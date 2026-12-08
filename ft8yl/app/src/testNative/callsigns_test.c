// Device regression test linked against the same two DSOs as the Android app.
#include "../main/cpp/callsign_callbacks.h"
#include <assert.h>
#include <jni.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

static void expect_call(enum hash_width width, uint32_t hash, const char *expected) {
    char actual[12] = "unchanged";
    assert(hash_if.lookup(width, hash, actual) == (expected[0] != '\0'));
    assert(strcmp(actual, expected) == 0);
}

int main(void) {
    alarm(10);
    assert(JNI_OnLoad(NULL, NULL) == JNI_VERSION_1_6);
    char callsign[12];
    for (unsigned i = 0; i < 550; ++i) {
        snprintf(callsign, sizeof(callsign), "K%uABC", i);
        hash_if.save(callsign, i);
    }
    expect_call(HASH_22, 549, "K549ABC");
    expect_call(HASH_22, 0, "K0ABC");
    expect_call(HASH_22, 550, "");
    hash_if.save("K0ABC", 0); // Refresh the oldest entry before eviction.
    hash_if.save("K550ABC", 550);
    expect_call(HASH_22, 1, "");
    expect_call(HASH_22, 0, "K0ABC");
    expect_call(HASH_22, 550, "K550ABC");

    for (unsigned i = 551; i < 6000; ++i) {
        snprintf(callsign, sizeof(callsign), "K%uABC", i);
        hash_if.save(callsign, i);
    }
    expect_call(HASH_22, 5999, "K5999ABC");
    expect_call(HASH_22, 550, "");

    hash_if.save("PJ4/K1ABCDE", 0x321876);
    hash_if.save("W2ABC", 0x321875);
    expect_call(HASH_22, 0x321876, "PJ4/K1ABCDE");
    expect_call(HASH_12, 0x321875 >> 10, "W2ABC");
    expect_call(HASH_10, 0x321875 >> 12, "W2ABC");
    expect_call(HASH_12, 0x222, "");
    expect_call(HASH_10, 0x222, "");
    puts("Full-table lookup, insertion, eviction, and 22/12/10-bit hashes passed.");
    return 0;
}
