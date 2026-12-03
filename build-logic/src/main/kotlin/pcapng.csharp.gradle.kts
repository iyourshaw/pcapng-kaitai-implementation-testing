// The C# target: the dotnet CLI (no Gradle plugin is good enough; see README.md).
//
//   buildCheck   dotnet build, with the errors and a summary of the warnings
//   test         dotnet test

import pcapng.CsharpBuildCheck
import pcapng.ToolExec

plugins {
    id("pcapng.ksc-target")
}

val kscCompile = tasks.named<pcapng.KscCompile>("kscCompile")

tasks.register<CsharpBuildCheck>("buildCheck") {
    description = "Builds the generated C# code (dotnet build)."
    dependsOn(kscCompile)
    projectDir = layout.projectDirectory
    generatedDir = kscCompile.flatMap { it.outputDir }
}

tasks.register<ToolExec>("test") {
    group = "verification"
    description = "Decodes every sample with the generated C# code (dotnet test)."
    dependsOn(kscCompile)
    tool = "dotnet"
    args = listOf("test", "--nologo")
    workingDir = layout.projectDirectory
}
