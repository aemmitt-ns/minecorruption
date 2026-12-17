/* quiz -- a times-table lock. Answer the question and it switches its redstone signal on. */
#include "mc.h"

int main(void) {
    char answer[8];
    for (;;) {
        unsigned a = 2 + mc_random_below(11);
        unsigned b = 2 + mc_random_below(11);
        mc_puts("What is ");
        mc_put_dec(a);
        mc_puts(" x ");
        mc_put_dec(b);
        mc_puts("?\n");

        mc_gets(answer, sizeof answer - 1);
        if (mc_parse_dec(answer) == a * b) {
            mc_puts("Correct. Signal on.\n");
            mc_redstone(MC_BACK, 15);
            return 0;
        }
        mc_puts("Not quite. Try another.\n");
    }
}
