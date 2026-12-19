package rvemu

import java.io.File
import java.io.IOException
import java.io.PrintWriter
import kotlin.system.exitProcess

private val usage = """
    usage: rvemu [options] <program.elf> [args...]
      --trace                 print executed instructions and register changes to stderr
      --trace-file <path>     write the instruction trace to a file
      --compare-qemu <path>   compare pre-instruction registers with a QEMU CPU log
      --bare-metal            ignore page permissions for physical-memory ISA tests
      --max-steps <number>    instruction limit (default: 50000000)
      --help                  show this help
      --version               print version
      --                      end options
""".trimIndent()

internal data class Options(
    val program: String,
    val arguments: List<String>,
    val trace: Boolean,
    val traceFile: String?,
    val qemuTrace: String?,
    val maxSteps: Long,
    val bareMetal: Boolean,
)

internal fun parseOptions(args: Array<String>): Options {
    var trace = false
    var traceFile: String? = null
    var qemuTrace: String? = null
    var maxSteps = 50_000_000L
    var bareMetal = false
    var index = 0
    fun value(option: String): String {
        index++
        return args.getOrNull(index) ?: throw IllegalArgumentException("$option needs a value")
    }
    while (index < args.size) {
        when (val arg = args[index]) {
            "--trace" -> trace = true
            "--bare-metal" -> bareMetal = true
            "--trace-file" -> { traceFile = value(arg); trace = true }
            "--compare-qemu" -> qemuTrace = value(arg)
            "--max-steps" -> {
                maxSteps = value(arg).toLongOrNull()?.takeIf { it > 0 }
                    ?: throw IllegalArgumentException("--max-steps needs a positive integer")
            }
            "--" -> { index++; break }
            else -> {
                if (arg.startsWith("-")) throw IllegalArgumentException("unknown option: $arg")
                break
            }
        }
        index++
    }
    val program = args.getOrNull(index) ?: throw IllegalArgumentException("missing program.elf")
    return Options(program, args.drop(index), trace, traceFile, qemuTrace, maxSteps, bareMetal)
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--help") { println(usage); return }
    if (args.firstOrNull() == "--version") { println("rvemu 1.0.0"); return }
    val options = try {
        parseOptions(args)
    } catch (error: IllegalArgumentException) {
        System.err.println("rvemu: ${error.message}\n$usage")
        exitProcess(2)
    }
    val result = try {
        val file = File(options.program)
        if (!file.isFile) throw IOException("no such file: ${options.program}")
        val tracePath = options.traceFile?.let(::File)
        val elf = file.readBytes()
        val writer = tracePath?.let { PrintWriter(it.bufferedWriter()) }
        val comparator = options.qemuTrace?.let { QemuComparator(QemuTraceReader(File(it).reader())) }
        try {
            val trace: ((TraceEntry) -> Unit)? = if (options.trace) {
                { entry -> if (writer != null) writer.println(entry.format()) else System.err.println(entry.format()) }
            } else null
            val result = executeElf(elf, options.arguments, System.`in`, System.out, System.err, options.maxSteps,
                trace, comparator?.let { { cpu, step -> it.compare(cpu, step) } }, options.bareMetal)
            comparator?.finish()
            if (comparator != null) System.err.println("QEMU trace matched: ${comparator.comparedSteps} instructions")
            if (writer?.checkError() == true) throw IOException("cannot write instruction trace")
            result.exitCode
        } finally {
            writer?.close()
            comparator?.close()
        }
    } catch (error: EmulationException) {
        System.err.println("rvemu: ${error.message}")
        1
    } catch (error: IOException) {
        System.err.println("rvemu: ${error.message}")
        1
    } catch (error: IllegalArgumentException) {
        System.err.println("rvemu: ${error.message}")
        2
    }
    exitProcess(result)
}
