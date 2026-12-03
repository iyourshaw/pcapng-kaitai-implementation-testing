// The Python target, through ru.vyarus.use-python: it finds the python on PATH,
// creates the venv in tests/python/.venv and installs requirements.txt into it.
//
//   buildCheck   byte-compile and import every generated module (build_check.py)
//   test         pytest

import ru.vyarus.gradle.plugin.python.PythonExtension
import ru.vyarus.gradle.plugin.python.task.PythonTask

plugins {
    id("pcapng.ksc-target")
    id("ru.vyarus.use-python")
}

extensions.configure<PythonExtension> {
    scope = PythonExtension.Scope.VIRTUALENV
    envPath = layout.projectDirectory.dir(".venv").asFile.absolutePath
    minPythonVersion = "3.10"
    requirements {
        use = true
        // Not strict: requirements.txt has version ranges (pytest>=8); pip reads it as is.
        strict = false
    }
}

val kscCompile = tasks.named("kscCompile")

tasks.register<PythonTask>("buildCheck") {
    group = "verification"
    description = "Byte-compiles and imports every generated Python module."
    dependsOn(kscCompile)
    command.set("build_check.py")
    workDir.set(layout.projectDirectory.asFile.absolutePath)
}

tasks.register<PythonTask>("test") {
    group = "verification"
    description = "Decodes every sample with the generated Python code (pytest)."
    dependsOn(kscCompile)
    module.set("pytest")
    workDir.set(layout.projectDirectory.asFile.absolutePath)
    inputs.dir(layout.projectDirectory.dir("generated")).withPropertyName("generated")
}
