/* mc.h -- the Minecorruption computer, for firmware written in C.
 *
 * Include this and you have everything a level needs: text in and out, redstone,
 * random numbers, the security module, memory protection, and the handful of
 * string functions C programs expect. There is no standard library; this is it.
 *
 * Everything the machine does is a memory-mapped register, listed at the bottom.
 * The functions are small wrappers, and you can use the registers directly instead.
 *
 * The machine: a 16-bit MSP430. int and pointers are 16 bits, char is 8, long is 32.
 * It runs about 40,000 instructions a second in the game. Memory is 64 KB:
 *
 *     0x0020-0x006f   the device registers at the bottom of this file
 *     0x2000-         your global variables
 *          -0x43ff    the stack, which starts at 0x4400 and grows downward
 *     0x4400-         your program, then the library
 *     0xfffe          the address the machine starts running at
 */
#ifndef MC_H
#define MC_H

typedef __SIZE_TYPE__ size_t;

/* In the finished program every library routine's name starts with an underscore
 * (mc_puts is _mc_puts in the debugger), so anyone reading the disassembly can tell
 * the level's own code from the furniture. In C you still write the plain name. */
#define MC_LIB(name) __asm__("_" #name)


/* ---- the terminal -------------------------------------------------------
 *
 * What the player sees when they right-click the computer. Output appears as it is
 * printed. There is no cursor control: text only ever goes at the end.
 */

/* Prints one character. '\n' starts a new line. */
void mc_putc(char c) MC_LIB(mc_putc);

/* Prints a string. Unlike the standard puts, it does not add a newline. */
void mc_puts(const char *s) MC_LIB(mc_puts);

/* Prints a number in decimal, with no padding: 0, 7, 65535. */
void mc_put_dec(unsigned value) MC_LIB(mc_put_dec);

/* Prints a number as exactly four lower-case hex digits: 0000, 00ff, beef. */
void mc_put_hex(unsigned value) MC_LIB(mc_put_hex);

/* Asks the player for a line and waits until they answer, storing exactly the bytes
 * they typed and nothing else: no 0 is added to mark the end.
 *
 *   buf   where to put what they typed
 *   max   the most bytes to accept; anything typed beyond that is thrown away
 *
 * Returns the number of bytes stored. Use this when the level cares about precisely
 * which bytes land where. mc_gets is the same thing with a 0 added for you. */
unsigned mc_read(char *buf, unsigned max) MC_LIB(mc_read);

/* Asks the player for a line and waits, for as long as it takes, until they answer.
 *
 *   buf   where to put what they typed
 *   max   the most characters to accept; anything typed beyond that is thrown away
 *
 * This function stores a 0 after the last character (the machine does not), so buf
 * needs room for max + 1.
 * Returns the number of characters stored, not counting that 0. An empty line gives 0.
 * The Enter key itself is not stored.
 *
 * Nothing checks max against the real size of buf. Pass a max that is too big and the
 * extra characters overwrite whatever lies after buf in memory.
 *
 * The player can type \xNN to send any byte, including 00, so do not assume the
 * input is printable text or that strlen(buf) equals the return value. */
unsigned mc_gets(char *buf, unsigned max) MC_LIB(mc_gets);

/* Prints text with values put into it, like a small printf:
 *
 *     %d  a signed number         %u  an unsigned number      %x  hex, lower case
 *     %s  a string                %c  one character           %%  a percent sign
 *
 * A number between the % and the letter is a minimum width, padded with spaces, or
 * with zeros if it starts with 0: mc_printf("%04x", 255) prints 00ff. There is no
 * %l, no floating point, and nothing checks that the values match the text. */
void mc_printf(const char *format, ...) MC_LIB(mc_printf);

/* Reads a decimal number from the start of a string, stopping at the first character
 * that is not a digit. "42abc" gives 42; "abc" gives 0. Values past 65535 wrap round. */
unsigned mc_parse_dec(const char *s) MC_LIB(mc_parse_dec);

/* The same for hex digits, in either case, with no "0x" in front. "1f" gives 31. */
unsigned mc_parse_hex(const char *s) MC_LIB(mc_parse_hex);


/* ---- redstone -----------------------------------------------------------
 *
 * The computer has six faces, and each one can both read the redstone signal arriving
 * at it and emit a signal of its own. Signal strengths run from 0 (off) to 15 (full).
 *
 * Faces are named from the point of view of someone standing in front of the
 * computer, looking at its screen:
 *
 *     value  name        which face
 *       0    MC_FRONT    the screen, facing you
 *       1    MC_BACK     the far side, directly behind the screen
 *       2    MC_LEFT     the side on your left
 *       3    MC_RIGHT    the side on your right
 *       4    MC_TOP      the top
 *       5    MC_BOTTOM   the underside
 *
 * So they turn with the block: MC_BACK is always behind the screen, whichever
 * compass direction that happens to be.
 */
