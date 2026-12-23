package com.edde746.plezy.net

/** The scheme of a link, which says whether the app opens it. */
object WebUrl {
    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")

    /** The lowercased scheme of an absolute URL, or null when [url] has none. */
    fun scheme(url: String): String? = SCHEME.find(url)?.value?.dropLast(1)?.lowercase()

    /**
     * Whether [url] is an `http`/`https` link: the only kind the app hands to the system's opener, on every platform
     * (`AppSession.openUrl` and each platform's opener check it). Anything else (`file:`, a Windows path, `smb:`,
     * `search-ms:`, another app's scheme) never leaves the app.
     */
    fun isWeb(url: String): Boolean = scheme(url).let { it == "http" || it == "https" }
}
