package rvemu

import java.io.File
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.isEmpty()) {
        System.err.println("usage: rvemu [--trace] <program.elf> [args...]")
        exitProcess(2)
    }
    val path = args.first { !it.startsWith("--") }
    val file = File(path)
    if (!file.isFile) {
        System.err.println("rvemu: no such file: $path")
        exitProcess(2)
    }
    System.err.println("rvemu: emulator core is not implemented yet")
    exitProcess(1)
}
