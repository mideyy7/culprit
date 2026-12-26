package io.github.mideyy7.culprit.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.groups.OptionGroup
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.types.enum
import com.github.ajalt.clikt.parameters.types.file
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.restrictTo
import io.github.mideyy7.culprit.model.ScenarioResult
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.system.exitProcess

const val EXIT_OK = 0
const val EXIT_REGRESSION = 1
const val EXIT_ERROR = 2

fun main(arguments: Array<String>): Unit = exitProcess(runCulprit(arguments.toList()))

/** Runs the command and returns its exit code: 0 no regression, 1 regression, 2 anything that went wrong. */
fun runCulprit(arguments: List<String>): Int {
    val command = Culprit().subcommands(Compare(), Diff(), Bisect())
    return try {
        command.parse(arguments)
        EXIT_OK
    } catch (e: ProgramResult) {
        e.statusCode
    } catch (e: CliktError) {
        command.echoFormattedHelp(e)
        if (e.statusCode == 0) EXIT_OK else EXIT_ERROR
    } catch (e: Exception) {
        System.err.println("culprit: ${e.message ?: e}")
        EXIT_ERROR
    }
}

class Culprit : CliktCommand(name = "culprit") {
    override fun help(context: Context) = "Finds Compose slowdowns between two versions of an app."
    override fun run() = Unit
}

/** Where and how to run scenarios. */
class RunSettings : OptionGroup("Running") {
    val project by option(help = "Gradle project folder (default: this folder)")
        .file(mustExist = true, canBeFile = false).default(File("."))
    val runner by option(help = "Run on the computer with Robolectric, or on a connected device (default: jvm)")
        .enum<Runner> { it.name.lowercase() }.default(Runner.JVM)
    val variant by option(help = "Build variant to test (default: debug)").default("debug")
    val module by option(help = "Only run scenarios in this module, such as :app")
    val fresh by option("--fresh", help = "Run both versions again instead of using saved results").flag()
}

class OutputSettings : OptionGroup("Output") {
    val json by option(help = "Write the report as JSON").file(canBeDir = false)
    val html by option(help = "Write the report as a web page").file(canBeDir = false)
    val markdown by option(help = "Write the report as a pull request comment").file(canBeDir = false)
    val all by option("--all", help = "Also list composables that did not change").flag()
}

abstract class ReportingCommand(name: String) : CliktCommand(name) {
    protected val output by OutputSettings()
    protected val minIncrease by option(help = "Smallest rise in a count to report (default: 1)").int().restrictTo(min = 1).default(1)

    protected fun progress(message: String) = echo(message, err = true)

    protected fun finish(report: Report): Nothing {
        output.json?.write(prettyJson.encodeToString(report) + "\n")
        output.html?.write(report.toHtml())
        output.markdown?.write(report.toMarkdown())
        echo(report.toText(output.all))
        throw ProgramResult(if (report.regressions > 0) EXIT_REGRESSION else EXIT_OK)
    }

    private fun File.write(text: String) {
        absoluteFile.parentFile.mkdirs()
        writeText(text)
    }
}

class Compare : ReportingCommand("compare") {
    override fun help(context: Context) = "Runs the same scenarios on two commits and reports what got worse."

    private val base by option(help = "Commit, branch or tag to compare against (default: main)").default("main")
    private val head by option(help = "Commit, branch or tag to check (default: HEAD)").default("HEAD")
    private val settings by RunSettings()
    private val scenario by option(help = "Only run this scenario")
    private val timing by option("--timing", help = "Compare frame times instead of counts. Needs a real device").flag()
    private val runs by option(help = "Timing runs of each version (default: 10)").int().restrictTo(min = MIN_TIMING_RUNS).default(10)

    override fun run() {
        val git = Git(settings.project)
        val baseCommit = git.commit(base)
        val headCommit = git.commit(head)
        if (head == "HEAD" && git.hasUncommittedChanges()) {
            progress("Uncommitted changes are not included. Culprit compares commits.")
        }
        val options = RunOptions(
            runner = if (timing) Runner.DEVICE else settings.runner,
            variant = settings.variant,
            scenario = scenario,
            module = settings.module,
            timing = timing,
            fresh = settings.fresh,
            progress = ::progress,
        )
        VersionRunner(git, options).use { runner ->
            val scenarios = runner.scenariosAt(headCommit)
            if (timing) finish(compareTimings(runner, scenarios, baseCommit, headCommit))
            progress("Running head: ${git.describe(headCommit)}")
            val after = build("head") { runner.run(headCommit, "head", scenarios) }
            if (after.uncompiled.isNotEmpty()) {
                throw CulpritError("The scenarios do not compile in the head version: ${after.uncompiled.joinToString()}")
            }
            progress("Running base: ${git.describe(baseCommit)}")
            val before = build("base") { runner.run(baseCommit, "base", scenarios) }
            before.failedTests.forEach { progress("No baseline, because this failed on the base version: $it") }

            val report = compare(base, head, before.results, after.results, minIncrease)
            if (after.failedTests.isNotEmpty()) {
                echo(report.toText(output.all))
                throw CulpritError("Scenarios failed on the head version:\n" + after.failedTests.joinToString("\n"))
            }
            finish(report)
        }
    }

