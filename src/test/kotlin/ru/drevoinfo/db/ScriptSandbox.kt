package ru.drevoinfo.db

import java.io.File

/** A scratch repository root for running one of the shell scripts; `bin/` comes first on PATH and `FAKE_LOG` names `log/`. */
class ScriptSandbox(
    private val root: File,
    private val script: String,
) {
    class Run(
        val exitCode: Int,
        val output: String,
    )

    val log = root.resolve("log").apply { mkdirs() }

    init {
        File(script).copyTo(root.resolve(script))
    }

    fun executable(
        path: String,
        body: String,
    ) = root.resolve(path).apply {
        parentFile.mkdirs()
        writeText("#!/bin/bash\n$body\n")
        setExecutable(true)
    }

    fun run(
        vararg args: String,
        input: String = "",
        env: Map<String, String> = emptyMap(),
    ): Run {
        val process =
            ProcessBuilder("bash", script, *args)
                .directory(root)
                .redirectErrorStream(true)
                .apply {
                    environment()["PATH"] = root.resolve("bin").path + File.pathSeparator + System.getenv("PATH")
                    environment()["FAKE_LOG"] = log.path
                    environment() += env
                }.start()
        process.outputStream.bufferedWriter().use { it.write(input) }
        val output = process.inputStream.bufferedReader().readText()
        return Run(process.waitFor(), output)
    }

    fun calls(): List<String> =
        log
            .resolve("calls")
            .takeIf { it.exists() }
            ?.readLines()
            .orEmpty()
}

/** A release as the GitHub API lists it, reduced to the fields the scripts read. */
fun release(
    tag: String,
    asset: String,
    draft: Boolean = false,
) = """{"tag_name": "$tag", "draft": $draft, "assets": [{"name": "$asset"}]}"""
