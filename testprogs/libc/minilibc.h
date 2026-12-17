#ifndef MINILIBC_H
#define MINILIBC_H

long write(int fd, const void *buf, unsigned long len);
long read(int fd, void *buf, unsigned long len);
long openat(int dirfd, const char *path, int flags, int mode);
long close(int fd);
void *brk(void *address);
long syscall(long number, long a0, long a1, long a2, long a3);
void exit(int code);
unsigned long strlen(const char *s);
int puts(const char *s);
void print_long(long v);

#endif
