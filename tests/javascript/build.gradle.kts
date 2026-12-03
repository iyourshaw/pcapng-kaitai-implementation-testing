// Decodes the samples with the JavaScript code that ksc generates (kscCompile -> generated/).
//
//   ./gradlew :javascript:buildCheck    load every generated module
//   ./gradlew :javascript:test          npm test

plugins {
    id("pcapng.javascript")
}
