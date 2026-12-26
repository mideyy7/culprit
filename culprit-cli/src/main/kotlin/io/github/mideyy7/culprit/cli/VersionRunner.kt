package io.github.mideyy7.culprit.cli

import io.github.mideyy7.culprit.model.ScenarioResult
import org.w3c.dom.Element
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import javax.xml.parsers.DocumentBuilderFactory

enum class Runner(val sourceSet: String) { JVM("test"), DEVICE("androidTest") }

class RunOptions(
    val runner: Runner = Runner.JVM,
    val variant: String = "debug",
    /** Only run files that mention this scenario. */
    val scenario: String? = null,
    /** Only run scenarios in this module, such as `:app`. */
    val module: String? = null,
    val timing: Boolean = false,
    /** Run every version again, even if its results are already known. */
    val fresh: Boolean = false,
    val progress: (String) -> Unit = {},
)

class VersionResult(
    val results: List<ScenarioResult>,
    /** Tests that ran but failed, so they have no usable result. */
    val failedTests: List<String> = emptyList(),
    /** Scenario files that do not compile against this version. */
    val uncompiled: List<String> = emptyList(),
)

/** The version's own code does not build, as opposed to a scenario not matching it. */
class BuildFailed(message: String) : Exception(message)

/** Builds versions of the app and runs scenarios on them, keeping one worktree per role. */
class VersionRunner(private val git: Git, private val options: RunOptions) : AutoCloseable {
    private val home = File(
        System.getenv("CULPRIT_HOME") ?: "${System.getProperty("user.home")}/.cache/culprit",
        "${git.root.name}-${git.root.path.hashCode().toUInt().toString(16)}",
    )
    private val library = BundledLibrary.locate()
    private val lock: FileChannel