enum { MC_FRONT = 0, MC_BACK = 1, MC_LEFT = 2, MC_RIGHT = 3, MC_TOP = 4, MC_BOTTOM = 5 };

/* The strength of the signal arriving at a face, 0 to 15, right now.
 * A lever or button on the block touching that face reads as 15 while it is on.
 * Redstone dust loses 1 for every block it travels, so a distant lever reads lower.
 *
 * A face that is emitting into redstone dust reads its own signal back, so use
 * different faces for input and output. */
unsigned char mc_redstone_in(int face) MC_LIB(mc_redstone_in);

/* Sets the strength a face emits, 0 to 15, until you change it again. 0 turns it off.
 * The signal behaves like a redstone block's on that one face: it powers dust, lamps,
 * doors, pistons and so on that touch it, but not through a solid block.
 * All faces start at 0, and return to 0 when the computer is rebooted.
 * Only the low four bits of level are used. */
void mc_redstone(int face, unsigned char level) MC_LIB(mc_redstone);


/* ---- random numbers -----------------------------------------------------
 *
 * Unpredictable, and different in a debugger's copy of the machine from the real
 * one, so a player cannot learn what the real lock will roll by watching the copy.
 */

/* A random number from 0 to 65535. */
unsigned mc_random(void) MC_LIB(mc_random);

/* A random number from 0 to n-1. mc_random_below(6) + 1 is a dice roll. n must not be 0. */
unsigned mc_random_below(unsigned n) MC_LIB(mc_random_below);


/* ---- the security module ------------------------------------------------
 *
 * A separate device that holds one password. The password is not in this machine's
 * memory, so the debugger cannot read it; and a debugger's copy of the machine is not
 * given it at all, so in a copy every attempt is refused.
 *
 * Whoever owns the block sets the password: in the in-game editor's Password page, or
 * with /minecorruption secret <pos> <password>. Until one is set, nothing matches.
 * On the command line, use --secret with ./mc run, or "secret" in a test script.
 */

/* Asks the module whether attempt (a string ending in 0) is the password.
 * Returns 1 if it is exactly right, 0 otherwise. */
int mc_check_password(const char *attempt) MC_LIB(mc_check_password);

/* The same, but if the attempt is right the module itself sets that face's signal to 15.
 * Your program never handles a "yes" it could be tricked about. face is one of the
 * MC_ values above. Returns 1 if it opened, 0 otherwise. */
int mc_open_with_password(const char *attempt, int face) MC_LIB(mc_open_with_password);

/* Copies the password itself into buf, at most max bytes of it, and returns how many
 * bytes that was. Nothing is added to mark the end, as with mc_read.
 *
 * This is for a computer whose job is to hand over a password that opens something
 * somewhere else: solve this one, and it prints the word to type at the other. A
 * debugger's copy has no password, so there this returns 0, and so it does on a computer
 * with none set. Only use it where giving the password out is the point: once your
 * program has the password in its memory, it is no longer out of reach.
 *
 *     char word[33];
 *     word[mc_read_password(word, 32)] = 0;
 *     mc_printf("The code for the east gate is %s\n", word);
 */
unsigned mc_read_password(char *buf, unsigned max) MC_LIB(mc_read_password);


/* ---- memory protection ---------------------------------------------------
 *
 * Off until you turn it on. Memory is divided into 256 pages of 256 bytes: page n covers
 * addresses n*256 to n*256+255, so address 0x4400 is in page 0x44. Each page can be
 * allowed to be written, to be run as code, both, or neither. Reading is always allowed.
 *
 * With protection on, writing to a page that does not allow it, or running an
 * instruction from one that does not allow that, stops the machine with a fault.
 * The device registers are never protected.
 */
#define MC_WRITE   1    /* the page may be written to */
#define MC_EXECUTE 2    /* instructions in the page may be run */

/* Sets what pages first to last (inclusive) allow: 0, MC_WRITE, MC_EXECUTE, or
 * MC_WRITE | MC_EXECUTE. Every page starts out allowing both.
 *
 * A usual arrangement: data and stack writable but not runnable, code runnable but
 * not writable:
 *
 *     mc_protect_pages(0x00, 0x43, MC_WRITE);
 *     mc_protect_pages(0x44, 0xff, MC_EXECUTE);
 *     mc_protect_on(1);
 */
void mc_protect_pages(unsigned char first, unsigned char last, unsigned char allow) MC_LIB(mc_protect_pages);

/* Starts enforcing the page settings. If lock is non-zero, they (and this switch) can no
 * longer be changed by anything until the computer is rebooted. */
