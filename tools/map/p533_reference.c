// Reference fixtures from https://github.com/ITU-R-Study-Group-3/ITU-R-HF
// revision 82017594a1c6cacfaa7e86954c4ae7b3a5825a3d. From the FT8YL root:
// src="$ITU/P533/Src/P533"
// cc -I"$src" -fcommon -ffunction-sections -Wl,--gc-sections tools/map/p533_reference.c "$src"/{MUFBasic,ELayerScreeningFrequency,CalculateCPParameters}.c -lm -o /tmp/reference
// /tmp/reference > digibrig-android/tests/p533.csv
#include <stdio.h>
#include <math.h>
#include "Common.h"
#include "P533.h"

int main(void) {
    puts("hopKm,m3000,foF2,foE,elevationRad,incidenceRad,maxHopKm");
    for (int i = 0; i <= 8; ++i) {
        struct ControlPt cp = {0};
        cp.M3kF2 = 2.5 + 0.25 * i;
        cp.foF2 = 4 + i;
        cp.foE = 1 + i % 4;
        double hop = i ? i * 500 : 50;
        double el = ElevationAngle(hop, 300);
        printf("%g,%g,%g,%g,%.12g,%.12g,%.12g\n", hop, cp.M3kF2, cp.foF2,
               cp.foE, el, IncidenceAngle(el, 90), fmin(4000, Calcdmax(&cp)));
    }
}
