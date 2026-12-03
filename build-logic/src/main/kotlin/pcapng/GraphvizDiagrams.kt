package pcapng

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject

/**
 * The Graphviz diagrams of the specs, committed in tests/graphviz/ so they can be read on GitHub:
 *
 *   tests/graphviz/dot/<spec>.dot   ksc -t graphviz
 *   tests/graphviz/svg/<spec>.svg   `dot -Tsvg`, stamped with the sha256 of its .dot
 *   tests/graphviz/warnings.txt     Graphviz's warnings while rendering (a baseline)
 *
 * With update = false (graphvizCheck), it compares freshly generated .dot files with the
 * committed ones, checks each SVG's stamp against its .dot (the SVG bytes depend on the
 * Graphviz version and fonts, so they aren't compared), re-renders everything and
 * compares the warnings. With update = true (graphvizUpdate) it rewrites them.
 *
 * `dot` comes from PATH (or $DOT); without it, from the Docker tools image. The .dot goes
 * in on stdin and the SVG comes out on stdout, so no paths are shared with the container.
 */
abstract class GraphvizDiagrams @Inject constructor(private val execOps: ExecOperations) : DefaultTask() {

    /** ksc's freshly generated .dot files. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val freshDotDir: DirectoryProperty

    /** tests/graphviz: dot/, svg/ and warnings.txt. */
    @get:Internal
    abstract val committedDir: DirectoryProperty

    @get:Internal
    abstract val repoRoot: DirectoryProperty

    @get:Input
    abstract val update: Property<Boolean>

    private val stampRegex = Regex("""<!-- source: (?<name>\S+\.dot) sha256=(?<sha>[0-9a-f]{64}) -->""")
    private val hint = "run: ./gradlew :graphviz:graphvizUpdate, then commit tests/graphviz/"

    @TaskAction
    fun run() {
        val runner = ProcessRunner(execOps, logger)
        val local = Tools.dotOrNull()
        if (local != null) {
            render(runner, listOf(local))
            return
        }
        // No dot here: run one container for the whole task, and `docker exec` dot in it
        // for each diagram (much faster than a container per diagram).
        val docker = Docker.ensureImage(runner, repoRoot.get().asFile)
        logger.lifecycle("dot: not on PATH; using the Docker image ${Docker.IMAGE}")
        val start = runner.run(listOf(docker, "run", "-d", "--rm", Docker.IMAGE, "sleep", "3600"), capture = true)
        if (start.code != 0) throw GradleException("docker run failed:\n${start.text}")
        val container = start.stdout.trim()
        try {
            render(runner, listOf(docker, "exec", "-i", container, "dot"))
        } finally {
            runner.run(listOf(docker, "rm", "-f", container), capture = true, echo = false)
        }
    }

    private fun render(runner: ProcessRunner, dot: List<String>) {
        if (update.get()) update(runner, dot) else check(runner, dot)
    }

    private fun sha256(data: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    /** CRLF -> LF, on bytes. */
    private fun lf(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size)
        var i = 0
        while (i < data.size) {
            if (data[i] == '\r'.code.toByte() && i + 1 < data.size && data[i + 1] == '\n'.code.toByte()) i++
            out.write(data[i].toInt())
            i++
        }
        return out.toByteArray()
    }

    private fun dotFiles(dir: File): Map<String, ByteArray> =
        (dir.listFiles { f -> f.name.endsWith(".dot") } ?: emptyArray()).sortedBy { it.name }.associate { it.name to lf(it.readBytes()) }

    /** Render one .dot to SVG. Returns (stamped SVG, warning lines). */
    private fun render(runner: ProcessRunner, name: String, src: ByteArray, dot: List<String>): Pair<ByteArray, List<String>> {
        val (code, stdout, stderr) = runner.runBytes(dot + "-Tsvg", src)
        val warnings = lf(stderr).toString(Charsets.UTF_8).lines().filter { it.isNotBlank() }.map { "$name: ${it.trim()}" }
        if (code != 0 || stdout.all { it.toInt().toChar().isWhitespace() }) {
            throw GradleException("dot failed on $name (exit $code):\n" + warnings.joinToString("\n"))
        }
        val svg = lf(stdout)
        val stamp = "<!-- source: $name sha256=${sha256(src)} -->\n".toByteArray()
        val nl = svg.indexOf('\n'.code.toByte())
        val first = if (nl >= 0) svg.copyOfRange(0, nl) else svg
        val rest = if (nl >= 0) svg.copyOfRange(nl + 1, svg.size) else ByteArray(0)
        val stamped = if (first.toString(Charsets.UTF_8).startsWith("<?xml")) first + "\n".toByteArray() + stamp + rest else stamp + svg
        return stamped to warnings
    }

