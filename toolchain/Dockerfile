# Cross toolchain for building RISC-V test programs and reference outputs.
# The image is native arm64 on Apple Silicon, so x86 emulation is not needed.
FROM debian:trixie-slim

RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      gcc-riscv64-linux-gnu binutils-riscv64-linux-gnu \
      qemu-user make git ca-certificates \
 && rm -rf /var/lib/apt/lists/*

WORKDIR /work
