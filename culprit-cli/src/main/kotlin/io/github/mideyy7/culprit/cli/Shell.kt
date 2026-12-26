package io.github.mideyy7.culprit.cli

import java.io.File

/** Something the user can act on went wrong. Ends the command with exit code 2. */
class CulpritError(message: String) : Exception(message)

class Finished(val exitCode: Int, val output: String)

/** Runs a command and returns its combined output. */
fun runCommand(
    command: List<String>,
    directory: File,
    environment: Map<String, String> = emptyMap(),
    log: File? = null,
): Finished {
    val builder = ProcessBuilder(command).directory(directory).redirectErrorStream(true)
    builder.environment().putAll(environment)
    val process = try {
        builder.start()
    } catch (e: java.io.IOException) {
        throw CulpritError("Could not run ${command.first()}: ${e.message}")
    }
    process.outputStream.close()
    val output = process.inputStream.bufferedReader().readText()
    val exitCode = process.waitFor()
    log?.apply { parentFile.mkdirs() }?.writeText(output)
    return Finished(exitCode, output)
}
