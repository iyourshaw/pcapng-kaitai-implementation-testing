// Every ksc target with a test project: `kscCompile` compiles the specs into
// <project>/generated, and `check` runs the target's `buildCheck` and `test`.
//
// A target's own convention (or build file) registers `buildCheck` and `test`, and
// sets what kscCompile needs beyond the defaults: the ksc target name (default: the
// project name) and its extra arguments.

import pcapng.KscCompile
import pcapng.Repo

plugins {
    base
}

val repoRoot: File = rootDir

tasks.register<KscCompile>("kscCompile") {
    group = "build"
    description = "Compiles the pcapng specs with ksc into generated/."
    targets.convention(listOf(project.name))
    extraArgs.convention(emptyList())
    specs.from(Repo.specs(repoRoot))
    imports.from(fileTree(Repo.formats(repoRoot)) { include("**/*.ksy") })
    importDir.set(Repo.formats(repoRoot))
    knownFailures.convention(emptyMap())
    label.convention(project.name)
    outputDir.convention(layout.projectDirectory.dir("generated"))
}

tasks.named("check") {
    dependsOn(tasks.matching { it.name == "buildCheck" || it.name == "test" })
}

// Never run a target's test and build check at the same time (Gradle runs a project's
// tasks in parallel with the configuration cache): both build the same project
// (dotnet's obj/, the C++ build's Docker volume).
tasks.matching { it.name == "test" }.configureEach {
    mustRunAfter(tasks.matching { it.name == "buildCheck" })
}
