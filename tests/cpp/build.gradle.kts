// Decodes the samples with the C++ code that ksc generates (kscCompile -> generated/ and
// generated98/). The C++ build itself is tests/cpp/native (clang; in Docker on Windows).
//
//   ./gradlew :cpp:buildCheck    build generated/ as C++11 and generated98/ as C++98
//   ./gradlew :cpp:test          build and run the GoogleTest binary

plugins {
    id("pcapng.cpp")
}
