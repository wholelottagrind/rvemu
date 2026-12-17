#include "libc/minilibc.h"

int main(void) {
    char buffer[257];
    for (;;) {
        long count = read(0, buffer, sizeof(buffer));
        if (count < 0) return 1;
        if (count == 0) return 0;
        long done = 0;
        while (done < count) {
            long written = write(1, buffer + done, (unsigned long)(count - done));
            if (written <= 0) return 2;
            done += written;
        }
    }
}
