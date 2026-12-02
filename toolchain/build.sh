#!/bin/sh
# Rebuilds testdata/ (test ELF files and qemu reference outputs).
# Needs Docker or OrbStack; the image is native arm64 on Apple Silicon.
set -eu
cd "$(dirname "$0")/.."
docker build -q --platform linux/arm64 -t rvemu-toolchain toolchain > /dev/null
docker run --rm -v "$PWD":/work rvemu-toolchain sh toolchain/build-testdata.sh
