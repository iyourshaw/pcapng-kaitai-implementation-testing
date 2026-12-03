package pcapng

import java.io.File

/** Paths in the repository, from its root directory. */
object Repo {
    fun formats(root: File): File = root.resolve("kaitai_struct_formats")

    // The specs under test. Their other imports (ethernet_frame, radiotap, ...)
    // are generated alongside them. pcap.ksy is listed itself because the fork
    // carries a patched copy (bff8c65: LE only, more link types) that still has to
    // be reconciled with upstream.
    fun specs(root: File): List<File> = listOf(
        formats(root).resolve("network/pcapng/pcapng.ksy"),
        formats(root).resolve("network/pcapng/pcapng_link_frame.ksy"),
        formats(root).resolve("network/pcap.ksy"),
    )

    fun samples(root: File): File = root.resolve("samples")
    fun expected(root: File): File = root.resolve("tests/expected")
}
