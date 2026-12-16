/* quiz.c -- a times-table lock, written in C. Answer the question and it switches its redstone signal on. */
#include "mc.h"

static void put_number(unsigned n) {
    char digits[5];
    int count = 0;
    do {
        digits[count++] = '0' + n % 10;
        n /= 10;
    } while (n);
    while (count) mc_putc(digits[--count]);
}

static unsigned read_number(const char *s) {
    unsigned n = 0;
    while (*s >= '0' && *s <= '9') n = n * 10 + (*s++ - '0');
    return n;
}

int main(void) {
    char answer[8];
    for (;;) {
        unsigned a = 2 + mc_random() % 11;
        unsigned b = 2 + mc_random() % 11;
        mc_puts("What is ");
        put_number(a);
        mc_puts(" x ");
        put_number(b);
        mc_puts("?\n");

        mc_gets(answer, sizeof answer - 1);
        if (read_number(answer) == a * b) {
            mc_puts("Correct. Signal on.\n");
            mc_redstone(MC_BACK, 15);
            return 0;
        }
        mc_puts("Not quite. Try another.\n");
    }
}
