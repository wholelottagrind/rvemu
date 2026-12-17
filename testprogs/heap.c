#include "libc/minilibc.h"

static unsigned char zeroes[8193];

int main(void) {
    unsigned char *start = brk(0);
    if (brk(start + 16384) != start + 16384) return 1;
    unsigned long sum = 0;
    for (unsigned long i = 0; i < 8193; ++i) {
        if (zeroes[i] != 0 || start[i] != 0) return 2;
        start[i] = (unsigned char)(i * 17);
    }
    for (unsigned long i = 0; i < 8193; ++i) sum += start[i];
    print_long((long)sum);
    puts("");
    return 0;
}
