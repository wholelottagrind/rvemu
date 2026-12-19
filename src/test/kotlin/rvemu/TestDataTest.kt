package rvemu

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TestDataTest {
    private val elfMachineRiscv = 243
    private val elfFlagRvc = 0x1

    @Test
    fun `official tests are present`() {
        assertTrue(TestData.riscvTests().size >= 60, "run toolchain/build.sh to build testdata")
    }

    @Test
    fun `programs have reference output`() {
        val programs = TestData.programs()
        assertTrue(programs.isNotEmpty(), "run toolchain/build.sh to build testdata")
        val sources = File("testprogs").listFiles { file -> file.extension == "c" }!!.map { it.nameWithoutExtension }.sorted()
        assertEquals(sources, programs.map { it.nameWithoutExtension }, "rebuild testdata for every C program")
        programs.forEach { TestData.expectedStdout(it); TestData.expectedExit(it) }
        programs.forEach { elf ->
            val input = File("testprogs", elf.nameWithoutExtension + ".stdin")
            if (input.isFile) assertTrue(input.readBytes().contentEquals(TestData.stdin(elf)), "${elf.name}: stdin fixture differs")
        }
    }

    @Test
    fun `testdata is rv64 without compressed`() {
        (TestData.riscvTests() + TestData.programs()).forEach { checkHeader(it) }
    }

    private fun checkHeader(file: File) {
        val header = ByteBuffer.wrap(file.readBytes(), 0, 64).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x464c457f, header.getInt(0), "${file.name}: not an ELF file")
        assertEquals(2, header.get(4).toInt(), "${file.name}: not 64-bit")
        assertEquals(elfMachineRiscv, header.getShort(18).toInt(), "${file.name}: not RISC-V")
        assertEquals(0, header.getInt(48) and elfFlagRvc, "${file.name}: built with compressed instructions")
    }
}
