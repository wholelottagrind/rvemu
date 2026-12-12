package rvemu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OptionsTest {
    @Test
    fun `options end at program path`() {
        val options = parseOptions(arrayOf("--max-steps", "12", "--trace", "hello.elf", "--guest-flag"))
        assertEquals(12L, options.maxSteps)
        assertEquals(listOf("hello.elf", "--guest-flag"), options.arguments)
        assertTrue(options.trace)
        assertEquals("-program", parseOptions(arrayOf("--", "-program")).program)
    }

    @Test
    fun `bad cli options`() {
        for (args in listOf(emptyArray(), arrayOf("--unknown"), arrayOf("--max-steps"),
            arrayOf("--max-steps", "0", "x"), arrayOf("--max-steps", "bad", "x"), arrayOf("--trace-file"))) {
            assertFailsWith<IllegalArgumentException> { parseOptions(args) }
        }
    }
}
