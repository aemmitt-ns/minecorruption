/* LEVEL -- say in a line what this lock is and what it teaches. */
#include "mc.h"

int main(void) {
    char answer[16];
    for (;;) {
        mc_puts("Password?\n");
        mc_gets(answer, sizeof answer - 1);
        if (strcmp(answer, "change me") == 0) {
            mc_puts("Correct.\n");
            mc_redstone(MC_BACK, 15);       /* signal on, out of the back */
            return 0;                        /* returning from main stops the machine */
        }
        mc_puts("Wrong.\n");
    }
}
