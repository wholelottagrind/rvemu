#include "libc/minilibc.h"

int main(void) {
    volatile long a = -9223372036854775807L - 1;
    volatile long b = 37;
    volatile unsigned long u = ~0UL;
    print_long(a / b); puts("");
    print_long(a % b); puts("");
    print_long((long)(u / (unsigned long)b)); puts("");
    print_long((long)(u % (unsigned long)b)); puts("");
    print_long((int)0x80000000U); puts("");
    print_long((long)((unsigned long)a >> 63)); puts("");
    return 0;
}
