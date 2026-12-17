package rvemu

import java.io.File

/** Prebuilt test programs, see toolchain/build.sh. */
object TestData {
    val root = File("testdata")

    fun riscvTests(): List<File> =
        File(root, "riscv-tests").listFiles { f -> f.name.endsWith(".elf") }!!.sortedBy { it.name }

    fun programs(): List<File> =
        File(root, "programs").listFiles { f -> f.name.endsWith(".elf") }!!.sortedBy { it.name }

    fun expectedStdout(elf: File): ByteArray = File(elf.parentFile, elf.nameWithoutExtension + ".stdout").readBytes()

    fun expectedExit(elf: File): Int = File(elf.parentFile, elf.nameWithoutExtension + ".exit").readText().trim().toInt()

    fun stdin(elf: File): ByteArray = File(elf.parentFile, elf.nameWithoutExtension + ".stdin")
        .takeIf { it.isFile }?.readBytes() ?: ByteArray(0)
}
