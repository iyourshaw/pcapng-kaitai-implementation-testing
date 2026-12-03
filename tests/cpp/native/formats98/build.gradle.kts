// The code ksc generates with --cpp-standard 98 (../../generated98, from ./gradlew :cpp:kscCompile),
// with the Kaitai C++ runtime, as a static library. Built as real C++98: a build check only (GoogleTest needs C++17).

plugins {
    `cpp-library`
}

val generated = file("../../generated98")
val kaitaiRuntime = rootProject.tasks.named<Sync>("kaitaiRuntime")

toolChains {
    register<Clang>("clang")
}

// The C++ library plugin takes exactly one public header directory: the generated
// headers and the runtime's go into one.
val collectHeaders = tasks.register<Sync>("collectHeaders") {
    from(generated) { include("*.h") }
    from(kaitaiRuntime.map { it.destinationDir }) { include("kaitai/*.h") }
    into(layout.buildDirectory.dir("public-headers"))
}

library {
    linkage = listOf(Linkage.STATIC)
    source.from(fileTree(generated) { include("*.cpp") })
    source.from(kaitaiRuntime.map { it.destinationDir.resolve("kaitai/kaitaistream.cpp") })
    publicHeaders.from(collectHeaders)
}

tasks.withType<CppCompile>().configureEach {
    val dir = generated
    doFirst {
        if (!dir.resolve("pcapng.cpp").isFile) throw GradleException("no generated C++ in $dir; run: ./gradlew :cpp:kscCompile")
    }
    // Warnings are reported but don't fail the build (the build check summarises them).
    // -Wno-long-long as in the runtime's own build: it uses long long on purpose, even for C++98.
    compilerArgs.addAll("-std=c++98", "-Wall", "-Wextra", "-Wpedantic", "-Wno-long-long")
    macros.put("KS_STR_ENCODING_ICONV", null)
}
