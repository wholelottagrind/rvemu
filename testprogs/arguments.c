#include "libc/minilibc.h"

int main(int argc, char **argv) {
    print_long(argc); puts("");
    /* argv[0] differs between the host and the reference runner. */
    for (int i = 1; i < argc; ++i) puts(argv[i]);
    return argv[argc] != 0;
}
