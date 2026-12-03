package pcapng

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import java.math.BigInteger
import javax.inject.Inject

/**
 * Writes (or, with update = false, checks) the golden files tests/expected/<sample>.json.
 *
 * Run it after adding or changing a sample, and review the diff before committing.
 * The values come from two sources, and neither uses Kaitai Struct:
 *
 * - [GoldenWalker], a plain block walker written from the pcapng draft: sections,
 *   the block-type sequence, interfaces, name records and interface statistics.
 * - tshark (Wireshark): one record per packet, with timestamps and the link-layer
 *   fields the tests compare.
 *
 * It cross-checks the two (packet count, interface, lengths, comments and
 * timestamps) and stops if they disagree, so a bug in the walker can't quietly
 * become the expected value.
 */
abstract class ExpectedFiles @Inject constructor(private val execOps: ExecOperations) : DefaultTask() {

    @get:Internal
    abstract val samplesDir: DirectoryProperty

    @get:Internal
    abstract val expectedDir: DirectoryProperty

    /** Comma-separated sample names or paths (default: every samples/[*].pcapng). */
    @get:Input
    @get:Optional
    abstract val samples: Property<String>

    /** true: write the files; false: fail if any is missing or stale. */
    @get:Input
    abstract val update: Property<Boolean>

    private companion object {
        // Not a task field: the configuration cache would have to serialize it.
        val mapper = ObjectMapper()
    }

    private val tsharkFields = listOf(
        "frame.interface_id", "frame.cap_len", "frame.len", "frame.time_epoch", "frame.comment",
        "eth.type", "vlan.etype", "sll.etype", "sll.ltype",
        "wlan.fc.type", "wlan.fc.subtype", "radiotap.length",
    )

