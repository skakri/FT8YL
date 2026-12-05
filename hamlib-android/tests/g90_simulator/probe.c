#include <hamlib/rig.h>
#include <hamlib/riglist.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "../../src/mode_transaction.h"

#define CHECK(op) do { int rc = (op); if (rc != RIG_OK) { \
    fprintf(stderr, "%s: %s (%d)\n", #op, rigerror(rc), rc); return 1; } } while (0)

int main(int argc, char **argv) {
    if (argc < 2 || argc > 3) return 2;
    int single_vfo = argc == 3 && strcmp(argv[2], "single-vfo") == 0;
    int combined = argc == 3 && strcmp(argv[2], "combined") == 0;
    int app_mode = argc == 3 && strcmp(argv[2], "app-mode") == 0;
    int read_retry = argc == 3 && strcmp(argv[2], "split-read-retry") == 0;
    int read_strict = argc == 3 && strcmp(argv[2], "split-read-strict") == 0;
    rig_set_debug(RIG_DEBUG_ERR);
    RIG *rig = rig_init(RIG_MODEL_G90);
    if (!rig) return 2;
    CHECK(rig_set_conf(rig, rig_token_lookup(rig, "rig_pathname"), argv[1]));
    CHECK(rig_set_conf(rig, rig_token_lookup(rig, "civaddr"), "0x70"));
    token_t no_xchg = rig_token_lookup(rig, "no_xchg");
    if (no_xchg != RIG_CONF_END) CHECK(rig_set_conf(rig, no_xchg, "1"));
    CHECK(rig_open(rig));
    CHECK(rig_set_cache_timeout_ms(rig, HAMLIB_CACHE_ALL, 0));
    vfo_t queried_vfo = RIG_VFO_NONE;
    if (rig_get_vfo(rig, &queried_vfo) != -RIG_ENAVAIL) {
        fprintf(stderr, "unexpected current VFO query capability\n");
        return 1;
    }
    if (!app_mode) CHECK(rig_set_vfo(rig, RIG_VFO_A));
    if (read_retry || read_strict) {
        split_t split = RIG_SPLIT_OFF;
        vfo_t tx = RIG_VFO_NONE;
        int rc = ft8yl_read_split(rig, &split, &tx, read_retry);
        if (rc != (read_retry ? RIG_OK : -RIG_ERJCTED) ||
                (read_retry && (split != RIG_SPLIT_ON || tx != RIG_VFO_B))) {
            fprintf(stderr, "split read result: %d, split: %d, TX VFO: %u\n",
                    rc, (int)split, (unsigned int)tx);
            return 1;
        }
        CHECK(rig_close(rig));
        CHECK(rig_cleanup(rig));
        return 0;
    }
    if (!app_mode) CHECK(rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, RIG_VFO_B));
    CHECK(rig_set_mode(rig, RIG_VFO_CURR, RIG_MODE_PKTUSB, RIG_PASSBAND_NOCHANGE));
    rmode_t mode;
    pbwidth_t width;
    CHECK(rig_get_mode(rig, RIG_VFO_CURR, &mode, &width));
    if (mode != RIG_MODE_PKTUSB) { fprintf(stderr, "wrong RX mode\n"); return 1; }
    if (app_mode) {
        const char *stage = NULL;
        int rc = ft8yl_set_usb_mode(rig, RIG_MODE_PKTUSB, &stage);
        if (rc != RIG_OK) { fprintf(stderr, "app mode %s: %s\n", stage, rigerror(rc)); return 1; }
        split_t route_state = RIG_SPLIT_OFF;
        vfo_t saved_tx = RIG_VFO_NONE;
        CHECK(rig_get_split_vfo(rig, RIG_VFO_CURR, &route_state, &saved_tx));
        if (route_state != RIG_SPLIT_ON || saved_tx != RIG_VFO_B) return 1;
        CHECK(rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_OFF, saved_tx));
        CHECK(ft8yl_restore_split(rig, saved_tx));
        mode = RIG_MODE_PKTUSB;
    } else if (combined) {
        /* WSJT-X requests frequency and mode together before split PTT. */
        CHECK(rig_set_split_freq_mode(rig, RIG_VFO_CURR, 7073000,
                                      RIG_MODE_PKTUSB, RIG_PASSBAND_NOCHANGE));
        CHECK(rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, RIG_VFO_B));
        CHECK(rig_close(rig));
        CHECK(rig_cleanup(rig));
        return 0;
    } else if (single_vfo) {
        /* WSJT-X's initialization reads the other VFO as the current VFO. */
        CHECK(rig_set_vfo(rig, RIG_VFO_B));
        int rc = rig_get_mode(rig, RIG_VFO_CURR, &mode, &width);
        int restore = rig_set_vfo(rig, RIG_VFO_A);
        int split_restore = rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, RIG_VFO_B);
        if (rc != RIG_OK || restore != RIG_OK || split_restore != RIG_OK) return 1;
    } else {
        CHECK(rig_get_split_mode(rig, RIG_VFO_CURR, &mode, &width));
    }
    if (mode != (app_mode ? RIG_MODE_PKTUSB : RIG_MODE_USB)) { fprintf(stderr, "wrong TX mode\n"); return 1; }
    CHECK(rig_set_split_freq(rig, RIG_VFO_CURR, 7073000));
    freq_t tx = 0;
    CHECK(rig_get_split_freq(rig, RIG_VFO_CURR, &tx));
    if ((long long)tx != 7073000) { fprintf(stderr, "wrong TX %.0f\n", tx); return 1; }
    CHECK(rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, RIG_VFO_B));
    freq_t rx = 0;
    CHECK(rig_get_freq(rig, RIG_VFO_CURR, &rx));
    if ((long long)rx != 7074000) { fprintf(stderr, "wrong RX %.0f\n", rx); return 1; }
    split_t split = RIG_SPLIT_OFF;
    vfo_t tx_vfo = RIG_VFO_NONE;
    CHECK(rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &tx_vfo));
    if (split != RIG_SPLIT_ON) { fprintf(stderr, "split was not enabled\n"); return 1; }
    CHECK(rig_close(rig));
    CHECK(rig_cleanup(rig));
    return 0;
}
