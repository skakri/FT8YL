#include "slot.h"

#include <string.h>

#include <ft8/constants.h>
#include <ft8/decode.h>
#include <ft8/encode.h>

#include "signal.h"

enum { MAX_CANDIDATES = 300, MAX_DECODES = 256 };

int ftx_decode_slot(monitor_t* mon, float* samples, int num_samples, int rate, bool ft4, const ftx_slot_params_t* params,
                    const ftx_slot_decode_t* known, int num_known, ftx_slot_decode_t* out, int max) {
    // Static rather than stack: callers serialize decoding (ft8tw's decode_lock).
    static ftx_candidate_t candidates[MAX_CANDIDATES];
    static uint8_t tones[MAX_DECODES][FT4_NN];
    static ftx_alignment_t found[MAX_DECODES];
    if (max > MAX_DECODES) max = MAX_DECODES;
    int count = 0;
    for (int k = 0; k < num_known && count < max; k++) {
        if (ft4) ft4_encode(known[k].message.payload, tones[count]);
        else ft8_encode(known[k].message.payload, tones[count]);
        found[count] = ftx_align(samples, num_samples, rate, tones[count], ft4, known[k].time, known[k].freq);
        out[count] = known[k];
        out[count].snr = ftx_snr_at(samples, num_samples, rate, tones[count], ft4, found[count]);
        count++;
    }
    for (int k = 0; k < count; k++) ftx_subtract(samples, num_samples, rate, tones[k], ft4, found[k]);
    for (int pass = 0; pass < params->passes && count < max; pass++) {
        if (pass > 0) monitor_reset(mon);
        for (int pos = 0; pos + mon->block_size <= num_samples; pos += mon->block_size)
            monitor_process(mon, samples + pos);
        int n = ftx_find_candidates(&mon->wf, MAX_CANDIDATES, candidates, params->min_score);
        if (params->crowded_min_score > 0 && n > 80)
            n = ftx_find_candidates(&mon->wf, MAX_CANDIDATES, candidates, params->crowded_min_score);
        int first = count, aligned = 0;
        for (int i = 0; i < n && count < max; i++) {
            const ftx_candidate_t* cand = &candidates[i];
            float time = ((float)cand->time_sub / mon->wf.time_osr + (float)cand->time_offset) * mon->symbol_period;
            float freq = ((float)cand->freq_sub / mon->wf.freq_osr + (float)(mon->min_bin + cand->freq_offset)) / mon->symbol_period;
            ftx_message_t msg;
            ftx_decode_status_t status;
            if (!ftx_decode_candidate(&mon->wf, cand, 12, &msg, &status)) {
                bool retry = i < params->retry_limit || cand->score >= 30;
                if (!(retry && ftx_decode_candidate(&mon->wf, cand, params->retry_iterations, &msg, &status))
                    && !(aligned++ < params->aligned_limit
                         && ftx_decode_at(samples, num_samples, rate, ft4, time, freq, params->retry_iterations, &msg)))
                    continue;
            }
            bool duplicate = ftx_message_get_type(&msg) == FTX_MESSAGE_TYPE_UNKNOWN;
            for (int k = 0; k < count && !duplicate; k++)
                duplicate = out[k].message.hash == msg.hash && memcmp(out[k].message.payload, msg.payload, sizeof(msg.payload)) == 0;
            if (duplicate) continue;
            if (ft4) ft4_encode(msg.payload, tones[count]);
            else ft8_encode(msg.payload, tones[count]);
            found[count] = ftx_align(samples, num_samples, rate, tones[count], ft4, time, freq);
            // Measured from the audio this pass sees: the sync score saturates for strong signals.
            out[count] = (ftx_slot_decode_t){
                .message = msg,
                .snr = ftx_snr_at(samples, num_samples, rate, tones[count], ft4, found[count]),
                .time = time,
                .freq = freq,
            };
            count++;
        }
        if (count == first) break; // nothing new: another pass would find the same
        if (pass + 1 < params->passes)
            for (int k = first; k < count; k++) ftx_subtract(samples, num_samples, rate, tones[k], ft4, found[k]);
    }
    return count;
}
