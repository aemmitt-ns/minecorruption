#!/bin/sh
# Compiles every firmware-c/*.c into Intel HEX plus a symbol list, next to the
# assembly levels, where the mod and the tests pick them up.
#
# Needs TI's msp430-gcc in msp430-gcc/ at the top of the project (not committed).
# Set MSP430_GCC to use one somewhere else.
set -e
cd "$(dirname "$0")/.."

MSP430_GCC=${MSP430_GCC:-$PWD/msp430-gcc}
BIN="$MSP430_GCC/bin"
if [ ! -x "$BIN/msp430-elf-gcc" ]; then
    echo "msp430-elf-gcc not found in $BIN. Set MSP430_GCC to the toolchain folder." >&2
    exit 1
fi

OUT=core/src/main/resources/minecorruption/firmware
BUILD=build/firmware-c
mkdir -p "$BUILD"

for src in firmware-c/*.c; do
    name=$(basename "$src" .c)
    "$BIN/msp430-elf-gcc" -mcpu=msp430 -mhwmult=none -Os -Wall -Wextra -ffreestanding \
        -nostartfiles -nostdlib -T firmware-c/mc.ld \
        firmware-c/crt0.S "$src" -lmul_none -lgcc -o "$BUILD/$name.elf"
    "$BIN/msp430-elf-objcopy" -O ihex "$BUILD/$name.elf" "$OUT/$name.hex"
    "$BIN/msp430-elf-nm" --defined-only "$BUILD/$name.elf" | grep -i ' [tdbr] ' | sort > "$OUT/$name.sym"
    "$BIN/msp430-elf-size" "$BUILD/$name.elf" | tail -1 | awk -v n="$name" '{print n ": " $1 " bytes of code, " $2 + $3 " of data"}'
done
