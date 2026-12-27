package com.edde746.plezy.desktop

import com.edde746.plezy.desktop.windows.WindowsRegistry
import com.edde746.plezy.log.Log
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString

/**
 * Registers Plezy with the OS as the app that opens `plezy://` links, where no package did: the OS then starts the app
 * with the link as its last argument ([Cli.link]), and a start while Plezy runs hands it to the running app
 * ([SingleInstance][dev.edde746.desktop.SingleInstance]).
 *
 * The packages register the scheme themselves: the MSIX in its manifest, the Windows installer in the registry, the
 * Linux packages (deb, rpm, pacman, AppImage, Flatpak) in their desktop file. What is left is a copy of the app image
 * run as it is (the Windows portable zip, the Linux tarball), which registers itself at a start where no app that still
 * exists opens the links: an installed Plezy keeps them, and a moved copy points them at its new place.
 * - Windows: `HKCU\Software\Classes\plezy` as a URL protocol whose `shell\open\command` runs this launcher with the link;
 *   skipped for an MSIX (under `WindowsApps`). An installed copy (its uninstaller beside it) takes the links back from a
 *   portable one that is gone, whose key hides the installer's own in a machine-wide install.
 * - Linux: `~/.local/share/applications/plezy-url-handler.desktop` (`MimeType=x-scheme-handler/plezy`, hidden from
 *   menus) made the default handler with `xdg-mime`; skipped in a Flatpak, an AppImage and a package's `/opt/plezy`.
 *
 * Only the app image's launcher is registered (`jpackage.app-path`), or on Linux the tarball's `plezy.sh` beside its
 * `bin/`, which finds the libraries libmpv needs; a run from class directories (a development run) registers nothing.
 */
internal object LinkRegistration {
    private const val TAG = "LinkRegistration"
    private const val SCHEME = "plezy"

    fun register() {
        val launcher = System.getProperty("jpackage.app-path")?.let(Path::of) ?: return
        val os = System.getProperty("os.name")
        try {
            when {
                os.startsWith("Windows") -> if (!isMsix(launcher)) registerWindows(launcher)
                os.startsWith("Linux") -> if (isPortableLinuxCopy(launcher, System.getenv())) registerLinux(launcher)
            }
        } catch (e: Exception) {
            Log.w(TAG, e) { "Registering the plezy:// links failed" }
        }
    }

    /** The MSIX's app image, whose manifest registers the links. */
    fun isMsix(launcher: Path): Boolean = launcher.toString().lowercase().contains("\\windowsapps\\")

    /**
     * Whether the copy at [launcher] registers itself over [command], the `shell\open\command` Windows opens the links
     * with now: when its program is gone; without one, a portable copy only (an installed one has its installer's).
     */
    fun takesWindowsLinks(launcher: Path, command: String?): Boolean {
        val program = command?.let(::windowsProgram) ?: return !Files.exists(launcher.resolveSibling("unins000.exe"))
        return !Files.exists(program)
    }

    /** The program a `shell\open\command` starts: its first argument; null when that is no path. */
    private fun windowsProgram(command: String): Path? {
        val program = if (command.startsWith('"')) command.drop(1).substringBefore('"') else command.substringBefore(' ')
        return try {
            Path.of(program).takeIf { program.isNotBlank() }
        } catch (_: InvalidPathException) {
            null
        }
    }

    /**
     * Whether [handler], the desktop file `xdg-mime` names for the links, still opens them: it is in one of the
     * [applications] folders and the program it starts exists, a bare name in one of the [programs] folders (the PATH).
     */
    fun opensLinks(handler: String, applications: List<Path>, programs: List<Path>): Boolean {
        val file = applications.map { it.resolve(handler) }.firstOrNull(Files::isRegularFile) ?: return false
        val exec = Files.readAllLines(file).firstOrNull { it.startsWith("Exec=") }?.removePrefix("Exec=")?.trim() ?: return false
        val program = linuxProgram(exec)
        if ('/' in program) return Files.exists(Path.of(program))
        return programs.any { Files.isExecutable(it.resolve(program)) }
    }

    /** The program an `Exec` key starts, unescaped as [linuxDesktopFile] escapes it. */
    private fun linuxProgram(exec: String): String {
        val value = exec.replace("\\\\", "\\")
        if (!value.startsWith('"')) return value.substringBefore(' ')
        val program = StringBuilder()
        var i = 1
        while (i < value.length && value[i] != '"') {
            if (value[i] == '\\' && i + 1 < value.length) i++
            program.append(value[i++])
        }
        return program.toString().replace("%%", "%")
    }

