// The Lua target: the lua on PATH (no Gradle plugin for Lua exists). Lua has no package
// manager the tests can rely on (luarocks needs a C compiler on Windows), so the Kaitai
// Lua runtime and the two test libraries are single files, downloaded into vendor/
// (gitignored) and checked against pinned sha256 hashes.
//
//   buildCheck   require every generated module in a fresh interpreter
//   test         lua test_samples.lua

import de.undercouch.gradle.tasks.download.Download
import de.undercouch.gradle.tasks.download.Verify
import pcapng.LuaBuildCheck
import pcapng.ToolExec

plugins {
    id("pcapng.ksc-target")
}

val runtime = "https://raw.githubusercontent.com/kaitai-io/kaitai_struct_lua_runtime/0.11/"
val vendorFiles = linkedMapOf(
    "class.lua" to (runtime + "class.lua" to "478b6895906d05f9ebaa570277d5ac976c97a0275929a28691eab385b5e7b81f"),
    "enum.lua" to (runtime + "enum.lua" to "30f0d09c79683dd74bb233b6d420cf600ccdc319229f806cd05fd726c542a7aa"),
    "kaitaistruct.lua" to (runtime + "kaitaistruct.lua" to "3eaa55e6e109c9d05054a3e86e8a4381fec86ee5444e4d4e4f743877c2c5fe8d"),
    "string_decode.lua" to (runtime + "string_decode.lua" to "ef3c38e563075a45d2eec1110b3b13232375d14a7abc1fc30a22728069537412"),
    "string_stream.lua" to (runtime + "string_stream.lua" to "e236649d7a7b6a392ce01c8856ab7a4171ea0f6252488c177b5132a2b1544171"),
    "utils.lua" to (runtime + "utils.lua" to "e0f1e6b4badc4cc02dbd747ef4ad86e2a00212896bff615dc1e9b8a18f2fe473"),
    // luaunit 3.5 (BSD-2-Clause) and dkjson 2.8 (MIT)
    "luaunit.lua" to ("https://raw.githubusercontent.com/bluebird75/luaunit/LUAUNIT_V3_5/luaunit.lua" to
        "150ed14606ea66c6a02b3142dde02bdf6d48764fcd2af6bf85bfecd7d98a7d0b"),
    "dkjson.lua" to ("https://dkolf.de/dkjson-lua/dkjson-2.8.lua" to
        "eb3bf160688fb395a2db6bc52eeff4f7855a6321d2b41bdc754554d13f4e7d44"),
)
val vendorRoot = layout.projectDirectory.dir("vendor")

val luaVendor = tasks.register("luaVendor") {
    group = "build setup"
    description = "Downloads the Kaitai Lua runtime, luaunit and dkjson into vendor/ (pinned by sha256)."
}
for ((name, pin) in vendorFiles) {
    val taskName = name.removeSuffix(".lua").split("_").joinToString("") { it.replaceFirstChar(Char::uppercase) }
    val download = tasks.register<Download>("download$taskName") {
        src(pin.first)
        dest(vendorRoot.file(name))
        overwrite(false)
        quiet(true)
    }
    val verify = tasks.register<Verify>("verify$taskName") {
        dependsOn(download)
        src(vendorRoot.file(name))
        algorithm("SHA-256")
        checksum(pin.second)
    }
    luaVendor { dependsOn(verify) }
}

val kscCompile = tasks.named<pcapng.KscCompile>("kscCompile")

tasks.register<LuaBuildCheck>("buildCheck") {
    description = "Requires every generated Lua module, each in a fresh interpreter."
    dependsOn(kscCompile, luaVendor)
    projectDir = layout.projectDirectory
    generatedDir = kscCompile.flatMap { it.outputDir }
    vendorDir = vendorRoot
    knownFailures = mapOf(
        // Every module that imports ipv4_packet, directly or not, hits it.
        ": require cycle" to "upstream ipv4_packet.ksy and protocol_body.ksy import each other, and Lua 5.2+ " +
            "`require` recurses forever on a cycle (the decode tests work around it)",
    )
}

tasks.register<ToolExec>("test") {
    group = "verification"
    description = "Decodes every sample with the generated Lua code (luaunit)."
    dependsOn(kscCompile, luaVendor)
    tool = "lua"
    args = listOf("test_samples.lua")
    workingDir = layout.projectDirectory
}
