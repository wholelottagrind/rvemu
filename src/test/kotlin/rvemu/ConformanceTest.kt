package rvemu

import java.io.File
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * The emulator against external references:
 * - riscv-tests: a test passes when it calls exit with code 0, otherwise the code is (failed check << 1) | 1;
 * - own C programs: stdout and exit code must match qemu-riscv64.
 */
class ConformanceTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("riscvTests")
    fun `official riscv-tests pass`(elf: File) {
        val result = runElf(elf.readBytes(), bareMetal = true)
        assertEquals(0, result.exitCode, "failed check #${result.exitCode shr 1}")
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("programs")
    fun `programs match qemu`(elf: File) {
        val result = runElf(elf.readBytes(), stdin = TestData.stdin(elf))
        assertContentEquals(TestData.expectedStdout(elf), result.stdout, "stdout differs from qemu")
        assertEquals(TestData.expectedExit(elf), result.exitCode, "exit code differs from qemu")
    }

    companion object {
        @JvmStatic
        fun riscvTests() = TestData.riscvTests()

        @JvmStatic
        fun programs() = TestData.programs()
    }
}
