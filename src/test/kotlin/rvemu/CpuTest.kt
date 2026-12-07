package rvemu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CpuTest {
    private fun cpu(instruction: Int): Cpu {
        val memory = Memory()
        memory.map(0x1000, 4096)
        memory.write32(0x1000, instruction)
        return Cpu(memory, 0x1000)
    }

    private fun r(funct7: Int, funct3: Int, opcode: Int = 0x33, rd: Int = 3, rs1: Int = 1, rs2: Int = 2): Int =
        (funct7 shl 25) or (rs2 shl 20) or (rs1 shl 15) or (funct3 shl 12) or (rd shl 7) or opcode

    private fun execute(instruction: Int, a: Long, b: Long): Long = cpu(instruction).run {
        registers[1] = a
        registers[2] = b
        step()
        registers[3]
    }

    @Test
    fun `x0 is always zero`() {
        val machine = cpu(0x00100013)
        machine.registers[0] = 123
        machine.step()
        assertEquals(0L, machine.registers[0])
        assertEquals(0x1004L, machine.pc)
    }

    @Test
    fun `signed vs unsigned compare`() {
        assertEquals(1L, execute(r(0, 2), -1, 0))
        assertEquals(0L, execute(r(0, 3), -1, 0))
        assertEquals(1L, execute(r(0, 3), 0, -1))
    }

    @Test
    fun `shift amount masking`() {
        assertEquals(Long.MIN_VALUE, execute(r(0, 1), 1, 127))
        assertEquals(1L, execute(r(0, 5), Long.MIN_VALUE, 127))
        assertEquals(-1L, execute(r(32, 5), Long.MIN_VALUE, 127))
        assertEquals(Int.MIN_VALUE.toLong(), execute(r(0, 1, 0x3b), 1, 63))
        assertEquals(1L, execute(r(0, 5, 0x3b), Int.MIN_VALUE.toLong(), 63))
    }

    @Test
    fun `w ops sign extend`() {
        assertEquals(Int.MIN_VALUE.toLong(), execute(r(0, 0, 0x3b), Int.MAX_VALUE.toLong(), 1))
    }

    @Test
    fun `loads sign extend and can be unaligned`() {
        for ((funct3, expected) in listOf(0 to -128L, 1 to -128L, 2 to -128L, 3 to -128L,
            4 to 128L, 5 to 65408L, 6 to 4294967168L)) {
            val machine = cpu(r(0, funct3, 0x03, rs2 = 0))
            machine.registers[1] = 0x1101
            machine.memory.write64(0x1101, -128)
            machine.step()
            assertEquals(expected, machine.registers[3])
        }
    }

    @Test
    fun `jalr clears low bit and works with rd == rs1`() {
        val machine = cpu((1 shl 15) or (1 shl 7) or 0x67)
        machine.registers[1] = 0x1101
        machine.step()
        assertEquals(0x1100L, machine.pc)
        assertEquals(0x1004L, machine.registers[1])
    }

    @Test
    fun `misaligned jump fails before link write`() {
        val machine = cpu((1 shl 15) or (1 shl 7) or 0x67)
        machine.registers[1] = 0x1102
        assertFailsWith<EmulationException> { machine.step() }
        assertEquals(0x1102L, machine.registers[1])
        assertEquals(0x1000L, machine.pc)
    }

    @Test
    fun `untaken branch to misaligned target is fine`() {
        val machine = cpu((2 shl 20) or (1 shl 15) or (1 shl 8) or 0x63)
        machine.registers[1] = 1
        machine.registers[2] = 2
        machine.step()
        assertEquals(0x1004L, machine.pc)
    }

    @Test
    fun `illegal instructions`() {
        val instructions = listOf(0, r(2, 0), r(32, 1),
            (1 shl 26) or (1 shl 12) or 0x13,
            (1 shl 25) or (1 shl 12) or 0x1b,
            (1 shl 12) or 0x67)
        for (instruction in instructions) {
            assertFailsWith<EmulationException>("instruction=${instruction.toUInt().toString(16)}") { cpu(instruction).step() }
        }
    }
}
