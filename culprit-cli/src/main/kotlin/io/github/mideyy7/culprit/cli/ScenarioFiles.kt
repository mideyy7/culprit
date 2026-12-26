package io.github.mideyy7.culprit.cli

import java.io.File

/** Kotlin test files that use `CulpritRule`, found in one source set of one checkout. */
class ScenarioFile(
    /** Path from the Gradle project folder. */
    val path: String,
    val text: String,
) {
    /** Gradle path of the module that holds the file, such as `:app` or `:feature:chat`. */
    val module: String = path.substringBefore("/src/", "").let { if (it.isEmpty()) "" else ":" + it.replace('/', ':') }

    /** Fully qualified names of the test classes in the file. */
    val classes: List<String> = run {
        val prefix = PACKAGE.find(text)?.let { it.groupValues[1] + "." }.orEmpty()
        CLASS.findAll(text).map { prefix + it.groupValues[1] }.toList()
    }

    companion object {
        private val PACKAGE = Regex("""^\s*package\s+([\w.]+)""", RegexOption.MULTILINE)
        private val CLASS = Regex("""^(?:public |open |internal )*class\s+(\w+)""", RegexOption.MULTILINE)
        private val RULE = Regex("""^\s*(?:@get:Rule\s+)?va[lr]\s+\w+(?:\s*:\s*CulpritRule)?\s*=\s*CulpritRule\(""", RegexOption.MULTILINE)
        private val SKIPPED = setOf("build", ".git", ".gradle", ".idea", "node_modules", "main")

        fun find(project: File, sourceSet: String): List<ScenarioFile> =
            project.walkTopDown()
                .onEnter { it == project || it.name !in SKIPPED && !isSeparate(it) }
                .filter { it.extension == "kt" }
                .map { it to it.relativeTo(project).invariantSeparatorsPath }
                .filter { (_, path) -> "src/$sourceSet/" in path }
                .map { (file, path) -> ScenarioFile(path, file.readText()) }
                .filter { RULE.containsMatchIn(it.text) && ".scenario(" in it.text && it.classes.isNotEmpty() }
                .sortedBy { it.path }
                .toList()

        /** Another repository or another Gradle build that happens to live inside this one. */
        private fun isSeparate(folder: File) =
            listOf(".git", "settings.gradle", "settings.gradle.kts").any { File(folder, it).exists() }

        /** Makes the scenarios in [project] exactly [wanted]. */
        fun replace(project: File, sourceSet: String, wanted: List<ScenarioFile>) {
            find(project, sourceSet).forEach { File(project, it.path).delete() }
            wanted.forEach { File(project, it.path).apply { parentFile.mkdirs() }.writeText(it.text) }
        }
    }
}
