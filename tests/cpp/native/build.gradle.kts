// The decode tests (GoogleTest, as a cpp-unit-test executable), and the pinned
// third-party sources the C++ projects build from: the Kaitai C++ runtime, GoogleTest
// and nlohmann/json, checked against sha256 hashes.

import de.undercouch.gradle.tasks.download.Download
import de.undercouch.gradle.tasks.download.Verify

plugins {
    `cpp-unit-test`
    id("de.undercouch.download") version "5.7.0"
}

val repoRoot: File = projectDir.resolve("../../..").canonicalFile
val deps = layout.buildDirectory.dir("deps")

/** Download [url] to build/deps/[file] and check its sha256. */
fun pinned(name: String, url: String, file: String, sha256: String): TaskProvider<Verify> {
    val download = tasks.register<Download>("download$name") {
        src(url)
        dest(deps.map { it.file(file) })
        overwrite(false)
        quiet(true)
    }
    return tasks.register<Verify>("verify$name") {
        dependsOn(download)
        src(deps.map { it.file(file) })
        algorithm("SHA-256")
        checksum(sha256)
    }
}

/** Unpack a .tar.gz into build/deps/[into], without its top-level directory. */
fun unpack(name: String, verified: TaskProvider<Verify>, file: String, into: String) =
    tasks.register<Sync>(name) {
        dependsOn(verified)
        from(tarTree(resources.gzip(deps.map { it.file(file) }))) {
            eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
            includeEmptyDirs = false
        }
        into(deps.map { it.dir(into) })
    }

val kaitaiRuntime = unpack("kaitaiRuntime",
    pinned("KaitaiRuntime", "https://github.com/kaitai-io/kaitai_struct_cpp_stl_runtime/archive/refs/tags/0.11.tar.gz",
        "kaitai_struct_cpp_stl_runtime-0.11.tar.gz", "55f62b0d97e9f8df6db4e4577c6343d6ad95705a4ce6437bf25bf184c06840d2"),
    "kaitai_struct_cpp_stl_runtime-0.11.tar.gz", "kaitai-runtime")

val googletestSources = unpack("googletestSources",
    pinned("Googletest", "https://github.com/google/googletest/releases/download/v1.18.0/googletest-1.18.0.tar.gz",
        "googletest-1.18.0.tar.gz", "6e3191c1455468b3fc35a417fb565c1c5071aee1b7e7f85e30cf48a98d37d8b5"),
    "googletest-1.18.0.tar.gz", "googletest")

// The single-header release of nlohmann/json 3.12.0 (the same file as single_include/
// in its json.tar.xz, which Gradle can't unpack).
val verifyNlohmannJson = pinned("NlohmannJson", "https://github.com/nlohmann/json/releases/download/v3.12.0/json.hpp",
    "nlohmann-json/nlohmann/json.hpp", "aaf127c04cb31c406e5b04a63f1ae89369fccde6d8fa7cdda1ed4f32dfc5de63")

toolChains {
    // clang only: with a tool chain registered, Gradle doesn't fall back to GCC.
    register<Clang>("clang")
}

unitTest {
    source.from(file("../test_samples.cpp"), file("../pcapng_summary.cpp"))
    privateHeaders.from(file(".."), verifyNlohmannJson.map { deps.get().dir("nlohmann-json").asFile })
    dependencies.implementation(dependencies.project(":formats"))
    dependencies.implementation(dependencies.project(":googletest"))
}

tasks.withType<CppCompile>().configureEach {
    // GoogleTest needs C++17. The generated code stays C++11; only the tests are C++17.
    compilerArgs.addAll("-std=c++17", "-Wall", "-Wextra")
    // Default sample and golden-file locations; PCAPNG_SAMPLES_DIR / PCAPNG_EXPECTED_DIR override them.
    macros.put("PCAPNG_REPO_DIR", "\"${repoRoot.path}\"")
}

tasks.withType<RunTestExecutable>().configureEach {
    args("--gtest_brief=1")
    // Rerun when the samples or golden files change.
    inputs.dir(repoRoot.resolve("samples")).withPropertyName("samples")
    inputs.dir(repoRoot.resolve("tests/expected")).withPropertyName("expected")
}

// Gradle keeps each compile's compiler output in build/tmp/<task>/output.txt and shows it
// only with --info. The build check prints the warnings for the generated code from there.
tasks.register("compilerWarnings") {
    description = "Prints the compiler warnings from the last build of the generated code."
    mustRunAfter(":formats:assemble", ":formats98:assemble")
    val outputs = listOf("formats", "formats98").map { file("$it/build/tmp/compileDebugCpp/output.txt") }
    doLast {
        for (f in outputs) {
            if (f.isFile) f.readLines().filter { "warning:" in it }.forEach { println(it) }
        }
    }
}
