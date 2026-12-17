/* gatehouse -- a ticket gate with a small command prompt. It shows a serial number and wants the ticket code that goes with it. */
#include "mc.h"

#define MAX_TRIES 3

struct gate {
    unsigned serial;            /* what the gate shows */
    unsigned char tries;        /* wrong tickets left before a new serial is issued */
    unsigned tickets_seen;
};

static struct gate gate;

/* one entry for each possible hex digit of the serial */
static const unsigned char mix[16] = {7, 12, 1, 9, 14, 3, 10, 5, 0, 15, 6, 11, 2, 13, 4, 8};

static unsigned rotate_left(unsigned value, unsigned places) {
    return (value << places) | (value >> (16 - places));
}

/* The ticket code that goes with a serial number. */
static unsigned ticket_for(unsigned serial) {
    unsigned code = 0x6d63;
    for (unsigned i = 0; i < 4; i++) {
        unsigned digit = (serial >> (4 * i)) & 0xf;
        code = rotate_left(code, 3) ^ mix[digit];
        code += i * 0x11;
    }
    return code;
}

static void new_serial(void) {
    gate.serial = mc_random();
    gate.tries = MAX_TRIES;
}

static void show_status(void) {
    mc_printf("serial %04x, %u tickets seen, %u tries left\n", gate.serial, gate.tickets_seen, gate.tries);
}

/* Returns 1 if the gate opened. */
static int try_ticket(const char *text) {
    gate.tickets_seen++;
    if (mc_parse_hex(text) == ticket_for(gate.serial)) {
        mc_puts("Ticket accepted. Gate open.\n");
        mc_redstone(MC_BACK, 15);
        return 1;
    }
    gate.tries--;
    if (gate.tries == 0) {
        new_serial();
        mc_printf("Too many bad tickets. New serial: %04x\n", gate.serial);
    } else {
        mc_printf("Bad ticket. %u tries left.\n", gate.tries);
    }
    return 0;
}

int main(void) {
    char line[32];
    mc_puts("GATEHOUSE\nType help for commands.\n");
    new_serial();
    show_status();
    for (;;) {
        mc_puts("gate> ");
        mc_gets(line, sizeof line - 1);
        if (strcmp(line, "help") == 0) {
            mc_puts("status          show the serial number\n"
                    "ticket CODE     present a ticket: four hex digits\n");
        } else if (strcmp(line, "status") == 0) {
            show_status();
        } else if (strncmp(line, "ticket ", 7) == 0) {
            if (try_ticket(line + 7)) return 0;
        } else if (line[0]) {
            mc_printf("Unknown command: %s\n", line);
        }
    }
}
