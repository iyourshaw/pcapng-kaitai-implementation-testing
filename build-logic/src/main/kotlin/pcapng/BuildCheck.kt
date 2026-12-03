package pcapng

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.logging.Logger
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

/**
 * Layer 2: check that the generated code builds or loads. `ksc` accepting a spec doesn't
 * mean its output builds (see upstream #341, where a type and an enum with the same name
 * broke six languages).
 *
 * Each subclass returns the errors it found. Errors that match [knownFailures] are
 * reported as XFAIL; any other error fails the task.
 */
abstract class BuildCheck : DefaultTask() {

    @get:Inject
    abstract val execOps: ExecOperations

    /**
     * Build errors that are known and don't fail the check: regex (matched against each
     * error line) to reason. Keep each one specific, so it's clear when an entry can go.
     * Errors in this fork's own specs don't belong here: they should be fixed in the spec.
     */
    @get:Input
    abstract val knownFailures: MapProperty<String, String>

    @get:Internal
    abstract val projectDir: DirectoryProperty

    @get:Internal
    abstract val generatedDir: DirectoryProperty

    init {
        group = "verification"
        knownFailures.convention(emptyMap())
    }

    protected abstract fun collectErrors(runner: ProcessRunner): List<String>

    @TaskAction
    fun check() {
        val runner = ProcessRunner(execOps, logger)
        val target = projectDir.get().asFile.name
        val status = classify(logger, target, collectErrors(runner), knownFailures.get())
        logger.lifecycle("[$target] build check: $status")
        if (status == "FAIL") throw GradleException("[$target] the generated code doesn't build or load (see above)")
    }

    /** The generated files with [extension], sorted by name. */
    protected fun generatedFiles(extension: String): List<java.io.File> =
        generatedDir.get().asFile.listFiles { f -> f.name.endsWith(extension) }?.sortedBy { it.name } ?: emptyList()

    companion object {
        /** PASS, XFAIL (every error is a known one) or FAIL; prints each error. */
        fun classify(logger: Logger, target: String, errors: List<String>, known: Map<String, String>): String {
            if (errors.isEmpty()) return "PASS"
            var unexpected = 0
            val byReason = linkedMapOf<String, MutableList<String>>()
            for (e in errors) {
                val reason = known.entries.firstOrNull { (pattern, _) -> Regex(pattern).containsMatchIn(e) }?.value
                if (reason != null) {
                    byReason.getOrPut(reason) { mutableListOf() } += e
                } else {
                    logger.error("[$target] ERROR $e")
                    unexpected++
                }
            }
            for ((reason, errs) in byReason) {
                for (e in errs) logger.lifecycle("[$target] XFAIL $e")
                logger.lifecycle("           known: $reason")
            }
            for (pattern in known.keys) {
                if (errors.none { Regex(pattern).containsMatchIn(it) }) {
                    logger.lifecycle("[$target] XPASS '$pattern' no longer matches; remove it from the known build failures")
                }
            }
            return if (unexpected != 0) "FAIL" else "XFAIL"
        }

        /** Print how many warnings of each kind each file has. [pattern] has the groups `file` and `kind`. */
        fun summarizeWarnings(logger: Logger, lines: List<String>, pattern: String) {
            val regex = Regex(pattern)
            val counts = linkedMapOf<Pair<String, String>, Int>()
            for (line in lines) {
                val m = regex.find(line) ?: continue
                val file = m.groups["file"]!!.value.substringAfterLast('/').substringAfterLast('\\')
                val key = file to m.groups["kind"]!!.value
                counts[key] = (counts[key] ?: 0) + 1
            }
            if (counts.isNotEmpty()) {
                logger.lifecycle("warnings (${counts.values.sum()}):")
                val sorted = counts.entries.sortedWith(compareBy({ -it.value }, { it.key.first }, { it.key.second }))
                for ((key, n) in sorted) logger.lifecycle("  %5d  %s  %s".format(n, key.first, key.second))
            }
        }
    }
}

/** A single-quoted string literal, valid in Lua (and Python, JavaScript, PHP and Ruby). */
fun sq(s: Any): String = "'" + s.toString().replace("\\", "\\\\").replace("'", "\\'") + "'"

/** C#: `dotnet build`, with the errors and a warning summary from its output. */
abstract class CsharpBuildCheck : BuildCheck() {
    override fun collectErrors(runner: ProcessRunner): List<String> {
        val proj = projectDir.get().asFile
        if (generatedFiles(".cs").isEmpty()) return listOf("no generated C# files")
        val proc = runner.run(listOf(Tools.dotnet(), "build", "--nologo", "-v", "q", "-clp:NoSummary"), proj,
            dotnetEnv(), capture = true)
        val lines = runner.show(proc)
        summarizeWarnings(logger, lines, """(?<file>[^\\/(]+\.cs)\(\d+,\d+\): warning (?<kind>CS\d+|[A-Z]+\d+)""")
        val errorLine = Regex(""": error [A-Z]+\d+""")
        val projSuffix = Regex("""\s*\[.*\.csproj\]$""")
        var errors = lines.filter { errorLine.containsMatchIn(it) }
            .map { projSuffix.replace(it.trim(), "").replace(proj.path + java.io.File.separator, "") }
            .toSortedSet().toList()
        if (proc.code != 0 && errors.isEmpty()) errors = listOf("csharp: dotnet build failed (see above)")
        return errors
    }
}

