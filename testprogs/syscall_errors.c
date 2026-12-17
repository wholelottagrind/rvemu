#include "libc/minilibc.h"

int main(void) {
    const char data[] = "unused";
    print_long(syscall(9999, 0, 0, 0, 0)); puts("");
    print_long(write(-1, data, 1)); puts("");
    print_long(close(999)); puts("");
    print_long(write(1, (void *)1, 0)); puts("");
    print_long(openat(-1, "relative", 0, 0)); puts("");
    return 7;
}
