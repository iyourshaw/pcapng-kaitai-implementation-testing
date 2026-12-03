// The PHP target: the php on PATH (no usable Gradle plugin for PHP exists), with the
// extensions the tests need turned on with -d where a Windows build has no php.ini.
// Composer is a pinned composer.phar, downloaded into .tools/.
//
//   buildCheck   php -l every generated file, then load them all (build-check.php)
//   test         PHPUnit

import de.undercouch.gradle.tasks.download.Download
import de.undercouch.gradle.tasks.download.Verify
import pcapng.PhpBuildCheck
import pcapng.ToolExec

plugins {
    id("pcapng.ksc-target")
}

val pharFile = layout.projectDirectory.file(".tools/composer.phar")

val downloadComposer = tasks.register<Download>("downloadComposer") {
    src("https://getcomposer.org/download/2.11.2/composer.phar")
    dest(pharFile)
    overwrite(false)
    quiet(true)
}
val verifyComposer = tasks.register<Verify>("verifyComposer") {
    dependsOn(downloadComposer)
    src(pharFile)
    algorithm("SHA-256")
    checksum("dd158c0afd41d15fac89e1b4e47b5d42911fe316c3687cd5edac98319b25d028")
}

val composerInstall = tasks.register<ToolExec>("composerInstall") {
    group = "build setup"
    description = "Installs PHPUnit and the Kaitai PHP runtime into vendor/ (composer install)."
    dependsOn(verifyComposer)
    tool = "composer"
    composerPhar = pharFile
    args = listOf("install", "--no-interaction", "--no-progress", "--no-ansi")
    workingDir = layout.projectDirectory
    inputs.files("composer.json", "composer.lock").withPropertyName("composerFiles")
    outputs.dir("vendor").withPropertyName("vendor")
}

val kscCompile = tasks.named<pcapng.KscCompile>("kscCompile")

tasks.register<PhpBuildCheck>("buildCheck") {
    description = "Lints and loads every generated PHP file."
    dependsOn(kscCompile, composerInstall)
    projectDir = layout.projectDirectory
    generatedDir = kscCompile.flatMap { it.outputDir }
    namespace = "PcapngFormats"
}

tasks.register<ToolExec>("test") {
    group = "verification"
    description = "Decodes every sample with the generated PHP code (PHPUnit)."
    dependsOn(kscCompile, composerInstall)
    tool = "php"
    args = listOf("vendor/bin/phpunit")
    workingDir = layout.projectDirectory
}
