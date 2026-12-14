package rvemu

import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.Path
import java.nio.file.StandardOpenOption

class LinuxSyscalls(
    private val memory: Memory,
    initialBreak: Long,
    private val stdin: InputStream,
    private val stdout: OutputStream,
    private val stderr: OutputStream,
) : AutoCloseable {
    var exitCode: Int? = null
        private set

    private data class OpenFile(val channel: SeekableByteChannel, val readable: Boolean, val writable: Boolean, val append: Boolean)
    private val files = mutableMapOf<Int, OpenFile>()
    private val minimumBreak = initialBreak
    private var currentBreak = initialBreak
    private var mappedBreak = if (initialBreak <= Long.MAX_VALUE - 4095) alignPage(initialBreak) else initialBreak

    fun handle(cpu: Cpu) {
        val r = cpu.registers
        val result = try {
            when (r[17]) {
                63L -> read(r[10], r[11], r[12])
                64L -> write(r[10], r[11], r[12])
                56L -> openat(r[10], r[11], r[12])
                57L -> closeFd(r[10])
                214L -> brk(r[10])
                93L, 94L -> {
                    exitCode = r[10].toInt() and 255
                    0L
                }
                else -> -38L
            }
        } catch (_: EmulationException) {
            -14L
        } catch (_: NoSuchFileException) {
            -2L
        } catch (_: AccessDeniedException) {
            -13L
        } catch (_: FileAlreadyExistsException) {
            -17L
        } catch (_: NotDirectoryException) {
            -20L
        } catch (_: java.io.IOException) {
            -5L
        }
        r[10] = result
    }

    private fun read(fdValue: Long, address: Long, length: Long): Long {
        val fd = checkedFd(fdValue) ?: return -9L
        val file = files[fd]
        if (file?.readable != true && fd != 0) return -9L
        if (length < 0) return -22L
        val size = length.coerceAtMost(MAX_IO.toLong()).toInt()
        if (size == 0) return 0
        val bytes = ByteArray(size)
        // Check the entire destination before consuming input.
        memory.checkRange(address, size.toLong(), write = true)
        val count = if (file == null) stdin.read(bytes) else file.channel.read(ByteBuffer.wrap(bytes))
        if (count < 0) return 0
        memory.writeBytes(address, if (count == size) bytes else bytes.copyOf(count))
        return count.toLong()
    }

    private fun write(fdValue: Long, address: Long, length: Long): Long {
        val fd = checkedFd(fdValue) ?: return -9L
        val file = files[fd]
        if (file?.writable != true && fd !in 1..2) return -9L
        if (length < 0) return -22L
        val size = length.coerceAtMost(MAX_IO.toLong()).toInt()
        if (size == 0) return 0
        val bytes = memory.readBytes(address, size)
        if (file != null) {
            if (file.append) file.channel.position(file.channel.size())
            return file.channel.write(ByteBuffer.wrap(bytes)).toLong()
        }
        val output = if (fd == 1) stdout else stderr
        output.write(bytes)
        output.flush()
        return size.toLong()
    }

    private fun openat(dirfd: Long, address: Long, flags: Long): Long {
        val knownFlags = 3L or 64L or 128L or 512L or 1024L or 32768L or 524288L
        if (flags and knownFlags.inv() != 0L || flags and 3 == 3L) return -22L
        val pathBytes = ArrayList<Byte>()
        for (index in 0 until 4096) {
            val next = memory.read8(address + index)
            if (next == 0) break
            pathBytes.add(next.toByte())
            if (index == 4095) return -36L
        }
        if (pathBytes.isEmpty()) return -2L
        val path = Path.of(pathBytes.toByteArray().toString(Charsets.UTF_8))
        if (!path.isAbsolute && dirfd != -100L) {
            val fd = checkedFd(dirfd) ?: return -9L
            return if (fd in files || fd in 0..2) -20L else -9L
        }
        if (Files.isDirectory(path)) return -21L
        val readable = flags and 3 != 1L
        val writable = flags and 3 != 0L
        val options = mutableSetOf<StandardOpenOption>()
        when (flags and 3) {
            0L -> options.add(StandardOpenOption.READ)
            1L -> options.add(StandardOpenOption.WRITE)
            2L -> { options.add(StandardOpenOption.READ); options.add(StandardOpenOption.WRITE) }
        }
        if (flags and 64 != 0L) options.add(if (flags and 128 != 0L) StandardOpenOption.CREATE_NEW else StandardOpenOption.CREATE)
        if (flags and 512 != 0L) options.add(StandardOpenOption.TRUNCATE_EXISTING)
        val fd = (3..1023).firstOrNull { it !in files } ?: return -24L
        files[fd] = OpenFile(Files.newByteChannel(path, options), readable, writable, flags and 1024 != 0L)
        return fd.toLong()
    }

    private fun closeFd(fdValue: Long): Long {
        val fd = checkedFd(fdValue) ?: return -9L
        val file = files.remove(fd)
        if (file != null) {
            file.channel.close()
        } else if (fd !in 0..2) {
            return -9L
        }
        return 0L
    }

    private fun brk(address: Long): Long {
        if (address == 0L) return currentBreak
        if (address < minimumBreak || address < 0 || address - minimumBreak > MAX_HEAP || address > Long.MAX_VALUE - 4095) return currentBreak
        val end = alignPage(address)
        if (end > mappedBreak) {
            if (mappedBreak < ElfLoader.STACK_TOP && end > ElfLoader.STACK_TOP - ElfLoader.STACK_SIZE) return currentBreak
            try {
                memory.map(mappedBreak, end - mappedBreak, readable = true, writable = true, executable = false)
            } catch (_: EmulationException) {
                return currentBreak
            }
        } else if (end < mappedBreak) {
            memory.unmap(end, mappedBreak - end)
        }
        mappedBreak = end
        currentBreak = address
        return currentBreak
    }

    override fun close() {
        files.values.forEach { runCatching { it.channel.close() } }
        files.clear()
    }

    private fun checkedFd(value: Long): Int? = if (value in 0..Int.MAX_VALUE.toLong()) value.toInt() else null

    companion object {
        private const val MAX_IO = 1024 * 1024
        private const val MAX_HEAP = 256L * 1024 * 1024
        private fun alignPage(value: Long): Long = (value + 4095) and -4096L
    }
}