    /** A Linux app image run as it is: not in a Flatpak or an AppImage, not a package's `/opt/plezy`. */
    fun isPortableLinuxCopy(launcher: Path, env: Map<String, String>): Boolean =
        env["FLATPAK_ID"].isNullOrEmpty() && env["APPIMAGE"].isNullOrEmpty() &&
            !launcher.normalize().invariantSeparatorsPathString.startsWith("/opt/plezy/")

    /** The `shell\open\command` of the Windows URL protocol: the launcher, then the link, each quoted. */
    fun windowsCommand(launcher: Path): String = "\"$launcher\" \"%1\""

    /**
     * The desktop file of the Linux link handler for [launcher] (`bin/Plezy`): it runs the `plezy.sh` beside `bin/` when
     * there is one. The path is quoted and escaped as the Desktop Entry spec's `Exec` key wants it.
     */
    fun linuxDesktopFile(launcher: Path): String {
        val target = launcher.parent?.resolveSibling("plezy.sh")?.takeIf(Files::isRegularFile) ?: launcher
        val quoted = target.invariantSeparatorsPathString.replace(Regex("""[\\"`$]"""), """\\$0""").replace("%", "%%")
        val exec = "\"$quoted\" %u".replace("\\", "\\\\")
        return """
            |[Desktop Entry]
            |Type=Application
            |Name=Plezy
            |Exec=$exec
            |MimeType=x-scheme-handler/$SCHEME;
            |NoDisplay=true
            |Terminal=false
            |
        """.trimMargin()
    }

    private fun registerWindows(launcher: Path) {
        val root = WindowsRegistry.Root.CURRENT_USER
        val key = "Software\\Classes\\$SCHEME"
        // The command in force: the user's own key, else the machine's.
        val command = WindowsRegistry.string(WindowsRegistry.Root.CLASSES_ROOT, "$SCHEME\\shell\\open\\command", "")
        if (!takesWindowsLinks(launcher, command)) return
        fun write(path: String, value: String, data: String) = check(WindowsRegistry.setString(root, path, value, data)) { "Couldn't write $path" }
        write(key, "", "URL:Plezy")
        write(key, "URL Protocol", "")
        write("$key\\DefaultIcon", "", "\"$launcher\",0")
        write("$key\\shell\\open\\command", "", windowsCommand(launcher))
        Log.i(TAG) { "Registered plezy:// links" }
    }

    private fun registerLinux(launcher: Path) {
        val dataHome = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotEmpty() }?.let(Path::of)
            ?: Path.of(System.getProperty("user.home"), ".local", "share")
        val applications = dataHome.resolve("applications")
        val file = applications.resolve("plezy-url-handler.desktop")
        val content = linuxDesktopFile(launcher)
        if (Files.isRegularFile(file) && Files.readString(file) == content) return
        val system = (System.getenv("XDG_DATA_DIRS")?.takeIf { it.isNotEmpty() } ?: "/usr/local/share:/usr/share").split(':')
        val folders = listOf(applications) + system.filter { it.isNotEmpty() }.map { Path.of(it, "applications") }
        val programs = System.getenv("PATH").orEmpty().split(':').filter { it.isNotEmpty() }.map { Path.of(it) }
        val handler = linuxHandler()
        if (handler != null && opensLinks(handler, folders, programs)) return
        Files.createDirectories(applications)
        Files.writeString(file, content)
        try {
            val process = ProcessBuilder("xdg-mime", "default", file.fileName.toString(), "x-scheme-handler/$SCHEME")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (process.waitFor() != 0) Log.w(TAG) { "xdg-mime refused the plezy:// handler: ${process.exitValue()}" }
        } catch (e: IOException) {
            Log.w(TAG) { "No xdg-mime to make Plezy open plezy:// links: ${e.message}" }
        }
        Log.i(TAG) { "Registered plezy:// links" }
    }

    /** The desktop file `xdg-mime` opens the links with; null for none, or without `xdg-mime`. */
    private fun linuxHandler(): String? = try {
        val process = ProcessBuilder("xdg-mime", "query", "default", "x-scheme-handler/$SCHEME")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        process.inputReader().use { it.readText() }.trim().ifEmpty { null }
    } catch (_: IOException) {
        null
    }
}
