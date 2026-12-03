package pcapng

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

/**
 * Runs tasks of the C++ build (tests/cpp/native: Gradle's C++ plugins, clang only). It
 * needs Linux, so on Linux it runs `gradlew -p tests/cpp/native` directly, and on Windows
 * (or with -Pcpp.docker=true) the same command in the Docker tools image.
 *
 * In Docker the repository is mounted read-only. The files the C++ build needs are copied
 * into a named volume, which keeps the build's outputs between runs, so no Gradle state
 * is shared with the host.
 */
object CppNative {
    private const val NATIVE = "tests/cpp/native"

    // What the C++ build reads: the wrapper, its sources and generated code, the samples
    // and the golden files. Generated code and test data are replaced on every run, so
    // nothing stale is left in the volume.
    private val COPY = listOf("gradle", "gradlew", "samples", "tests/cpp", "tests/expected")

    fun run(runner: ProcessRunner, repoRoot: java.io.File, docker: Boolean, tasks: List<String>, capture: Boolean): Captured {
        val gradleArgs = listOf("--console=plain", "-p", NATIVE) + tasks
        if (!docker) {
            if (Tools.isWindows) throw GradleException("the C++ build needs Linux; on Windows it runs in Docker")
            return runner.run(listOf("sh", repoRoot.resolve("gradlew").path) + gradleArgs, repoRoot, capture = capture)
        }
        val dockerCmd = Docker.ensureImage(runner, repoRoot)
        val script = listOf(
            "set -e",
            "rm -rf /work/samples /work/tests/expected /work/tests/cpp/generated /work/tests/cpp/generated98",
            "tar -C /src --exclude=$NATIVE/build --exclude='$NATIVE/*/build' --exclude=$NATIVE/.gradle --exclude=tests/cpp/build " +
                "-cf - ${COPY.joinToString(" ")} | tar -C /work -xf -",
            "cd /work",
            "exec sh gradlew ${gradleArgs.joinToString(" ")}",
        ).joinToString("; ")
        val cmd = listOf(
            dockerCmd, "run", "--rm",
            "-v", "${repoRoot.path}:/src:ro",
            "-v", "${Docker.CPP_WORK_VOLUME}:/work",
            "-v", "${Docker.GRADLE_HOME_VOLUME}:/gradle-home",
            "-e", "GRADLE_USER_HOME=/gradle-home",
            Docker.IMAGE, "sh", "-c", script,
        )
        return runner.run(cmd, capture = capture)
    }
}

/** Layer 2 for C++: build the generated code as C++11 and as real C++98, with a warning summary. */
abstract class CppBuildCheck : BuildCheck() {
    @get:Internal
    abstract val repoRoot: DirectoryProperty

    @get:Input
    abstract val useDocker: Property<Boolean>

    override fun collectErrors(runner: ProcessRunner): List<String> {
        val proc = CppNative.run(runner, repoRoot.get().asFile, useDocker.get(), listOf(":formats:assemble", ":formats98:assemble", ":compilerWarnings"), capture = true)
        val lines = runner.show(proc)
        summarizeWarnings(logger, lines, """(?<file>[^\s:/]+\.(?:cpp|h|hpp)):\d+:\d+: warning: .*\[(?<kind>-W[^\]]+)\]$""")
        var errors = lines.filter { Regex("""\berror\b:""").containsMatchIn(it) }.map { it.trim() }.toSortedSet().toList()
        if (proc.code != 0 && errors.isEmpty()) errors = listOf("cpp: build failed (see above)")
        return errors
    }
}

/** Layer 3 for C++: build and run the GoogleTest binary. */
abstract class CppTest : DefaultTask() {
    @get:Inject
    abstract val execOps: ExecOperations

    @get:Internal
    abstract val repoRoot: DirectoryProperty

    @get:Input
    abstract val useDocker: Property<Boolean>

    @get:Input
    abstract val nativeTasks: ListProperty<String>

    @TaskAction
    fun test() {
        val proc = CppNative.run(ProcessRunner(execOps, logger), repoRoot.get().asFile, useDocker.get(), nativeTasks.get(), capture = false)
        if (proc.code != 0) throw GradleException("the C++ tests failed (see above)")
    }
}
