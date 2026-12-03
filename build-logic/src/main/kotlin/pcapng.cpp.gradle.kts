// The C++ target: ksc -t cpp_stl twice (generated/ as C++11, generated98/ as C++98), then
// the C++ build in tests/cpp/native (Gradle's C++ plugins, clang only). That build needs
// Linux: it runs directly on Linux, and in the Docker tools image on Windows or with
// -Pcpp.docker=true.
//
//   buildCheck   build generated/ as C++11 and generated98/ as real C++98
//   test         build and run the GoogleTest binary

import pcapng.CppBuildCheck
import pcapng.CppTest
import pcapng.KscCompile

plugins {
    id("pcapng.ksc-target")
}

val cppInDocker = providers.gradleProperty("cpp.docker").map { it == "true" }
    .orElse(System.getProperty("os.name").startsWith("Windows"))
val repoDir = rootProject.layout.projectDirectory

val kscCompile = tasks.named<KscCompile>("kscCompile") {
    targets = listOf("cpp_stl")
    extraArgs = listOf("--cpp-standard", "11")
}
// The C++98 flavour: build-checked only (GoogleTest needs C++17).
val kscCompile98 = tasks.register<KscCompile>("kscCompile98") {
    group = "build"
    description = "Compiles the pcapng specs with ksc into generated98/ (C++98)."
    targets = listOf("cpp_stl")
    extraArgs = listOf("--cpp-standard", "98")
    specs.from(kscCompile.map { it.specs })
    imports.from(kscCompile.map { it.imports })
    importDir = kscCompile.flatMap { it.importDir }
    knownFailures = emptyMap()
    label = "cpp98"
    outputDir = layout.projectDirectory.dir("generated98")
}
// `./gradlew kscCompile` (and :cpp:kscCompile) makes both.
kscCompile { finalizedBy(kscCompile98) }

tasks.register<CppBuildCheck>("buildCheck") {
    description = "Builds the generated C++ code as C++11 and as C++98 (clang)."
    dependsOn(kscCompile, kscCompile98)
    projectDir = layout.projectDirectory
    generatedDir = kscCompile.flatMap { it.outputDir }
    repoRoot = repoDir
    useDocker = cppInDocker
}

tasks.register<CppTest>("test") {
    group = "verification"
    description = "Decodes every sample with the generated C++ code (GoogleTest, clang)."
    dependsOn(kscCompile, kscCompile98)
    repoRoot = repoDir
    useDocker = cppInDocker
    nativeTasks = listOf(":test")
}
