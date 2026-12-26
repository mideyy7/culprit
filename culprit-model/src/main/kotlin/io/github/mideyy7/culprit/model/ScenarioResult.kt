package io.github.mideyy7.culprit.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What one scenario did on one version of the app. The library writes one of these per scenario. */
@Serializable
data class ScenarioResult(
    val schema: Int = SCHEMA,
    val scenario: String,
    /** How many times the scenario was run. Every per-repeat list below has this many entries. */
    val repeats: Int,
    val composables: List<ComposableResult> = emptyList(),
    /** Frame durations per repeat, in milliseconds. Only filled in by a timing run on a real device. */
    val framesMs: List<List<Double>> = emptyList(),
    val environment: Environment = Environment(),
) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        const val SCHEMA = 1
        private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

        fun fromJson(text: String): ScenarioResult {
            val result = json.decodeFromString<ScenarioResult>(text)
            require(result.schema == SCHEMA) {
                "Result for '${result.scenario}' uses schema ${result.schema}, but this version reads schema $SCHEMA"
            }
            return result
        }
    }
}

@Serializable
data class ComposableResult(
    /** Qualified name, for example `com.example.chat.MessageRow`. Lambdas end in `.<anonymous>`. */
    val name: String,
    val file: String,
    val line: Int,
    /** Times an instance that already existed ran again, per repeat. */
    val recompositions: List<Int>,
    /** Times a new instance was created, per repeat. */
    val creations: List<Int>,
    /** The part of [recompositions] that this composable started itself, by reading state that changed. */
    val selfStarted: List<Int>,
    /** The app composable that most often ran this one, if there was one. */
    val parent: String? = null,
)

@Serializable
data class Environment(
    /** `jvm` for Robolectric, `emulator` or `device`. */
    val kind: String = "unknown",
    val device: String = "",
    val sdk: Int = 0,
    val debuggable: Boolean = true,
)
