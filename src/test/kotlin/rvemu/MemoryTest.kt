package rvemu

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MemoryTest {
    @Test
    fun `bare metal allows self modifying code`() {
        val memory = Memory(enforcePermissions = false)
        memory.map(0x1000, 4096, readable = true, writable = false, executable = false)
        memory.write32(0x1000, 0x00100093)
        assertEquals(0x00100093, memory.fetch32(0x1000))
        assertFailsWith<EmulationException> { memory.fetch32(0x2000) }
    }

    @Test
    fun `unaligned access across pages`() {
        val memory = Memory()
        memory.map(0x1000, 8192)
        memory.write64(0x1ffd, 0xfedcba9876543210uL.toLong())
        assertEquals(0xfedcba9876543210uL.toLong(), memory.read64(0x1ffd))
        assertEquals(0x10, memory.read8(0x1ffd))
        assertEquals(0x5432, memory.read16(0x1ffe))
        assertEquals(0xdcba9876.toInt(), memory.read32(0x2000))
        assertContentEquals(byteArrayOf(0x10, 0x32, 0x54), memory.readBytes(0x1ffd, 3))
    }

    @Test
    fun `map fills zeros and keeps old bytes`() {
        val memory = Memory()
        memory.map(0x2000, 4096, executable = false)
        assertEquals(0L, memory.read64(0x2000))
        memory.write32(0x2000, 42)
        memory.map(0x2000, 8192, executable = false)
        assertEquals(42, memory.read32(0x2000))
        assertEquals(0L, memory.read64(0x3000))
        assertFailsWith<EmulationException> { memory.fetch32(0x2000) }
    }

    @Test
    fun `no partial writes on fault`() {
        val memory = Memory()
        memory.map(0x1000, 4096, writable = false)
        assertFailsWith<EmulationException> { memory.write8(0x1000, 1) }
        assertFailsWith<EmulationException> { memory.read8(0x2000) }
        memory.map(0x3000, 4096)
        assertFailsWith<EmulationException> { memory.write64(0x3ffc, -1) }
        assertEquals(0, memory.read32(0x3ffc))
        assertFailsWith<EmulationException> { memory.writeBytes(0x3ffe, byteArrayOf(1, 2, 3)) }
        assertEquals(0, memory.read16(0x3ffe))
    }

    @Test
    fun `too big or overflowing mappings`() {
        val memory = Memory()
        assertFailsWith<EmulationException> { memory.map(-2, 4) }
        assertFailsWith<EmulationException> { memory.map(0, -1) }
        assertFailsWith<EmulationException> { memory.map(0, 1024L * 1024 * 1024) }
        assertFailsWith<EmulationException> { memory.readBytes(0, -1) }
        memory.map(-4096, 4096)
        memory.write8(-1, 255)
        assertEquals(255, memory.read8(-1))
        assertFailsWith<EmulationException> { memory.read16(-1) }
    }

    @Test
    fun `unmap then remap gives zeros`() {
        val memory = Memory()
        memory.map(0x1000, 0x3000)
        memory.write32(0x1000, 11)
        memory.write32(0x2000, 22)
        memory.unmap(0x2000, 0x1000)
        assertEquals(11, memory.read32(0x1000))
        assertFailsWith<EmulationException> { memory.read8(0x2000) }
        assertFailsWith<EmulationException> { memory.unmap(0x1001, 0x1000) }
        memory.map(0x2000, 0x1000)
        assertEquals(0, memory.read32(0x2000))
    }
}
