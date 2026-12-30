// Linux x86-64, independent of libc. Used by both the host lab and the signed Android module.
    .section .rodata
msg:
    .ascii "easyexe-x86_64/1\n"
    .equ length, . - msg

    .text
    .global _start
_start:
    mov $1, %eax
    mov $1, %edi
    lea msg(%rip), %rsi
    mov $length, %edx
    syscall
    cmp $length, %rax
    jne failed
    mov $37, %edi
    jmp finish
failed:
    mov $1, %edi
finish:
    mov $60, %eax
    syscall
    .section .note.GNU-stack,"",@progbits
