#include "libc/minilibc.h"

static long fib(long n) {
    return n < 2 ? n : fib(n - 1) + fib(n - 2);
}

int main(void) {
    write(1, "fib(20) = ", 10);
    print_long(fib(20));
    write(1, "\n", 1);
    return (int)(fib(10) % 256);
}
