package rvemu

import java.nio.ByteBuffer
import java.nio.ByteOrder

class LoadedElf(val entry: Long, val stackPointer: Long, val programBreak: Long)

object ElfLoader {
    const val STACK_TOP = 0x4000000000L
    const val STACK_SIZE = 1024L * 1024
    private data class Segment(val offset: Int, val address: Long, val fileSize: Int, val memorySize: Long, val flags: Int)

    fun load(elf: ByteArray, memory: Memory, args: List<String>): LoadedElf {
        fun invalid(reason: String): Nothing = throw EmulationException("invalid ELF: $reason")
        if (elf.size < 64) invalid("truncated header")
        val header = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        if (header.getInt(0) != 0x464c457f) invalid("bad magic")
        if (elf[4].toInt() != 2 || elf[5].toInt() != 1 || elf[6].toInt() != 1) invalid("expected ELF64 little-endian version 1")
        if (header.getShort(16).toInt() != 2) invalid("expected a static executable (ET_EXEC)")
        if (header.getShort(18).toInt() != 243 || header.getInt(20) != 1) invalid("expected RISC-V ELF version 1")
        // riscv-tests set the double-float ABI flag even though they only use integer registers.
        if (header.getInt(48) and 0x6.inv() != 0) invalid("unsupported ISA flags, expected RV64IM without compressed instructions")
        if (header.getShort(52).toInt() != 64) invalid("invalid ELF header size")
        val entry = header.getLong(24)
        if (entry and 3 != 0L) invalid("entry point is not instruction-aligned")
        val phoff = header.getLong(32)
        val phsize = header.getShort(54).toInt() and 65535
        val count = header.getShort(56).toInt() and 65535
        if (phsize != 56 || count == 0) invalid("unsupported program header table")
        fun fileRange(offset: Long, size: Long) {
            if (offset < 0 || size < 0 || offset > elf.size.toLong() || size > elf.size.toLong() - offset) invalid("file range out of bounds")
        }
        fileRange(phoff, count.toLong() * phsize)
        val segments = ArrayList<Segment>()
        var highest = 0L
        for (i in 0 until count) {
            val p = (phoff + i.toLong() * phsize).toInt()
            val type = header.getInt(p)
            if (type == 2 || type == 3) invalid("dynamic linking is unsupported")
            if (type != 1) continue
            val flags = header.getInt(p + 4)
            val offset = header.getLong(p + 8)
            val address = header.getLong(p + 16)
            val fileSize = header.getLong(p + 32)
            val memorySize = header.getLong(p + 40)
            fileRange(offset, fileSize)
            if (memorySize < fileSize || memorySize < 0 || memorySize > 256L * 1024 * 1024) invalid("invalid segment size")
            // User addresses are restricted to the positive half of the address space.
            if (address < 0 || memorySize > Long.MAX_VALUE - address) invalid("segment address overflow")
            val end = address + memorySize
            if (memorySize > 0) {
                highest = maxOf(highest, end)
                segments += Segment(offset.toInt(), address, fileSize.toInt(), memorySize, flags)
            }
        }
        if (highest > Long.MAX_VALUE - Memory.PAGE_MASK) invalid("program break overflow")
        for (segment in segments) {
            memory.map(segment.address, segment.memorySize, segment.flags and 4 != 0, segment.flags and 2 != 0, segment.flags and 1 != 0)
            memory.initializeBytes(segment.address, elf.copyOfRange(segment.offset, segment.offset + segment.fileSize))
            memory.zero(segment.address + segment.fileSize, segment.memorySize - segment.fileSize)
        }
        memory.map(STACK_TOP - STACK_SIZE, STACK_SIZE, readable = true, writable = true, executable = false)
        memory.zero(STACK_TOP - STACK_SIZE, STACK_SIZE)
        val sp = buildStack(memory, args)
        return LoadedElf(entry, sp, (highest + Memory.PAGE_MASK) and Memory.PAGE_MASK.inv())
    }

    private fun buildStack(memory: Memory, args: List<String>): Long {
        var cursor = STACK_TOP
        val pointers = ArrayList<Long>()
        val bottom = STACK_TOP - STACK_SIZE
        for (arg in args) {
            val bytes = arg.toByteArray(Charsets.UTF_8)
            if (bytes.size.toLong() + 1 > cursor - bottom) throw EmulationException("arguments exceed guest stack")
            cursor -= bytes.size + 1L
            memory.writeBytes(cursor, bytes)
            pointers += cursor
        }
        // argc, argv[], argv NULL, envp NULL, and an AT_NULL auxiliary-vector pair.
        val words = args.size.toLong() + 5
        if (words * 8 + 15 > cursor - bottom) throw EmulationException("arguments exceed guest stack")
        val sp = (cursor - words * 8) and -16L
        memory.write64(sp, args.size.toLong())
        pointers.forEachIndexed { i, pointer -> memory.write64(sp + 8L * (i + 1), pointer) }
        for (i in 0..3) memory.write64(sp + 8L * (args.size + 1 + i), 0)
        return sp
    }
}
