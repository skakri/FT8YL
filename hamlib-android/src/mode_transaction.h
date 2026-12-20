#ifndef FT8YL_MODE_TRANSACTION_H
#define FT8YL_MODE_TRANSACTION_H

#include <hamlib/rig.h>
#include <hamlib/rig_state.h>
#include <time.h>

/* A split read just after PTT release may be rejected while the rig returns
 * to receive. Only preparation retries, before changing either VFO. */
static inline int ft8yl_read_split(RIG *rig, split_t *split, vfo_t *tx, int retry_rejected) {
    int rc = rig_get_split_vfo(rig, RIG_VFO_CURR, split, tx);
    if (retry_rejected && rc == -RIG_ERJCTED) {
        const struct timespec settle = { .tv_sec = 0, .tv_nsec = 75 * 1000 * 1000 };
        if (nanosleep(&settle, NULL) == 0)
            rc = rig_get_split_vfo(rig, RIG_VFO_CURR, split, tx);
    }
    return rc;
}

/* A G90 can ACK split before its status query reflects the new route.
 * Retry only a successful but mismatched readback, never the write. */
static inline int ft8yl_set_split_route(RIG *rig, split_t wanted, vfo_t tx, int retry_mismatch) {
    split_t actual;
    vfo_t routed;
    int rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &actual, &routed);
    if (rc != RIG_OK) return rc;
    rc = rig_set_split_vfo(rig, RIG_VFO_CURR, wanted, tx ? tx : RIG_VFO_CURR);
    if (rc != RIG_OK) return rc;

    const int attempts = retry_mismatch ? 2 : 1;
    for (int i = 0; i < attempts; i++) {
        if (i > 0) {
            const struct timespec settle = { .tv_nsec = 75 * 1000 * 1000 };
            if (nanosleep(&settle, NULL) != 0) return -RIG_EPROTO;
        }
        rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &actual, &routed);
        if (rc != RIG_OK) return rc;
        if (actual == wanted && (wanted == RIG_SPLIT_OFF || routed == tx)) return RIG_OK;
    }
    return -RIG_EPROTO;
}

static int ft8yl_known_tx_vfo(vfo_t tx) {
    return tx != RIG_VFO_NONE && tx != RIG_VFO_CURR && tx != RIG_VFO_TX;
}

/* Restore the concrete route captured while split was enabled. */
static int ft8yl_restore_split(RIG *rig, vfo_t wanted) {
    if (!ft8yl_known_tx_vfo(wanted) || wanted == RIG_VFO_OTHER) return -RIG_EPROTO;
    split_t split = RIG_SPLIT_OFF;
    vfo_t tx = RIG_VFO_NONE;
    int rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &tx);
    if (rc != RIG_OK) return rc;
    rc = rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, wanted);
    if (rc == RIG_OK) rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &tx);
    if (rc == RIG_OK && (split != RIG_SPLIT_ON || tx != wanted)) return -RIG_EPROTO;
    return rc;
}

/* Match WSJT-X's single-VFO strategy when Hamlib cannot query the selected
 * VFO. Derive the receive VFO from Hamlib's transmit route and verify that
 * switching back actually restored the original receive frequency. */
