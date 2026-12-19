// Use the same message encoder and waveform parameters as generateFt8 in ft8tw.c.
#include <ft8/constants.h>
#include <ft8/encode.h>
#include "signal.h"
#include <stdio.h>
#include <stdlib.h>

int main(int argc, char **argv) {
    if (argc != 5) return 1;
    bool ft4 = atoi(argv[1]);
    int rate = atoi(argv[2]);
    float hz = atof(argv[3]);
    if ((rate != 12000 && rate != 48000) || !(hz >= 200 && hz <= 3000)) return 1;
    ftx_message_t msg = {0};
    if (ftx_message_encode(&msg, NULL, argv[4]) != FTX_MESSAGE_RC_OK) return 2;
    uint8_t tones[FT4_NN];
    if (ft4) ft4_encode(msg.payload, tones);
    else ft8_encode(msg.payload, tones);
    int count = ft4 ? FT4_NN : FT8_NN;
    float period = ft4 ? FT4_SYMBOL_PERIOD : FT8_SYMBOL_PERIOD;
    int n = count * (int)(0.5f + rate * period);
    float *wave = calloc(n, sizeof(float));
    if (!wave) return 3;
    synth_gfsk(tones, count, hz, ft4 ? 1 : 2, period, rate, wave);
    for (int i = 0; i < FTX_PAYLOAD_LENGTH_BYTES; ++i) printf("%02x", msg.payload[i]);
    putchar('\n');
    return fwrite(wave, sizeof(float), n, stdout) != (size_t)n;
}
