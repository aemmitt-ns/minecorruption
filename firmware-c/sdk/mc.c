/* mc.c -- the library behind mc.h. Linked into every level; functions a level
 * does not use are left out of the finished program. */
#include "mc.h"

void mc_putc(char c) {
    CON_TX = (unsigned char)c;
}

void mc_puts(const char *s) {
    while (*s) mc_putc(*s++);
}

void mc_put_dec(unsigned value) {
    char digits[5];
    int count = 0;
    do {
        digits[count++] = '0' + value % 10;
        value /= 10;
    } while (value);
    while (count) mc_putc(digits[--count]);
}

void mc_put_hex(unsigned value) {
    static const char digits[] = "0123456789abcdef";
    for (int shift = 12; shift >= 0; shift -= 4) mc_putc(digits[(value >> shift) & 15]);
}

unsigned mc_gets(char *buf, unsigned max) {
    CON_BUF = (unsigned)buf;
    CON_LEN = max;
    CON_CTL = 1;                /* the machine waits here until the player answers */
    unsigned count = CON_CNT;
    buf[count] = 0;
    return count;
}

unsigned mc_parse_dec(const char *s) {
    unsigned value = 0;
    while (*s >= '0' && *s <= '9') value = value * 10 + (*s++ - '0');
    return value;
}

unsigned mc_parse_hex(const char *s) {
    unsigned value = 0;
    for (;; s++) {
        char c = *s;
        unsigned digit;
        if (c >= '0' && c <= '9') digit = c - '0';
        else if (c >= 'a' && c <= 'f') digit = c - 'a' + 10;
        else if (c >= 'A' && c <= 'F') digit = c - 'A' + 10;
        else return value;
        value = (value << 4) | digit;
    }
}

unsigned char mc_redstone_in(int face) {
    return RS_IN(face);
}

void mc_redstone(int face, unsigned char level) {
    RS_OUT(face) = level;
}

unsigned mc_random(void) {
    return RNG;
}

unsigned mc_random_below(unsigned n) {
    return RNG % n;
}

int mc_check_password(const char *attempt) {
    HSM_BUF = (unsigned)attempt;
    HSM_CTL = 1;
    return HSM_STATUS;
}

int mc_open_with_password(const char *attempt, int face) {
    HSM_BUF = (unsigned)attempt;
    HSM_FACE = (unsigned char)face;
    HSM_CTL = 2;
    return HSM_STATUS;
}

void mc_protect_pages(unsigned char first, unsigned char last, unsigned char allow) {
    for (unsigned page = first; page <= last; page++) {
        MPU_PAGE = (unsigned char)page;
        MPU_PERM = allow;
    }
}

void mc_protect_on(int lock) {
    MPU_CTL = lock ? 3 : 1;
}

void mc_halt(void) {
    __asm__ volatile("bis #0x10, r2\n nop");      /* CPUOFF */
    for (;;) {}
}

size_t strlen(const char *s) {
    size_t n = 0;
    while (s[n]) n++;
    return n;
}

int strcmp(const char *a, const char *b) {
    while (*a && *a == *b) a++, b++;
    return (unsigned char)*a - (unsigned char)*b;
}

void *memcpy(void *to, const void *from, size_t n) {
    char *t = to;
    const char *f = from;
    while (n--) *t++ = *f++;
    return to;
}

void *memset(void *to, int value, size_t n) {
    char *t = to;
    while (n--) *t++ = (char)value;
    return to;
}

/* The compiler sometimes calls these two by their ordinary names of its own accord
 * (to copy a struct, or to zero an array), so those names must exist too. */
__asm__(".global memcpy\n.set memcpy, _memcpy\n.global memset\n.set memset, _memset");
