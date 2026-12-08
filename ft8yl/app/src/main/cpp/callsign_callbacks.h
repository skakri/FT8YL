#pragma once

#include <stdbool.h>
#include <stdint.h>

// The bundled FT8/FT4 decoder exports this writable callsign callback interface.
enum hash_width { HASH_22, HASH_12, HASH_10 };
extern struct {
    bool (*lookup)(enum hash_width, uint32_t, char *);
    void (*save)(const char *, uint32_t);
} hash_if;
