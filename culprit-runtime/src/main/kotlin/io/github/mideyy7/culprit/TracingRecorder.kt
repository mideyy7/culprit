@file:OptIn(InternalComposeTracingApi::class, ExperimentalComposeRuntimeApi::class)

package io.github.mideyy7.culprit

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.ExperimentalComposeRuntimeApi
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.tooling.CompositionObserver
import androidx.compose.runtime.tooling.CompositionObserverHandle
import androidx.compose.runtime.tooling.CompositionRegistrationObserver
import androidx.compose.runtime.tooling.ObservableComposition
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Combines two Compose runtime hooks.
 *
 * [CompositionTracer] says which composable is running, with its name, file and line, but not
 * whether this instance has run before. [CompositionObserver] identifies the instance (its recompose
 * scope) but not its name. The scope is entered just before the trace event, so pairing the two
 * separates a new instance from a recomposition of an existing one.
 *
 * Both hooks are called on the thread that composes, which is the main thread in a UI test.
 */
internal class TracingRecorder : RecompositionRecorder {

    private class Counter(val name: String, val file: String, val line: Int) {
        var recompositions = 0
        var creations = 0
        var selfStarted = 0
        val parents = mutableMapOf<String, Int>()
    }

    private class Frame(val appName: String?, val existing: Boolean)

    private class Source(val name: String, val file: String, val line: Int, val isApp: Boolean)

    private val sources = HashMap<String, Source>()
    private val counters = LinkedHashMap<String, Counter>()
    private val stack = ArrayDeque<Frame>()
    private val knownScopes: MutableSet<RecomposeScope> = Collections.newSetFromMap(IdentityHashMap())
    private val invalidatedScopes: MutableSet<RecomposeScope> = Collections.newSetFromMap(IdentityHashMap())
    private val compositions = IdentityHashMap<ObservableComposition, CompositionObserverHandle>()
    private val registrations = mutableListOf<CompositionObserverHandle>()
    private var enteredScope: RecomposeScope? = null

    @Volatile private var counting = false

    private val tracer = object : CompositionTracer {
        override fun isTraceInProgress() = true

        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            val source = sources.getOrPut(info) { parse(info) }
            val scope = enteredScope
            enteredScope = null
            // A composable without its own scope (inline, or returning a value) shares its caller's fate.
            val existing = if (scope != null) !knownScopes.add(scope) else stack.lastOrNull()?.existing ?: false
            val invalidated = scope != null && invalidatedScopes.remove(scope)
            if (source.isApp) {
                val counter = counterFor(source)
                if (counting) count(counter, existing, invalidated)
            }
            stack.addLast(Frame(source.name.takeIf { source.isApp }, existing))
        }

        override fun traceEventEnd() {
            stack.removeLastOrNull()
        }
    }

    private fun counterFor(source: Source) = counters.getOrPut("${source.file}|${source.name}") {
        Counter(source.name, source.file, source.line)
    }

    private fun count(counter: Counter, existing: Boolean, invalidated: Boolean) {
        if (existing) {
            counter.recompositions++
            if (invalidated) counter.selfStarted++
        } else {
            counter.creations++
        }
        stack.lastOrNull { it.appName != null }?.appName?.let { parent ->
            counter.parents[parent] = (counter.parents[parent] ?: 0) + 1
        }
    }

    private val observer = object : CompositionObserver {
        override fun onBeginComposition(composition: ObservableComposition) = Unit
        override fun onEndComposition(composition: ObservableComposition) = Unit
        override fun onReadInScope(scope: RecomposeScope, value: Any) = Unit

        override fun onScopeEnter(scope: RecomposeScope) {
            enteredScope = scope
        }

        // Only called for a scope that read the changed state itself, not for the children it re-runs.
        // The value is null when there was no state read, for example when a lambda captured a new value.
        override fun onScopeInvalidated(scope: RecomposeScope, value: Any?) {
            if (value != null) invalidatedScopes.add(scope)
        }

        // Reached without a trace event when Compose skipped the body.
        override fun onScopeExit(scope: RecomposeScope) {
            enteredScope = null
        }

        override fun onScopeDisposed(scope: RecomposeScope) {
            knownScopes.remove(scope)
            invalidatedScopes.remove(scope)
        }
    }

    private val registrationObserver = object : CompositionRegistrationObserver {
        override fun onCompositionRegistered(composition: ObservableComposition) {
            if (composition !in compositions) compositions[composition] = composition.setObserver(observer)
        }

        override fun onCompositionUnregistered(composition: ObservableComposition) {
            compositions.remove(composition)?.dispose()
        }
    }

    override fun attach() {
        val recomposers = Recomposer.runningRecomposers.value
        check(recomposers.isNotEmpty()) { "Compose is not running yet, so there is nothing to record" }
        recomposers.forEach { recomposer ->
            registrations += checkNotNull(recomposer.observe(registrationObserver)) {
                "This version of Compose does not support observing compositions"
            }
        }
        Composer.setTracer(tracer)
    }

    override fun newContent() = counters.clear()

    override fun start() {
        counters.replaceAll { _, old -> Counter(old.name, old.file, old.line) }
        counting = true
    }

    override fun stop(): List<RecordedComposable> {
        counting = false
        return counters.values.map { counter ->
            RecordedComposable(
                name = counter.name,
                file = counter.file,
                line = counter.line,
                recompositions = counter.recompositions,
                creations = counter.creations,
                selfStarted = counter.selfStarted,
                parent = counter.parents.maxByOrNull { it.value }?.key,
            )
        }
    }

    override fun detach() {
        counting = false
        Composer.setTracer(NoTracing)
        compositions.values.forEach { it.dispose() }
        compositions.clear()
        registrations.forEach { it.dispose() }
        registrations.clear()
        knownScopes.clear()
        invalidatedScopes.clear()
        stack.clear()
        enteredScope = null
    }

    private object NoTracing : CompositionTracer {
        override fun isTraceInProgress() = false
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit
        override fun traceEventEnd() = Unit
    }

    companion object {
        private val INFO = Regex("""^(.*) \((.*?)(?::(\d+))?\)$""")

        private fun parse(info: String): Source {
            val match = INFO.matchEntire(info)
            val name = match?.groupValues?.get(1) ?: info
            return Source(
                name = name,
                file = match?.groupValues?.get(2).orEmpty(),
                line = match?.groupValues?.get(3)?.toIntOrNull() ?: 0,
                isApp = NOT_APP.none { name.startsWith(it) },
            )
        }

        private val NOT_APP = listOf(
            "androidx.",
            "kotlin.",
            "kotlinx.",
            "org.jetbrains.compose.",
            "io.github.mideyy7.culprit.CulpritRule",
        )
    }
}
