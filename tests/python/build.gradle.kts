// Decodes the samples with the Python code that ksc generates (kscCompile -> generated/).
//
//   ./gradlew :python:buildCheck    byte-compile and import every generated module
//   ./gradlew :python:test          pytest

plugins {
    id("pcapng.python")
}
