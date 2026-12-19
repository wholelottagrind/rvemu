package rvemu

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SyscallsTest {
    private class Fixture(input: String = "", initialBreak: Long = 0x10000) : AutoCloseable {
        val memory = Memory().apply { map(0x1000, 0x3000) }
        val output = ByteArrayOutputStream()
        val error = ByteArrayOutputStream()
        val calls = LinuxSyscalls(memory, initialBreak, ByteArrayInputStream(input.toByteArray()), output, error)
        val cpu = Cpu(memory, 0) { calls.handle(it) }

        fun call(number: Long, vararg args: Long): Long {
            cpu.registers[17] = number
            args.forEachIndexed { index, arg -> cpu.registers[10 + index] = arg }
            calls.handle(cpu)
            return cpu.registers[10]
        }

        fun string(value: String): Long {
            memory.writeBytes(0x1000, (value + "\u0000").toByteArray())
            return 0x1000
        }

        override fun close() = calls.close()
    }

    @Test
    fun `read write and EOF`() = Fixture("hello").use { f ->
        assertEquals(5L, f.call(63, 0, 0x2000, 100))
        assertEquals(5L, f.call(64, 1, 0x2000, 5))
        assertEquals("hello", f.output.toString(Charsets.UTF_8))
        assertEquals(0L, f.call(63, 0, 0x2000, 100))
        assertEquals(5L, f.call(64, 2, 0x2000, 5))
        assertEquals("hello", f.error.toString(Charsets.UTF_8))
    }

    @Test
    fun `bad pointer does not eat input`() = Fixture("abc").use { f ->
        assertEquals(-14L, f.call(63, 0, 1, 3))
        assertEquals(3L, f.call(63, 0, 0x2000, 3))
        assertContentEquals("abc".toByteArray(), f.memory.readBytes(0x2000, 3))
        assertEquals(-14L, f.call(64, 1, 1, 1))
        assertEquals(0, f.output.size())
    }

    @Test
    fun `zero size with bad pointer`() = Fixture().use { f ->
        assertEquals(0L, f.call(64, 1, -1, 0))
        assertEquals(0L, f.call(63, 0, -1, 0))
        assertEquals(-9L, f.call(64, -1, -1, 0))
        assertEquals(-9L, f.call(63, 1, -1, 0))
        assertEquals(-9L, f.call(57, 999))
        assertEquals(-38L, f.call(123456))
    }

    @Test
    fun `brk grows with zeros`() = Fixture().use { f ->
        assertEquals(0x10000L, f.call(214, 0))
        assertEquals(0x11001L, f.call(214, 0x11001))
        assertEquals(0L, f.memory.read64(0x10000))
        f.memory.write64(0x10000, 123456)
        assertEquals(0x15000L, f.call(214, 0x15000))
        assertEquals(123456L, f.memory.read64(0x10000))
        assertEquals(0L, f.memory.read64(0x14000))
        assertEquals(0x15000L, f.call(214, 0xffff))
        assertEquals(0x15000L, f.call(214, Long.MAX_VALUE))
    }

    @Test
    fun `brk shrink`() = Fixture().use { f ->
        assertEquals(0x14000L, f.call(214, 0x14000))
        f.memory.write32(0x10000, 11)
        f.memory.write32(0x11000, 22)
        f.memory.write32(0x12000, 33)
        assertEquals(0x11001L, f.call(214, 0x11001))
        assertEquals(11, f.memory.read32(0x10000))
        assertEquals(22, f.memory.read32(0x11000))
        assertFailsWith<EmulationException> { f.memory.read32(0x12000) }
        assertEquals(0x14000L, f.call(214, 0x14000))
        assertEquals(0, f.memory.read32(0x12000))
        assertEquals(22, f.memory.read32(0x11000))
    }

    @Test
    fun `brk limits`() {
        val bottom = ElfLoader.STACK_TOP - ElfLoader.STACK_SIZE
        Fixture(initialBreak = bottom - 4096).use { f ->
            assertEquals(bottom - 4096, f.call(214, bottom + 1))
            assertEquals(bottom, f.call(214, bottom))
        }
        val high = Long.MAX_VALUE - 8191
        Fixture(initialBreak = high).use { f ->
            assertEquals(high, f.call(214, Long.MAX_VALUE))
            assertEquals(high + 4096, f.call(214, high + 4096))
            assertEquals(high + 4096, f.call(214, -1))
        }
    }

    @Test
    fun `fd access modes close and truncate`() = Fixture().use { f ->
        val path = Files.createTempFile("rvemu-syscalls-", ".txt")
        try {
            val address = f.string(path.toString())
            val writeFd = f.call(56, -100, address, 513, 0)
            assertEquals(3L, writeFd)
            f.memory.writeBytes(0x2000, "hello".toByteArray())
            assertEquals(5L, f.call(64, writeFd, 0x2000, 5))
            assertEquals(-9L, f.call(63, writeFd, 0x2000, 1))
            assertEquals(0L, f.call(57, writeFd))
            assertEquals(-9L, f.call(57, writeFd))
            val readFd = f.call(56, -100, address, 0, 0)
            assertEquals(3L, readFd)
            assertEquals(5L, f.call(63, readFd, 0x3000, 10))
            assertContentEquals("hello".toByteArray(), f.memory.readBytes(0x3000, 5))
            assertEquals(-9L, f.call(64, readFd, 0x2000, 1))
        } finally {
            Files.deleteIfExists(path)
        }
    }

    @Test
    fun `openat bad flags and dirfd`() = Fixture().use { f ->
        val address = f.string("relative-name")
        assertEquals(-9L, f.call(56, -1, address, 0, 0))
        assertEquals(-20L, f.call(56, 0, address, 0, 0))
        assertEquals(-22L, f.call(56, -100, address, 3, 0))
        assertEquals(-22L, f.call(56, -100, address, 0x40000000, 0))
        assertEquals(-14L, f.call(56, -100, 1, 0, 0))
    }

    @Test
    fun `append`() = Fixture().use { f ->
        val path = Files.createTempFile("rvemu-append-", ".txt")
        try {
            Files.writeString(path, "first")
            val address = f.string(path.toString())
            val fd = f.call(56, -100, address, 1025, 0)
            f.memory.writeBytes(0x2000, " second".toByteArray())
            assertEquals(7L, f.call(64, fd, 0x2000, 7))
            assertEquals(0L, f.call(57, fd))
            assertEquals("first second", Files.readString(path))
        } finally {
            Files.deleteIfExists(path)
        }
    }

    @Test
    fun `exit keeps low 8 bits`() {
        Fixture().use { f -> f.call(94, 263); assertEquals(7, f.calls.exitCode) }
        Fixture().use { f -> f.call(93, -1); assertEquals(255, f.calls.exitCode) }
    }
}
