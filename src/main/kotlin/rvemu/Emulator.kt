package rvemu

/** Result of running a program to completion. */
class RunResult(val exitCode: Int, val stdout: ByteArray)

/** Loads an ELF image and runs it until the program calls exit. */
fun runElf(elf: ByteArray, stdin: ByteArray = ByteArray(0), maxSteps: Long = 50_000_000): RunResult {
    TODO("emulator core is not implemented yet")
}
