/* x86-64 laboratory only. Missing glibc entry points for X11, Xau and
 * Fontconfig under Box64/Bionic. No dependency on the host libc at run time. */
#include <stdlib.h>
#include <stdint.h>
#include <sys/select.h>

long __fdelt_chk(long fd)
{
    if (fd < 0 || fd >= FD_SETSIZE) __builtin_trap();
    return fd / (8 * sizeof(long));
}

void __explicit_bzero_chk(void *ptr, size_t len, size_t capacity)
{
    if (len > capacity) __builtin_trap();
    volatile unsigned char *bytes = ptr;
    while (len--) *bytes++ = 0;
}

/* This experiment runs with LANG=C only. */
char *dcgettext(const char *domain, const char *msg, int category)
{
    return (char *)msg;
}

/* Fontconfig needs a per-instance non-cryptographic PRNG. Use the 31-bit
 * LCG for all buffer sizes. This is not glibc's full random state ABI. */
int initstate_r(unsigned seed, char *state, size_t n, struct random_data *r)
{
    if (n < 8) return -1;
    r->state = (int32_t *)(state + 4);
    __builtin_memcpy(r->state, &seed, sizeof(seed));
    return 0;
}

int random_r(struct random_data *r, int32_t *v)
{
    uint32_t prior;
    __builtin_memcpy(&prior, r->state, sizeof(prior));
    int32_t next = (prior * 1103515245u + 12345u) & 0x7fffffffu;
    __builtin_memcpy(r->state, &next, sizeof(next));
    *v = next;
    return 0;
}
