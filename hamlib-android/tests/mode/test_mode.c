#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "../../src/mode_transaction.h"

static rmode_t rx_mode, tx_mode;
static split_t split;
static vfo_t tx_vfo, restored_vfo;
static int rx_writes, tx_writes, restores, split_reads, fail_split_read, bad_tx_write;
static int single_vfo, selected_tx, fail_select, fail_restore, drop_split, fail_tx_mode;
static struct rig_state test_state;

void *rig_data_pointer(RIG *rig, rig_ptrx_t idx) {
    (void)rig; assert(idx == RIG_PTRX_STATE); return &test_state;
}

int rig_get_vfo(RIG *rig, vfo_t *vfo) {
    (void)rig; *vfo = RIG_VFO_A; return single_vfo ? -RIG_ENAVAIL : RIG_OK;
}
int rig_get_freq(RIG *rig, vfo_t vfo, freq_t *hz) {
    (void)rig; assert(vfo == RIG_VFO_CURR); *hz = selected_tx ? 7073000 : 7074000; return RIG_OK;
}
int rig_set_vfo(RIG *rig, vfo_t vfo) {
    (void)rig;
    if (tx_vfo == RIG_VFO_OTHER && vfo == RIG_VFO_A) { tx_vfo = RIG_VFO_B; selected_tx = 0; if (drop_split) split = RIG_SPLIT_OFF; return RIG_OK; }
    if (vfo == tx_vfo) { selected_tx = 1; if (drop_split) split = RIG_SPLIT_OFF; return fail_select ? -RIG_ETIMEOUT : RIG_OK; }
    assert((tx_vfo == RIG_VFO_B && vfo == RIG_VFO_A) || (tx_vfo == RIG_VFO_A && vfo == RIG_VFO_B));
    selected_tx = 0; return fail_restore ? -RIG_ETIMEOUT : RIG_OK;
}

