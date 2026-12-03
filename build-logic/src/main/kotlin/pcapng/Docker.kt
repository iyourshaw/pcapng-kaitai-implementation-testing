package pcapng

import java.io.File

/**
 * The test image (docker/Dockerfile): every toolchain, on Ubuntu. `docker compose run`
 * runs the whole build in it (compose.yaml). A native build on Windows also uses it for
 * what needs Linux: the C++ build and `dot`. Nothing uses WSL.
 */
object Docker {
    /** The same tag compose.yaml builds, so both share one image. */
    const val IMAGE = "pcapng-kaitai-tests"

    /** Named volumes: the container's Gradle home, and its copy of the C++ build (kept for incremental builds). */
    const val GRADLE_HOME_VOLUME = "pcapng-kaitai-gradle-home"
    const val CPP_WORK_VOLUME = "pcapng-kaitai-cpp-work"

    /** Check Docker is installed and running, build the image (cached by Docker), and return the docker command. */
    fun ensureImage(runner: ProcessRunner, repoRoot: File): String {
        val docker = Tools.docker()
        val info = runner.run(listOf(docker, "info", "--format", "{{.ServerVersion}}"), capture = true, echo = false)
        if (info.code != 0) {
            throw MissingTool("Docker isn't running (start Docker Desktop): " + info.stderr.lines().firstOrNull { it.isNotBlank() }.orEmpty())
        }
        val build = runner.run(listOf(docker, "build", "-q", "-t", IMAGE, repoRoot.resolve("docker").path), capture = true)
        if (build.code != 0) throw org.gradle.api.GradleException("docker build failed:\n${build.text}")
        return docker
    }
}