    @TaskAction
    fun run() {
        val samplesRoot = samplesDir.get().asFile
        val expectedRoot = expectedDir.get().asFile
        val names = samples.orNull?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val paths = if (names.isNotEmpty()) {
            names.map { s ->
                var p = File(s).let { if (it.isAbsolute) it else samplesRoot.parentFile.resolve(s) }
                if (!p.isFile) p = samplesRoot.resolve(if (s.endsWith(".pcapng")) s else "$s.pcapng")
                if (!p.isFile) throw GradleException("no such sample: $s")
                p
            }
        } else {
            samplesRoot.listFiles { f -> f.name.endsWith(".pcapng") }!!.sortedBy { it.name }
        }

        val runner = ProcessRunner(execOps, logger)
        val tshark = Tools.tshark()
        expectedRoot.mkdirs()
        var bad = 0
        for (path in paths) {
            val out = expectedRoot.resolve(path.nameWithoutExtension + ".json")
            val textOut = try {
                PythonJson.dump(buildExpected(path, runner, tshark))
            } catch (e: Exception) {
                when (e) {
                    is GoldenWalker.WalkError, is IndexOutOfBoundsException, is java.nio.BufferUnderflowException,
                    is NoSuchElementException, is NumberFormatException -> {
                        logger.error("FAIL  ${path.name}: ${e.message}")
                        bad++
                        continue
                    }
                    else -> throw e
                }
            }
            if (!update.get()) {
                // Read with universal newlines, as Python's read_text() did.
                val current = if (out.isFile) out.readBytes().toString(Charsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n') else null
                val status = if (current == textOut) "ok" else if (current == null) "MISSING" else "STALE"
                if (status != "ok") bad++
                logger.lifecycle("%-6s%s".format(status, out.name))
            } else {
                out.writeBytes(textOut.toByteArray(Charsets.UTF_8))
                logger.lifecycle("wrote ${out.relativeTo(expectedRoot.parentFile.parentFile)}")
            }
        }
        if (bad != 0) {
            throw GradleException(if (update.get()) "$bad sample(s) failed" else "$bad golden file(s) missing, stale or failed; run: ./gradlew expectedUpdate")
        }
    }

    private fun tsharkPackets(path: File, runner: ProcessRunner, tshark: String): List<JsonNode> {
        val cmd = mutableListOf(tshark, "-n", "-r", path.path, "-T", "json")
        for (f in tsharkFields) cmd += listOf("-e", f)
        val proc = runner.run(cmd, capture = true)
        if (proc.code != 0) throw GoldenWalker.WalkError("tshark failed: ${proc.stderr}")
        val packets = mapper.readTree(proc.stdout.ifEmpty { "[]" })
        return packets.map { it.required("_source").required("layers") }
    }

    /** A field's values from tshark's JSON (a list of strings), empty if it's absent. */
    private fun values(layers: JsonNode, field: String): List<String> = layers[field]?.map { it.asText() } ?: emptyList()

    private fun epochToNs(value: String): BigInteger {
        val secs = value.substringBefore(".")
        val frac = if ("." in value) value.substringAfter(".") else ""
        return BigInteger(secs).multiply(BigInteger.TEN.pow(9)).add(BigInteger((frac + "000000000").substring(0, 9)))
    }

    /** Python's int(s, 0): decimal, or with a 0x / 0o / 0b prefix. */
    private fun parseInt0(s: String): Long {
        val t = s.trim().replace("_", "")
        val neg = t.startsWith("-")
        val u = t.removePrefix("-").removePrefix("+")
        val v = when {
            u.startsWith("0x", true) -> u.substring(2).toLong(16)
            u.startsWith("0o", true) -> u.substring(2).toLong(8)
            u.startsWith("0b", true) -> u.substring(2).toLong(2)
            else -> u.toLong()
        }
        return if (neg) -v else v
    }

    private fun firstInt(layers: JsonNode, field: String): Long? = values(layers, field).firstOrNull()?.let { parseInt0(it) }

    /** The link-layer values the tests compare, from tshark, by link type. */
    private fun linkFields(linkType: Int, layers: JsonNode): Obj = when (linkType) {
        1 -> obj("ether_type" to (firstInt(layers, "vlan.etype") ?: firstInt(layers, "eth.type")))  // Ethernet: the inner type when there's a VLAN tag
        113 -> obj("protocol" to (firstInt(layers, "sll.etype") ?: firstInt(layers, "sll.ltype")))  // Linux SLL: the protocol field
        105, 127 -> {  // 802.11, with or without a radiotap header
            val out = obj("wlan_type" to firstInt(layers, "wlan.fc.type"), "wlan_subtype" to firstInt(layers, "wlan.fc.subtype"))
            if (linkType == 127) out["radiotap_length"] = firstInt(layers, "radiotap.length")
            out
        }
        else -> obj()
    }

    /** Python's repr() of the values compared below, for error messages. */
    private fun pyRepr(v: Any?): String = when (v) {
        null -> "None"
        is String -> "'" + v.replace("\\", "\\\\").replace("'", "\\'") + "'"
        is List<*> -> v.joinToString(", ", "[", "]") { pyRepr(it) }
        else -> v.toString()
    }

    private fun buildExpected(path: File, runner: ProcessRunner, tshark: String): Obj {
        val data = path.readBytes()
        val walked = GoldenWalker.walk(data)
        val frames = tsharkPackets(path, runner, tshark)
        @Suppress("UNCHECKED_CAST") val packets = walked["packets"] as List<Obj>
        @Suppress("UNCHECKED_CAST") val interfaces = walked["interfaces"] as List<Obj>
        if (frames.size != packets.size) throw GoldenWalker.WalkError("walker found ${packets.size} packets, tshark ${frames.size}")

        for ((index, pair) in packets.zip(frames).withIndex()) {
            val (pkt, layers) = pair
            val g = pkt.remove("_global_interface") as Long
            val checks = linkedMapOf<String, Pair<Any?, Any?>>(
                "interface" to (g to firstInt(layers, "frame.interface_id")),
                "cap_len" to (pkt["cap_len"] to firstInt(layers, "frame.cap_len")),
                "orig_len" to (pkt["orig_len"] to firstInt(layers, "frame.len")),
                "comments" to (pkt["comments"] to values(layers, "frame.comment")),
            )
            if (pkt["ts_ns"] != null) {
                val epoch = values(layers, "frame.time_epoch").firstOrNull()
                    ?: throw NoSuchElementException("'frame.time_epoch'")
                checks["ts_ns"] = pkt["ts_ns"] to epochToNs(epoch).toString()
            }
            for ((name, pairOf) in checks) {
                val (mine, theirs) = pairOf
                if (mine != theirs) throw GoldenWalker.WalkError("packet ${index + 1}: $name: walker ${pyRepr(mine)}, tshark ${pyRepr(theirs)}")
            }
            pkt["link"] = linkFields(interfaces[g.toInt()]["link_type"] as Int, layers)
        }

        return obj("file" to path.name, "file_size" to data.size).apply { putAll(walked) }
    }
}
