package pcapng

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

/**
 * Runs a language toolchain for a target that has no Gradle plugin (C#, Lua, PHP, Ruby).
 * The toolchain is looked up when the task runs, so a missing one fails only this target,
 * with MISSING and what to install.
 */
abstract class ToolExec : DefaultTask() {

    @get:Inject
    abstract val execOps: ExecOperations

    /** dotnet, lua, php, composer, ruby or bundle (`ruby -S bundle`, with the project's bundler environment). */
    @get:Input
    abstract val tool: Property<String>

    @get:Input
    abstract val args: ListProperty<String>

    @get:Internal
    abstract val workingDir: DirectoryProperty

    /** composer.phar, for tool = composer. */
    @get:Internal
    abstract val composerPhar: RegularFileProperty

    init {
        args.convention(emptyList())
    }

    @TaskAction
    fun exec() {
        val dir = workingDir.get().asFile
        val (cmd, env) = when (val t = tool.get()) {
            "dotnet" -> listOf(Tools.dotnet()) to dotnetEnv()
            "lua" -> listOf(Tools.lua()) to emptyMap()
            "php" -> Tools.phpCmd() to emptyMap()
            "composer" -> Tools.phpCmd() + composerPhar.get().asFile.path to emptyMap()
            "ruby" -> listOf(Tools.ruby()) to rubyEnv(dir)
            "bundle" -> listOf(Tools.ruby(), "-S", "bundle") to rubyEnv(dir)
            else -> throw GradleException("unknown tool: $t")
        }
        val proc = ProcessRunner(execOps, logger).run(cmd + args.get(), dir, env)
        if (proc.code != 0) throw GradleException("${tool.get()} ${args.get().joinToString(" ")} failed (exit ${proc.code})")
    }
}

/** `bundle check`, then `bundle install` if gems are missing (into tests/ruby/vendor/bundle). */
abstract class BundleInstall : DefaultTask() {

    @get:Inject
    abstract val execOps: ExecOperations

    @get:Internal
    abstract val workingDir: DirectoryProperty

    @TaskAction
    fun install() {
        val dir = workingDir.get().asFile
        val runner = ProcessRunner(execOps, logger)
        val ruby = Tools.ruby()
        val env = rubyEnv(dir)
        if (runner.run(listOf(ruby, "-S", "bundle", "check"), dir, env, capture = true).code == 0) return
        val proc = runner.run(listOf(ruby, "-S", "bundle", "install", "--quiet"), dir, env)
        if (proc.code != 0) throw GradleException("bundle install failed (see above)")
    }
}
