#include "minilibc.h"

#define SYS_WRITE 64
#define SYS_EXIT 93

static long syscall3(long n, long a0, long a1, long a2) {
    register long r_a0 __asm__("a0") = a0;
    register long r_a1 __asm__("a1") = a1;
    register long r_a2 __asm__("a2") = a2;
    register long r_a7 __asm__("a7") = n;
    __asm__ volatile("ecall" : "+r"(r_a0) : "r"(r_a1), "r"(r_a2), "r"(r_a7) : "memory");
    return r_a0;
}

long syscall(long n, long a0, long a1, long a2, long a3) {
    register long r_a0 __asm__("a0") = a0;
    register long r_a1 __asm__("a1") = a1;
    register long r_a2 __asm__("a2") = a2;
    register long r_a3 __asm__("a3") = a3;
    register long r_a7 __asm__("a7") = n;
    __asm__ volatile("ecall" : "+r"(r_a0) : "r"(r_a1), "r"(r_a2), "r"(r_a3), "r"(r_a7) : "memory");
    return r_a0;
}

long read(int fd, void *buf, unsigned long len) {
    return syscall3(63, fd, (long)buf, (long)len);
}

long openat(int dirfd, const char *path, int flags, int mode) {
    return syscall(56, dirfd, (long)path, flags, mode);
}

long close(int fd) {
    return syscall3(57, fd, 0, 0);
}

void *brk(void *address) {
    return (void *)syscall3(214, (long)address, 0, 0);
}

long write(int fd, const void *buf, unsigned long len) {
    return syscall3(SYS_WRITE, fd, (long)buf, (long)len);
}

void exit(int code) {
    syscall3(SYS_EXIT, code, 0, 0);
    for (;;) {
    }
}

unsigned long strlen(const char *s) {
    unsigned long n = 0;
    while (s[n]) n++;
    return n;
}

int puts(const char *s) {
    write(1, s, strlen(s));
    write(1, "\n", 1);
    return 0;
}

void print_long(long v) {
    char buf[24];
    int i = sizeof(buf);
    unsigned long u = v < 0 ? -(unsigned long)v : (unsigned long)v;
    do {
        buf[--i] = (char)('0' + u % 10);
        u /= 10;
    } while (u != 0);
    if (v < 0) buf[--i] = '-';
    write(1, buf + i, sizeof(buf) - i);
}
