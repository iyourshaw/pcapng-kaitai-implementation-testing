package pcapng

import org.gradle.api.GradleException
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isExecutable
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/** A toolchain isn't installed. The message says what to install. */
class MissingTool(message: String) : GradleException("MISSING: $message")

/**
 * Finding the language toolchains. Everything here is looked up when a task runs, not
 * when the build is configured, so a missing toolchain only fails that target's tasks.
 */
object Tools {
    val isWindows: Boolean = System.getProperty("os.name").startsWith("Windows")

    /** Like shutil.which: search PATH (and PATHEXT on Windows) for an executable. */
    fun which(name: String, accept: (Path) -> Boolean = { true }): String? {
        val dirs = (System.getenv("PATH") ?: return null).split(File.pathSeparator).filter { it.isNotEmpty() }
        val candidates = if (isWindows) {
            val exts = (System.getenv("PATHEXT") ?: ".COM;.EXE;.BAT;.CMD").split(";").filter { it.isNotEmpty() }
            if (exts.any { name.endsWith(it, ignoreCase = true) }) listOf(name) else exts.map { name + it.lowercase() }
        } else {
            listOf(name)
        }
        for (dir in dirs) {
            for (c in candidates) {
                val p = try { Path.of(dir, c) } catch (e: Exception) { continue }
                if (p.isRegularFile() && (isWindows || p.isExecutable()) && accept(p)) return p.toString()
            }
        }
        return null
    }

    /** Find an executable: $envVar first, then PATH, then fixed fallbacks. */
    fun findTool(envVar: String, names: List<String>, fallbacks: List<Path> = emptyList()): String? {
        System.getenv(envVar)?.takeIf { it.isNotEmpty() }?.let { return it }
        for (name in names) which(name)?.let { return it }
        return fallbacks.firstOrNull { it.isRegularFile() }?.toString()
    }

    /** Entries of [dir] whose names match [glob], newest-looking first (reverse name order). */
    private fun globReversed(dir: Path, glob: String): List<Path> =
        if (dir.isDirectory()) dir.listDirectoryEntries(glob).sortedByDescending { it.name.lowercase() } else emptyList()

    private fun localAppData(): Path = Path.of(System.getenv("LOCALAPPDATA") ?: "")

    fun ksc(): String = findTool(
        "KSC",
        listOf("kaitai-struct-compiler", "ksc"),
        listOf(Path.of("C:\\Program Files (x86)\\kaitai-struct-compiler\\bin\\kaitai-struct-compiler.bat")),
    ) ?: throw MissingTool("kaitai-struct-compiler not found; install ksc 0.11 or set KSC")

    fun tshark(): String = findTool(
        "TSHARK",
        listOf("tshark"),
        listOf(Path.of("C:\\Program Files\\Wireshark\\tshark.exe")),
    ) ?: throw MissingTool("tshark not found; install Wireshark or set TSHARK")

    fun dotnet(): String = findTool("DOTNET", listOf("dotnet"), listOf(Path.of("C:\\Program Files\\dotnet\\dotnet.exe")))
        ?: throw MissingTool("dotnet not found; install the .NET 10 SDK (winget install Microsoft.DotNet.SDK.10) or set DOTNET")

    /** A Lua 5.3 or 5.4 interpreter (the Kaitai Lua runtime needs string.unpack). */
    fun lua(): String {
        val local = localAppData() / "Programs" / "Lua" / "bin" / "lua.exe"
        return findTool("LUA", listOf("lua5.4", "lua54", "lua", "lua5.3"), if (isWindows) listOf(local) else emptyList())
            ?: throw MissingTool("lua not found; install Lua 5.4 (winget install DEVCOM.Lua, or apt install lua5.4) or set LUA")
    }

    fun php(): String {
        val winget = localAppData() / "Microsoft" / "WinGet" / "Packages"
        val fallbacks = if (isWindows) globReversed(winget, "PHP.PHP.8.*").map { it / "php.exe" } else emptyList()
        return findTool("PHP", listOf("php"), fallbacks)
            ?: throw MissingTool("php not found; install PHP 8.4+ (winget install PHP.PHP.8.5, " +
                "or apt install php-cli php-xml php-mbstring php-bcmath php-zip) or set PHP")
    }

