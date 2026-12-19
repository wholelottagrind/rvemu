#!/bin/sh
# Record the architectural state before every instruction, for --compare-qemu.
set -eu
cd "$(dirname "$0")/.."
if [ "$#" -lt 2 ]; then
    echo "usage: toolchain/trace.sh <trace-file> <program.elf> [args...]" >&2
    exit 2
fi
trace=$1
shift
mkdir -p "$(dirname "$trace")"
docker run --rm -i -v "$PWD":/work rvemu-toolchain \
    qemu-riscv64 -one-insn-per-tb -d cpu,nochain -D "/work/$trace" "$@"
