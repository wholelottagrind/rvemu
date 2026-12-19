package rvemu

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

class RunResult(val exitCode: Int, val steps: Long, val stdout: ByteArray = byteArrayOf(), val stderr: ByteArray = byteArrayOf())

/** The register snapshot is the state before this instruction executes. */
data class TraceEntry(
    val step: Long,
    val pc: Long,
    val instruction: Int,
    val assembly: String,
    val before: LongArray,
    val after: LongArray,
) {
    fun format(): String {
        val changes = (1..31).filter { before[it] != after[it] }
            .joinToString(", ") { "x$it=0x${after[it].toULong().toString(16)}" }
        return "%08d  %016x  %08x  %-30s%s".format(step, pc, instruction, assembly, changes)
    }
}

fun executeElf(
    elf: ByteArray,
    args: List<String> = listOf("program"),
    stdin: InputStream = ByteArrayInputStream(byteArrayOf()),
    stdout: OutputStream = System.out,
    stderr: OutputStream = System.err,
    maxSteps: Long = 50_000_000,
    trace: ((TraceEntry) -> Unit)? = null,
    beforeStep: ((Cpu, Long) -> Unit)? = null,
    bareMetal: Boolean = false,
): RunResult {
    require(maxSteps > 0) { "instruction limit must be positive" }
    val memory = Memory(enforcePermissions = !bareMetal)
    val image = ElfLoader.load(elf, memory, args)
    LinuxSyscalls(memory, image.programBreak, stdin, stdout, stderr).use { syscalls ->
        val cpu = Cpu(memory, image.entry, syscalls::handle)
        cpu.registers[2] = image.stackPointer
        var steps = 0L
        while (syscalls.exitCode == null) {
            if (steps >= maxSteps) {
                throw EmulationException("instruction limit ($maxSteps) reached at pc=0x${cpu.pc.toULong().toString(16)}")
            }
            beforeStep?.invoke(cpu, steps)
            val pc = cpu.pc
            val before = if (trace != null) cpu.registers.copyOf() else null
            val instruction = if (trace != null) memory.fetch32(pc) else 0
            val assembly = try {
                cpu.step(disassemble = trace != null)
            } catch (error: EmulationException) {
                throw EmulationException("pc=0x${pc.toULong().toString(16)}: ${error.message}")
            }
            if (trace != null) trace(TraceEntry(steps, pc, instruction, assembly!!, before!!, cpu.registers.copyOf()))
            steps++
        }
        stdout.flush()
        stderr.flush()
        return RunResult(syscalls.exitCode!!, steps)
    }
}

/** Runs a program with in-memory stdin, stdout and stderr. Used by tests. */
fun runElf(
    elf: ByteArray,
    stdin: ByteArray = ByteArray(0),
    maxSteps: Long = 50_000_000,
    args: List<String> = listOf("program"),
    trace: ((TraceEntry) -> Unit)? = null,
    bareMetal: Boolean = false,
): RunResult {
    val stdout = ByteArrayOutputStream()
    val stderr = ByteArrayOutputStream()
    val result = executeElf(elf, args, ByteArrayInputStream(stdin), stdout, stderr, maxSteps, trace, bareMetal = bareMetal)
    return RunResult(result.exitCode, result.steps, stdout.toByteArray(), stderr.toByteArray())
}
