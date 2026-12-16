# rvemu

Эмулятор RISC-V RV64IM на Kotlin. Загружает статический ELF64, исполняет
инструкции и обслуживает системные вызовы Linux на хосте.

## Сборка и запуск

Нужен JDK 17 или новее, Gradle Wrapper скачивает JDK 21 для сборки.

```sh
./gradlew test installDist
build/install/rvemu/bin/rvemu testdata/programs/hello.elf
build/install/rvemu/bin/rvemu testdata/programs/fib.elf
```

```text
hello from risc-v
fib(20) = 6765
```

`./gradlew distZip` собирает архив `build/distributions/rvemu-1.0.0.zip`.

## Опции

```text
rvemu [опции] program.elf [аргументы программы]
```

| Опция | Что делает |
|---|---|
| `--trace` | печатает каждую инструкцию и изменённые регистры в stderr |
| `--trace-file FILE` | пишет ту же трассу в файл |
| `--max-steps N` | останавливает программу после N инструкций, по умолчанию 50 млн |
| `--compare-qemu FILE` | сравнивает регистры с логом QEMU до первого расхождения |
| `--bare-metal` | отключает проверку прав страниц, нужен для riscv-tests |

Вывод программы идёт в stdout, трасса и ошибки эмулятора в stderr. Код завершения
программы передаётся оболочке. При ошибке эмуляции код равен 1, при неверных опциях 2.

## Что поддерживается

- RV64I и RV64M, включая `W`-инструкции, `mulh`, `mulhsu`, `mulhu` и деление на ноль.
- Статический ELF64: сегменты `PT_LOAD`, BSS, стек с `argc` и `argv`.
- Системные вызовы `read`, `write`, `openat`, `close`, `brk`, `exit`, `exit_group`.
- CSR и `mret` в том объёме, который нужен riscv-tests.

Сжатых инструкций, F/D, атомиков, динамической линковки и потоков нет.
`openat` работает с файлами хоста без изоляции. Права из `mode` не применяются, новый
файл получает права по умолчанию, а с `O_RDONLY` флаг `O_CREAT` файл не создаёт.
`close` для дескрипторов 0, 1 и 2 возвращает 0, но потоки не закрывает: это stdin,
stdout и stderr самого эмулятора. Полный объём описан в [SPEC.md](SPEC.md).

## Проверка

`./gradlew test` прогоняет 67 ELF из riscv-tests (`rv64ui`, `rv64um`), сравнивает
вывод программ на C с QEMU и запускает модульные тесты. Docker для этого не нужен,
готовые ELF и эталоны лежат в `testdata/`. Для пересборки тестовых данных нужен
Docker или OrbStack:

```sh
./toolchain/build.sh
```

## Документация и структура

- [Устройство эмулятора](docs/ARCHITECTURE.md)
- [Тестирование](docs/TESTING.md)
- [Демонстрация](docs/DEMO.md)
- [Проблемы при разработке](docs/NOTES.md)

| Путь | Содержимое |
|---|---|
| `src/main/kotlin/rvemu` | эмулятор |
| `src/test/kotlin/rvemu` | тесты |
| `testprogs/` | программы на C, `crt0.S` и минимальная библиотека C |
| `testdata/` | собранные ELF и эталоны QEMU |
| `toolchain/` | образ с кросс-компилятором и скрипты |

ISA-тесты взяты из [riscv-tests](https://github.com/riscv-software-src/riscv-tests),
коммит и лицензия лежат в `testdata/riscv-tests/`.