    /** Swaps which version goes first on every round, so that heat and battery affect both equally. */
    private fun compareTimings(runner: VersionRunner, scenarios: List<ScenarioFile>, base: String, head: String): Report {
        val frames = mapOf("base" to mutableMapOf<String, MutableList<List<Double>>>(), "head" to mutableMapOf())
        repeat(runs) { round ->
            progress("Timing round ${round + 1} of $runs")
            val order = listOf("base" to base, "head" to head).let { if (round % 2 == 0) it else it.reversed() }
            order.forEach { (role, commit) ->
                val version = build(role) { runner.run(commit, role, scenarios) }
                if (version.failedTests.isNotEmpty()) throw CulpritError("A scenario failed on $role: ${version.failedTests.first()}")
                version.results.forEach { result ->
                    requireRealTimings(result)
                    frames.getValue(role).getOrPut(result.scenario) { mutableListOf() } += result.asOneRun()
                }
            }
        }
        val compared = (frames.getValue("head").keys + frames.getValue("base").keys).sorted().map { name ->
            val before = frames.getValue("base")[name]
            val after = frames.getValue("head")[name]
            when {
                after == null -> ScenarioComparison(name, Verdict.REMOVED)
                before == null -> ScenarioComparison(name, Verdict.NO_BASELINE)
                else -> {
                    val comparison = compareFrames(before, after)
                    val verdict = when (comparison.change) {
                        Change.WORSE -> Verdict.REGRESSION
                        Change.BETTER -> Verdict.IMPROVED
                        else -> Verdict.UNCHANGED
                    }
                    ScenarioComparison(name, verdict, frames = comparison)
                }
            }
        }
        return Report(this.base, this.head, compared)
    }
}

/**
 * Repeats inside one app launch share its memory layout and temperature, so they are not independent.
 * Treating them as separate runs would make the interval look narrower than it is.
 */
internal fun ScenarioResult.asOneRun(): List<Double> = framesMs.flatten()

internal fun requireRealTimings(result: ScenarioResult) {
    val environment = result.environment
    if (environment.kind != "device") {
        throw CulpritError("Frame times from ${environment.device} are not meaningful. Connect a real device")
    }
    if (environment.debuggable) throw CulpritError("Frame times from a debuggable build are not meaningful")
}

internal fun <T> build(version: String, block: () -> T): T = try {
    block()
} catch (e: BuildFailed) {
    throw CulpritError("The $version version does not build.\n${e.message}")
}

class Diff : ReportingCommand("diff") {
    override fun help(context: Context) = "Compares results that were already recorded: two files, or two folders of them."

    private val base by argument(help = "Result file or folder from the base version").file(mustExist = true)
    private val head by argument(help = "Result file or folder from the head version").file(mustExist = true)

    override fun run(): Unit = finish(compare(base.name, head.name, read(base), read(head), minIncrease))

    private fun read(source: File): List<ScenarioResult> {
        val files = if (source.isDirectory) source.listFiles { file -> file.extension == "json" }!!.sorted() else listOf(source)
        if (files.isEmpty()) throw CulpritError("There are no result files in $source")
        return files.map { file ->
            try {
                ScenarioResult.fromJson(file.readText())
            } catch (e: IllegalArgumentException) {
                throw CulpritError("$file is not a Culprit result: ${e.message?.lineSequence()?.first()}")
            }
        }
    }
}

class Bisect : CliktCommand("bisect") {
    override fun help(context: Context) = "Finds the commit that made a scenario worse."

    private val good by option(help = "A commit from before the slowdown").required()
    private val bad by option(help = "A commit that has it (default: HEAD)").default("HEAD")
    private val scenario by option(help = "Scenario that got worse").required()
    private val settings by RunSettings()

    override fun run() {
        val git = Git(settings.project)
        val goodCommit = git.commit(good)
        val badCommit = git.commit(bad)
        val commits = git.commitsBetween(goodCommit, badCommit)
        if (commits.isEmpty()) throw CulpritError("There are no commits between $good and $bad")
        val options = RunOptions(settings.runner, settings.variant, scenario, settings.module, fresh = settings.fresh, progress = { echo(it, err = true) })
        VersionRunner(git, options).use { runner ->
            val scenarios = runner.scenariosAt(badCommit)
            val before = build("good") { runner.run(goodCommit, "base", scenarios) }.results
            val after = build("bad") { runner.run(badCommit, "head", scenarios) }.results
            val target = compare(good, bad, before, after).scenarios.singleOrNull { it.verdict == Verdict.REGRESSION }
                ?.composables?.first { it.change == Change.WORSE }
                ?: throw CulpritError("$scenario is not worse at $bad than at $good, so there is nothing to find")
            echo("${displayName(target.name)} ${target.describe()} between $good and $bad. Searching ${plural(commits.size, "commit")}.", err = true)

            val found = findFirstBad(commits) { commit ->
                val trial = tryCommit(runner, commit, scenarios, before, target)
                echo("  ${trial.name.lowercase().padEnd(4)}  ${git.describe(commit)}", err = true)
                trial
            }
            if (found.candidates.size == 1) {
                echo("${git.describe(found.candidates.single())}\nmade $scenario worse. ${plural(found.tested, "commit")} tested.")
            } else {
                echo("One of these made $scenario worse. The others could not be tested:")
                found.candidates.forEach { echo("  ${git.describe(it)}") }
            }
        }
    }

    private fun tryCommit(
        runner: VersionRunner,
        commit: String,
        scenarios: List<ScenarioFile>,
        before: List<ScenarioResult>,
        target: ComposableComparison,
    ): Trial {
        val version = try {
            runner.run(commit, "head", scenarios)
        } catch (e: BuildFailed) {
            return Trial.SKIP
        }
        if (version.results.isEmpty()) return Trial.SKIP
        val comparison = compare("good", "commit", before, version.results).scenarios.single()
        val now = comparison.composables.find { it.name == target.name && it.file == target.file }
        return if (now?.change == Change.WORSE) Trial.BAD else Trial.GOOD
    }
}

val prettyJson = Json { prettyPrint = true; encodeDefaults = true }
