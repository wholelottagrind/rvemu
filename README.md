# rvemu

Эмулятор процессора RISC-V (RV64IM) на Kotlin. Запускает на обычном компьютере программы на C, собранные под RISC-V: загружает ELF-файл, выполняет машинные команды и сам обслуживает системные вызовы Linux (`write`, `read`, `brk`, `exit` и другие).

Что именно входит в проект и как устроена проверка, описано в [SPEC.md](SPEC.md).

Проблемы, найденные по ходу работы, записаны в [docs/NOTES.md](docs/NOTES.md).

## Сборка и тесты

Нужен JDK 17 или новее. Gradle сам скачает JDK 21 для сборки.

```sh
./gradlew test        # тесты: официальные riscv-tests и сравнение с QEMU
./gradlew installDist # build/install/rvemu/bin/rvemu
```

## Запуск

```sh
build/install/rvemu/bin/rvemu testdata/programs/hello.elf
build/install/rvemu/bin/rvemu --trace testdata/programs/fib.elf
```

`--trace` печатает каждую инструкцию и изменённые регистры в stderr, `--trace-file` пишет трассу в файл, `--max-steps` останавливает программу после заданного числа инструкций (по умолчанию 50 млн), `--compare-qemu` сравнивает регистры с логом QEMU. `--bare-metal` отключает проверку прав страниц, он нужен для riscv-tests. Код завершения программы передаётся оболочке.

## Тестовые данные

В `testdata/` лежат заранее собранные тестовые программы и эталонный вывод QEMU, поэтому для тестов кросс-компилятор не нужен. Пересобрать их можно одной командой (нужен Docker или OrbStack):

```sh
./toolchain/build.sh
```

Скрипт собирает образ с `gcc-riscv64-linux-gnu` и `qemu-user`, компилирует тесты из [riscv-tests](https://github.com/riscv-software-src/riscv-tests) и программы из `testprogs/` и записывает вывод `qemu-riscv64` как эталон.

## Структура

| Путь | Что там |
|---|---|
| `src/main/kotlin/rvemu` | эмулятор |
| `src/test/kotlin/rvemu` | тесты |
| `testprogs/` | тестовые программы на C и минимальная библиотека C для них |
| `testdata/` | собранные тестовые программы и эталонный вывод |
| `toolchain/` | образ с кросс-компилятором и скрипт сборки тестовых данных |
