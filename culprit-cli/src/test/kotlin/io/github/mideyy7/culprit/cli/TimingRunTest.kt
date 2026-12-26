package io.github.mideyy7.culprit.cli

import io.github.mideyy7.culprit.model.Environment
import io.github.mideyy7.culprit.model.ScenarioResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TimingRunTest {
    private fun result(kind: String, debuggable: Boolean) = ScenarioResult(
        scenario = "s", repeats = 2, composables = emptyList(), framesMs = listOf(listOf(1.0, 2.0), listOf(3.0)),
        environment = Environment(kind = kind, device = "d", sdk = 30, debuggable = debuggable),
    )

    @Test
    fun `repeats from one launch count as one run`() =
        assertEquals(listOf(1.0, 2.0, 3.0), result("device", false).asOneRun())

    @Test
    fun `only a real device with a build that is not debuggable is accepted`() {
        requireRealTimings(result("device", false))
        assertThrows(CulpritError::class.java) { requireRealTimings(result("emulator", false)) }
        assertThrows(CulpritError::class.java) { requireRealTimings(result("device", true)) }
    }

    @Test
    fun `the timing build type keeps the flavours`() {
        assertEquals("culpritTiming", VersionRunner.timingVariant("debug"))
        assertEquals("freeCulpritTiming", VersionRunner.timingVariant("freeDebug"))
        assertEquals("freeArmCulpritTiming", VersionRunner.timingVariant("freeArmRelease"))
    }
}
