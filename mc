#!/bin/sh
# mc -- write, build, run, debug and test C levels outside the game.
#
#   ./mc new NAME          start a level from the template, in firmware-c/levels/NAME/
#   ./mc build [NAME...]   compile levels (all of them if none are named)
#   ./mc run NAME          use the level as a player would
#   ./mc debug NAME        open it in the debugger
#   ./mc test [NAME...]    run each level's .test scripts
#   ./mc list              list the levels
#   ./mc copy NAME         put the built level on the clipboard, to paste into the in-game editor
#   ./mc ship NAME...      copy built levels into the mod, so the next mod build includes them
#   ./mc unship NAME...    take shipped levels back out of the mod (their source is kept)
#   ./mc pack [NAME...]    make a datapack of levels, to drop into a world without rebuilding the mod
#   ./mc disk NAME         write the level out as a program disk, for the loader to run
#   ./mc boot DISKFILE     run the loader with that disk in its drive
#
# run and debug accept:  --secret TEXT  (the security module's password)   --seed N  (repeatable random numbers)
#                        --disk FILE    (a file to use as the disk in the drive; written back if changed)
# debug also accepts:    --no-source    (hide the C source lines: exactly what a player sees)
#
# Needs TI's msp430-gcc in msp430-gcc/ (or set MSP430_GCC) and a JDK (or set JAVA_HOME).
set -e
cd "$(dirname "$0")"

: "${JAVA_HOME:=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home}"
: "${MSP430_GCC:=$PWD/msp430-gcc}"
export JAVA_HOME
GCC_BIN="$MSP430_GCC/bin"
SDK=firmware-c/sdk
LEVELS=firmware-c/levels
OUT=build/firmware-c
JAR=core/build/libs/core-0.1.0.jar
SHIPPED=core/src/main/resources/minecorruption/firmware

die() { echo "mc: $*" >&2; exit 1; }

# The emulator and debugger: rebuilt only when their source has changed.
emulator() {
    if [ ! -f "$JAR" ] || [ -n "$(find core/src/main -newer "$JAR" -print -quit)" ]; then
        ./gradlew :core:jar -q --console=plain || die "could not build the emulator"
    fi
    "$JAVA_HOME/bin/java" -cp "$JAR" minecorruption.core.cli.Main "$@"
}

