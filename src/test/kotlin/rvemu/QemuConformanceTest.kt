package rvemu

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QemuConformanceTest {
    @ParameterizedTest(name = "{0}: instruction states match QEMU")
    @ValueSource(strings = ["hello", "arithmetic"])
    fun `saved qemu traces match`(name: String) {
        val file = File("testdata/programs/$name.elf")
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        QemuComparator(QemuTraceReader(File("testdata/traces/$name.qemu.trace").reader())).use { comparator ->
            val result = executeElf(file.readBytes(), args = listOf("testdata/programs/$name.elf"),
                stdout = stdout, stderr = stderr, beforeStep = comparator::compare)
            comparator.finish()
            assertTrue(comparator.comparedSteps > 100)
            assertEquals(result.steps, comparator.comparedSteps)
            assertEquals(TestData.expectedExit(file), result.exitCode)
            assertContentEquals(TestData.expectedStdout(file), stdout.toByteArray())
            assertEquals(0, stderr.size())
        }
    }
}
