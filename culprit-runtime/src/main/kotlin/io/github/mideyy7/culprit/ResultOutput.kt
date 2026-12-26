package io.github.mideyy7.culprit

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import io.github.mideyy7.culprit.model.Environment
import io.github.mideyy7.culprit.model.ScenarioResult
import java.io.File

/** Where results go. Each scenario becomes `<scenario>.json`. */
internal class ResultOutput(private val directory: File) {

    fun write(result: ScenarioResult): File {
        directory.mkdirs()
        return File(directory, "${result.scenario}.json").apply { writeText(result.toJson()) }
    }

    companion object {
        const val DIRECTORY_VARIABLE = "CULPRIT_OUTPUT_DIR"

        fun default(): ResultOutput = ResultOutput(
            if (isRobolectric) {
                File(System.getenv(DIRECTORY_VARIABLE) ?: "build/culprit")
            } else {
                // The Android Gradle plugin passes this directory and copies its files to the computer.
                val copied = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
                copied?.let(::File)
                    ?: File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "culprit")
            },
        )
    }
}

internal val isRobolectric: Boolean get() = Build.FINGERPRINT == "robolectric"

internal fun currentEnvironment(): Environment {
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationInfo
    val emulator = Build.HARDWARE in setOf("ranchu", "goldfish") || Build.PRODUCT.startsWith("sdk_")
    return Environment(
        kind = if (isRobolectric) "jvm" else if (emulator) "emulator" else "device",
        device = if (isRobolectric) "Robolectric" else "${Build.MANUFACTURER} ${Build.MODEL}",
        sdk = Build.VERSION.SDK_INT,
        debuggable = app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
    )
}