void mc_protect_on(int lock) MC_LIB(mc_protect_on);


/* ---- the disk drive --------------------------------------------------------
 *
 * Every computer has a drive that takes one disk: 4096 bytes that players can carry
 * from one computer to another. Reading and writing work like read and write in C:
 * a position on the disk, a place in memory, and how many bytes. Both return how many
 * bytes were actually moved, which is fewer than asked at the end of the disk and 0
 * when there is no disk (or, writing, when the disk is write-protected).
 * Nothing is added to what is read: no 0 to end it.
 */
#define MC_DISK_SIZE 4096

/* 1 if there is a disk in the drive. */
int mc_disk_present(void) MC_LIB(mc_disk_present);

/* 1 if the disk in the drive is write-protected. */
int mc_disk_protected(void) MC_LIB(mc_disk_protected);

/* Copies up to len bytes from the disk, starting at byte pos, into buf. */
unsigned mc_disk_read(unsigned pos, void *buf, unsigned len) MC_LIB(mc_disk_read);

/* Copies up to len bytes from buf onto the disk, starting at byte pos. */
unsigned mc_disk_write(unsigned pos, const void *buf, unsigned len) MC_LIB(mc_disk_write);


/* ---- time ------------------------------------------------------------------
 *
 * The computer counts game ticks: twenty to the second. Sleeping costs nothing: the
 * program simply stops until the time is up, and carries on from the next line.
 * (In the debugger nothing keeps time, so a sleep is stepped straight over.)
 */
#define MC_TICKS_PER_SECOND 20

/* Waits for that many ticks. */
void mc_sleep(unsigned ticks) MC_LIB(mc_sleep);

/* How many ticks this program has been running, wrapping round at 65536 (about 54 minutes). */
unsigned mc_ticks(void) MC_LIB(mc_ticks);

/* Puts a signal of that level out of a face, holds it for that many seconds, then turns
 * it off again: a door that opens, lets someone through, and shuts behind them.
 *
 *     mc_pulse(MC_BACK, 15, 3);
 */
void mc_pulse(int face, int level, unsigned seconds) MC_LIB(mc_pulse);

/* Starts the program over from the top, as if the computer had just been switched on:
 * memory wiped, signals off, and the screen cleared, so the next person finds it as the
 * first did. Does not return. A lock on a public server usually wants to end this way:
 *
 *     mc_puts("Correct.\n");
 *     mc_pulse(MC_BACK, 15, 3);
 *     mc_reboot();
 */
void mc_reboot(void) MC_LIB(mc_reboot) __attribute__((noreturn));


/* ---- the rest ------------------------------------------------------------ */

/* Stops the program for good. Signals stay as they are; the terminal shows that the
 * program has finished and offers a reboot. Returning from main does the same. */
void mc_halt(void) MC_LIB(mc_halt) __attribute__((noreturn));

/* ---- strings and memory ----------------------------------------------------
 *
 * The usual ones, behaving as in standard C, including the usual lack of safety:
 * strcpy and strcat write as much as the source holds, whatever the size of the
 * destination.
 */
size_t strlen(const char *s) MC_LIB(strlen);                            /* characters before the 0 */
int strcmp(const char *a, const char *b) MC_LIB(strcmp);                /* 0 if the strings are equal */
int strncmp(const char *a, const char *b, size_t n) MC_LIB(strncmp);    /* the same, looking at no more than n characters */
char *strcpy(char *to, const char *from) MC_LIB(strcpy);                /* copies up to and including the 0 */
char *strncpy(char *to, const char *from, size_t n) MC_LIB(strncpy);    /* copies at most n; no 0 is added if from is that long */
char *strcat(char *to, const char *from) MC_LIB(strcat);                /* appends from to the end of to */
char *strchr(const char *s, int c) MC_LIB(strchr);                      /* first c in s, or 0 if there is none */
void *memcpy(void *to, const void *from, size_t n) MC_LIB(memcpy);      /* copies n bytes; the two must not overlap */
void *memmove(void *to, const void *from, size_t n) MC_LIB(memmove);    /* copies n bytes; they may overlap */
void *memset(void *to, int value, size_t n) MC_LIB(memset);             /* sets n bytes to value */
int memcmp(const void *a, const void *b, size_t n) MC_LIB(memcmp);      /* 0 if the n bytes are equal */


