// One Gradle build for the whole test harness. Each ksc target with a test project
// is a subproject in tests/<name>; the conventions and task types are in build-logic/.
//
//   ./gradlew kscCompile                compile the specs for every test target (or :python:kscCompile)
//   ./gradlew kscCheckAll               layer 1: compile for every ksc target (build/ksc-all)
//   ./gradlew buildCheck                layer 2: the generated code builds or loads (or :lua:buildCheck)
//   ./gradlew test                      layer 3: decode every sample (or :ruby:test)
//   ./gradlew check --continue          all of it, plus the Graphviz diagram check

pluginManagement {
    includeBuild("build-logic")
}

rootProject.name = "pcapng-kaitai-tests"

val targets = listOf("java", "python", "javascript", "csharp", "cpp", "lua", "php", "ruby", "graphviz")
for (name in targets) {
    include(":$name")
    project(":$name").projectDir = file("tests/$name")
}