    private fun update(runner: ProcessRunner, dot: List<String>) {
        val out = committedDir.get().asFile
        val dotDir = out.resolve("dot").apply { mkdirs() }
        val svgDir = out.resolve("svg").apply { mkdirs() }
        val dots = dotFiles(freshDotDir.get().asFile)
        // Remove files for specs that no longer exist.
        for (p in (dotDir.listFiles { f -> f.name.endsWith(".dot") } ?: emptyArray()) + (svgDir.listFiles { f -> f.name.endsWith(".svg") } ?: emptyArray())) {
            if (p.nameWithoutExtension + ".dot" !in dots) {
                p.delete()
                logger.lifecycle("removed ${p.relativeTo(out)}")
            }
        }
        val allWarnings = mutableListOf<String>()
        for ((name, src) in dots) {
            dotDir.resolve(name).writeBytes(src)
            val (svg, warnings) = render(runner, name, src, dot)
            svgDir.resolve(name.removeSuffix(".dot") + ".svg").writeBytes(svg)
            allWarnings += warnings
        }
        out.resolve("warnings.txt").writeBytes(
            if (allWarnings.isEmpty()) ByteArray(0) else (allWarnings.sorted().joinToString("\n") + "\n").toByteArray())
        logger.lifecycle("wrote ${dots.size} .dot and .svg files and ${allWarnings.size} warning(s) to $out")
    }

    private fun check(runner: ProcessRunner, dot: List<String>) {
        val out = committedDir.get().asFile
        val svgDir = out.resolve("svg")
        val problems = mutableListOf<String>()
        val fresh = dotFiles(freshDotDir.get().asFile)
        val committed = dotFiles(out.resolve("dot"))

        for (name in (fresh.keys + committed.keys).sorted()) {
            when {
                name !in committed -> problems += "dot/$name is missing"
                name !in fresh -> problems += "dot/$name is for a spec ksc no longer generates"
                !fresh.getValue(name).contentEquals(committed.getValue(name)) -> problems += "dot/$name is stale (ksc output differs)"
            }
        }

        val allWarnings = mutableListOf<String>()
        for ((name, src) in committed) {
            val svgFile = svgDir.resolve(name.removeSuffix(".dot") + ".svg")
            if (!svgFile.isFile) {
                problems += "svg/${svgFile.name} is missing"
            } else {
                val m = stampRegex.find(svgFile.readBytes().toString(Charsets.UTF_8).take(500))
                if (m == null || m.groups["name"]?.value != name || m.groups["sha"]?.value != sha256(src)) {
                    problems += "svg/${svgFile.name} wasn't rendered from the committed dot/$name"
                }
            }
            try {
                allWarnings += render(runner, name, src, dot).second
            } catch (e: GradleException) {
                problems += e.message ?: e.toString()
            }
        }
        for (p in svgDir.listFiles { f -> f.name.endsWith(".svg") } ?: emptyArray()) {
            if (p.nameWithoutExtension + ".dot" !in committed) problems += "svg/${p.name} has no dot/${p.nameWithoutExtension}.dot"
        }

        val warningsFile = out.resolve("warnings.txt")
        val want = if (warningsFile.isFile) warningsFile.readBytes().toString(Charsets.UTF_8).lines().filter { it.isNotBlank() }.sorted() else null
        val got = allWarnings.sorted()
        if (want == null) {
            problems += "warnings.txt is missing"
        } else if (got != want) {
            for (w in (got.toSet() - want.toSet()).sorted()) problems += "new warning: $w"
            for (w in (want.toSet() - got.toSet()).sorted()) problems += "warning gone: $w"
        }

        logger.lifecycle("checked ${committed.size} diagrams, ${got.size} warning(s)")
        if (problems.isNotEmpty()) {
            for (p in problems) logger.error("[graphviz] $p")
            logger.error("[graphviz] $hint")
            throw GradleException("[graphviz] the committed diagrams are stale (see above)")
        }
        logger.lifecycle("[graphviz] OK: dot/, svg/ and warnings.txt are up to date")
    }
}
