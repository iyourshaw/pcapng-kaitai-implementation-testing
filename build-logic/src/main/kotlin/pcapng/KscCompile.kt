package pcapng

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

/**
 * Compiles the specs with ksc. ksc exits with 0 even when it reports errors, so this
 * reads its --ksc-json-output log and fails on any error that isn't a known failure.
 */
@CacheableTask
abstract class KscCompile @Inject constructor(private val execOps: ExecOperations) : DefaultTask() {

    /** ksc targets (-t), e.g. ["python"], or ["all"]. */
    @get:Input
    abstract val targets: ListProperty<String>

    @get:Input
    abstract val extraArgs: ListProperty<String>

    /** The specs to compile, in order. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val specs: ConfigurableFileCollection

    /** Every .ksy the specs may import (so a change to an import reruns ksc). */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val imports: ConfigurableFileCollection

    /** The import root (-I). */
    @get:Internal
    abstract val importDir: DirectoryProperty

    /**
     * Known ksc limitations: errors that are expected and don't fail the task. Keys are
     * "language/spec-name-glob"; values say why, so it's clear when one can go.
     */
    @get:Input
    abstract val knownFailures: MapProperty<String, String>

    /** If set, fail unless ksc produced output for each of these languages (for `-t all`). */
    @get:Input
    @get:Optional
    abstract val requiredTargets: ListProperty<String>

    /** Upstream's _build/check-errors (Ruby), to cross-check the top-level errors with, if Ruby is installed. */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val checkErrorsScript: RegularFileProperty

    @get:Internal
    abstract val label: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun compile() {
        val runner = ProcessRunner(execOps, logger)
        val tag = label.getOrElse(targets.get().joinToString(","))
        val out = outputDir.get().asFile
        clearDir(out)
        val cmd = mutableListOf(Tools.ksc())
        for (t in targets.get()) cmd += listOf("-t", t)
        cmd += listOf("--ksc-json-output", "-I", importDir.get().asFile.path, "--outdir", out.path) + extraArgs.get()
        cmd += specs.files.map { it.path }
        val proc = runner.run(cmd, capture = true)
        val log = KscLog.parse(proc.stdout)
        val stderr = proc.stderr + (if (log != null) "" else proc.stdout)
        var ok = KscLog.report(logger, tag, proc.code, log, stderr, knownFailures.get())

        if (log != null && requiredTargets.isPresent && requiredTargets.get().isNotEmpty()) {
            val produced = KscLog.producedTargets(log)
            logger.lifecycle("[$tag] targets with output: ${produced.joinToString(", ")}")
            val missing = requiredTargets.get().filter { it !in produced }
            if (missing.isNotEmpty()) {
                logger.error("[$tag] no output for: ${missing.joinToString(", ")}")
                ok = false
            }
        }
        if (log != null && checkErrorsScript.isPresent) {
            ok = crossCheck(runner, tag, log) && ok
        }
        if (!ok) throw GradleException("[$tag] ksc reported errors (see above)")
        logger.lifecycle("[$tag] OK -> $out")
    }

    /**
     * Run upstream's own _build/check-errors on the same log, if Ruby is installed, and
     * check it agrees with the port about top-level errors. (check-errors doesn't read
     * the per-language errors, so it can't see those.)
     */
    private fun crossCheck(runner: ProcessRunner, tag: String, log: com.fasterxml.jackson.databind.JsonNode): Boolean {
        val logFile = temporaryDir.resolve("log.json")
        logFile.writeText(KscLog.write(log), Charsets.UTF_8)
        val ruby = Tools.rubyOrNull()
        if (ruby == null) {
            logger.lifecycle("[$tag] check-errors: skipped (no Ruby)")
            return true
        }
        val proc = runner.run(listOf(ruby, checkErrorsScript.get().asFile, logFile), capture = true)
        val topLevel = KscLog.collectErrors(log).filter { it.lang == null }
        val agrees = (proc.code != 0) == topLevel.isNotEmpty()
        val status = if (agrees) "agrees" else "DISAGREES"
        logger.lifecycle("[$tag] check-errors: exit ${proc.code}, ${topLevel.size} top-level error(s) in the port; $status")
        if (!agrees) logger.error(proc.stderr)
        return agrees
    }
}
