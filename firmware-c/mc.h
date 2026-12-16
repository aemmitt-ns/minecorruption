/* mc.h -- the Minecorruption computer, for firmware written in C.
 *
 * Everything the machine can do is a memory-mapped register. These helpers
 * wrap them; you can also poke the registers directly.
 */
#ifndef MC_H
#define MC_H

#define MC_REG8(addr)  (*(volatile unsigned char *)(addr))
#define MC_REG16(addr) (*(volatile unsigned int *)(addr))

/* Redstone: one byte per face, signal strength 0-15. Faces are relative to the screen. */
enum { MC_FRONT, MC_BACK, MC_LEFT, MC_RIGHT, MC_TOP, MC_BOTTOM };
#define RS_IN(face)  MC_REG8(0x20 + (face))
#define RS_OUT(face) MC_REG8(0x28 + (face))

/* Console */
#define CON_TX  MC_REG8(0x30)
#define CON_BUF MC_REG16(0x32)
#define CON_LEN MC_REG16(0x34)
#define CON_CTL MC_REG8(0x36)
#define CON_CNT MC_REG16(0x38)

/* Random numbers: every read is a new 16-bit value */
#define RNG MC_REG16(0x40)

/* Security module: checks a password that is not stored in this machine's memory */
#define HSM_BUF    MC_REG16(0x50)
#define HSM_CTL    MC_REG8(0x52)
#define HSM_STATUS MC_REG8(0x53)
#define HSM_FACE   MC_REG8(0x54)

/* Memory protection, per 256-byte page */
#define MPU_PAGE MC_REG8(0x60)
#define MPU_PERM MC_REG8(0x61)
#define MPU_CTL  MC_REG8(0x62)
#define MPU_WRITE   1
#define MPU_EXECUTE 2

static inline void mc_putc(char c) { CON_TX = (unsigned char)c; }

static inline void mc_puts(const char *s) { while (*s) mc_putc(*s++); }

/* Waits for the player to type a line. Stores at most max characters, then a 0:
 * buf must have room for max + 1. Returns the number of characters. */
static inline unsigned mc_gets(char *buf, unsigned max) {
    CON_BUF = (unsigned)buf;
    CON_LEN = max;
    CON_CTL = 1;
    buf[CON_CNT] = 0;
    return CON_CNT;
}

static inline unsigned mc_random(void) { return RNG; }

static inline unsigned char mc_redstone_in(int face) { return RS_IN(face); }

static inline void mc_redstone(int face, unsigned char level) { RS_OUT(face) = level; }

/* 1 if the security module accepts this password. */
static inline int mc_check_password(const char *attempt) {
    HSM_BUF = (unsigned)attempt;
    HSM_CTL = 1;
    return HSM_STATUS;
}

#endif
