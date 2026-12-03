// The C++ build: Gradle's C++ plugins, with clang only. It's a separate build because
// it needs Linux: the main build's :cpp project runs it (`gradlew -p tests/cpp/native`),
// directly on Linux, or in the Docker tools image on Windows. It also works by hand on Linux:
//
//   ./gradlew -p tests/cpp/native test        build and run the GoogleTest binary
//   ./gradlew -p tests/cpp/native assemble    build the generated code as C++11 and C++98
//
// The generated code comes from the main build (./gradlew :cpp:kscCompile):
//   ../generated/    -t cpp_stl --cpp-standard 11: built as C++11 and decode-tested
//   ../generated98/  -t cpp_stl --cpp-standard 98: built as real C++98 (build check only)

rootProject.name = "cpp-native"

include("formats", "formats98", "googletest")
