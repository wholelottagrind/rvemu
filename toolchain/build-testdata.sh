#!/bin/sh
# Builds test ELF files and reference outputs into testdata/.
# Runs inside the rvemu-toolchain container; use toolchain/build.sh from the host.
set -eu

RISCV_TESTS_REPO=https://github.com/riscv-software-src/riscv-tests.git
RISCV_TESTS_COMMIT=3df703cd52d5f0d8224e3c50bf03c6cb70efff98
SUITES="rv64ui rv64um"

CC=riscv64-linux-gnu-gcc
OBJDUMP=riscv64-linux-gnu-objdump
STRIP=riscv64-linux-gnu-strip
CFLAGS="-march=rv64im -mabi=lp64 -O1 -static -nostdlib -nostartfiles -ffreestanding -fno-builtin -fno-pic -fno-stack-protector"

root=/work
work=$root/toolchain/work
out=$root/testdata

# Fails if the ELF contains 16-bit (compressed) instructions.
check_no_compressed() {
    n=$($OBJDUMP -d "$1" | grep -cE '^\s+[0-9a-f]+:\s+[0-9a-f]{4}\s' || true)
    if [ "$n" -ne 0 ]; then
        echo "error: $1 contains $n compressed instructions" >&2
        exit 1
    fi
}

# --- official ISA tests -------------------------------------------------
mkdir -p "$work"
if [ ! -d "$work/riscv-tests" ]; then
    git clone -q --recursive "$RISCV_TESTS_REPO" "$work/riscv-tests"
fi
git -C "$work/riscv-tests" checkout -q "$RISCV_TESTS_COMMIT"
git -C "$work/riscv-tests" submodule update -q --init --recursive

rm -rf "$out/riscv-tests"
mkdir -p "$out/riscv-tests"
for suite in $SUITES; do
    names=$(sed -n "/^${suite}_sc_tests = /,/^\$/p" "$work/riscv-tests/isa/$suite/Makefrag" \
        | sed "s/^${suite}_sc_tests = //; s/\\\\//g" | tr -s ' \t\n' ' ')
    for name in $names; do
        target="$suite-p-$name"
        make -B -s -C "$work/riscv-tests/isa" RISCV_PREFIX=riscv64-linux-gnu- "$target"
        cp "$work/riscv-tests/isa/$target" "$out/riscv-tests/$target.elf"
        $STRIP --strip-debug "$out/riscv-tests/$target.elf"
        check_no_compressed "$out/riscv-tests/$target.elf"
    done
done
cp "$work/riscv-tests/LICENSE" "$out/riscv-tests/LICENSE"
echo "$RISCV_TESTS_COMMIT" > "$out/riscv-tests/COMMIT"

# --- own C programs with reference output from qemu ----------------------
rm -rf "$out/programs"
mkdir -p "$out/programs"
for src in "$root"/testprogs/*.c; do
    name=$(basename "$src" .c)
    elf="$out/programs/$name.elf"
    $CC $CFLAGS -o "$elf" \
        "$root/testprogs/libc/crt0.S" "$root/testprogs/libc/minilibc.c" "$src"
    # The assembler otherwise retains a random temporary object name as a FILE symbol.
    $STRIP --strip-debug "$elf"
    check_no_compressed "$elf"
    input=/dev/null
    if [ -f "$root/testprogs/$name.stdin" ]; then
        cp "$root/testprogs/$name.stdin" "$out/programs/$name.stdin"
        input="$out/programs/$name.stdin"
    fi
    set +e
    qemu-riscv64 "$elf" < "$input" > "$out/programs/$name.stdout"
    status=$?
    set -e
    if [ "$status" -ge 128 ]; then
        echo "error: qemu failed for $name with status $status" >&2
        exit 1
    fi
    printf '%s\n' "$status" > "$out/programs/$name.exit"
done

# --- instruction-by-instruction reference states ------------------------
rm -rf "$out/traces"
mkdir -p "$out/traces"
for name in hello arithmetic; do
    qemu-riscv64 -one-insn-per-tb -d cpu,nochain \
        -D "$out/traces/$name.qemu.trace" "$out/programs/$name.elf" > /dev/null
done

{
    "$CC" --version | head -n 1
    qemu-riscv64 --version | head -n 1
} > "$out/TOOLCHAIN"

echo "riscv-tests: $(ls "$out/riscv-tests" | grep -c '\.elf$') ELF files"
echo "programs:    $(ls "$out/programs" | grep -c '\.elf$') ELF files with qemu reference output"
echo "cpu traces:  $(ls "$out/traces" | grep -c '\.trace$') QEMU single-step traces"
