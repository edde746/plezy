package com.edde746.plezy.desktop

import com.edde746.plezy.log.Log
import com.edde746.plezy.net.WebUrl
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Opens the web link [url] in the system browser, percent-encoded as `java.net.URI` takes it ([browserUri]): Windows's
 * `ShellExecuteW`, or `xdg-open` on Linux. Either runs off the calling thread, since the OS handler can block; true
 * once it has handed the link over, or when it is still at work after [BROWSE_WAIT_MILLIS] (a later failure is only
 * logged). False for anything but an `http`/`https` link ([WebUrl.isWeb]), for one that doesn't parse even encoded,
 * and when the handler fails in time: the app then offers the link to a phone. Logs never hold the URL: it can carry a
 * token.
 */
internal fun browse(url: String): Boolean {
    if (!WebUrl.isWeb(url)) {
        Log.w(BROWSE_TAG) { "Not opening a link with scheme ${WebUrl.scheme(url)}" }
        return false
    }
    val uri = browserUri(url) ?: run {
        Log.w(BROWSE_TAG) { "The link doesn't parse as a URI" }
        return false
    }
    return handOver(uri.toString())
}

/**
 * Hands the link [url], as it is, to the app the system opens its scheme with, as [browse] describes: for links the app
 * made or checked itself.
 */
internal fun handOver(url: String): Boolean {
    val opened = CompletableFuture<Boolean>()
    Thread({
        val failure = try {
            if (isWindows) {
                shellExecute(url)
            } else {
                openWith("xdg-open", url)
            }
        } catch (e: Exception) {
            e::class.simpleName
        }
        if (failure != null) Log.w(BROWSE_TAG) { "The link's app doesn't open: $failure" }
        opened.complete(failure == null)
    }, "open-url").apply { isDaemon = true }.start()
    return try {
        opened.get(BROWSE_WAIT_MILLIS, TimeUnit.MILLISECONDS)
    } catch (_: TimeoutException) {
        true
    }
}

/**
 * [url] as `java.net.URI` takes it, which is stricter than browsers: every character it rejects percent-encoded as
 * UTF-8 (`|`, `^`, `{`, `}`, `` ` ``, `\`, `"`, `<`, `>`, a space, `[` and `]` outside the host, a `#` after the
 * first, a `%` that starts no escape, anything outside ASCII); existing escapes are kept. Null when it still doesn't parse.
 */
internal fun browserUri(url: String): URI? {
    val hostStart = url.indexOf("://").let { if (it < 0) url.length else it + 3 }
    val hostEnd = url.indexOfAny(charArrayOf('/', '?', '#'), hostStart).let { if (it < 0) url.length else it }
    val encoded = StringBuilder(url.length + 16)
    var fragment = false
    var i = 0
    while (i < url.length) {
        val c = url[i]
        val keep = when (c) {
            in 'a'..'z', in 'A'..'Z', in '0'..'9', in URI_KEPT -> true
            '#' -> !fragment
            '%' -> i + 2 < url.length && url[i + 1].isHexDigit() && url[i + 2].isHexDigit()
            '[', ']' -> i in hostStart until hostEnd
            else -> false
        }
        if (c == '#') fragment = true
        val end = if (c.isHighSurrogate() && i + 1 < url.length && url[i + 1].isLowSurrogate()) i + 2 else i + 1
        if (keep) {
            encoded.append(c)
        } else {
            for (byte in url.substring(i, end).encodeToByteArray()) {
                encoded.append('%').append(HEX[(byte.toInt() shr 4) and 0xF]).append(HEX[byte.toInt() and 0xF])
            }
        }
        i = end
    }
    return try {
        URI(encoded.toString())
    } catch (_: URISyntaxException) {
        null
    }
}

/**
 * Runs [command] until it exits; null when it went well, else why not. Its output is discarded: where xdg-open starts the
 * browser itself, the browser writes there for as long as it runs, and would block on a pipe nobody reads.
 */
internal fun openWith(vararg command: String): String? =
    ProcessBuilder(*command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
        .start().waitFor().takeIf { it != 0 }?.let { "${command.first()} exited with $it" }

private fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

/** What `java.net.URI` takes as written besides letters and digits: RFC 2396's marks and reserved characters. */
private const val URI_KEPT = "-._~!$&'()*+,;=:@/?"
private const val HEX = "0123456789ABCDEF"

/** How long [browse] waits for the OS handler to take a link before it counts it as opened. */
private const val BROWSE_WAIT_MILLIS = 1500L
private const val BROWSE_TAG = "Browse"

private val isWindows = System.getProperty("os.name").startsWith("Windows")

/**
 * Opens [uri] with its protocol's handler (`ShellExecuteW`'s "open", on a thread COM is initialized on, as the handler
 * may be a Shell extension); null once handed over, else why not (the result Windows gives, 32 or less).
 */
private fun shellExecute(uri: String): String? = Arena.ofConfined().use { a ->
    // S_OK or S_FALSE (initialized already): each is undone once.
    val com = ShellApi.coInitializeEx.int(MemorySegment.NULL, COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE) >= 0
    try {
        val result = ShellApi.shellExecuteW.invokeWithArguments(
            MemorySegment.NULL, a.allocateFrom("open", Charsets.UTF_16LE), a.allocateFrom(uri, Charsets.UTF_16LE),
            MemorySegment.NULL, MemorySegment.NULL, SW_SHOWNORMAL,
        ) as MemorySegment
        result.address().takeIf { it <= 32 }?.let { "ShellExecuteW returned $it" }
    } finally {
        if (com) ShellApi.coUninitialize.invokeWithArguments()
    }
}

private const val SW_SHOWNORMAL = 1
private const val COINIT_APARTMENTTHREADED = 0x2
private const val COINIT_DISABLE_OLE1DDE = 0x4

/** shell32's ShellExecuteW and COM's initialization, bound on first use. */
private object ShellApi {
    val shellExecuteW = SymbolLookup.libraryLookup("shell32", Arena.global())
        .bind("ShellExecuteW", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT))
    private val ole32 = SymbolLookup.libraryLookup("ole32", Arena.global())
    val coInitializeEx = ole32.bind("CoInitializeEx", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT))
    val coUninitialize = ole32.bind("CoUninitialize", FunctionDescriptor.ofVoid())
}
