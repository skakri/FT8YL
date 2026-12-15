// Use the same ITU checkout and src variable as p533_reference.c.
// cc -I"$src" -fcommon -ffunction-sections -Wl,--gc-sections tools/map/p1239.c "$src"/{ReadP1239,MUFVariability,CalculateCPParameters}.c -lm -o /tmp/deciles
// /tmp/deciles "$ITU/P533/Data/" > ft8yl/app/src/main/assets/p1239.bin
#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include "Common.h"
#include "P533.h"

int main(int argc, char **argv) {
    if (argc != 2) return 1;
    struct PathData p = {0};
    // Only the variability table is needed. Avoid loading the P.372 noise library.
    p.foF2var = calloc(3, sizeof(double ****));
    for (int s = 0; s < 3; s++) {
        p.foF2var[s] = calloc(24, sizeof(double ***));
        for (int h = 0; h < 24; h++) {
            p.foF2var[s][h] = calloc(19, sizeof(double **));
            for (int l = 0; l < 19; l++) {
                p.foF2var[s][h][l] = calloc(3, sizeof(double *));
                for (int a = 0; a < 3; a++)
                    p.foF2var[s][h][l][a] = calloc(2, sizeof(double));
            }
        }
    }
    if (ReadP1239(&p, argv[1]) != RTN_READP1239OK) return 1;
    for (int s = 0; s < 3; s++)
        for (int a = 0; a < 3; a++)
            for (int l = 0; l < 19; l++)
                for (int h = 0; h < 24; h++)
                    for (int d = 0; d < 2; d++) {
                        double v = p.foF2var[s][h][l][a][d];
                        int n = (int)round(100 * v);
                        if (n <= 0 || n >= 256 || fabs(n - 100*v) > 1e-6 ||
                            (d == DL ? n >= 100 : n <= 100)) {
                            fprintf(stderr, "Invalid factor %g at %d %d %d %d %d\n", v,s,a,l,h,d);
                            return 1;
                        }
                        putchar(n);
                    }
    for (int s = 0; s < 3; s++) {
        p.season = s;
        p.SSN = 25 + s * 50;
        p.CP[MP].ltime = s == 0 ? 23.75 : 12.25;
        p.CP[MP].L.lat = 56.25 * D2R;
        p.Md_F2[0].BMUF = 10;
        p.frequency = 9 + s;
        MUFVariability(&p);
        fprintf(stderr, "%d %.9f %.9f %.9f\n", s, p.Md_F2[0].deltal,
                p.Md_F2[0].deltau, p.Md_F2[0].Fprob);
    }
    return ferror(stdout);
}
