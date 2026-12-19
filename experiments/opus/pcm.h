// Independent 10 ms packets. These readers only consume their paired encoder's output.
#pragma once
#include <lz4.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

enum { RATE = 12000, FRAME = 120, MAX_SAMPLES = 1380 * FRAME, RAW = FRAME * 2 };
static short pcm[MAX_SAMPLES];

// G.711 µ-law from 14-bit linear samples. Round negative inputs down before taking magnitude.
static unsigned char mulaw(int x) {
    int magnitude = x < 0 ? (3 - x) / 4 : x / 4;
    int biased = (magnitude > 8158 ? 8158 : magnitude) + 33;
    int segment = 0;
    while (segment < 7 && biased >= (64 << segment)) ++segment;
    return (x < 0 ? 0x7f : 0xff) ^ ((segment << 4) | ((biased >> (segment + 1)) & 15));
}

static int expand(unsigned char code) {
    int v = code ^ 255;
    int magnitude = ((132 + 8 * (v & 15)) << ((v >> 4) & 7)) - 132;
    return (v & 128) ? -magnitude : magnitude;
}

typedef struct {
    unsigned char data[RAW + 1];
    unsigned bit;
} Packet;

static void put(Packet *p, unsigned value, int width) {
    for (int j = 0; j < width; j++, p->bit++)
        p->data[p->bit / 8] |= ((value >> j) & 1) << (p->bit % 8);
}

static unsigned get(Packet *p, int width) {
    unsigned v = 0;
    for (int j = 0; j < width; j++, p->bit++)
        v |= ((p->data[p->bit / 8] >> (p->bit % 8)) & 1) << j;
    return v;
}

static unsigned fold(int x) { return x < 0 ? -2*x - 1 : 2*x; }
static int unfold(int x) { return (x & 1) ? -(x+1)/2 : x/2; }

// Pack exact signed values at the minimum shared width, or quantize to a fixed budget.
static int pack(const short *src, short *dst, int budget, int fixed) {
    Packet p = {0};
    unsigned mask = 0;
    for (int i = 0; i < FRAME; ++i) mask |= fold(src[i]);
    int width = 0;
    while (mask) { width++; mask >>= 1; }

    int bits = budget ? budget : width;
    int shift = fixed ? 16 - bits : (width > bits ? width - bits : 0);
    if (!fixed) put(&p, budget ? shift : bits, 8);
    int step = 1 << shift;
    for (int i = 0; i < FRAME; ++i) {
        int x = src[i];
        if (shift) {
            x = (x + (x < 0 ? -step/2 : step/2)) / step;
            int max = (1 << (bits - 1)) - 1;
            if (x > max) x = max;
        }
        put(&p, fold(x), bits);
    }
    int bytes = (p.bit + 7) / 8;
    p.bit = 0;
    if (!budget) bits = get(&p, 8);
    else if (!fixed) step = 1 << get(&p, 8);
    for (int i = 0; i < FRAME; ++i) dst[i] = unfold(get(&p, bits)) * step;
    return bytes;
}

// One byte selects predictor (zero or previous sample) and Rice parameter.
// Evaluate actual code lengths. An uncompressed body caps expansion on noisy frames.
static int rice(const short *src, short *dst) {
    unsigned best = RAW * 8, k = 0, delta = 0;
    unsigned values[2][FRAME];
    for (unsigned d = 0; d < 2; ++d) {
        for (int i = 0; i < FRAME; ++i)
            values[d][i] = fold(src[i] - (d && i ? src[i-1] : 0));
        for (unsigned j = 0; j < 15; ++j) {
            unsigned bits = (1 + j) * FRAME;
            for (int i = 0; i < FRAME; ++i) bits += values[d][i] >> j;
            if (bits < best) { best = bits; k = j; delta = d; }
        }
    }
    if (best >= RAW * 8) {
        memcpy(dst, src, RAW);
        return RAW + 1;
    }
    Packet p = {0};
    put(&p, (delta << 4) | k, 8);
    for (int i = 0; i < FRAME; ++i) {
        unsigned v = values[delta][i];
        p.bit += v >> k; // unary zeros
        put(&p, 1, 1);
        put(&p, v, k);
    }
    if (p.bit != best + 8) abort();
    p.bit = 0;
    unsigned header = get(&p, 8);
    k = header & 15;
    for (int i = 0; i < FRAME; ++i) {
        unsigned q = 0;
        while (!get(&p, 1)) ++q;
        dst[i] = unfold((q << k) | get(&p, k)) + ((header & 16) && i ? dst[i-1] : 0);
    }
    return (p.bit + 7) / 8;
}

static int lz4(const short *src, short *dst) {
    char packet[RAW];
    int size = LZ4_compress_default((const char *)src, packet, RAW, RAW - 1);
    if (!size) {
        memcpy(dst, src, RAW);
        return RAW + 1;
    }
    if (LZ4_decompress_safe(packet, (char *)dst, size, RAW) != RAW) abort();
    return size + 1;
}

static void replay(int n, const char *profile) {
    int bytes = 0, changed = 0;
    for (int i = 0; i < n; i += FRAME) {
        short *src = pcm + i, dst[FRAME];
        if (!strcmp(profile, "pcm12")) bytes += pack(src, dst, 12, 1);
        else if (!strcmp(profile, "scaled12")) bytes += pack(src, dst, 12, 0);
        else if (!strcmp(profile, "scaled8")) bytes += pack(src, dst, 8, 0);
        else if (!strcmp(profile, "mulaw")) {
            for (int j = 0; j < FRAME; ++j) dst[j] = expand(mulaw(src[j]));
            bytes += FRAME;
        } else if (!strcmp(profile, "pcm")) {
            memcpy(dst, src, RAW);
            bytes += RAW;
        } else {
            if (!strcmp(profile, "packed")) bytes += pack(src, dst, 0, 0);
            else if (!strcmp(profile, "rice")) bytes += rice(src, dst);
            else if (!strcmp(profile, "lz4")) bytes += lz4(src, dst);
            else exit(1);
            if (memcmp(src, dst, RAW)) abort();
        }
        for (int j = 0; j < FRAME; ++j) changed += src[j] != dst[j];
        memcpy(src, dst, RAW);
    }
    printf("packet %d %d %d\n", n / FRAME, bytes, changed);
}
