// GoogleTest and GoogleMock 1.18.0 (with gmock_main), built from the pinned release
// sources as a static library for the decode tests.

plugins {
    `cpp-library`
}

val sources = rootProject.tasks.named<Sync>("googletestSources")
fun dir(path: String) = sources.map { it.destinationDir.resolve(path) }

toolChains {
    register<Clang>("clang")
}

// The C++ library plugin takes exactly one public header directory: gtest's and gmock's
// include directories go into one.
val collectHeaders = tasks.register<Sync>("collectHeaders") {
    from(dir("googletest/include"), dir("googlemock/include"))
    into(layout.buildDirectory.dir("public-headers"))
}

library {
    linkage = listOf(Linkage.STATIC)
    source.from(dir("googletest/src/gtest-all.cc"), dir("googlemock/src/gmock-all.cc"), dir("googlemock/src/gmock_main.cc"))
    publicHeaders.from(collectHeaders)
    privateHeaders.from(dir("googletest"), dir("googlemock"))
}

tasks.withType<CppCompile>().configureEach {
    compilerArgs.addAll("-std=c++17")
}
