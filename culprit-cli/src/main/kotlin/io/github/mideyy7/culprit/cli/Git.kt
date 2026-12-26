package io.github.mideyy7.culprit.cli

import java.io.File

class Git(start: File) {
    private val directory = start.absoluteFile

    /** Top of the checkout that contains the project. */
    val root = File(run("rev-parse", "--show-toplevel"))

    /** Path from [root] to the Gradle project, or an empty string when they are the same. */
    val projectPath = run("rev-parse", "--show-prefix").trimEnd('/')

    fun commit(ref: String): String = try {
        run("rev-parse", "--verify", "--quiet", "--end-of-options", "$ref^{commit}")
    } catch (e: CulpritError) {
        throw CulpritError("'$ref' is not a commit in $root")
    }

    fun describe(commit: String): String = run("log", "-1", "--format=%h %s", commit)

    fun hasUncommittedChanges() = run("status", "--porcelain", "--untracked-files=no").isNotEmpty()

    /** Commits after [good] up to and including [bad], oldest first, following the main line. */
    fun commitsBetween(good: String, bad: String): List<String> {
        val ancestor = runCommand(listOf("git", "merge-base", "--is-ancestor", good, bad), directory)
        if (ancestor.exitCode != 0) throw CulpritError("The good commit must be an ancestor of the bad one")
        return run("rev-list", "--reverse", "--first-parent", "$good..$bad").lines().filter { it.isNotEmpty() }
    }

    /** Puts [commit] in a worktree at [target]. An existing worktree is reused, so builds stay incremental. */
    fun checkOut(commit: String, target: File) {
        if (File(target, ".git").exists()) {
            val here = runCommand(listOf("git", "checkout", "--quiet", "--force", "--detach", commit), target)
            val clean = runCommand(listOf("git", "clean", "-fdq"), target)
            if (here.exitCode == 0 && clean.exitCode == 0) return
            throw CulpritError("Could not reuse the worktree at $target. Delete that folder and try again.\n${here.output}${clean.output}")
        }
        target.parentFile.mkdirs()
        run("worktree", "prune")
        run("worktree", "add", "--quiet", "--force", "--detach", target.path, commit)
    }

    private fun run(vararg arguments: String): String {
        val finished = runCommand(listOf("git", *arguments), directory)
        if (finished.exitCode != 0) throw CulpritError("git ${arguments.first()} failed: ${finished.output.trim()}")
        return finished.output.trim()
    }
}
