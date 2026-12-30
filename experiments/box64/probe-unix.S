// Linux x86-64 PIE. Resolve libc through PLT, then load the private guest DSO.
    .section .rodata
message: .asciz "easyexe-unix/1\n"
symbol:  .asciz "easyexe_emit"
    .text
    .global _start
_start:
    cmpq $2, (%rsp)
    jne no_library
    mov 16(%rsp), %rdi  // argv[1] is the verified absolute DSO path.
    mov $2, %esi // RTLD_NOW
    call dlopen@PLT
    test %rax, %rax
    jz no_library
    mov %rax, %rdi
    lea symbol(%rip), %rsi
    call dlsym@PLT
    test %rax, %rax
    jz no_symbol
    mov %rax, %r12
    lea message(%rip), %rdi
    call strlen@PLT
    mov %rax, %rsi
    lea message(%rip), %rdi
    call *%r12
    mov %eax, %edi
    jmp finish
no_library:
    mov $3, %edi
    jmp finish
no_symbol:
    mov $4, %edi
finish:
    mov $60, %eax
    syscall
    .section .note.GNU-stack,"",@progbits
