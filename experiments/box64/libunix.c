// Linux x86-64 guest DSO. Resolve write through libc without a startup runtime.
extern long write(int fd, const void *buffer, unsigned long count);

int easyexe_emit(const char *message, unsigned long length) {
    if (length != 15) return 1;
    return write(1, message, length) == (long)length ? 38 : 2;
}