    fun ruby(): String {
        val fallbacks = if (isWindows) globReversed(Path.of("C:/"), "Ruby*-x64").map { it / "bin" / "ruby.exe" } else emptyList()
        return findTool("RUBY", listOf("ruby"), fallbacks)
            ?: throw MissingTool("ruby not found; install Ruby 3.3+ (winget install RubyInstallerTeam.RubyWithDevKit.4.0, " +
                "or apt install ruby ruby-bundler) or set RUBY")
    }

    fun rubyOrNull(): String? = try { ruby() } catch (e: MissingTool) { null }

    fun docker(): String = findTool("DOCKER", listOf("docker"))
        ?: throw MissingTool("docker not found; install Docker (Docker Desktop on Windows) or set DOCKER")

    /** `dot` from $DOT or PATH, or null: then the Docker tools image is used. */
    fun dotOrNull(): String? = findTool("DOT", listOf("dot"))

    // Extensions the tests need: the runtime needs iconv, composer needs openssl and
    // zip, PHPUnit needs dom, mbstring, xml and xmlwriter, and the tests use bcmath
    // for exact timestamps. Windows builds ship without a php.ini, so the ones that
    // exist as DLLs but aren't loaded are turned on with -d.
    private val PHP_EXTENSIONS = listOf("bcmath", "dom", "iconv", "json", "mbstring", "openssl", "tokenizer", "xml",
        "xmlwriter", "zip")

    /** php plus the -d flags that load the extensions the tests need. */
    fun phpCmd(): List<String> {
        val php = php()
        val proc = ProcessBuilder(php, "-r", "echo implode(',', get_loaded_extensions());")
            .redirectErrorStream(true).start()
        val loaded = proc.inputStream.readBytes().toString(Charsets.UTF_8).lowercase().split(",")
        proc.waitFor()
        val cmd = mutableListOf(php)
        val extDir = Path.of(php).parent / "ext"
        val missing = PHP_EXTENSIONS.filter { it !in loaded }
        if (missing.isNotEmpty() && extDir.isDirectory()) {
            cmd += listOf("-d", "extension_dir=$extDir")
            for (e in missing) {
                if ((extDir / "php_$e.dll").isRegularFile() || (extDir / "$e.so").isRegularFile()) cmd += listOf("-d", "extension=$e")
            }
        }
        return cmd
    }

    /** The environment for bundler: Ruby's bin first on PATH, gems in [bundlePath]. */
    fun rubyEnv(gemfile: File, bundlePath: File): Map<String, String> {
        val path = Path.of(ruby()).parent.toString() + File.pathSeparator + (System.getenv("PATH") ?: "")
        return mapOf(pathVar() to path, "BUNDLE_GEMFILE" to gemfile.path, "BUNDLE_PATH" to bundlePath.path)
    }

    /** The name the PATH variable has in this environment (`Path` on most Windows machines). */
    fun pathVar(): String = System.getenv().keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"

    private operator fun Path.div(other: String): Path = resolve(other)
}

/** Glob matching like fnmatch.fnmatchcase: `*` and `?`, case-sensitive. */
fun globMatches(text: String, glob: String): Boolean =
    Regex(glob.map { c -> if (c == '*') ".*" else if (c == '?') "." else Regex.escape(c.toString()) }.joinToString(""),
        RegexOption.DOT_MATCHES_ALL).matches(text)

/** Empty [dir], keeping the directory itself: on Windows an IDE often holds a handle on it. */
fun clearDir(dir: File) {
    dir.listFiles()?.forEach { child ->
        if (Files.isDirectory(child.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) child.deleteRecursively() else child.delete()
    }
}

/** Captured output of a process run through [ProcessRunner]. */
class Captured(val code: Int, val stdout: String, val stderr: String) {
    val text: String get() = stdout + stderr
    /** The output as lines, like Python's str.splitlines(). */
    val lines: List<String> get() = text.lines().let { if (text.endsWith("\n")) it.dropLast(1) else it }
}

internal fun ByteArrayOutputStream.utf8(): String = toByteArray().toString(Charsets.UTF_8)
