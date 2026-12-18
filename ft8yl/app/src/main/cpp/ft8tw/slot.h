// One slot's decode, shared by the JNI codec and its host tests.
#pragma once

#include <stdbool.h>

#include <common/monitor.h>
#include <ft8/message.h>

typedef struct {
    int passes;            ///< Decode, subtract what was decoded, decode the rest again.
    int retry_iterations;  ///< LDPC iterations for a candidate that failed the first 12.
    int retry_limit;       ///< Candidates past this rank are retried only with a score of 30.
    int min_score;         ///< Candidate sync score threshold.
    int crowded_min_score; ///< Threshold when more than 80 candidates pass (0: never).
    int aligned_limit;     ///< Failed candidates per pass retried from the audio, best first.
} ftx_slot_params_t;

typedef struct {
    ftx_message_t message;
    float snr;  ///< dB, referred to 2500 Hz
    float time; ///< seconds into the samples, as the waterfall places the candidate
    float freq; ///< tone 0, Hz, as the waterfall places it
} ftx_slot_decode_t;

/**
 * Decode [samples] (modified: decoded signals are subtracted from it) into [out], at most [max],
 * each message once, strongest passes first. [mon] must be initialised for the mode and rate.
 * [known] messages, decoded earlier from the start of the same slot, are not searched for again:
 * they are measured on these samples, listed first and subtracted before the first pass.
 */
int ftx_decode_slot(monitor_t* mon, float* samples, int num_samples, int rate, bool ft4, const ftx_slot_params_t* params,
                    const ftx_slot_decode_t* known, int num_known, ftx_slot_decode_t* out, int max);