/* ---- the heap ----------------------------------------------------------------
 *
 * malloc and free, over the 16 KB from MC_HEAP_START to MC_HEAP_END. Nothing else uses
 * that memory. It is a small, plain heap, laid out so that it can be read in the debugger:
 *
 *     8000: [size of block | 1 if in use] [ the block's bytes ... ]
 *           [size of block | 1 if in use] [ the block's bytes ... ]   and so on to c000
 *
 * Each block is a 2-byte header followed by its bytes. The header is the block's size,
 * always even, with the lowest bit set while the block is in use; the next block starts
 * straight after. malloc takes the first free block that is big enough, cutting off what
 * it does not need as a new free block; free only clears the in-use bit, and neighbouring
 * free blocks are joined the next time malloc passes them.
 *
 * As in standard C, nothing is checked. Freeing something twice, freeing an address that
 * malloc did not give out, or writing past the end of a block damages the headers, and
 * what happens after that is anybody's guess. A reboot starts with the heap empty.
 */
#define MC_HEAP_START 0x8000
#define MC_HEAP_END   0xc000

/* A block of at least size bytes, at an even address, or 0 if there is no room.
 * Its contents are whatever was there before. */
void *malloc(size_t size) MC_LIB(malloc);

/* Gives a block back. p must have come from malloc; free(0) does nothing. */
void free(void *p) MC_LIB(free);


/* ---- the registers themselves ---------------------------------------------
 *
 * Each is an address in memory; reading or writing it talks to a device. 16-bit
 * registers are stored low byte first, like everything else on this machine.
 */
#define MC_REG8(addr)  (*(volatile unsigned char *)(addr))
#define MC_REG16(addr) (*(volatile unsigned int *)(addr))

/* Redstone, one byte per face: 0x20-0x25 arriving, 0x28-0x2d emitted. */
#define RS_IN(face)  MC_REG8(0x20 + (face))     /* read only */
#define RS_OUT(face) MC_REG8(0x28 + (face))

/* Terminal. To read a line: set CON_BUF and CON_LEN, write 1 to CON_CTL, and the
 * machine waits; when it carries on, CON_CNT says how many bytes were stored. Just
 * those bytes are written, so if you want a 0 at the end, store it yourself. */
#define CON_TX  MC_REG8(0x30)       /* write a character to print it */
#define CON_BUF MC_REG16(0x32)      /* address to store input at */
#define CON_LEN MC_REG16(0x34)      /* the most characters to accept */
#define CON_CTL MC_REG8(0x36)       /* write 1 to ask for a line */
#define CON_CNT MC_REG16(0x38)      /* how many characters arrived (read only) */

/* Random numbers. Read it as one 16-bit value. */
#define RNG MC_REG16(0x40)          /* a new value on every read */

/* Security module. */
#define HSM_BUF    MC_REG16(0x50)   /* address of the attempt, a string ending in 0 */
#define HSM_CTL    MC_REG8(0x52)    /* write 1: check it; write 2: check it and, if right, set HSM_FACE to 15;
                                     * write 3: copy the password into memory at HSM_BUF, at most HSM_LEN bytes */
#define HSM_STATUS MC_REG8(0x53)    /* 1 if the last check matched (read only) */
#define HSM_FACE   MC_REG8(0x54)    /* which face a write of 2 opens: an MC_ face value */
#define HSM_LEN    MC_REG16(0x56)   /* the most bytes a write of 3 may store */
#define HSM_CNT    MC_REG16(0x58)   /* how many bytes the last write of 3 stored (read only) */

/* Memory protection. */
#define MPU_PAGE MC_REG8(0x60)      /* which page MPU_PERM refers to */
#define MPU_PERM MC_REG8(0x61)      /* that page's permissions: MC_WRITE, MC_EXECUTE */
#define MPU_CTL  MC_REG8(0x62)      /* bit 0: enforce; bit 1: lock until reboot */

/* Timer. */
#define TIMER_TICKS MC_REG16(0x80)  /* how many ticks the next sleep lasts */
#define TIMER_CTL   MC_REG8(0x82)   /* write 1: sleep for TIMER_TICKS ticks; write 2: reboot */
#define TIMER_NOW   MC_REG16(0x84)  /* ticks since power-on (read only) */

/* Disk drive. */
#define DISK_STATUS MC_REG8(0x70)   /* bit 0: a disk is in the drive; bit 1: it is write-protected (read only) */
#define DISK_POS    MC_REG16(0x72)  /* position on the disk; moves on by the bytes transferred */
#define DISK_BUF    MC_REG16(0x74)  /* address in memory */
#define DISK_LEN    MC_REG16(0x76)  /* how many bytes are wanted */
#define DISK_CTL    MC_REG8(0x78)   /* write 1: read from the disk; write 2: write to it */
#define DISK_CNT    MC_REG16(0x7a)  /* how many bytes the last order moved (read only) */
#define DISK_SIZE   MC_REG16(0x7c)  /* size of the disk in bytes, 0 with no disk (read only) */

#endif
