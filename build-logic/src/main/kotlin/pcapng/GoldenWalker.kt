package pcapng

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A plain block walker for pcapng files, written from the pcapng draft. It uses
 * ByteBuffer reads, not Kaitai Struct, so its values can check the decoders.
 * Its output keys and order are those of the golden files in tests/expected.
 */
object GoldenWalker {

    class WalkError(message: String) : Exception(message)

    // Block type names, matching the `block_type` enum in pcapng.ksy. Unknown
    // types are written as "0x%08x".
    private val BLOCK_TYPES: Map<Long, String> = mapOf(
        0x00000001L to "interface_description",
        0x00000002L to "packet",
        0x00000003L to "simple_packet",
        0x00000004L to "name_resolution",
        0x00000005L to "interface_statistics",
        0x00000006L to "enhanced_packet",
        0x00000007L to "irig_timestamp",
        0x00000008L to "arinc_429_afdx",
        0x00000009L to "systemd_journal_export",
        0x0000000AL to "decryption_secrets",
        0x00000101L to "hone_machine_info",
        0x00000102L to "hone_connection_info",
        0x00000201L to "sysdig_machine_info",
        0x00000202L to "sysdig_process_info_v1",
        0x00000203L to "sysdig_fd_list",
        0x00000204L to "sysdig_event",
        0x00000205L to "sysdig_interface_list",
        0x00000206L to "sysdig_user_list",
        0x00000207L to "sysdig_process_info_v2",
        0x00000208L to "sysdig_event_with_flags",
        0x00000209L to "sysdig_process_info_v3",
        0x00000210L to "sysdig_process_info_v4",
        0x00000211L to "sysdig_process_info_v5",
        0x00000212L to "sysdig_process_info_v6",
        0x00000213L to "sysdig_process_info_v7",
        0x00000BADL to "custom_copied",
        0x0A0D0D0AL to "section_header",
        0x40000BADL to "custom_not_copied",
    )
    private const val SHB = 0x0A0D0D0AL
    private val SHB_MAGIC = byteArrayOf(0x0a, 0x0d, 0x0d, 0x0a)
    private val BOM_LE = byteArrayOf(0x4d, 0x3c, 0x2b, 0x1a)

    private val ISB_COUNTERS = mapOf(4 to "ifrecv", 5 to "ifdrop", 6 to "filteraccept", 7 to "osdrop", 8 to "usrdeliv")
    private val ISB_TIMES = mapOf(2 to "starttime", 3 to "endtime")

    private val BILLION: BigInteger = BigInteger.TEN.pow(9)

    /** Reads fixed-size fields at absolute offsets, like struct.unpack_from. Throws when out of range. */
    private class Fields(data: ByteArray, le: Boolean) {
        private val buf = ByteBuffer.wrap(data).order(if (le) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        fun u16(pos: Int): Int = buf.getShort(pos).toInt() and 0xFFFF
        fun u32(pos: Int): Long = buf.getInt(pos).toLong() and 0xFFFFFFFFL
        fun s64(pos: Int): Long = buf.getLong(pos)
        fun u64(pos: Int): BigInteger = BigInteger(java.lang.Long.toUnsignedString(buf.getLong(pos)))
    }

    /** A Python-style slice: indexes past the end are clamped. */
    private fun ByteArray.slice(from: Long, to: Long): ByteArray {
        val start = from.coerceIn(0, size.toLong()).toInt()
        val end = to.coerceIn(start.toLong(), size.toLong()).toInt()
        return copyOfRange(start, end)
    }

    private fun pad4(n: Long): Long = (4 - n % 4) % 4

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

    private fun ByteArray.utf8(): String = toString(Charsets.UTF_8)

    /** An option string: up to the first zero byte, as UTF-8. */
    private fun optText(value: ByteArray): String {
        val nul = value.indexOf(0)
        return (if (nul >= 0) value.copyOfRange(0, nul) else value).utf8()
    }

    /** (code, value) pairs from pos to the end-of-options option or the end of body. */
    private fun options(body: ByteArray, start: Long, le: Boolean): List<Pair<Int, ByteArray>> {
        val f = Fields(body, le)
        val out = mutableListOf<Pair<Int, ByteArray>>()
        var pos = start
        while (pos + 4 <= body.size) {
            val code = f.u16(pos.toInt())
            val length = f.u16(pos.toInt() + 2).toLong()
            pos += 4
            if (code == 0) break
            out += code to body.slice(pos, pos + length)
            pos += length + pad4(length)
        }
        return out
    }

