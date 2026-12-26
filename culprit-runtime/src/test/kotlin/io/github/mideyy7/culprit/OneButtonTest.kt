package io.github.mideyy7.culprit

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@Composable
fun OneButtonScreen() {
    var clicks by remember { mutableIntStateOf(0) }
    Button(onClick = { clicks++ }, modifier = Modifier.testTag("button")) { ClickCount(clicks) }
}

@Composable
fun ClickCount(clicks: Int) = Text("Clicked $clicks times")

@RunWith(AndroidJUnit4::class)
class OneButtonTest {
    @get:Rule val culprit = CulpritRule()

    @Test
    fun threeClicksRecomposeTheLabelThreeTimes() {
        val result = culprit.record("one_button", repeats = 2) {
            setContent { OneButtonScreen() }
            measure { repeat(3) { onNodeWithTag("button").performClick() } }
        }
        result.composables.forEach(::println)
        val label = result.composables.single { it.name.endsWith(".ClickCount") }
        assertEquals(listOf(3, 3), label.recompositions)
        assertEquals(listOf(0, 0), label.creations)
    }
}
