package rvemu

import java.io.BufferedReader
import java.io.Reader

data class RegisterState(val pc: Long, val registers: LongArray)

/** Reads QEMU's `-d cpu -one-insn-per-tb` pre-instruction states. */
class QemuTraceReader(reader: Reader) : AutoCloseable {
    private val input = reader.buffered()
    private val pcPattern = Regex("^\\s*pc\\s+([0-9a-fA-F]{1,16})\\s*$")
    private val registerPattern = Regex("x\\s*(\\d+)\\s*/\\S+\\s+([0-9a-fA-F]{1,16})(?=\\s|$)")

    fun next(): RegisterState? {
        var pc: Long? = null
        while (pc == null) {
            val line = input.readLine() ?: return null
            pc = pcPattern.matchEntire(line)?.groupValues?.get(1)?.toULong(16)?.toLong()
        }
        val registers = LongArray(32)
        val seen = BooleanArray(32)
        var count = 0
        while (count < 32) {
            val line = input.readLine() ?: throw EmulationException("truncated QEMU register state at pc=0x${pc.toULong().toString(16)}")
            if (pcPattern.matches(line)) throw EmulationException("incomplete QEMU register state")
            for (match in registerPattern.findAll(line)) {
                val index = match.groupValues[1].toIntOrNull() ?: continue
                if (index !in 0..31) throw EmulationException("invalid QEMU register number")
                if (seen[index]) throw EmulationException("duplicate QEMU register x$index")
                registers[index] = match.groupValues[2].toULong(16).toLong()
                seen[index] = true
                count++
            }
        }
        return RegisterState(pc, registers)
    }

    override fun close() = input.close()
}

/** Stack addresses are relocated relative to the two initial stack pointers. */
class QemuComparator(private val reference: QemuTraceReader) : AutoCloseable {
    private var referenceSp = 0L
    private var guestSp = 0L
    var comparedSteps: Long = 0
        private set

    fun compare(cpu: Cpu, step: Long) {
        val expected = reference.next() ?: throw EmulationException("QEMU trace ended before step $step")
        if (step == 0L) {
            referenceSp = expected.registers[2]
            guestSp = cpu.registers[2]
        }
        if (expected.pc != cpu.pc) {
            mismatch(step, "pc", expected.pc, cpu.pc)
        }
        for (index in 0..31) {
            val actual = cpu.registers[index]
            val expectedValue = expected.registers[index]
            val expectedOffset = expectedValue - referenceSp
            val actualOffset = actual - guestSp
            val isStackPointer = expectedOffset in -ElfLoader.STACK_SIZE..ElfLoader.STACK_SIZE &&
                actualOffset in -ElfLoader.STACK_SIZE..ElfLoader.STACK_SIZE
            if (actual != expectedValue && !(isStackPointer && actualOffset == expectedOffset)) {
                mismatch(step, "x$index at pc=0x${cpu.pc.toULong().toString(16)}", expectedValue, actual)
            }
        }
        comparedSteps++
    }

    fun finish() {
        if (comparedSteps == 0L) throw EmulationException("no instruction states compared")
        if (reference.next() != null) throw EmulationException("execution ended before QEMU trace at step $comparedSteps")
    }

    private fun mismatch(step: Long, field: String, expected: Long, actual: Long): Nothing {
        throw EmulationException("QEMU mismatch at step $step: $field expected=0x${expected.toULong().toString(16)} actual=0x${actual.toULong().toString(16)}")
    }

    override fun close() = reference.close()
}