/** Lua: load each module with plain `require`, in a fresh interpreter, and check it defines its class. */
abstract class LuaBuildCheck : BuildCheck() {
    @get:Internal
    abstract val vendorDir: DirectoryProperty

    override fun collectErrors(runner: ProcessRunner): List<String> {
        val modules = generatedFiles(".lua").map { it.nameWithoutExtension }
        if (modules.isEmpty()) return listOf("no generated Lua files")
        val lua = Tools.lua()
        val gen = generatedDir.get().asFile
        val vendor = vendorDir.get().asFile
        val errors = mutableListOf<String>()
        val luaLine = Regex("""\.lua:\d+:""")
        for (m in modules) {
            // The class is a global named after the module in CamelCase.
            val cls = m.split("_").joinToString("") { it.take(1).uppercase() + it.drop(1) }
            val code = "package.path = ${sq("$gen${java.io.File.separator}?.lua")} .. ';' .. " +
                "${sq("$vendor${java.io.File.separator}?.lua")} .. ';' .. package.path\n" +
                "require(${sq(m)})\n" +
                "assert(type(_G[${sq(cls)}]) == 'table', 'no global $cls')\n"
            val proc = runner.run(listOf(lua, "-e", code), capture = true)
            if (proc.code == 0) continue
            val msg = proc.stderr.ifEmpty { proc.stdout }.trim()
            if ("stack overflow" in msg && "require" in msg) {
                errors += "$m: require cycle (stack overflow in require)"
            } else {
                // Lua's message is "error loading module ... from file ...:" then the cause.
                val lines = msg.lines().filter { it.isNotBlank() && !it.startsWith("stack traceback") }.map { it.trim() }
                val cause = lines.firstOrNull { luaLine.containsMatchIn(it) } ?: lines.firstOrNull() ?: "failed"
                errors += "$m: $cause"
            }
        }
        logger.lifecycle("loaded ${modules.size - errors.size} of ${modules.size} modules")
        return errors
    }
}

/** PHP: `php -l` each generated file, then load them all and check each defines its class (build-check.php). */
abstract class PhpBuildCheck : BuildCheck() {
    @get:Input
    abstract val namespace: Property<String>

    override fun collectErrors(runner: ProcessRunner): List<String> {
        val files = generatedFiles(".php")
        if (files.isEmpty()) return listOf("no generated PHP files")
        val php = Tools.phpCmd()
        val errors = mutableListOf<String>()
        for (f in files) {
            val proc = runner.run(php + listOf("-l", f.path), capture = true)
            if (proc.code != 0) errors += "${f.name}: " + (proc.lines.firstOrNull { it.isNotBlank() } ?: "lint failed")
        }
        if (errors.isNotEmpty()) return errors
        val proc = runner.run(php + listOf("build-check.php", namespace.get()), projectDir.get().asFile, capture = true)
        val lines = runner.show(proc)
        if (proc.code == 0) return emptyList()
        return lines.filter { it.isNotBlank() }.map { "php: $it" }.ifEmpty { listOf("php: load failed") }
    }
}

/** Ruby: require every generated module with warnings on (build_check.rb), under bundler. */
abstract class RubyBuildCheck : BuildCheck() {
    override fun collectErrors(runner: ProcessRunner): List<String> {
        if (generatedFiles(".rb").isEmpty()) return listOf("no generated Ruby files")
        val proj = projectDir.get().asFile
        val gen = generatedDir.get().asFile
        val cmd = listOf(Tools.ruby(), "-S", "bundle", "exec", "ruby", "-w", "build_check.rb")
        val proc = runner.run(cmd, proj, rubyEnv(proj), capture = true)
        // -w prints a backtrace under each warning; show the warnings without them.
        val lines = proc.lines.filter { it.isNotBlank() && !it.trimStart().startsWith("from ") }
        val doubled = Regex("""^(\S+: warning: )\1""")
        val prefixes = listOf(gen.path + "/", gen.path + "\\", gen.path.replace("\\", "/") + "/")
        for (l in lines) {
            val shown = prefixes.fold(l) { acc, p -> acc.replace(p, "") }
            logger.lifecycle(doubled.replace(shown) { it.groupValues[1] })
        }
        val errorLine = Regex("""^[a-z0-9_]+: [A-Z]\w*(Error|Exception)""")
        var errors = lines.filter { errorLine.containsMatchIn(it) }.map { it.trim() }
        if (proc.code != 0 && errors.isEmpty()) errors = listOf("ruby: load failed (see above)")
        return errors
    }
}

/** dotnet without telemetry or the first-run banner. */
fun dotnetEnv(): Map<String, String> {
    val env = mutableMapOf<String, String>()
    if (System.getenv("DOTNET_CLI_TELEMETRY_OPTOUT") == null) env["DOTNET_CLI_TELEMETRY_OPTOUT"] = "1"
    if (System.getenv("DOTNET_NOLOGO") == null) env["DOTNET_NOLOGO"] = "1"
    return env
}

/** Bundler's environment for tests/ruby: its Gemfile, gems in tests/ruby/vendor/bundle. */
fun rubyEnv(projectDir: java.io.File): Map<String, String> =
    Tools.rubyEnv(projectDir.resolve("Gemfile"), projectDir.resolve("vendor/bundle"))
