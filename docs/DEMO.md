# Демонстрация

Команды выполняются из корня проекта. Для сравнения с QEMU нужен Docker
и собранный образ `rvemu-toolchain`.

```sh
# сборка и тесты, отчёт в build/reports/tests/test/index.html
./gradlew clean test installDist

# программа на C: печатает fib(20) = 6765 и завершается с кодом fib(10) = 55
cat testprogs/fib.c
build/install/rvemu/bin/rvemu testdata/programs/fib.elf; echo $?

# сортировка, heap, аргументы, stdin и ошибки syscall (код завершения 7)
build/install/rvemu/bin/rvemu testdata/programs/sort.elf
build/install/rvemu/bin/rvemu testdata/programs/heap.elf
build/install/rvemu/bin/rvemu testdata/programs/arguments.elf hello world
printf 'hello from stdin\n' | build/install/rvemu/bin/rvemu testdata/programs/echo.elf
build/install/rvemu/bin/rvemu testdata/programs/syscall_errors.elf; echo $?

# трасса: auipc и addi выставляют gp, потом crt0 читает argc со стека и вызывает main
build/install/rvemu/bin/rvemu --trace-file build/hello.trace testdata/programs/hello.elf
head -12 build/hello.trace

# сравнение с QEMU, в конце печатается QEMU trace matched: ... instructions
./toolchain/trace.sh build/hello.qemu.trace testdata/programs/hello.elf
build/install/rvemu/bin/rvemu --compare-qemu build/hello.qemu.trace testdata/programs/hello.elf

# лимит инструкций: код 1 и адрес, на котором программа остановлена
build/install/rvemu/bin/rvemu --max-steps 3 testdata/programs/hello.elf
```
