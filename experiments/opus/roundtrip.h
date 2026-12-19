// 10 ms mono frames, libopus control settings shared with the router CPU probe.
#pragma once
#include <opus.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

enum { RATE = 12000, FRAME = 120, MAX_SAMPLES = 1380 * FRAME };
static short pcm[MAX_SAMPLES + FRAME], decoded[MAX_SAMPLES + FRAME];

static void check(int status) {
    if (status < 0) {
        fprintf(stderr, "%s\n", opus_strerror(status));
        exit(1);
    }
}

static void roundtrip(int n, int application, int kbps) {
    int err, delay;
    OpusEncoder *enc = opus_encoder_create(RATE, 1, application, &err);
    check(err);
    OpusDecoder *dec = opus_decoder_create(RATE, 1, &err);
    check(err);
    check(opus_encoder_ctl(enc, OPUS_SET_BITRATE(kbps * 1000)));
    check(opus_encoder_ctl(enc, OPUS_SET_VBR(0)));
    check(opus_encoder_ctl(enc, OPUS_SET_SIGNAL(OPUS_SIGNAL_MUSIC)));
    check(opus_encoder_ctl(enc, OPUS_SET_DTX(0)));
    check(opus_encoder_ctl(enc, OPUS_SET_INBAND_FEC(0)));
    check(opus_encoder_ctl(enc, OPUS_GET_LOOKAHEAD(&delay)));
    if (delay < 0 || delay > FRAME) exit(4);
    int bytes = 0, celt = 0;
    clock_t encode = 0, decode = 0;
    // Drain the encoder with one extra frame and align samples by the codec delay.
    for (int i = 0; i <= n; i += FRAME) {
        unsigned char packet[1500];
        clock_t start = clock();
        int size = opus_encode(enc, pcm + i, FRAME, packet, sizeof(packet));
        check(size);
        clock_t middle = clock();
        int got = opus_decode(dec, packet, size, decoded + i, FRAME, 0);
        check(got);
        if (got != FRAME) exit(5);
        if (i < n) {
            encode += middle - start;
            decode += clock() - middle;
            bytes += size;
            celt += (packet[0] >> 3) >= 16;
        }
    }
    double frames = n / FRAME;
    double us = 1e6 / CLOCKS_PER_SEC / frames;
    printf("codec %.3f %.2f %.2f %.2f %.4f\n", bytes * 0.8 / frames,
           delay / 12.0, encode * us, decode * us, celt / frames);
    memcpy(pcm, decoded + delay, n * sizeof(short));
    opus_decoder_destroy(dec);
    opus_encoder_destroy(enc);
}