all_levels() { for d in "$LEVELS"/*/; do [ -d "$d" ] && basename "$d"; done; }

# NAMES, or every level if none were given.
names() { if [ $# -gt 0 ]; then echo "$@"; else all_levels; fi; }

build_one() {
    name=$1
    dir=$LEVELS/$name
    [ -d "$dir" ] || die "no level called $name (looked in $dir)"
    [ -x "$GCC_BIN/msp430-elf-gcc" ] || die "msp430-elf-gcc not found in $GCC_BIN; set MSP430_GCC to the toolchain folder"
    out=$OUT/$name
    mkdir -p "$out"
    common="-mcpu=msp430 -mhwmult=none -Wall -Wextra -ffreestanding -ffunction-sections -fdata-sections -I $SDK"

    # The library is built small and tight; nobody is meant to study it.
    mkdir -p "$OUT/sdk"
    # shellcheck disable=SC2086
    "$GCC_BIN/msp430-elf-gcc" $common -c "$SDK/crt0.S" -o "$OUT/sdk/crt0.o"
    # shellcheck disable=SC2086
    "$GCC_BIN/msp430-elf-gcc" $common -Os -fno-function-cse -c "$SDK/mc.c" -o "$OUT/sdk/_mclib.o"

    # The level itself is built to be read: no optimisation, so each line of C becomes a few
    # plain instructions, variables live on the stack in the order they were declared, and
    # every call names the routine it calls. A level can add or override options with a
    # comment in its source:  // mc-cflags: -Os
    extra=$(sed -n 's/.*mc-cflags:[[:space:]]*\(.*\)/\1/p' "$dir"/*.c | sed 's/[[:space:]]*\*\/.*//' | head -1)
    objects=""
    for src in "$dir"/*.c; do
        obj=$out/$(basename "$src" .c).o
        # shellcheck disable=SC2086
        "$GCC_BIN/msp430-elf-gcc" $common -O0 -fno-builtin -g $extra -c "$src" -o "$obj"
        objects="$objects $obj"
    done
    # shellcheck disable=SC2086
    "$GCC_BIN/msp430-elf-gcc" -mcpu=msp430 -mhwmult=none -nostartfiles -nostdlib -T "$SDK/mc.ld" -Wl,--gc-sections \
        "$OUT/sdk/crt0.o" $objects "$OUT/sdk/_mclib.o" -lmul_none -lgcc -o "$out/$name.elf"
    "$GCC_BIN/msp430-elf-objcopy" -O ihex "$out/$name.elf" "$out/$name.hex"
    # names for the debugger: functions and data, less the plain-named twins of library routines
    # Everything from the __library mark on is library or compiler helper code: make sure all of
    # it carries the leading underscore, including the few helpers that do not have one already.
    "$GCC_BIN/msp430-elf-nm" --defined-only "$out/$name.elf" | grep -i ' [tdbr] ' | grep -vE ' (memcpy|memset)$' | sort \
        | awk '$3 == "__library" { library = 1; next } library && $3 !~ /^_/ { $3 = "_" $3 } { print $1, $2, $3 }' > "$out/$name.sym"
    # for the author: the disassembly with the C source interleaved
    "$GCC_BIN/msp430-elf-objdump" -d -S "$out/$name.elf" > "$out/$name.lst" 2>/dev/null
    # and for ./mc debug: which line of C each instruction came from ("address TAB line: text").
    # This stays in the build folder: ship and pack leave it out, so players never get the source.
    "$GCC_BIN/msp430-elf-objdump" -d -l "$out/$name.elf" 2>/dev/null | awk -v levels="$PWD/$dir/" '
        index($0, levels) == 1 { split($0, where, ":"); file = where[1]; wanted = where[2] + 0; next }
        /^ +[0-9a-f]+:\t/ && wanted {
            if (file != loaded) { delete text; n = 0; while ((getline row < file) > 0) text[++n] = row; close(file); loaded = file }
            address = $1; sub(":", "", address)
            row = text[wanted]; sub(/^[ \t]+/, "", row)
            printf "%s\t%d: %s\n", address, wanted, row
            wanted = 0
        }' > "$out/$name.src"
    rm -f "$out/$name.hints"
    [ -f "$dir/$name.hints" ] && cp "$dir/$name.hints" "$out/$name.hints"
    # The .hex file is the whole level in one: after its records come the names and the hints,
    # on lines the mod reads and other tools skip. It is what ./mc copy hands to the in-game editor.
    {
        echo "; $name: names for the debugger, then hints. Made by ./mc build."
        sed 's/^/;sym /' "$out/$name.sym"
        [ -f "$out/$name.hints" ] && sed 's/^/;hint /' "$out/$name.hints"
    } >> "$out/$name.hex"
    "$GCC_BIN/msp430-elf-size" "$out/$name.elf" | tail -1 | awk -v n="$name" '{printf "built %s: %d bytes of code, %d of data\n", n, $1, $2 + $3}'
}

command=${1:-help}
[ $# -gt 0 ] && shift

case "$command" in
new)
    [ $# -eq 1 ] || die "usage: ./mc new NAME"
    case "$1" in *[!a-z0-9_]*|"") die "level names use lower-case letters, digits and _ only";; esac
    dir=$LEVELS/$1
    [ -e "$dir" ] && die "$dir already exists"
    mkdir -p "$dir"
    for ext in c hints test; do sed "s/LEVEL/$1/g" "firmware-c/template/level.$ext" > "$dir/$1.$ext"; done
    echo "created $dir/"
    echo "  $1.c      the program          $1.hints  hints for the debugger"
    echo "  $1.test   what it should do"
    echo "next:  ./mc test $1    ./mc run $1    ./mc debug $1"
    ;;
build)
    for n in $(names "$@"); do build_one "$n"; done
    ;;
run|debug)
    [ $# -ge 1 ] || die "usage: ./mc $command NAME [--secret TEXT] [--seed N] [--disk FILE]"
    n=$1; shift
    build_one "$n" > /dev/null
    emulator "$command" "$OUT/$n/$n.hex" "$@"
    ;;
disk)
    # the level as a program disk: a file the loader firmware can run
    [ $# -eq 1 ] || die "usage: ./mc disk NAME"
    build_one "$1" > /dev/null
    emulator mkdisk "$OUT/$1/$1.hex" "$OUT/$1/$1.disk"
    echo "try it under the loader:  ./mc boot $OUT/$1/$1.disk"
    ;;
boot)
    # the built-in loader, with a disk file in its drive
    [ $# -ge 1 ] || die "usage: ./mc boot DISKFILE [--secret TEXT] [--seed N]"
    f=$1; shift
    [ -f "$f" ] || die "no disk file at $f"
    emulator run core/src/main/resources/minecorruption/firmware/boot.s --disk "$f" "$@"
    ;;
test)
    failed=0
    for n in $(names "$@"); do
        build_one "$n" > /dev/null
        scripts=$(ls "$LEVELS/$n"/*.test 2>/dev/null || true)
        if [ -z "$scripts" ]; then echo "     $n has no .test scripts"; continue; fi
        # shellcheck disable=SC2086
        emulator test "$OUT/$n/$n.hex" $scripts || failed=1
    done
    exit $failed
    ;;
list)
    for n in $(all_levels); do
        printf '%-16s %s\n' "$n" "$(sed -n '1s|^/\* *||; 1s| *\*/ *$||; 1p' "$LEVELS/$n/$n.c" 2>/dev/null)"
    done
    ;;
ship)
    [ $# -ge 1 ] || die "usage: ./mc ship NAME..."
    for n in "$@"; do
        build_one "$n"
        cp "$OUT/$n/$n.hex" "$OUT/$n/$n.sym" "$SHIPPED/"
        rm -f "$SHIPPED/$n.hints"
        [ -f "$OUT/$n/$n.hints" ] && cp "$OUT/$n/$n.hints" "$SHIPPED/"
        echo "shipped $n: the mod will include it as minecorruption:$n next time it is built"
    done
    ;;
copy)
    # the built level on the clipboard, to paste into the in-game editor and install
    [ $# -eq 1 ] || die "usage: ./mc copy NAME"
    build_one "$1" > /dev/null
    hex=$OUT/$1/$1.hex
    if command -v pbcopy > /dev/null 2>&1; then pbcopy < "$hex"
    elif command -v wl-copy > /dev/null 2>&1; then wl-copy < "$hex"
    elif command -v xclip > /dev/null 2>&1; then xclip -selection clipboard < "$hex"
    elif command -v clip.exe > /dev/null 2>&1; then clip.exe < "$hex"
    else die "no clipboard tool found; the file to paste is $hex"
    fi
    echo "copied $1 ($(wc -c < "$hex" | tr -d ' ') characters): in the game, open the editor on a computer, paste, and Install"
    ;;
unship)
    # the reverse of ship: take a level back out of the mod. Its source in firmware-c/levels stays.
    [ $# -ge 1 ] || die "usage: ./mc unship NAME..."
    for n in "$@"; do
        case "$n" in *[!a-z0-9_]*|"") die "level names use lower-case letters, digits and _ only";; esac
        # the mod's own assembly levels live in the same folder: those are not for this command
        [ -f "$SHIPPED/$n.s" ] && die "$n is one of the mod's own assembly levels, not a shipped C level; not removing it"
        [ -f "$SHIPPED/$n.hex" ] || die "no shipped level called $n (shipped: $(ls "$SHIPPED" | sed -n 's/\.hex$//p' | tr '\n' ' '))"
        rm -f "$SHIPPED/$n.hex" "$SHIPPED/$n.sym" "$SHIPPED/$n.hints"
        echo "unshipped $n: the mod will no longer include minecorruption:$n next time it is built"
    done
    ;;
pack)
    namespace=custom
    if [ "${1:-}" = "--namespace" ]; then namespace=$2; shift 2; fi
    pack=build/datapack/minecorruption-levels
    target=$pack/data/$namespace/minecorruption/firmware/msp430
    rm -rf "$pack"
    mkdir -p "$target"
    # 129 is the data pack format of Minecraft 26.4
    printf '{\n  "pack": {\n    "description": "Minecorruption levels",\n    "min_format": 129,\n    "max_format": 129\n  }\n}\n' > "$pack/pack.mcmeta"
    for n in $(names "$@"); do
        build_one "$n" > /dev/null
        cp "$OUT/$n/$n.hex" "$OUT/$n/$n.sym" "$target/"
        [ -f "$OUT/$n/$n.hints" ] && cp "$OUT/$n/$n.hints" "$target/"
        echo "packed $namespace:$n"
    done
    echo "datapack: $pack"
    echo "copy that folder into a world's datapacks folder, then /reload and /minecorruption flash <pos> $namespace:<name>"
    ;;
help|-h|--help)
    sed -n '2,/^set -e/{/^set -e/d; s/^# \{0,1\}//; p;}' "$0"
    ;;
*)
    die "unknown command '$command'; try ./mc help"
    ;;
esac
