package rvemu

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ExecutionTest {
    private val hello = File("testdata/programs/hello.elf").readBytes()

    @Test
    fun `trace keeps output and states`() {
        val entries = mutableListOf<TraceEntry>()
        val result = runElf(hello, trace = entries::add)
        assertContentEquals(File("testdata/programs/hello.stdout").readBytes(), result.stdout)
        assertEquals(0, result.exitCode)
        assertEquals(result.steps.toInt(), entries.size)
        entries.zipWithNext().forEach { (before, after) ->
            assertContentEquals(before.after, after.before)
            assertEquals(before.step + 1, after.step)
        }
        assertTrue(entries.first().format().contains("auipc"))
        assertEquals("ecall", entries.last().assembly)
        assertTrue(entries.all { it.before[0] == 0L && it.after[0] == 0L })
    }

    @Test
    fun `step limit`() {
        var calls = 0
        val error = assertFailsWith<EmulationException> { runElf(hello, maxSteps = 3, trace = { calls++ }) }
        assertEquals(3, calls)
        assertTrue(error.message!!.contains("instruction limit (3)"))
    }

    @Test
    fun `zero step limit`() {
        assertFailsWith<IllegalArgumentException> { runElf(hello, maxSteps = 0) }
    }

}
