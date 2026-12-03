// Decodes the samples with the Ruby code that ksc generates (kscCompile -> generated/).
//
//   ./gradlew :ruby:buildCheck    require every generated module, with warnings on
//   ./gradlew :ruby:test          ruby test_samples.rb

plugins {
    id("pcapng.ruby")
}