int rig_get_mode(RIG *rig, vfo_t vfo, rmode_t *mode, pbwidth_t *width) {
    (void)rig; assert(vfo == RIG_VFO_CURR);
    if (selected_tx && fail_tx_mode) return -RIG_ETIMEOUT;
    *mode = selected_tx ? tx_mode : rx_mode; *width = 0; return RIG_OK;
}
int rig_set_mode(RIG *rig, vfo_t vfo, rmode_t mode, pbwidth_t width) {
    (void)rig; (void)width; assert(vfo == RIG_VFO_CURR);
    if (selected_tx) { tx_writes++; if (!bad_tx_write) tx_mode = mode; }
    else { rx_writes++; rx_mode = mode; }
    return RIG_OK;
}
int rig_get_split_vfo(RIG *rig, vfo_t vfo, split_t *result, vfo_t *tx) {
    (void)rig; assert(vfo == RIG_VFO_CURR); *result = split; *tx = tx_vfo; return RIG_OK;
}
int rig_set_split_vfo(RIG *rig, vfo_t vfo, split_t state, vfo_t tx) {
    (void)rig; assert(vfo == RIG_VFO_CURR && state == RIG_SPLIT_ON); restores++; restored_vfo = tx; tx_vfo = tx; split = state; return RIG_OK;
}
int rig_get_split_mode(RIG *rig, vfo_t vfo, rmode_t *mode, pbwidth_t *width) {
    (void)rig; assert(vfo == RIG_VFO_CURR); split_reads++; if (fail_split_read) return -RIG_ETIMEOUT;
    *mode = tx_mode; *width = 0; return RIG_OK;
}
int rig_set_split_mode(RIG *rig, vfo_t vfo, rmode_t mode, pbwidth_t width) {
    (void)rig; (void)width; assert(vfo == RIG_VFO_CURR); tx_writes++;
    if (!bad_tx_write) tx_mode = mode;
    return RIG_OK;
}
static void reset(void) {
    rx_mode = tx_mode = RIG_MODE_USB; split = RIG_SPLIT_OFF; tx_vfo = RIG_VFO_A;
    rx_writes = tx_writes = restores = split_reads = fail_split_read = bad_tx_write = 0;
    single_vfo = selected_tx = fail_select = fail_restore = drop_split = fail_tx_mode = 0;
    test_state.vfo_list = RIG_VFO_A | RIG_VFO_B;
}
int main(void) {
    const char *stage = NULL;
    RIG *rig = (RIG *)1;
    reset(); tx_vfo = RIG_VFO_A; assert(ft8yl_restore_split(rig, RIG_VFO_A) == RIG_OK);
    assert(restores == 1 && restored_vfo == RIG_VFO_A);
    reset(); tx_vfo = RIG_VFO_A; assert(ft8yl_restore_split(rig, RIG_VFO_B) == RIG_OK);
    assert(restores == 1 && restored_vfo == RIG_VFO_B);
    reset(); tx_vfo = RIG_VFO_NONE; assert(ft8yl_restore_split(rig, RIG_VFO_NONE) == -RIG_EPROTO);
    assert(restores == 0);
    reset(); tx_vfo = RIG_VFO_CURR; assert(ft8yl_restore_split(rig, RIG_VFO_CURR) == -RIG_EPROTO);
    assert(restores == 0);
    reset(); assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == RIG_OK);
    assert(!rx_writes && !tx_writes && !restores);
    reset(); split = RIG_SPLIT_ON;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_PKTUSB, &stage) == RIG_OK);
    assert(rx_writes == 1 && tx_writes == 1 && restores == 1 && restored_vfo == RIG_VFO_A);
    assert(rx_mode == RIG_MODE_PKTUSB && tx_mode == RIG_MODE_PKTUSB);
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_B;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == RIG_OK);
    assert(!rx_writes && !tx_writes && restores == 1 && restored_vfo == RIG_VFO_B);
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_NONE;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == -RIG_EPROTO);
    assert(!restores && !tx_writes);
    reset(); split = RIG_SPLIT_ON; fail_split_read = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == -RIG_ETIMEOUT);
    assert(restores == 1 && !strcmp(stage, "read transmit mode"));
    reset(); split = RIG_SPLIT_ON; rx_mode = RIG_MODE_PKTUSB; bad_tx_write = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_PKTUSB, &stage) == -RIG_EPROTO);
    assert(restores == 1 && !strcmp(stage, "verify transmit mode"));
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_B; single_vfo = drop_split = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_PKTUSB, &stage) == RIG_OK);
    assert(!selected_tx && split == RIG_SPLIT_ON && tx_mode == RIG_MODE_PKTUSB && !split_reads);
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_A; single_vfo = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_PKTUSB, &stage) == RIG_OK);
    assert(!selected_tx && split == RIG_SPLIT_ON && tx_mode == RIG_MODE_PKTUSB);
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_OTHER; single_vfo = drop_split = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_PKTUSB, &stage) == RIG_OK);
    assert(!selected_tx && split == RIG_SPLIT_ON && tx_mode == RIG_MODE_PKTUSB);
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_OTHER; single_vfo = 1; selected_tx = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == -RIG_EPROTO);
    assert(selected_tx && !strcmp(stage, "initialize receive VFO"));
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_B; single_vfo = fail_select = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == -RIG_ETIMEOUT);
    assert(!selected_tx && !strcmp(stage, "select transmit VFO"));
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_B; single_vfo = fail_tx_mode = drop_split = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == -RIG_ETIMEOUT);
    assert(!selected_tx && split == RIG_SPLIT_ON && !strcmp(stage, "read transmit mode"));
    reset(); split = RIG_SPLIT_ON; tx_vfo = RIG_VFO_B; single_vfo = fail_restore = 1;
    assert(ft8yl_set_usb_mode(rig, RIG_MODE_USB, &stage) == -RIG_ETIMEOUT);
    assert(!strcmp(stage, "restore receive VFO"));
    puts("Generic Hamlib mode transaction tests passed");
    return 0;
}
