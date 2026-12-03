package pcapng

import org.gradle.api.GradleException
import org.gradle.api.logging.Logger
import org.gradle.process.ExecOperations
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Runs external commands for a task: echoes each one (`+ cmd`), never fails on a
 * non-zero exit (the caller decides), and turns "can't start" into a clear error.
 */
class ProcessRunner(private val execOps: ExecOperations, private val logger: Logger) {

    fun run(
        cmd: List<Any>,
        workingDir: File? = null,
        env: Map<String, String> = emptyMap(),
        capture: Boolean = false,
        input: ByteArray? = null,
        echo: Boolean = true,
    ): Captured {
        val args = cmd.map { it.toString() }
        if (echo) logger.lifecycle("+ " + args.joinToString(" ") { if ('\n' in it) "<inline script>" else it })
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val result = try {
            execOps.exec {
                commandLine(args)
                workingDir?.let { workingDir(it) }
                environment(env)
                isIgnoreExitValue = true
                if (input != null) standardInput = ByteArrayInputStream(input)
                if (capture) {
                    standardOutput = out
                    errorOutput = err
                }
            }
        } catch (e: Exception) {
            throw GradleException("can't run ${args.first()}: ${e.cause?.message ?: e.message}", e)
        }
        return Captured(result.exitValue, out.utf8(), err.utf8())
    }

    /** Like [run] with capture, but returns the raw bytes of stdout and stderr (no echo). */
    fun runBytes(cmd: List<String>, input: ByteArray?): Triple<Int, ByteArray, ByteArray> {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val result = try {
            execOps.exec {
                commandLine(cmd)
                isIgnoreExitValue = true
                if (input != null) standardInput = ByteArrayInputStream(input)
                standardOutput = out
                errorOutput = err
            }
        } catch (e: Exception) {
            throw GradleException("can't run ${cmd.first()}: ${e.cause?.message ?: e.message}", e)
        }
        return Triple(result.exitValue, out.toByteArray(), err.toByteArray())
    }

    /** Print captured output (it was hidden while capturing) and return it as lines. */
    fun show(c: Captured): List<String> {
        if (c.text.isNotEmpty()) logger.lifecycle(c.text.trimEnd('\n'))
        return c.lines
    }
}
