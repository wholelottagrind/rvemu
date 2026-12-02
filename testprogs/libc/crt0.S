    .section .text._start
    .globl _start
_start:
    .option push
    .option norelax
    la      gp, __global_pointer$
    .option pop
    ld      a0, 0(sp)           # argc
    addi    a1, sp, 8           # argv
    call    main
    li      a7, 93              # exit
    ecall
