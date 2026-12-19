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

unsigned mc_read(char *buf, unsigned max) {
    CON_BUF = (unsigned)buf;
    CON_LEN = max;
    CON_CTL = 1;                /* the machine waits here until the player answers */
    return CON_CNT;
}

unsigned mc_gets(char *buf, unsigned max) {
    unsigned count = mc_read(buf, max);
    buf[count] = 0;             /* the 0 is this function's doing, not the machine's */
    return count;
}

unsigned mc_read_password(char *buf, unsigned max) {
    HSM_BUF = (unsigned)buf;
    HSM_LEN = max;
    HSM_CTL = 3;
    return HSM_CNT;
}

void mc_sleep(unsigned ticks) {
    TIMER_TICKS = ticks;
    TIMER_CTL = 1;              /* the machine waits here until the time is up */
}

unsigned mc_ticks(void) {
    return TIMER_NOW;
}

void mc_pulse(int face, int level, unsigned seconds) {
    mc_redstone(face, level);
    while (seconds > 3000) {    /* more ticks than one sleep can hold */
        mc_sleep(60000u);
        seconds -= 3000;
    }
    mc_sleep(seconds * MC_TICKS_PER_SECOND);
    mc_redstone(face, 0);
}

void mc_reboot(void) {
    TIMER_CTL = 2;
    for (;;) {}                 /* not reached: the machine stops at that write */
}

int mc_disk_present(void) {
    return DISK_STATUS & 1;
}

int mc_disk_protected(void) {
    return (DISK_STATUS >> 1) & 1;
}

unsigned mc_disk_read(unsigned pos, void *buf, unsigned len) {
    DISK_POS = pos;
    DISK_BUF = (unsigned)buf;
    DISK_LEN = len;
    DISK_CTL = 1;
    return DISK_CNT;
}

unsigned mc_disk_write(unsigned pos, const void *buf, unsigned len) {
    DISK_POS = pos;
    DISK_BUF = (unsigned)buf;
    DISK_LEN = len;
    DISK_CTL = 2;
    return DISK_CNT;
}

/* ---- the heap: see mc.h for the layout ---- */

#define HEAP_HEADER 2
#define HEAP_IN_USE 1u

static int heap_ready;

static unsigned *heap_next(unsigned *block) {
    return (unsigned *)((char *)block + HEAP_HEADER + (*block & ~HEAP_IN_USE));
}

void *malloc(size_t size) {
    unsigned *first = (unsigned *)MC_HEAP_START, *end = (unsigned *)MC_HEAP_END, *block;
    unsigned want = (unsigned)size;

    if (!heap_ready) {                          /* to begin with, the whole heap is one free block */
        *first = (MC_HEAP_END - MC_HEAP_START) - HEAP_HEADER;
        heap_ready = 1;
    }
    if (want > MC_HEAP_END - MC_HEAP_START) return 0;
    want = (want + 1) & ~1u;                    /* even sizes keep every block on an even address */
    if (want == 0) want = 2;

    for (block = first; block < end; block = heap_next(block)) {
        if (*block & HEAP_IN_USE) continue;
        while (heap_next(block) < end && !(*heap_next(block) & HEAP_IN_USE)) {
            *block += HEAP_HEADER + *heap_next(block);          /* join the free block that follows */
        }
        if (*block < want) continue;
        if (*block - want >= HEAP_HEADER + 2) {                 /* cut off the part not needed */
            unsigned *rest = (unsigned *)((char *)block + HEAP_HEADER + want);
            *rest = *block - want - HEAP_HEADER;
            *block = want;
        }
        *block |= HEAP_IN_USE;
        return block + 1;
    }
    return 0;
}

void free(void *p) {
    if (p) ((unsigned *)p)[-1] &= ~HEAP_IN_USE;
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

int strncmp(const char *a, const char *b, size_t n) {
    for (; n; n--, a++, b++) {
        if (*a != *b) return (unsigned char)*a - (unsigned char)*b;
        if (!*a) break;
    }
    return 0;
}

char *strcpy(char *to, const char *from) {
    char *t = to;
    while ((*t++ = *from++)) {}
    return to;
}

char *strncpy(char *to, const char *from, size_t n) {
    size_t i = 0;
    for (; i < n && from[i]; i++) to[i] = from[i];
    for (; i < n; i++) to[i] = 0;
    return to;
}

char *strcat(char *to, const char *from) {
    strcpy(to + strlen(to), from);
    return to;
}

char *strchr(const char *s, int c) {
    for (;; s++) {
        if (*s == (char)c) return (char *)s;
        if (!*s) return 0;
    }
}

void *memmove(void *to, const void *from, size_t n) {
    char *t = to;
    const char *f = from;
    if (t < f) {
        while (n--) *t++ = *f++;
    } else {
        while (n--) t[n] = f[n];
    }
    return to;
}

int memcmp(const void *a, const void *b, size_t n) {
    const unsigned char *x = a, *y = b;
    for (; n; n--, x++, y++) {
        if (*x != *y) return *x - *y;
    }
    return 0;
}

/* Prints an unsigned number in a base, at least width characters wide. */
static void put_number(unsigned value, unsigned base, int width, char pad) {
    char digits[16];
    int count = 0;
    do {
        digits[count++] = "0123456789abcdef"[value % base];
        value /= base;
    } while (value);
    for (; width > count; width--) mc_putc(pad);
    while (count) mc_putc(digits[--count]);
}

void mc_printf(const char *format, ...) {
    __builtin_va_list args;
    __builtin_va_start(args, format);
    for (; *format; format++) {
        if (*format != '%') {
            mc_putc(*format);
            continue;
        }
        char pad = ' ';
        int width = 0;
        format++;
        if (*format == '0') pad = '0';
        while (*format >= '0' && *format <= '9') width = width * 10 + (*format++ - '0');
        switch (*format) {
            case 'd': {
                int value = __builtin_va_arg(args, int);
                if (value < 0) {
                    mc_putc('-');
                    value = -value;
                    width--;
                }
                put_number((unsigned)value, 10, width, pad);
                break;
            }
            case 'u': put_number(__builtin_va_arg(args, unsigned), 10, width, pad); break;
            case 'x': put_number(__builtin_va_arg(args, unsigned), 16, width, pad); break;
            case 'c': mc_putc((char)__builtin_va_arg(args, int)); break;
            case 's': {
                const char *s = __builtin_va_arg(args, const char *);
                for (int n = (int)strlen(s); width > n; width--) mc_putc(' ');
                mc_puts(s);
                break;
            }
            case 0: __builtin_va_end(args); return;       /* a lone % at the end */
            default: mc_putc(*format);                     /* %% and anything unknown */
        }
    }
    __builtin_va_end(args);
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