static int ft8yl_single_vfo_mode(RIG *rig, vfo_t tx, rmode_t desired,
                                 const char **stage) {
    if (tx == RIG_VFO_OTHER) {
        /* Like WSJT-X, establish A/MAIN when Hamlib has no selected-VFO
         * query. Refuse to continue if this changes the receive frequency. */
        vfo_t primary, other;
        const struct rig_state *state = rig_data_pointer(rig, RIG_PTRX_STATE);
        if (!state) return -RIG_EPROTO;
        if ((state->vfo_list & RIG_VFO_A) && (state->vfo_list & RIG_VFO_B)) {
            primary = RIG_VFO_A; other = RIG_VFO_B;
        } else if ((state->vfo_list & RIG_VFO_MAIN) && (state->vfo_list & RIG_VFO_SUB)) {
            primary = RIG_VFO_MAIN; other = RIG_VFO_SUB;
        } else return -RIG_EPROTO;
        freq_t before = 0, after = 0;
        *stage = "initialize receive VFO";
        int rc = rig_get_freq(rig, RIG_VFO_CURR, &before);
        if (rc != RIG_OK || before <= 0) return rc == RIG_OK ? -RIG_EPROTO : rc;
        rc = rig_set_vfo(rig, primary);
        if (rc != RIG_OK) return rc;
        rc = rig_get_freq(rig, RIG_VFO_CURR, &after);
        if (rc != RIG_OK) return rc;
        if (after != before) {
            /* The initial VFO was not the WSJT-X default; put it back. */
            int restore = rig_set_vfo(rig, other);
            freq_t restored = 0;
            split_t restored_split = RIG_SPLIT_OFF;
            vfo_t restored_tx = RIG_VFO_NONE;
            if (restore == RIG_OK) restore = rig_get_freq(rig, RIG_VFO_CURR, &restored);
            if (restore == RIG_OK && restored != before) restore = -RIG_EPROTO;
            if (restore == RIG_OK) restore = rig_get_split_vfo(rig, RIG_VFO_CURR, &restored_split, &restored_tx);
            if (restore == RIG_OK) restore = rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, primary);
            if (restore == RIG_OK) restore = rig_get_split_vfo(rig, RIG_VFO_CURR, &restored_split, &restored_tx);
            if (restore == RIG_OK && (restored_split != RIG_SPLIT_ON || restored_tx != primary)) restore = -RIG_EPROTO;
            return restore == RIG_OK ? -RIG_EPROTO : restore;
        }
        split_t split = RIG_SPLIT_OFF;
        vfo_t reported = RIG_VFO_NONE;
        rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &reported);
        if (rc == RIG_OK) rc = rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, other);
        if (rc == RIG_OK) rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &reported);
        if (rc != RIG_OK) return rc;
        if (split != RIG_SPLIT_ON || reported != other) return -RIG_EPROTO;
        tx = other;
    }
    vfo_t rx;
    if (tx == RIG_VFO_A) rx = RIG_VFO_B;
    else if (tx == RIG_VFO_B) rx = RIG_VFO_A;
    else if (tx == RIG_VFO_MAIN) rx = RIG_VFO_SUB;
    else if (tx == RIG_VFO_SUB) rx = RIG_VFO_MAIN;
    else return -RIG_EPROTO;

    freq_t before = 0, after = 0;
    rmode_t actual = RIG_MODE_NONE;
    pbwidth_t width = RIG_PASSBAND_NOCHANGE;
    *stage = "read receive frequency";
    int rc = rig_get_freq(rig, RIG_VFO_CURR, &before);
    if (rc != RIG_OK || before <= 0) return rc == RIG_OK ? -RIG_EPROTO : rc;
    *stage = "select transmit VFO";
    rc = rig_set_vfo(rig, tx);
    if (rc == RIG_OK) {
        *stage = "read transmit mode";
        rc = rig_get_mode(rig, RIG_VFO_CURR, &actual, &width);
        if (rc == RIG_OK && actual != desired) {
            *stage = "set transmit mode";
            rc = rig_set_mode(rig, RIG_VFO_CURR, desired, RIG_PASSBAND_NOCHANGE);
            if (rc == RIG_OK) {
                *stage = "verify transmit mode";
                rc = rig_get_mode(rig, RIG_VFO_CURR, &actual, &width);
                if (rc == RIG_OK && actual != desired) rc = -RIG_EPROTO;
            }
        }
    }
    /* A failed selector write can still have changed the radio. */
    int restore = rig_set_vfo(rig, rx);
    if (restore == RIG_OK) restore = rig_get_freq(rig, RIG_VFO_CURR, &after);
    if (restore == RIG_OK && after != before) restore = -RIG_EPROTO;
    if (restore != RIG_OK) { *stage = "restore receive VFO"; return restore; }
    split_t split = RIG_SPLIT_OFF;
    vfo_t actual_tx = RIG_VFO_NONE;
    int split_restore = rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &actual_tx);
    if (split_restore == RIG_OK)
        split_restore = rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, tx);
    if (split_restore == RIG_OK)
        split_restore = rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &actual_tx);
    if (split_restore == RIG_OK && (split != RIG_SPLIT_ON || actual_tx != tx))
        split_restore = -RIG_EPROTO;
    if (split_restore != RIG_OK) { *stage = "restore split mode"; return split_restore; }
    return rc;
}

/* Configure the current and, when split, transmit VFO via Hamlib's routing. */
static int ft8yl_set_usb_mode(RIG *rig, rmode_t desired, const char **stage) {
    rmode_t actual = RIG_MODE_NONE;
    pbwidth_t width = RIG_PASSBAND_NOCHANGE;
    split_t split = RIG_SPLIT_OFF;
    vfo_t tx = RIG_VFO_NONE;
    *stage = "read receive mode";
    int rc = rig_get_mode(rig, RIG_VFO_CURR, &actual, &width);
    if (rc != RIG_OK) return rc;
    if (actual != desired) {
        *stage = "set receive mode";
        rc = rig_set_mode(rig, RIG_VFO_CURR, desired, RIG_PASSBAND_NOCHANGE);
        if (rc != RIG_OK) return rc;
        *stage = "verify receive mode";
        rc = rig_get_mode(rig, RIG_VFO_CURR, &actual, &width);
        if (rc != RIG_OK) return rc;
        if (actual != desired) return -RIG_EPROTO;
    }
    *stage = "read split mode";
    rc = rig_get_split_vfo(rig, RIG_VFO_CURR, &split, &tx);
    if (rc != RIG_OK || split != RIG_SPLIT_ON) return rc;
    if (!ft8yl_known_tx_vfo(tx)) return -RIG_EPROTO;

    vfo_t current = RIG_VFO_NONE;
    *stage = "read current VFO";
    rc = rig_get_vfo(rig, &current);
    if (rc == -RIG_ENAVAIL || rc == -RIG_ENIMPL)
        return ft8yl_single_vfo_mode(rig, tx, desired, stage);
    if (rc != RIG_OK) return rc;

    *stage = "read transmit mode";
    rc = rig_get_split_mode(rig, RIG_VFO_CURR, &actual, &width);
    if (rc == RIG_OK && actual != desired) {
        *stage = "set transmit mode";
        rc = rig_set_split_mode(rig, RIG_VFO_CURR, desired, RIG_PASSBAND_NOCHANGE);
        if (rc == RIG_OK) {
            *stage = "verify transmit mode";
            rc = rig_get_split_mode(rig, RIG_VFO_CURR, &actual, &width);
            if (rc == RIG_OK && actual != desired) rc = -RIG_EPROTO;
        }
    }
    /* Some Hamlib VFO fallback operations leave split off; restore its prior state. */
    int restore = rig_set_split_vfo(rig, RIG_VFO_CURR, RIG_SPLIT_ON, tx);
    if (rc == RIG_OK && restore != RIG_OK) {
        *stage = "restore split mode";
        rc = restore;
    }
    return rc;
}

#endif
