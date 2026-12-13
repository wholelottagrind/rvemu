package rvemu

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ElfLoaderTest {
    private fun image(): ByteArray = ByteArray(0x104).also {
        val b = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0, 0x464c457f)
        it[4] = 2; it[5] = 1; it[6] = 1
        b.putShort(16, 2); b.putShort(18, 243); b.putInt(20, 1)
        b.putLong(24, 0x10000); b.putLong(32, 64)
        b.putShort(52, 64); b.putShort(54, 56); b.putShort(56, 1)
        b.putInt(64, 1); b.putInt(68, 5)
        b.putLong(72, 0x100); b.putLong(80, 0x10000)
        b.putLong(96, 4); b.putLong(104, 4096); b.putLong(112, 1)
        b.putInt(0x100, 0x00000013)
    }
    private fun changeLong(offset: Int, value: Long): ByteArray = image().also {
        ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(offset, value)
    }

    @Test
    fun `loads segments bss and stack`() {
        val memory = Memory()
        val loaded = ElfLoader.load(image(), memory, listOf("prog", "привет", ""))
        assertEquals(0x10000L, loaded.entry)
        assertEquals(0x11000L, loaded.programBreak)
        assertEquals(0x13, memory.fetch32(loaded.entry))
        assertEquals(0L, memory.read64(loaded.entry + 16))
        assertFailsWith<EmulationException> { memory.write8(loaded.entry, 1) }
        assertEquals(0L, loaded.stackPointer and 15)
        assertEquals(3L, memory.read64(loaded.stackPointer))
        for ((i, expected) in listOf("prog", "привет", "").withIndex()) {
            val address = memory.read64(loaded.stackPointer + (i + 1) * 8L)
            val bytes = expected.toByteArray()
            assertEquals(expected, memory.readBytes(address, bytes.size).toString(Charsets.UTF_8))
            assertEquals(0, memory.read8(address + bytes.size))
        }
        for (i in 4..7) assertEquals(0L, memory.read64(loaded.stackPointer + i * 8L))
        assertFailsWith<EmulationException> { memory.fetch32(loaded.stackPointer) }
    }

    @Test
    fun `bad elf headers`() {
        val malformed = listOf(
            byteArrayOf(), image().also { it[0] = 0 }, image().also { it[5] = 2 },
            changeLong(32, Long.MAX_VALUE), changeLong(72, -1), changeLong(96, 4096),
            changeLong(104, 3), changeLong(80, Long.MAX_VALUE - 4),
            changeLong(24, 0x10001), image().also { it[48] = 1 },
            image().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(64, 3) }
        )
        malformed.forEachIndexed { i, elf ->
            assertFailsWith<EmulationException>("case $i") { ElfLoader.load(elf, Memory(), listOf("test")) }
        }
    }

    @Test
    fun `loads all testdata elfs`() {
        val files = File("testdata").walkTopDown().filter { it.extension == "elf" }.toList()
        assertTrue(files.size >= 69)
        files.forEach { file ->
            val memory = Memory()
            val loaded = ElfLoader.load(file.readBytes(), memory, listOf(file.name))
            memory.fetch32(loaded.entry)
        }
    }

    @Test
    fun `float abi flags allowed, other flags rejected`() {
        for (flags in listOf(0, 2, 4, 6)) {
            val elf = image().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(48, flags) }
            val memory = Memory()
            val loaded = ElfLoader.load(elf, memory, emptyList())
            assertEquals(0x13, memory.fetch32(loaded.entry))
        }
        for (flags in listOf(1, 8, 16, 32, 64, 0x1000000)) {
            val elf = image().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(48, flags) }
            assertFailsWith<EmulationException>("flags=$flags") { ElfLoader.load(elf, Memory(), emptyList()) }
        }
    }

    @Test
    fun `bad arguments`() {
        assertFailsWith<EmulationException> { ElfLoader.load(image(), Memory(), listOf("a".repeat(1024 * 1024))) }
    }

    @Test
    fun `bss cleared over existing mapping`() {
        val memory = Memory()
        memory.map(0x10000, 4096)
        memory.write64(0x10008, -1)
        ElfLoader.load(image(), memory, emptyList())
        assertEquals(0L, memory.read64(0x10008))
    }
}
