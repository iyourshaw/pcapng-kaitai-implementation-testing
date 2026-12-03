// The Ruby target: the ruby on PATH with Bundler, gems in vendor/bundle (the JRuby
// Gradle plugin runs JRuby, not the MRI these tests use, and is unmaintained).
//
//   buildCheck   require every generated module with warnings on (build_check.rb)
//   test         ruby test_samples.rb (minitest)

import pcapng.BundleInstall
import pcapng.RubyBuildCheck
import pcapng.ToolExec

plugins {
    id("pcapng.ksc-target")
}

val bundleInstall = tasks.register<BundleInstall>("bundleInstall") {
    group = "build setup"
    description = "Installs the gems in Gemfile.lock into vendor/bundle (bundle install), if any are missing."
    workingDir = layout.projectDirectory
}

val kscCompile = tasks.named<pcapng.KscCompile>("kscCompile")

tasks.register<RubyBuildCheck>("buildCheck") {
    description = "Requires every generated Ruby module, with warnings on."
    dependsOn(kscCompile, bundleInstall)
    projectDir = layout.projectDirectory
    generatedDir = kscCompile.flatMap { it.outputDir }
}

tasks.register<ToolExec>("test") {
    group = "verification"
    description = "Decodes every sample with the generated Ruby code (minitest)."
    dependsOn(kscCompile, bundleInstall)
    tool = "bundle"
    args = listOf("exec", "ruby", "test_samples.rb")
    workingDir = layout.projectDirectory
}
