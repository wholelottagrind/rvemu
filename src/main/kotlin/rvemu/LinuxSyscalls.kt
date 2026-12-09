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

    private val files = mutableMapOf<Int, SeekableByteChannel>()
    private val minimumBreak = initialBreak
    private var currentBreak = initialBreak
    private var mappedBreak = alignPage(initialBreak)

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
        if (fd == 1 || fd == 2 || (fd != 0 && fd !in files)) return -9L
        if (length < 0) return -22L
        val size = length.coerceAtMost(MAX_IO.toLong()).toInt()
        if (size == 0) return 0
        val bytes = ByteArray(size)
        // Check the entire destination before consuming input.
        memory.checkRange(address, size.toLong(), write = true)
        val count = if (fd == 0) stdin.read(bytes) else {
            try {
                files.getValue(fd).read(ByteBuffer.wrap(bytes))
            } catch (_: java.nio.channels.NonReadableChannelException) {
                return -9L
            }
        }
        if (count < 0) return 0
        memory.writeBytes(address, if (count == size) bytes else bytes.copyOf(count))
        return count.toLong()
    }

    private fun write(fdValue: Long, address: Long, length: Long): Long {
        val fd = checkedFd(fdValue) ?: return -9L
        if (fd == 0 || (fd > 2 && fd !in files)) return -9L
        if (length < 0) return -22L
        val size = length.coerceAtMost(MAX_IO.toLong()).toInt()
        if (size == 0) return 0
        val bytes = memory.readBytes(address, size)
        return when (fd) {
            1 -> { stdout.write(bytes); stdout.flush(); size.toLong() }
            2 -> { stderr.write(bytes); stderr.flush(); size.toLong() }
            else -> try {
                files.getValue(fd).write(ByteBuffer.wrap(bytes)).toLong()
            } catch (_: java.nio.channels.NonWritableChannelException) {
                -9L
            }
        }
    }

    private fun openat(dirfd: Long, address: Long, flags: Long): Long {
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
        val knownFlags = 3L or 64L or 128L or 512L or 1024L or 32768L or 524288L
        if (flags and knownFlags.inv() != 0L || flags and 3 == 3L) return -22L
        if (Files.isDirectory(path)) return -21L
        val options = mutableSetOf<StandardOpenOption>()
        when (flags and 3) {
            0L -> options.add(StandardOpenOption.READ)
            1L -> options.add(StandardOpenOption.WRITE)
            2L -> { options.add(StandardOpenOption.READ); options.add(StandardOpenOption.WRITE) }
        }
        if (flags and 64 != 0L) options.add(if (flags and 128 != 0L) StandardOpenOption.CREATE_NEW else StandardOpenOption.CREATE)
        if (flags and 512 != 0L) options.add(StandardOpenOption.TRUNCATE_EXISTING)
        // Java disallows APPEND with READ, so append positioning is handled per write.
        val channel = Files.newByteChannel(path, options)
        val fd = (3..1023).firstOrNull { it !in files }
        if (fd == null) { channel.close(); return -24L }
        files[fd] = if (flags and 1024 != 0L) AppendChannel(channel) else channel
        return fd.toLong()
    }

    private fun closeFd(fdValue: Long): Long {
        val fd = checkedFd(fdValue) ?: return -9L
        if (fd !in 0..2) {
            val file = files.remove(fd) ?: return -9L
            file.close()
        }
        return 0L
    }

    private fun brk(address: Long): Long {
        if (address == 0L) return currentBreak
        if (address < minimumBreak || address > minimumBreak + MAX_HEAP) return currentBreak
        val end = alignPage(address)
        if (end > mappedBreak) {
            memory.map(mappedBreak, end - mappedBreak, readable = true, writable = true, executable = false)
            mappedBreak = end
        }
        currentBreak = address
        return currentBreak
    }

    override fun close() {
        files.values.forEach { runCatching { it.close() } }
        files.clear()
    }

    private fun checkedFd(value: Long): Int? = if (value in 0..Int.MAX_VALUE.toLong()) value.toInt() else null

    private class AppendChannel(private val delegate: SeekableByteChannel) : SeekableByteChannel by delegate {
        override fun write(src: ByteBuffer): Int {
            delegate.position(delegate.size())
            return delegate.write(src)
        }
    }

    companion object {
        private const val MAX_IO = 1024 * 1024
        private const val MAX_HEAP = 256L * 1024 * 1024
        private fun alignPage(value: Long): Long = (value + 4095) and -4096L
    }
}
