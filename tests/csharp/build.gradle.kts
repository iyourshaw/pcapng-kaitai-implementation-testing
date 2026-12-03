// Decodes the samples with the C# code that ksc generates (kscCompile -> generated/).
//
//   ./gradlew :csharp:buildCheck    dotnet build
//   ./gradlew :csharp:test          dotnet test

plugins {
    id("pcapng.csharp")
}

tasks.kscCompile {
    // Not Pcapng.*: a namespace named Pcapng would hide the class.
    extraArgs = listOf("--dotnet-namespace", "PcapngFormats")
}
