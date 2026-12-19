// Feed complete 13.8 second RX12 captures on stdin. No radio or filesystem access.
#include "roundtrip.h"

int main(void) {
    static short input[MAX_SAMPLES];
    const int rates[] = {24, 32, 48, 64, 96};
    printf("%s\n", opus_get_version_string());
    while (fread(input, sizeof(input), 1, stdin)) {
        for (int low = 0; low <= 1; low++) {
            for (int i = 0; i < 5; i++) {
                memcpy(pcm, input, sizeof(input));
                printf("%s ", low ? "lowdelay" : "music");
                roundtrip(MAX_SAMPLES, low ? OPUS_APPLICATION_RESTRICTED_LOWDELAY :
                          OPUS_APPLICATION_AUDIO, rates[i]);
            }
        }
    }
    return ferror(stdin);
}
