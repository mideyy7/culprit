package io.github.mideyy7.culprit.cli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScenarioFileTest {
    @get:Rule val folder = TemporaryFolder()

    private val scenario = "package app.chat\n\nclass ChatScenarios {\n    @get:Rule val culprit = CulpritRule()\n" +
        "    @Test fun send() = culprit.scenario(\"send\") { }\n}\n"

    private fun write(path: String, text: String) =
        File(folder.root, path).apply { parentFile.mkdirs() }.writeText(text)

    @Test
    fun findsOnlyTestsThatUseTheRule() {
        write("feature/chat/src/test/java/app/chat/ChatScenarios.kt", scenario)
        write("feature/chat/src/test/java/app/chat/OtherTest.kt", "class OtherTest { val text = \"val a = CulpritRule()\" }")
        write("feature/chat/src/androidTest/java/app/chat/DeviceScenarios.kt", scenario)
        write("feature/chat/build/src/test/java/Copy.kt", scenario)
        write("tools/demo/settings.gradle.kts", "")
        write("tools/demo/app/src/test/java/Demo.kt", scenario)
        val found = ScenarioFile.find(folder.root, "test").single()
        assertEquals(":feature:chat", found.module)
        assertEquals(listOf("app.chat.ChatScenarios"), found.classes)
    }

    @Test
    fun replacesTheScenariosOfAnOlderVersion() {
        write("app/src/test/java/Old.kt", scenario)
        write("app/src/test/java/FakeChat.kt", "class FakeChat")
        val wanted = ScenarioFile("app/src/test/java/New.kt", scenario)
        ScenarioFile.replace(folder.root, "test", listOf(wanted))
        assertFalse(File(folder.root, "app/src/test/java/Old.kt").exists())
        assertTrue(File(folder.root, "app/src/test/java/FakeChat.kt").exists())
        assertEquals(listOf(wanted.path), ScenarioFile.find(folder.root, "test").map { it.path })
    }
}
