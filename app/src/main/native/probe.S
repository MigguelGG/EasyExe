// Linux AArch64. No libc, dynamic loader, external file or child process.
#include <asm/unistd.h>

    .section .rodata
out_text:
    .ascii "easyexe-probe/1 arm64-v8a\n"
    .equ out_len, . - out_text
err_text:
    .ascii "easyexe-probe: stderr ok\n"
    .equ err_len, . - err_text

    .text
    .global _start
    .type _start, %function
_start:
    mov x0, #1
    adr x1, out_text
    mov x2, #out_len
    mov x8, #__NR_write
    svc #0
    cmp x0, x2
    b.ne failed

    mov x0, #2
    adr x1, err_text
    mov x2, #err_len
    mov x8, #__NR_write
    svc #0
    cmp x0, x2
    b.ne failed
    mov x0, #42
    b finish
failed:
    mov x0, #1
finish:
    mov x8, #__NR_exit
    svc #0
    .size _start, . - _start
