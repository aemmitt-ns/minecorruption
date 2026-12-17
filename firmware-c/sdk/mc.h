/* mc.h -- the Minecorruption computer, for firmware written in C.
 *
 * Include this and you have everything a level needs: text in and out, redstone,
 * random numbers, the security module, memory protection, and the handful of
 * string functions C programs expect. There is no standard library; this is it.
 *
 * Everything the machine does is a memory-mapped register, listed at the bottom.
 * The functions are small wrappers, and you can use the registers directly instead.
 */
#ifndef MC_H
#define MC_H

typedef __SIZE_TYPE__ size_t;

/* In the finished program every library routine's name starts with an underscore
 * (mc_puts is _mc_puts in the debugger), so anyone reading the disassembly can tell
 * the level's own code from the furniture. In C you still write the plain name. */
#define MC_LIB(name) __asm__("_" #name)

/* ---- the terminal ------------------------------------------------------- */

void mc_putc(char c) MC_LIB(mc_putc);
void mc_puts(const char *s) MC_LIB(mc_puts);                /* no newline added */
void mc_put_dec(unsigned value) MC_LIB(mc_put_dec);            /* 0 to 65535 */
void mc_put_hex(unsigned value) MC_LIB(mc_put_hex);            /* always four digits */

/* Waits for the player to type a line. Stores at most max characters and then a 0,
 * so buf needs room for max + 1. Returns the number of characters stored.
 * Nothing stops you passing a max bigger than the buffer: that is your bug to write. */
unsigned mc_gets(char *buf, unsigned max) MC_LIB(mc_gets);

unsigned mc_parse_dec(const char *s) MC_LIB(mc_parse_dec);       /* stops at the first non-digit */
unsigned mc_parse_hex(const char *s) MC_LIB(mc_parse_hex);       /* 0-9, a-f, A-F */

/* ---- redstone ----------------------------------------------------------- */

/* Faces are relative to the screen; left and right are as you look at it. */
enum { MC_FRONT, MC_BACK, MC_LEFT, MC_RIGHT, MC_TOP, MC_BOTTOM };

unsigned char mc_redstone_in(int face) MC_LIB(mc_redstone_in);                 /* signal arriving, 0-15 */
void mc_redstone(int face, unsigned char level) MC_LIB(mc_redstone);        /* signal to emit, 0-15 */

/* ---- random numbers ----------------------------------------------------- */

unsigned mc_random(void) MC_LIB(mc_random);                   /* 0 to 65535 */
unsigned mc_random_below(unsigned n) MC_LIB(mc_random_below);       /* 0 to n-1 */

/* ---- the security module ------------------------------------------------ */

/* The module holds a password that is not in this machine's memory (it is set on the
 * block, in the editor or with /minecorruption secret). These ask it about an attempt. */
int mc_check_password(const char *attempt) MC_LIB(mc_check_password);                 /* 1 if right */
int mc_open_with_password(const char *attempt, int face) MC_LIB(mc_open_with_password);   /* if right, the module itself drives that face to 15 */

/* ---- memory protection --------------------------------------------------- */

#define MC_WRITE   1
#define MC_EXECUTE 2

/* Memory is in pages of 256 bytes; page n is addresses n*256 to n*256+255.
 * Set what each page allows, then switch protection on. With lock set it cannot be
 * changed again until the machine is rebooted. */
void mc_protect_pages(unsigned char first, unsigned char last, unsigned char allow) MC_LIB(mc_protect_pages);
void mc_protect_on(int lock) MC_LIB(mc_protect_on);

/* ---- the rest ------------------------------------------------------------ */

void mc_halt(void) MC_LIB(mc_halt) __attribute__((noreturn));   /* stop the program; returning from main does the same */

size_t strlen(const char *s) MC_LIB(strlen);
int strcmp(const char *a, const char *b) MC_LIB(strcmp);
void *memcpy(void *to, const void *from, size_t n) MC_LIB(memcpy);
void *memset(void *to, int value, size_t n) MC_LIB(memset);

/* ---- the registers themselves --------------------------------------------- */

#define MC_REG8(addr)  (*(volatile unsigned char *)(addr))
#define MC_REG16(addr) (*(volatile unsigned int *)(addr))

#define RS_IN(face)  MC_REG8(0x20 + (face))
#define RS_OUT(face) MC_REG8(0x28 + (face))

#define CON_TX  MC_REG8(0x30)       /* write a character to print it */
#define CON_BUF MC_REG16(0x32)      /* where input should be stored */
#define CON_LEN MC_REG16(0x34)      /* the most characters to accept */
#define CON_CTL MC_REG8(0x36)       /* write 1 to ask for a line */
#define CON_CNT MC_REG16(0x38)      /* how many characters arrived */

#define RNG MC_REG16(0x40)          /* a new value on every read */

#define HSM_BUF    MC_REG16(0x50)
#define HSM_CTL    MC_REG8(0x52)    /* 1: check; 2: check and open HSM_FACE */
#define HSM_STATUS MC_REG8(0x53)
#define HSM_FACE   MC_REG8(0x54)

#define MPU_PAGE MC_REG8(0x60)
#define MPU_PERM MC_REG8(0x61)
#define MPU_CTL  MC_REG8(0x62)      /* bit 0 enforce, bit 1 lock */

#endif
