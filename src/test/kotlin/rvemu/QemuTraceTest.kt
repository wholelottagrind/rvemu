package rvemu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QemuTraceTest {
    private fun frame(pc: Long = 0x1000, registers: LongArray = LongArray(32)): String = buildString {
        appendLine(" pc       %016x".format(pc))
        for (row in 0..7) {
            appendLine((0..3).joinToString(" ") { column ->
                val index = row * 4 + column
                " x%2d/name %016x".format(index, registers[index])
            })
        }
    }

    @Test
    fun `parses qemu states`() {
        val registers = LongArray(32) { it.toLong() }
        registers[31] = -1
        QemuTraceReader(("log header\n" + frame(registers = registers) + frame(0x1004)).reader()).use {
            val first = it.next()!!
            assertEquals(-1L, first.registers[31])
            assertEquals(0x1000L, first.pc)
            assertEquals(0x1004L, it.next()!!.pc)
            assertNull(it.next())
        }
    }

    @Test
    fun `broken qemu states`() {
        assertFailsWith<EmulationException> { QemuTraceReader("pc 1000\nx0/zero 0\n".reader()).next() }
        assertFailsWith<EmulationException> { QemuTraceReader("pc 1000\nx0/zero 0 x0/zero 0\n".reader()).next() }
    }

    @Test
    fun `stack relocation and first mismatch`() {
        val reference = LongArray(32)
        reference[2] = 0x800000
        reference[8] = reference[2] - 16
        val cpu = Cpu(Memory(), 0x1000) {}
        cpu.registers[2] = ElfLoader.STACK_TOP - 256
        cpu.registers[8] = cpu.registers[2] - 16
        QemuComparator(QemuTraceReader((frame(registers = reference) + frame(0x1004, reference)).reader())).use {
            it.compare(cpu, 0)
            cpu.pc += 4
            cpu.registers[10] = 99
            val error = assertFailsWith<EmulationException> { it.compare(cpu, 1) }
            assertTrue(error.message!!.contains("step 1: x10"))
        }
    }

    @Test
    fun `values above stack are not relocated`() {
        val reference = LongArray(32)
        reference[2] = 0x800000
        reference[5] = reference[2] + 0x80000
        val cpu = Cpu(Memory(), 0x1000) {}
        cpu.registers[2] = ElfLoader.STACK_TOP - 256
        cpu.registers[5] = cpu.registers[2] + 0x80000
        QemuComparator(QemuTraceReader(frame(registers = reference).reader())).use {
            assertTrue(assertFailsWith<EmulationException> { it.compare(cpu, 0) }.message!!.contains("x5"))
        }
    }

    @Test
    fun `pc mismatch and different lengths`() {
        val cpu = Cpu(Memory(), 0x1000) {}
        val mismatch = QemuComparator(QemuTraceReader(frame(0x1004).reader()))
        assertTrue(assertFailsWith<EmulationException> { mismatch.compare(cpu, 0) }.message!!.contains("pc"))
        mismatch.close()
        QemuComparator(QemuTraceReader(frame().reader())).use {
            it.compare(cpu, 0)
            it.finish()
            assertFailsWith<EmulationException> { it.compare(cpu, 1) }
        }
        QemuComparator(QemuTraceReader((frame() + frame()).reader())).use {
            it.compare(cpu, 0)
            assertFailsWith<EmulationException> { it.finish() }
        }
    }
}
