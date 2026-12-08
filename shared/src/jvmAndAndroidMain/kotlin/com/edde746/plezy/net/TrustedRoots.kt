package com.edde746.plezy.net

import java.io.File
import java.security.cert.X509Certificate

/**
 * The root certificates the app's HTTP client trusts: Android's CA store (the system's CAs the user left on and the
 * ones the user added, the network security config's base), the JDK's and the system's on the desktop
 * ([useSystemTrust]).
 */
internal expect fun trustedRoots(): Collection<X509Certificate>

private var written: File? = null

/**
 * [trustedRoots] as one PEM file, `mpv-ca.pem` in [directory]: mpv's `tls-ca-file`, so its FFmpeg, whose TLS reads none
 * of these stores, trusts the servers the app's HTTP client trusts and no other. Written by the first call of each
 * process, so a CA the user added or removed counts from the next start; later calls return that file.
 */
@Synchronized
fun trustedRootsFile(directory: File): File = written ?: File(directory.apply { mkdirs() }, "mpv-ca.pem").also { file ->
    file.writeText(pemCertificates(trustedRoots().map { it.encoded }))
    written = file
}