    init {
        home.mkdirs()
        lock = FileChannel.open(File(home, "lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val held = try { lock.tryLock() } catch (e: OverlappingFileLockException) { null }
        if (held == null) throw CulpritError("Another culprit command is already running for ${git.root}")
    }

    /** Scenario files as they are in [commit], which are then used for every version. */
    fun scenariosAt(commit: String): List<ScenarioFile> {
        val project = checkOut(commit, "head")
        val found = ScenarioFile.find(project, options.runner.sourceSet)
            .filter { options.module == null || it.module == options.module }
        if (found.isEmpty()) {
            throw CulpritError(
                "No scenarios found${options.module?.let { " in $it" }.orEmpty()}. " +
                    "Culprit looks for Kotlin files that use CulpritRule in src/${options.runner.sourceSet}",
            )
        }
        val wanted = options.scenario ?: return found
        return found.filter { "\"$wanted\"" in it.text }
            .ifEmpty { throw CulpritError("No scenario file mentions \"$wanted\"") }
    }

    /**
     * Builds [commit] with [scenarios] and returns the results.
     *
     * A scenario file that does not compile against this version is dropped and the build is retried.
     */
    fun run(commit: String, role: String, scenarios: List<ScenarioFile>): VersionResult {
        // Counts on the computer depend only on the commit, the scenarios and these options.
        val reusable = options.runner == Runner.JVM && !options.timing
        val saved = File(home, "saved/${key(commit, scenarios)}")
        if (reusable && !options.fresh && saved.isDirectory) {
            options.progress("Using the saved results for ${git.describe(commit)}")
            return VersionResult(read(listOf(saved)))
        }
        val version = buildAndRun(commit, role, scenarios)
        if (reusable && version.results.isNotEmpty() && version.failedTests.isEmpty() && version.uncompiled.isEmpty()) {
            saved.deleteRecursively()
            saved.mkdirs()
            version.results.forEach { File(saved, "${it.scenario}.json").writeText(it.toJson()) }
        }
        return version
    }

    private fun key(commit: String, scenarios: List<ScenarioFile>): String {
        val parts = listOf(commit, git.projectPath, options.variant, options.scenario.orEmpty(), library.fingerprint) +
            scenarios.flatMap { listOf(it.path, it.text) }
        val digest = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\u0000").toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun buildAndRun(commit: String, role: String, scenarios: List<ScenarioFile>): VersionResult {
        val project = checkOut(commit, role)
        val remaining = scenarios.toMutableList()
        val dropped = mutableListOf<String>()
        while (remaining.isNotEmpty()) {
            ScenarioFile.replace(project, options.runner.sourceSet, remaining)
            val output = File(home, "results/$role").apply { deleteRecursively(); mkdirs() }
            val log = File(home, "logs/$role.log")
            val finished = runGradle(project, remaining, output, log)
            val failedTests = failedTests(project, remaining)
            if (finished.exitCode == 0 || failedTests.isNotEmpty()) {
                return VersionResult(collect(project, remaining, output), failedTests, dropped)
            }
            val broken = remaining.filter { file ->
                COMPILE_ERROR.findAll(finished.output).any { it.groupValues[1].endsWith("/${file.path}") }
            }
            if (broken.isEmpty()) throw BuildFailed(explain(finished.output, log))
            broken.forEach { options.progress("${it.path} does not compile against this version") }
            dropped += broken.map { it.path }
            remaining -= broken.toSet()
        }
        return VersionResult(emptyList(), uncompiled = dropped)
    }

    private fun checkOut(commit: String, role: String): File {
        val worktree = File(home, "worktrees/$role")
        git.checkOut(commit, worktree)
        // Ignored by git, but it says where the Android SDK is.
        val settings = File(File(git.root, git.projectPath), "local.properties")
        val project = File(worktree, git.projectPath)
        if (!project.isDirectory) throw BuildFailed("The project folder ${git.projectPath} does not exist in this version")
        if (settings.exists()) settings.copyTo(File(project, "local.properties"), overwrite = true)
        return project
    }

    private fun runGradle(project: File, scenarios: List<ScenarioFile>, output: File, log: File): Finished {
        val wrapper = File(project, if (isWindows) "gradlew.bat" else "gradlew")
        if (!wrapper.exists()) throw BuildFailed("There is no Gradle wrapper in $project")
        val variant = if (options.timing) timingVariant(options.variant) else options.variant
        val name = variant.replaceFirstChar(Char::uppercase)
        val arguments = scenarios.groupBy { it.module }.flatMap { (module, files) ->
            File(project, "${module.replace(':', '/').trimStart('/')}/build/test-results").deleteRecursively()
            val classes = files.flatMap { it.classes }
            if (options.runner == Runner.JVM) {
                listOf("$module:test${name}UnitTest", "--rerun") + classes.flatMap { listOf("--tests", it) }
            } else {
                listOf("$module:connected${name}AndroidTest", "--rerun")
            }
        }
        val deviceArguments = if (options.runner == Runner.DEVICE) {
            val classes = scenarios.flatMap { it.classes }.joinToString(",")
            listOfNotNull(
                "-Pandroid.testInstrumentationRunnerArguments.class=$classes",
                "-Pandroid.testInstrumentationRunnerArguments.culpritMode=timing".takeIf { options.timing },
            )
        } else {
            emptyList()
        }
        return runCommand(
            listOf(wrapper.path, "--init-script", library.initScript.path, "--continue", "--console=plain") +
                arguments + deviceArguments,
            project,
            mapOf(
                "CULPRIT_REPO" to library.repository.path,
                "CULPRIT_VERSION" to library.version,
                "CULPRIT_OUTPUT_DIR" to output.path,
                "CULPRIT_TIMING_VARIANT" to if (options.timing) TIMING_VARIANT else "",
            ),
            log,
        )
    }

    private fun collect(project: File, scenarios: List<ScenarioFile>, output: File): List<ScenarioResult> {
        val folders = if (options.runner == Runner.JVM) listOf(output) else moduleFolders(project, scenarios).map {
            File(it, "build/outputs/connected_android_test_additional_output")
        }
        return read(folders)
    }

    private fun read(folders: List<File>): List<ScenarioResult> {
        val results = folders.flatMap { folder -> folder.walkTopDown().filter { it.extension == "json" } }
            .map { ScenarioResult.fromJson(it.readText()) }
        val repeated = results.groupBy { it.scenario }.filterValues { it.size > 1 }.keys
        if (repeated.isNotEmpty()) {
            throw CulpritError("More than one result for ${repeated.joinToString()}. Connect one device, and use each scenario name once")
        }
        return results.filter { options.scenario == null || it.scenario == options.scenario }
    }

    private fun failedTests(project: File, scenarios: List<ScenarioFile>): List<String> =
        moduleFolders(project, scenarios).flatMap { module ->
            val folder = if (options.runner == Runner.JVM) "build/test-results" else "build/outputs/androidTest-results"
            File(module, folder).walkTopDown().filter { it.extension == "xml" && it.name.startsWith("TEST-") }
                .flatMap(::failuresIn)
        }.distinct()

    private fun moduleFolders(project: File, scenarios: List<ScenarioFile>) =
        scenarios.map { File(project, it.path.substringBefore("src/")) }.distinct()

    override fun close() = lock.close()

    companion object {
        const val TIMING_VARIANT = "culpritTiming"

        /** The timing build type with the same flavours: `freeDebug` becomes `freeCulpritTiming`. */
        internal fun timingVariant(variant: String): String {
            val flavours = variant.removeSuffix("debug").removeSuffix("Debug").removeSuffix("release").removeSuffix("Release")
            return if (flavours.isEmpty()) TIMING_VARIANT else flavours + TIMING_VARIANT.replaceFirstChar(Char::uppercase)
        }

        private val COMPILE_ERROR = Regex("""^e: (?:file://)?(\S+?\.kt)[: ]""", RegexOption.MULTILINE)
        private val isWindows = System.getProperty("os.name").startsWith("Windows")

        private fun failuresIn(report: File): List<String> {
            val cases = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(report).getElementsByTagName("testcase")
            return (0 until cases.length).map { cases.item(it) as Element }
                .filter { it.getElementsByTagName("failure").length + it.getElementsByTagName("error").length > 0 }
                .map { case ->
                    val failure = (case.getElementsByTagName("failure").item(0) ?: case.getElementsByTagName("error").item(0)) as Element
                    val reason = failure.getAttribute("message").ifEmpty { failure.textContent }.lineSequence().first().take(200)
                    "${case.getAttribute("classname").substringAfterLast('.')}.${case.getAttribute("name")}: $reason"
                }
        }

        /** The few lines of a Gradle log that say what is wrong. */
        internal fun explain(output: String, log: File): String {
            val lines = output.lines()
            val errors = lines.filter { it.startsWith("e: ") }.take(5)
            val cause = lines.dropWhile { !it.startsWith("* What went wrong") }.drop(1)
                .takeWhile { !it.startsWith("* Try") }.filter { it.isNotBlank() }.take(8)
            return (errors.ifEmpty { cause }.ifEmpty { lines.takeLast(8) } + "Full log: $log").joinToString("\n")
        }
    }
}

/** The library and init script that ship next to the command. */
class BundledLibrary private constructor(val repository: File, val version: String) {
    /** Changes whenever the library does, so results from an older one are not reused. */
    val fingerprint: String = repository.walkTopDown().filter { it.extension == "aar" || it.extension == "jar" }
        .sortedBy { it.name }.joinToString { "${it.name}:${it.readBytes().contentHashCode()}" }

    val initScript: File = File.createTempFile("culprit", ".init.gradle").apply {
        deleteOnExit()
        writeText(BundledLibrary::class.java.getResource("/culprit.init.gradle")!!.readText())
    }

    companion object {
        fun locate(): BundledLibrary {
            val jar = File(BundledLibrary::class.java.protectionDomain.codeSource.location.toURI())
            val repository = System.getenv("CULPRIT_REPO")?.let(::File) ?: File(jar.parentFile.parentFile, "repo")
            val versions = File(repository, "io/github/mideyy7/culprit/culprit-runtime").listFiles { file -> file.isDirectory }
            val version = versions?.maxByOrNull { it.name }?.name
                ?: throw CulpritError("The culprit library is missing from $repository. Reinstall with ./gradlew :culprit-cli:installDist")
            return BundledLibrary(repository, version)
        }
    }
}
