// Layer 1, plus the golden files. The per-language tests are subprojects (settings.gradle.kts).
//
//   ./gradlew kscCompile          compile the specs for every test target -> tests/<lang>/generated
//   ./gradlew :python:kscCompile  just one target
//   ./gradlew kscCheckAll         compile for every ksc target -> build/ksc-all (compile check only)
//   ./gradlew expectedCheck       fail if a golden file in tests/expected is missing or stale
//   ./gradlew expectedUpdate      rewrite them (-Psamples=pcapng-basic,example for some)

import pcapng.ExpectedFiles
import pcapng.KscCompile
import pcapng.Repo

plugins {
    id("pcapng.root")
}

// The output languages `ksc -t all` produces with ksc 0.11 (`cpp_stl` comes
// out as both C++98 and C++11).
val allKscTargets = listOf(
    "construct", "cpp_stl_11", "cpp_stl_98", "csharp", "go", "graphviz", "html", "java",
    "javascript", "lua", "nim", "perl", "php", "python", "ruby", "rust",
)

// Known ksc limitations: errors that are expected and don't fail kscCheckAll. Each key
// is "language/spec name glob". Keep the reason specific, so it's clear when an entry
// can be removed.
val knownKscFailures = mapOf(
    // Upstream pcap.ksy (5f37c81) fails the same way. The patched local pcap.ksy
    // is little-endian only, so it compiles; restore an entry for it when pcap
    // is reconciled with upstream. The spec name is a glob: every file of the
    // split pcapng spec has calculated endianness (switch-on the section's magic,
    // or on the is_le param the block files take).
    "construct/pcapng*" to "ksc 0.11 construct backend can't do calculated endianness " +
        "(meta/endian switch-on), which every pcapng file uses",
)

tasks.register<KscCompile>("kscCheckAll") {
    group = "verification"
    description = "Layer 1: compiles the specs for every ksc target into build/ksc-all."
    targets = listOf("all")
    extraArgs = listOf("--java-package", "pcapng.formats")
    specs.from(Repo.specs(rootDir))
    imports.from(fileTree(Repo.formats(rootDir)) { include("**/*.ksy") })
    importDir = Repo.formats(rootDir)
    knownFailures = knownKscFailures
    requiredTargets = allKscTargets
    checkErrorsScript = Repo.formats(rootDir).resolve("_build/check-errors")
    label = "all"
    outputDir = layout.buildDirectory.dir("ksc-all")
}

// The golden files: see ExpectedFiles (build-logic) for where the values come from.
val samplesFilter = providers.gradleProperty("samples")

tasks.register<ExpectedFiles>("expectedCheck") {
    group = "verification"
    description = "Fails if a golden file in tests/expected is missing or stale (needs tshark)."
    samplesDir = Repo.samples(rootDir)
    expectedDir = Repo.expected(rootDir)
    samples = samplesFilter
    update = false
}

tasks.register<ExpectedFiles>("expectedUpdate") {
    group = "verification"
    description = "Rewrites the golden files in tests/expected (-Psamples=a,b for some; needs tshark)."
    samplesDir = Repo.samples(rootDir)
    expectedDir = Repo.expected(rootDir)
    samples = samplesFilter
    update = true
}
