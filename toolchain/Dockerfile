# Cross toolchain for building RISC-V test programs and reference outputs.
# The image is native arm64 on Apple Silicon, so x86 emulation is not needed.
FROM debian:trixie-slim@sha256:a29215f6a35e51e22adffa17f89e9d2ef06214e64a2bad10d765c46aea49f11f

ARG DEBIAN_MIRROR=http://deb.debian.org/debian

RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates

RUN sed -i "s|http://deb.debian.org/debian|${DEBIAN_MIRROR}|g" /etc/apt/sources.list.d/debian.sources \
 && apt-get update \
 && apt-get install -y --no-install-recommends \
      gcc-riscv64-linux-gnu binutils-riscv64-linux-gnu \
      qemu-user make git \
 && rm -rf /var/lib/apt/lists/*

WORKDIR /work
