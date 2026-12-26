package io.github.mideyy7.culprit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val REPEATS = 10

/** Screens small enough to work out the counts by hand. Every count must agree over ten repeats. */
@RunWith(AndroidJUnit4::class)
class KnownCountsTest {
    @get:Rule val culprit = CulpritRule()

    private fun counts(block: ScenarioScope.() -> Unit): Map<String, Counts> =
        culprit.record("known", REPEATS, block).composables.associate { composable ->
            fun same(perRepeat: List<Int>): Int {
                assertEquals("${composable.name} has one entry per repeat", REPEATS, perRepeat.size)
                assertEquals("${composable.name} agrees over all repeats: $perRepeat", 1, perRepeat.distinct().size)
                return perRepeat.first()
            }
            composable.name.removePrefix("io.github.mideyy7.culprit.") to
                Counts(same(composable.recompositions), same(composable.creations), same(composable.selfStarted))
        }

    private data class Counts(val recompositions: Int, val creations: Int = 0, val selfStarted: Int = 0)

    // The parent reads the count, so it runs once per click. The label's text never changes, so it is skipped.
    @Test
    fun readingStateInTheParentRunsTheParentOnly() {
        val counts = counts {
            setContent { ParentReads() }
            measure { repeat(2) { onNodeWithTag("add").performClick() } }
        }
        assertEquals(Counts(recompositions = 2, selfStarted = 2), counts["ParentReads"])
        assertEquals(Counts(recompositions = 0), counts["FixedLabel"])
    }

    // A new object without equals() reaches three children on each of two clicks.
    @Test
    fun aNewObjectEachTimeRunsEveryChild() {
        val counts = counts {
            setContent { PassesNewObject() }
            measure { repeat(2) { onNodeWithTag("add").performClick() } }
        }
        assertEquals(Counts(recompositions = 2, selfStarted = 2), counts["PassesNewObject"])
        assertEquals(Counts(recompositions = 6), counts["TakesObject"])
    }

    // Every keystroke changes the field's own text and the echo below it.
    @Test
    fun typingRunsTheEchoOncePerKeystroke() {
        val counts = counts {
            setContent { Echo() }
            measure { "hello".forEach { onNodeWithTag("field").performTextInput(it.toString()) } }
        }
        assertEquals(5, counts.getValue("EchoText").recompositions)
    }

    // With keys, putting a row at the top creates one row and leaves the other four alone.
    @Test
    fun prependingToAKeyedListCreatesOneRow() {
        val counts = counts {
            setContent { Names(keyed = true) }
            measure { onNodeWithTag("prepend").performClick() }
        }
        assertEquals(Counts(recompositions = 0, creations = 1), counts["NameRow"])
    }

    // Without keys, all four existing positions show a different name, and a fifth is created.
    @Test
    fun prependingToAnUnkeyedListRunsEveryRow() {
        val counts = counts {
            setContent { Names(keyed = false) }
            measure { onNodeWithTag("prepend").performClick() }
        }
        assertEquals(Counts(recompositions = 4, creations = 1), counts["NameRow"])
    }

    @Test
    fun quietComposablesAreListedWithZeroCounts() {
        val counts = counts { setContent { ParentReads() }; measure { } }
        assertTrue(counts.containsKey("ParentReads") && counts.containsKey("FixedLabel"))
        assertEquals(setOf(Counts(recompositions = 0)), counts.values.toSet())
    }

    @Test
    fun aScenarioMustMeasureSomething() {
        val error = assertThrows(IllegalStateException::class.java) {
            culprit.record("empty", 1) { setContent { ParentReads() } }
        }
        assertTrue(error.message!!.contains("never called measure"))
    }
}

@Composable
private fun ParentReads() {
    var count by remember { mutableIntStateOf(0) }
    val even = count >= 0
    Column {
        FixedLabel(even)
        Button(onClick = { count++ }, modifier = Modifier.testTag("add")) { Text("Add") }
    }
}

@Composable
private fun FixedLabel(value: Boolean) = Text("Always $value")

private class Holder(val text: String)

@Composable
private fun PassesNewObject() {
    var count by remember { mutableIntStateOf(0) }
    val holder = Holder(if (count >= 0) "same" else "never")
    Column {
        repeat(3) { TakesObject(holder) }
        Button(onClick = { count++ }, modifier = Modifier.testTag("add")) { Text("Add") }
    }
}

@Composable
private fun TakesObject(holder: Holder) = Text(holder.text)

@Composable
private fun Echo() {
    var text by remember { mutableStateOf("") }
    Column {
        TextField(text, onValueChange = { text = it }, modifier = Modifier.testTag("field"))
        EchoText(text)
    }
}

@Composable
private fun EchoText(text: String) = Text(text)

@Composable
private fun Names(keyed: Boolean) {
    val names = remember { mutableStateListOf("Ada", "Bola", "Chidi", "Dara") }
    Column {
        Button(onClick = { names.add(0, "Efe") }, modifier = Modifier.testTag("prepend")) { Text("Add") }
        LazyColumn {
            items(names, key = if (keyed) ({ it }) else null) { NameRow(it) }
        }
    }
}

@Composable
private fun NameRow(name: String) = Text(name)
