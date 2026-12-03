// The JavaScript target, through com.github.node-gradle.node, with the Node and npm
// on PATH (download = false). npmInstall runs `npm ci` from package-lock.json.
//
//   buildCheck   load every generated module (build-check.js)
//   test         npm test (node --test)

import com.github.gradle.node.NodeExtension
import com.github.gradle.node.npm.task.NpmTask
import com.github.gradle.node.task.NodeTask

plugins {
    id("pcapng.ksc-target")
    id("com.github.node-gradle.node")
}

extensions.configure<NodeExtension> {
    download = false
    npmInstallCommand = "ci"
}

val kscCompile = tasks.named("kscCompile")
val npmInstall = tasks.named("npmInstall")

tasks.register<NodeTask>("buildCheck") {
    group = "verification"
    description = "Loads every generated JavaScript module and checks it exports its constructor."
    dependsOn(kscCompile, npmInstall)
    script = layout.projectDirectory.file("build-check.js")
}

tasks.register<NpmTask>("test") {
    group = "verification"
    description = "Decodes every sample with the generated JavaScript code (node --test)."
    dependsOn(kscCompile, npmInstall)
    npmCommand = listOf("test")
    args = listOf("--silent")
}
