#include "libc/minilibc.h"

static long values[] = {42, -9, 0, 17, -9223372036854775807L - 1, 42, 9223372036854775807L};

int main(void) {
    unsigned long count = sizeof(values) / sizeof(values[0]);
    for (unsigned long i = 1; i < count; ++i) {
        long value = values[i];
        unsigned long j = i;
        while (j > 0 && values[j - 1] > value) {
            values[j] = values[j - 1];
            --j;
        }
        values[j] = value;
    }
    for (unsigned long i = 0; i < count; ++i) {
        print_long(values[i]);
        puts("");
    }
    return 0;
}
