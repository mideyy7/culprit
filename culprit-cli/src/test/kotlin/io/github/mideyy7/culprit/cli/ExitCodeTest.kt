package io.github.mideyy7.culprit.cli

import io.github.mideyy7.culprit.model.ComposableResult
import io.github.mideyy7.culprit.model.Environment
import io.github.mideyy7.culprit.model.ScenarioResult
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExitCodeTest {
    @get:Rule val folder = TemporaryFolder()

    private fun result(file: String, count: Int): String {
        val counts = List(3) { count }
        val row = ComposableResult("app.Row", "Chat.kt", 1, counts, listOf(0, 0, 0), counts)
        return File(folder.root, file).apply { writeText(ScenarioResult(scenario = "chat", repeats = 3, composables = listOf(row)).toJson()) }.path
    }

    @Test
    fun zeroWithoutARegressionAndOneWithOne() {
        assertEquals(0, runCulprit(listOf("diff", result("a.json", 4), result("b.json", 4))))
        assertEquals(1, runCulprit(listOf("diff", result("a.json", 4), result("b.json", 5))))
    }

    @Test
    fun twoForEveryKindOfError() {
        val broken = folder.newFile("broken.json").apply { writeText("{}") }.path
        assertEquals(2, runCulprit(listOf("diff", broken, broken)))
        assertEquals(2, runCulprit(listOf("diff", folder.newFolder("empty").path, broken)))
        assertEquals(2, runCulprit(listOf("nonsense")))
        assertEquals(2, runCulprit(listOf("compare", "--project", folder.newFolder("notgit").path)))
    }

    @Test
    fun theJsonReportCanBeReadBack() {
        val json = File(folder.root, "out/report.json")
        runCulprit(listOf("diff", result("a.json", 4), result("b.json", 52), "--json", json.path))
        assertEquals(1, Json.decodeFromString<Report>(json.readText()).regressions)
    }

    @Test
    fun timingsFromAnEmulatorOrDebugBuildAreRefused() {
        fun from(kind: String, debuggable: Boolean) =
            ScenarioResult(scenario = "chat", repeats = 1, environment = Environment(kind, "x", 34, debuggable))
        requireRealTimings(from("device", debuggable = false))
        listOf(from("emulator", false), from("jvm", false), from("device", true)).forEach {
            assertThrows(CulpritError::class.java) { requireRealTimings(it) }
        }
    }
}
