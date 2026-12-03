// Decodes the samples with the Lua code that ksc generates (kscCompile -> generated/).
//
//   ./gradlew :lua:buildCheck    require every generated module
//   ./gradlew :lua:test          lua test_samples.lua

plugins {
    id("pcapng.lua")
}
