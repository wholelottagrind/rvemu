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
    private var mappedBreak = if (initialBreak <= Long.MAX_VALUE - Memory.PAGE_MASK) alignPage(initialBreak) else initialBreak

    fun handle(cpu: Cpu) {
        val r = cpu.registers
        val result = try {
            when (r[17]) {
                SYS_READ -> read(r[10], r[11], r[12])
                SYS_WRITE -> write(r[10], r[11], r[12])
                SYS_OPENAT -> openat(r[10], r[11], r[12])
                SYS_CLOSE -> closeFd(r[10])
                SYS_BRK -> brk(r[10])
                SYS_EXIT, SYS_EXIT_GROUP -> {
                    exitCode = r[10].toInt() and 255
                    0L
                }
                else -> -ENOSYS
            }
        } catch (_: EmulationException) {
            -EFAULT
        } catch (_: NoSuchFileException) {
            -ENOENT
        } catch (_: AccessDeniedException) {
            -EACCES
        } catch (_: FileAlreadyExistsException) {
            -EEXIST
        } catch (_: NotDirectoryException) {
            -ENOTDIR
        } catch (_: java.io.IOException) {
            -EIO
        }
        r[10] = result
    }

    private fun read(fdValue: Long, address: Long, length: Long): Long {
        val fd = checkedFd(fdValue) ?: return -EBADF
        val file = files[fd]
        if (file?.readable != true && fd != 0) return -EBADF
        if (length < 0) return -EINVAL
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
        val fd = checkedFd(fdValue) ?: return -EBADF
        val file = files[fd]
        if (file?.writable != true && fd !in 1..2) return -EBADF
        if (length < 0) return -EINVAL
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
        val knownFlags = O_ACCMODE or O_CREAT or O_EXCL or O_TRUNC or O_APPEND or O_LARGEFILE or O_CLOEXEC
        if (flags and knownFlags.inv() != 0L || flags and O_ACCMODE == O_ACCMODE) return -EINVAL
        val pathBytes = ArrayList<Byte>()
        for (index in 0 until PATH_MAX) {
            val next = memory.read8(address + index)
            if (next == 0) break
            pathBytes.add(next.toByte())
            if (index == PATH_MAX - 1) return -ENAMETOOLONG
        }
        if (pathBytes.isEmpty()) return -ENOENT
        val path = Path.of(pathBytes.toByteArray().toString(Charsets.UTF_8))
        if (!path.isAbsolute && dirfd != AT_FDCWD) {
            val fd = checkedFd(dirfd) ?: return -EBADF
            return if (fd in files || fd in 0..2) -ENOTDIR else -EBADF
        }
        if (Files.isDirectory(path)) return -EISDIR
        val readable = flags and O_ACCMODE != O_WRONLY
        val writable = flags and O_ACCMODE != O_RDONLY
        val options = mutableSetOf<StandardOpenOption>()
        when (flags and O_ACCMODE) {
            O_RDONLY -> options.add(StandardOpenOption.READ)
            O_WRONLY -> options.add(StandardOpenOption.WRITE)
            O_RDWR -> { options.add(StandardOpenOption.READ); options.add(StandardOpenOption.WRITE) }
        }
        if (flags and O_CREAT != 0L) options.add(if (flags and O_EXCL != 0L) StandardOpenOption.CREATE_NEW else StandardOpenOption.CREATE)
        if (flags and O_TRUNC != 0L) options.add(StandardOpenOption.TRUNCATE_EXISTING)
        val fd = (3..1023).firstOrNull { it !in files } ?: return -EMFILE
        files[fd] = OpenFile(Files.newByteChannel(path, options), readable, writable, flags and O_APPEND != 0L)
        return fd.toLong()
    }

    private fun closeFd(fdValue: Long): Long {
        val fd = checkedFd(fdValue) ?: return -EBADF
        val file = files.remove(fd)
        if (file != null) {
            file.channel.close()
        } else if (fd !in 0..2) {
            return -EBADF
        }
        return 0L
    }

    private fun brk(address: Long): Long {
        if (address == 0L) return currentBreak
        if (address < minimumBreak || address < 0 || address - minimumBreak > MAX_HEAP || address > Long.MAX_VALUE - Memory.PAGE_MASK) return currentBreak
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
        private const val PATH_MAX = 4096
        private const val AT_FDCWD = -100L

        private const val SYS_OPENAT = 56L
        private const val SYS_CLOSE = 57L
        private const val SYS_READ = 63L
        private const val SYS_WRITE = 64L
        private const val SYS_EXIT = 93L
        private const val SYS_EXIT_GROUP = 94L
        private const val SYS_BRK = 214L

        private const val ENOENT = 2L
        private const val EIO = 5L
        private const val EBADF = 9L
        private const val EACCES = 13L
        private const val EFAULT = 14L
        private const val EEXIST = 17L
        private const val ENOTDIR = 20L
        private const val EISDIR = 21L
        private const val EINVAL = 22L
        private const val EMFILE = 24L
        private const val ENAMETOOLONG = 36L
        private const val ENOSYS = 38L

        private const val O_RDONLY = 0L
        private const val O_WRONLY = 1L
        private const val O_RDWR = 2L
        private const val O_ACCMODE = 3L
        private const val O_CREAT = 64L
        private const val O_EXCL = 128L
        private const val O_TRUNC = 512L
        private const val O_APPEND = 1024L
        private const val O_LARGEFILE = 32768L
        private const val O_CLOEXEC = 524288L
        private fun alignPage(value: Long): Long = (value + Memory.PAGE_MASK) and Memory.PAGE_MASK.inv()
    }
}
