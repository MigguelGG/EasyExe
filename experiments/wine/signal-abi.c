// Compare the host and guest libc layouts used by the Wine Lab adapter.
// Build for glibc x86-64 and again with the API 29 AArch64 NDK compiler.
#define _GNU_SOURCE
#include <sched.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

int main(void)
{
    printf("size=%zu handler=%zu mask=%zu flags=%zu restorer=%zu sigset=%zu cpu_set=%zu\n",
           sizeof(struct sigaction), offsetof(struct sigaction, sa_handler),
           offsetof(struct sigaction, sa_mask), offsetof(struct sigaction, sa_flags),
           offsetof(struct sigaction, sa_restorer), sizeof(sigset_t), sizeof(cpu_set_t));
#ifdef __ANDROID__
    // Guest signal numbers used by Wine 10 server/signal.c on Linux x86-64.
    const int ids[] = { SIGCHLD, SIGHUP, SIGINT, SIGALRM, SIGIO, SIGQUIT, SIGTERM, 33 };
    sigset_t set;
    if (sigemptyset(&set)) return 1;
    for (size_t i = 0; i < sizeof(ids) / sizeof(ids[0]); ++i)
        if (sigaddset(&set, ids[i])) return 1;
    uint64_t mask;
    _Static_assert(sizeof(set) == sizeof(mask), "Requires Bionic LP64");
    memcpy(&mask, &set, sizeof(mask));
    printf("Bionic signal mask=0x%llx\n", (unsigned long long)mask);
    if (mask != UINT64_C(0x110016007)) return 2;
    return offsetof(struct sigaction, sa_handler) != 8 || sizeof(cpu_set_t) != 128;
#else
    return sizeof(struct sigaction) != 152 || offsetof(struct sigaction, sa_handler) != 0 ||
           offsetof(struct sigaction, sa_mask) != 8 || offsetof(struct sigaction, sa_flags) != 136 ||
           offsetof(struct sigaction, sa_restorer) != 144 || sizeof(cpu_set_t) != 128;
#endif
}