    /** Timestamp units -> nanoseconds since 1970, per if_tsresol and if_tsoffset. */
    private fun tsNs(ts: BigInteger, tsresol: Int, tsoffset: Long): BigInteger {
        val ns = if (tsresol and 0x80 != 0) {
            ts.multiply(BILLION).shiftRight(tsresol and 0x7F)
        } else {
            ts.multiply(BILLION).divide(BigInteger.TEN.pow(tsresol))
        }
        return ns.add(BigInteger.valueOf(tsoffset).multiply(BILLION))
    }

    private fun splitOnZero(data: ByteArray): List<ByteArray> {
        val parts = mutableListOf<ByteArray>()
        var start = 0
        for (i in data.indices) {
            if (data[i] == 0.toByte()) {
                parts += data.copyOfRange(start, i)
                start = i + 1
            }
        }
        parts += data.copyOfRange(start, data.size)
        return parts
    }

    /** Read every block of a pcapng file. Packets carry a "_global_interface" key for the cross-check. */
    fun walk(data: ByteArray): Obj {
        val sections = mutableListOf<Obj>()
        val blocks = mutableListOf<String>()
        val interfaces = mutableListOf<Obj>()
        val packets = mutableListOf<Obj>()
        val names = mutableListOf<Obj>()
        val stats = mutableListOf<Obj>()
        var pos = 0
        var le = true
        var firstIface = 0  // index in `interfaces` of the current section's interface 0
        while (pos < data.size) {
            if (pos + 12 > data.size) throw WalkError("${data.size - pos} trailing bytes at offset $pos")
            if (data.copyOfRange(pos, pos + 4).contentEquals(SHB_MAGIC)) {
                le = data.copyOfRange(pos + 8, pos + 12).contentEquals(BOM_LE)
            }
            val d = Fields(data, le)
            val btype = d.u32(pos)
            val blen = d.u32(pos + 4)
            if (blen < 12 || blen % 4 != 0L || pos + blen > data.size) throw WalkError("bad block length $blen at offset $pos")
            val trailer = d.u32(pos + blen.toInt() - 4)
            if (trailer != blen) throw WalkError("trailing length $trailer != $blen at offset $pos")
            val body = data.copyOfRange(pos + 8, pos + blen.toInt() - 4)
            val f = Fields(body, le)
            blocks += BLOCK_TYPES[btype] ?: "0x%08x".format(btype)
            val section = sections.size - 1

            when (btype) {
                SHB -> {
                    f.u32(0)
                    val major = f.u16(4)
                    val minor = f.u16(6)
                    val sectionLength = f.s64(8)
                    val opts = options(body, 16, le)
                    fun first(code: Int) = opts.firstOrNull { it.first == code }?.let { optText(it.second) }
                    sections += obj(
                        "endian" to if (le) "le" else "be",
                        "version" to listOf(major, minor),
                        "section_length" to sectionLength,
                        "hardware" to first(2),
                        "os" to first(3),
                        "userappl" to first(4),
                        "comments" to opts.filter { it.first == 1 }.map { optText(it.second) },
                    )
                    firstIface = interfaces.size
                }
                1L -> {  // Interface Description Block
                    val linkType = f.u16(0)
                    f.u16(2)
                    val snaplen = f.u32(4)
                    val allOpts = options(body, 8, le)
                    val opts = allOpts.toMap()  // the last one of each code wins, like dict()
                    val tsoffset = opts[14]?.takeIf { it.size == 8 }?.let { Fields(it, le).s64(0) } ?: 0L
                    interfaces += obj(
                        "section" to section,
                        "link_type" to linkType,
                        "snaplen" to snaplen,
                        "name" to opts[2]?.let { optText(it) },
                        "description" to opts[3]?.let { optText(it) },
                        "tsresol" to (opts[9]?.takeIf { it.size == 1 }?.let { it[0].toInt() and 0xFF } ?: 6),
                        "tsoffset" to tsoffset,
                        "comments" to allOpts.filter { it.first == 1 }.map { optText(it.second) },
                    )
                }
                6L, 2L -> {  // Enhanced Packet Block, obsolete Packet Block
                    val iface: Long
                    if (btype == 6L) iface = f.u32(0) else { iface = f.u16(0).toLong(); f.u16(2) }
                    val hi = f.u32(4)
                    val lo = f.u32(8)
                    val cap = f.u32(12)
                    val orig = f.u32(16)
                    val opts = options(body, 20 + cap + pad4(cap), le)
                    val g = firstIface + iface
                    if (g >= interfaces.size) throw WalkError("packet at offset $pos names unknown interface $iface")
                    val idb = interfaces[g.toInt()]
                    val ts = BigInteger.valueOf(hi).shiftLeft(32).or(BigInteger.valueOf(lo))
                    packets += obj(
                        "section" to section,
                        "interface_id" to iface,
                        "cap_len" to cap,
                        "orig_len" to orig,
                        "ts_ns" to tsNs(ts, idb["tsresol"] as Int, idb["tsoffset"] as Long).toString(),
                        "comments" to opts.filter { it.first == 1 }.map { optText(it.second) },
                        "_global_interface" to g,
                    )
                }
                3L -> {  // Simple Packet Block
                    val orig = f.u32(0)
                    val snap = if (firstIface < interfaces.size) interfaces[firstIface]["snaplen"] as Long else 0L
                    val cap = listOfNotNull(orig, body.size.toLong() - 4, snap.takeIf { it != 0L }).min()
                    packets += obj(
                        "section" to section, "interface_id" to 0L, "cap_len" to cap,
                        "orig_len" to orig, "ts_ns" to null, "comments" to emptyList<String>(),
                        "_global_interface" to firstIface.toLong(),
                    )
                }
                4L -> {  // Name Resolution Block
                    var p = 0L
                    while (p + 4 <= body.size) {
                        val rtype = f.u16(p.toInt())
                        val rlen = f.u16(p.toInt() + 2).toLong()
                        p += 4
                        if (rtype == 0) break
                        val value = body.slice(p, p + rlen)
                        p += rlen + pad4(rlen)
                        val alen = mapOf(1 to 4, 2 to 16, 3 to 6, 4 to 8)[rtype]
                        val rec = obj("record_type" to rtype)
                        if (alen != null) {
                            rec["address"] = value.slice(0, alen.toLong()).hex()
                            rec["names"] = splitOnZero(value.slice(alen.toLong(), value.size.toLong()))
                                .filter { it.isNotEmpty() }.map { it.utf8() }
                        } else {
                            rec["value"] = value.hex()
                        }
                        names += rec
                    }
                }
                5L -> {  // Interface Statistics Block
                    val iface = f.u32(0)
                    val hi = f.u32(4)
                    val lo = f.u32(8)
                    val st = obj("section" to section, "interface_id" to iface, "ts_high" to hi, "ts_low" to lo)
                    for ((code, v) in options(body, 12, le)) {
                        if (code in ISB_TIMES && v.size == 8) {
                            val vf = Fields(v, le)
                            st[ISB_TIMES.getValue(code)] = listOf(vf.u32(0), vf.u32(4))
                        } else if (code in ISB_COUNTERS && v.size == 8) {
                            st[ISB_COUNTERS.getValue(code)] = Fields(v, le).u64(0)
                        } else if (code == 1) {
                            @Suppress("UNCHECKED_CAST")
                            (st.getOrPut("comments") { mutableListOf<String>() } as MutableList<String>) += optText(v)
                        }
                    }
                    stats += st
                }
            }
            pos += blen.toInt()
        }

        return obj("sections" to sections, "blocks" to blocks, "interfaces" to interfaces,
            "packets" to packets, "name_records" to names, "interface_stats" to stats)
    }
}

typealias Obj = LinkedHashMap<String, Any?>

fun obj(vararg pairs: Pair<String, Any?>): Obj = linkedMapOf(*pairs)

/** JSON output, byte-for-byte what Python's json.dumps(indent=2, ensure_ascii=False) wrote. */
object PythonJson {
    private fun string(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    private fun write(v: Any?, sb: StringBuilder, indent: String) {
        val inner = "$indent  "
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v.toString())
            is String -> sb.append(string(v))
            is Number -> sb.append(v.toString())
            is Map<*, *> -> if (v.isEmpty()) sb.append("{}") else {
                sb.append("{")
                v.entries.forEachIndexed { i, (k, value) ->
                    sb.append(if (i == 0) "\n" else ",\n").append(inner).append(string(k as String)).append(": ")
                    write(value, sb, inner)
                }
                sb.append("\n").append(indent).append("}")
            }
            is List<*> -> if (v.isEmpty()) sb.append("[]") else {
                sb.append("[")
                v.forEachIndexed { i, value ->
                    sb.append(if (i == 0) "\n" else ",\n").append(inner)
                    write(value, sb, inner)
                }
                sb.append("\n").append(indent).append("]")
            }
            else -> throw IllegalArgumentException("can't write ${v::class} as JSON")
        }
    }

    fun dump(value: Any?): String = StringBuilder().also { write(value, it, "") }.append("\n").toString()
}
