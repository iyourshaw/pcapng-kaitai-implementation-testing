package pcapng

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.gradle.api.logging.Logger

/** One error from the ksc log: the language and spec name are null for a spec's top-level errors. */
data class KscError(val lang: String?, val spec: String?, val message: String)

/** Reading ksc's --ksc-json-output log. */
object KscLog {
    private val mapper = ObjectMapper()

    /** The parsed log, or null if [stdout] isn't a JSON object. */
    fun parse(stdout: String): ObjectNode? = try {
        mapper.readTree(stdout) as? ObjectNode
    } catch (e: Exception) {
        null
    }

    fun write(log: JsonNode): String = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(log)

    /** str() of a JSON value: a string's text, or the JSON of anything else. */
    private fun JsonNode.str(): String = if (isTextual) asText() else toString()

    private fun JsonNode?.present(): JsonNode? = if (this == null || isNull || isMissingNode) null else this

    /** Format one error the way _build/check-errors does. */
    fun formatError(specFile: String, err: JsonNode): String {
        var file = err["file"].present()?.str()?.takeIf { it.isNotEmpty() } ?: specFile
        if (file == "(main)") file = specFile
        var msg = file
        err["line"].present()?.let { line ->
            msg += ":${line.str()}"
            err["col"].present()?.let { msg += ":${it.str()}" }
        }
        val path = err["path"].present()
        if (path != null && path.isArray && path.size() > 0) msg += ": /" + path.joinToString("/") { it.str() }
        return msg + ": " + (err["message"] ?: err).str()
    }

    /**
     * A port of _build/check-errors.
     *
     * check-errors reads only each spec's top-level "errors". This also reads
     * the per-language "errors" under output/<lang>/<spec>. ksc exits with 0
     * even when it reports errors there, so they would otherwise be missed.
     */
    fun collectErrors(log: JsonNode): List<KscError> {
        val found = mutableListOf<KscError>()
        for ((specFile, build) in log.properties()) {
            build["errors"]?.forEach { found += KscError(null, null, formatError(specFile, it)) }
            build["output"]?.properties()?.forEach { (lang, specs) ->
                for ((specName, out) in specs.properties()) {
                    out["errors"]?.forEach { found += KscError(lang, specName, "$lang: " + formatError(specFile, it)) }
                }
            }
        }
        return found
    }

    /** The languages ksc produced output for. */
    fun producedTargets(log: JsonNode): Set<String> =
        log.properties().flatMap { (_, build) -> build["output"]?.properties()?.map { it.key } ?: emptyList() }.toSortedSet()

    /** The reason for a known failure, if (lang, spec) matches one. Keys are "lang/spec-glob". */
    fun knownReason(known: Map<String, String>, lang: String?, spec: String?): String? =
        known.entries.firstOrNull { (key, _) ->
            lang == key.substringBefore('/') && spec != null && globMatches(spec, key.substringAfter('/'))
        }?.value

    /** Print ksc's errors; true if there were none apart from known failures. */
    fun report(logger: Logger, label: String, code: Int, log: JsonNode?, stderr: String, known: Map<String, String>): Boolean {
        if (log == null) {
            logger.error("[$label] ksc did not produce a JSON log (exit $code):\n$stderr")
            return false
        }
        val errors = collectErrors(log).distinct()  // specs share imports
        var unexpected = 0
        for ((lang, spec, msg) in errors) {
            val reason = knownReason(known, lang, spec)
            if (reason != null) {
                logger.lifecycle("[$label] XFAIL $msg  ($reason)")
            } else {
                logger.error("[$label] ERROR $msg")
                unexpected++
            }
        }
        for (key in known.keys) {
            if (errors.none { knownReason(mapOf(key to ""), it.lang, it.spec) != null }) {
                logger.lifecycle("[$label] XPASS $key now compiles; remove it from the known failures")
            }
        }
        if (code != 0 && errors.isEmpty()) logger.error("[$label] ksc exited with $code:\n$stderr")
        return code == 0 && unexpected == 0
    }
}
