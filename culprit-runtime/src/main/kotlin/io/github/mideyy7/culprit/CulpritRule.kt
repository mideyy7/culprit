package io.github.mideyy7.culprit

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.mideyy7.culprit.model.ComposableResult
import io.github.mideyy7.culprit.model.ScenarioResult
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * JUnit rule for writing performance scenarios.
 *
 * ```
 * @get:Rule val culprit = CulpritRule()
 *
 * @Test
 * fun sendingAMessage() = culprit.scenario("chat_send") {
 *     setContent { ChatScreen(FakeChat()) }
 *     measure {
 *         onNodeWithTag("input").performTextInput("hello")
 *         onNodeWithTag("send").performClick()
 *     }
 * }
 * ```
 */
class CulpritRule internal constructor(
    private val compose: ComposeContentTestRule,
    private val recorder: RecompositionRecorder,
    private val output: ResultOutput,
) : TestRule {

    @Suppress("DEPRECATION")
    constructor() : this(createComposeRule(), TracingRecorder(), ResultOutput.default())

    private class Hosted(val run: Int, val content: @Composable () -> Unit)

    private var hosted by mutableStateOf<Hosted?>(null)
    private var attached = false
    private var runs = 0
    private var hostView: View? = null
    private var timer: FrameTimer? = null

    override fun apply(base: Statement, description: Description): Statement =
        compose.apply(
            object : Statement() {
                override fun evaluate() {
                    try {
                        base.evaluate()
                    } finally {
                        if (attached) compose.runOnUiThread { recorder.detach() }
                        attached = false
                        timer?.let { compose.runOnUiThread { it.close() } }
                        timer = null
                    }
                }
            },
            description,
        )

    /**
     * Runs [block] once to warm up and then [repeats] times, each time with fresh content, and
     * writes one result file.
     *
     * Create the state a screen needs inside [block]. State created outside it carries over from one
     * repeat to the next, and the repeats will disagree.
     */
    fun scenario(name: String, repeats: Int = DEFAULT_REPEATS, block: ScenarioScope.() -> Unit) {
        output.write(record(name, repeats, block))
    }

    internal fun record(name: String, repeats: Int, block: ScenarioScope.() -> Unit): ScenarioResult {
        require(NAME.matches(name)) { "Scenario name '$name' may only use letters, digits, '_', '-' and '.'" }
        require(repeats >= 1) { "A scenario needs at least one repeat" }
        if (isTimingRun) return recordFrames(name, repeats, block)
        host()
        fun runOnce(): List<RecordedComposable> {
            val scope = Scope(name)
            scope.block()
            return checkNotNull(scope.recorded) { "Scenario '$name' never called measure { }" }
        }
        // The first run fills image and font caches, which changes some counts, so it is thrown away.
        runOnce()
        val recordings = List(repeats) { runOnce() }
        return ScenarioResult(
            scenario = name,
            repeats = repeats,
            composables = merge(recordings),
            environment = currentEnvironment(),
        )
    }

    private fun recordFrames(name: String, repeats: Int, block: ScenarioScope.() -> Unit): ScenarioResult {
        if (hostView == null) {
            compose.setContent { hostView = LocalView.current }
            compose.waitForIdle()
        }
        val frames = timer ?: compose.runOnUiThread { FrameTimer(checkNotNull(hostView)) }
            .also { timer = it; compose.registerIdlingResource(it) }
        fun runOnce(): List<Double> {
            val scope = TimingScope(name, frames)
            scope.block()
            return checkNotNull(scope.recorded) { "Scenario '$name' never called measure { }" }
                .ifEmpty { error("Scenario '$name' drew no frames, so there is nothing to time") }
        }
        runOnce()
        return ScenarioResult(
            scenario = name,
            repeats = repeats,
            composables = emptyList(),
            framesMs = List(repeats) { runOnce() },
            environment = currentEnvironment(),
        )
    }

    /** Starts Compose with empty content, so the recorder is attached before the real content appears. */
    private fun host() {
        if (attached) return
        compose.setContent {
            hosted?.let { current -> key(current.run) { current.content() } }
        }
        compose.waitForIdle()
        compose.runOnUiThread { recorder.attach() }
        attached = true
    }

    private inner class TimingScope(private val name: String, private val frames: FrameTimer) : ScenarioScope {
        var recorded: List<Double>? = null
        private var contentSet = false

        override fun setContent(content: @Composable () -> Unit) {
            check(!contentSet) { "Scenario '$name' called setContent twice" }
            contentSet = true
            compose.runOnUiThread { frames.show(content) }
            compose.waitForIdle()
        }

        override fun measure(actions: ComposeTestRule.() -> Unit) {
            check(contentSet) { "Scenario '$name' must call setContent before measure" }
            check(recorded == null) { "Scenario '$name' called measure twice" }
            compose.waitForIdle()
            compose.runOnUiThread { frames.start() }
            compose.actions()
            compose.waitForIdle()
            recorded = frames.stop()
        }
    }

    private inner class Scope(private val name: String) : ScenarioScope {
        var recorded: List<RecordedComposable>? = null
        private var contentSet = false

        override fun setContent(content: @Composable () -> Unit) {
            check(!contentSet) { "Scenario '$name' called setContent twice" }
            contentSet = true
            compose.runOnUiThread {
                recorder.newContent()
                hosted = Hosted(runs++, content)
            }
            compose.waitForIdle()
        }

        override fun measure(actions: ComposeTestRule.() -> Unit) {
            check(contentSet) { "Scenario '$name' must call setContent before measure" }
            check(recorded == null) { "Scenario '$name' called measure twice" }
            compose.waitForIdle()
            compose.runOnUiThread { recorder.start() }
            compose.actions()
            compose.waitForIdle()
            recorded = compose.runOnUiThread { recorder.stop() }
        }
    }

    companion object {
        const val DEFAULT_REPEATS = 3
        private val NAME = Regex("[A-Za-z0-9_.-]+")
    }
}

interface ScenarioScope {
    /** The screen to measure. Its first composition is not counted. */
    fun setContent(content: @Composable () -> Unit)

    /** What the user does. Everything composed from here until the screen settles is counted. */
    fun measure(actions: ComposeTestRule.() -> Unit)
}

internal fun merge(recordings: List<List<RecordedComposable>>): List<ComposableResult> {
    val byKey = recordings.map { recording -> recording.associateBy { it.file to it.name } }
    return byKey.flatMap { it.keys }.distinct().map { key ->
        val perRepeat = byKey.map { it[key] }
        val first = perRepeat.firstNotNullOf { it }
        ComposableResult(
            name = first.name,
            file = first.file,
            line = first.line,
            recompositions = perRepeat.map { it?.recompositions ?: 0 },
            creations = perRepeat.map { it?.creations ?: 0 },
            selfStarted = perRepeat.map { it?.selfStarted ?: 0 },
            parent = first.parent,
        )
    }.sortedWith(compareBy({ it.file }, { it.line }, { it.name }))
}
