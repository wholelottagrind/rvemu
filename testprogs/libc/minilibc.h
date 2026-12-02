#ifndef MINILIBC_H
#define MINILIBC_H

long write(int fd, const void *buf, unsigned long len);
void exit(int code);
unsigned long strlen(const char *s);
int puts(const char *s);
void print_long(long v);

#endif
