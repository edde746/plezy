package com.edde746.plezy.net

import com.edde746.plezy.log.Log
import java.security.cert.CertificateException
import okhttp3.OkHttpClient
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

private const val TAG = "SystemTrust"

/**
 * The CA bundles Linux distributions keep their trusted roots in (with the CAs the user or the administrator added),
 * the first that exists counting: Debian, Ubuntu, Arch and Flatpak's runtimes; Fedora and RHEL; openSUSE; OpenELEC;
 * CentOS and RHEL 7; Alpine.
 */
internal val LINUX_CA_BUNDLES: List<Path> = listOf(
    "/etc/ssl/certs/ca-certificates.crt",
    "/etc/pki/tls/certs/ca-bundle.crt",
    "/etc/ssl/ca-bundle.pem",
    "/etc/pki/tls/cacert.pem",
    "/etc/pki/ca-trust/extracted/pem/tls-ca-bundle.pem",
    "/etc/ssl/cert.pem",
).map(Path::of)

private class SystemTrust(val trustManager: X509TrustManager) {
    val socketFactory: SSLSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }.socketFactory
}

/** The JDK's roots plus the system's, built once; null on a system whose roots the JDK's already are. */
private val systemTrust: SystemTrust? by lazy {
    val os = System.getProperty("os.name")
    val roots = when {
        os.startsWith("Windows") -> windowsRoots()
        os.startsWith("Linux") -> caBundleCertificates(LINUX_CA_BUNDLES)
        else -> return@lazy null
    }
    SystemTrust(trustManagerWith(roots))
}

/**
 * Windows: its certificate store's trusted roots (the machine's and the user's, so a CA the user installed works) and
 * Windows's proxy settings (the app runs with `java.net.useSystemProxies`, which OkHttp's default proxy selector reads).
 * Linux: the distribution's CA bundle. Either on top of the JDK's own roots, which cover a root Windows hasn't fetched yet.
 */
internal actual fun OkHttpClient.Builder.useSystemTrust() {
    val trust = systemTrust ?: return
    sslSocketFactory(trust.socketFactory, trust.trustManager)
}

/** The roots of [useSystemTrust]'s trust manager, else (where the JDK's roots are the system's) the JDK's. */
internal actual fun trustedRoots(): Collection<X509Certificate> = (systemTrust?.trustManager ?: defaultTrustManager()).acceptedIssuers.asList()

/** The trusted roots of Windows's certificate store, as the current user sees it (the machine's included). */
private fun windowsRoots(): List<X509Certificate> {
    val store = KeyStore.getInstance("Windows-ROOT").apply { load(null, null) }
    return store.aliases().toList().mapNotNull { store.getCertificate(it) as? X509Certificate }
}

/**
 * The certificates of the first of [bundles] that exists; none when none does. Each PEM block counts: `CERTIFICATE`,
 * and OpenSSL's `TRUSTED CERTIFICATE` (the certificate followed by its trust settings, which the JDK's PEM reading
 * refuses with the whole bundle: "extra data at the end") when those settings trust it for TLS servers
 * ([trustsTlsServers]), read as the certificate it starts with.
 */
internal fun caBundleCertificates(bundles: List<Path>): List<X509Certificate> {
    val bundle = bundles.firstOrNull(Files::isRegularFile) ?: run {
        Log.w(TAG) { "No CA bundle in ${bundles.joinToString()}; only the JDK's roots are trusted" }
        return emptyList()
    }
    val factory = CertificateFactory.getInstance("X.509")
    return PEM_CERTIFICATE.findAll(String(Files.readAllBytes(bundle), Charsets.ISO_8859_1)).mapNotNull { block ->
        val der: ByteArray
        val certificate: X509Certificate
        try {
            der = Base64.getMimeDecoder().decode(block.groupValues[2])
            // DER: the factory reads the one certificate it starts with and leaves what follows.
            certificate = factory.generateCertificate(der.inputStream()) as X509Certificate
        } catch (e: CertificateException) {
            Log.w(TAG, e) { "a certificate of $bundle doesn't read; left out" }
            return@mapNotNull null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, e) { "a certificate of $bundle doesn't read; left out" }
            return@mapNotNull null
        }
        if (block.groupValues[1].isNotEmpty() && !trustsTlsServers(der)) {
            Log.i(TAG) { "${certificate.subjectX500Principal.name}: its trust settings don't trust it for TLS servers; left out" }
            return@mapNotNull null
        }
        certificate
    }.toList()
}

private val PEM_CERTIFICATE =
    Regex("-----BEGIN ((?:TRUSTED )?)CERTIFICATE-----(.+?)-----END \\1CERTIFICATE-----", RegexOption.DOT_MATCHES_ALL)

/**
 * Whether a `TRUSTED CERTIFICATE` ([der]: the certificate, then OpenSSL's `X509_CERT_AUX` with its trust and reject
 * lists) is trusted for TLS servers as OpenSSL decides it (x509_trust.c, `obj_trust` for serverAuth with any extended
 * key usage accepted): neither serverAuth nor anyExtendedKeyUsage rejected, and one of them trusted. Without a trust
 * list OpenSSL would still trust a self-signed certificate; here it isn't taken, nor is one whose settings can't be
 * read.
 */
private fun trustsTlsServers(der: ByteArray): Boolean {
    val certificate = Der.at(der, 0) ?: return false
    val aux = Der.at(der, certificate.end)?.takeIf { it.tag == Der.SEQUENCE } ?: return false
    var trusted = emptyList<ByteArray>()
    var rejected = emptyList<ByteArray>()
    for (field in Der.children(der, aux) ?: return false) {
        when (field.tag) {
            Der.SEQUENCE -> trusted = Der.oids(der, field) ?: return false
            Der.REJECT -> rejected = Der.oids(der, field) ?: return false
        }
    }
    val serverUses = { oid: ByteArray -> oid.contentEquals(SERVER_AUTH) || oid.contentEquals(ANY_EXTENDED_KEY_USAGE) }
    return rejected.none(serverUses) && trusted.any(serverUses)
}

/** id-kp-serverAuth (1.3.6.1.5.5.7.3.1) and anyExtendedKeyUsage (2.5.29.37.0), as their DER contents. */
private val SERVER_AUTH = byteArrayOf(0x2B, 0x06, 0x01, 0x05, 0x05, 0x07, 0x03, 0x01)
private val ANY_EXTENDED_KEY_USAGE = byteArrayOf(0x55, 0x1D, 0x25, 0x00)

/** The few DER readings [trustsTlsServers] needs; null for anything malformed. */
private object Der {
    const val SEQUENCE = 0x30
    const val OID = 0x06

    /** `[0] IMPLICIT SEQUENCE OF OBJECT`: X509_CERT_AUX's reject list. */
    const val REJECT = 0xA0

    class Element(val tag: Int, val start: Int, val end: Int)

    /** The element at [offset] of [der]: its tag, and where its contents start and it ends. */
    fun at(der: ByteArray, offset: Int): Element? {
        if (offset + 2 > der.size) return null
        val tag = der[offset].toInt() and 0xFF
        val first = der[offset + 1].toInt() and 0xFF
        var start = offset + 2
        val length = if (first < 0x80) {
            first
        } else {
            val bytes = first and 0x7F
            if (bytes !in 1..3 || start + bytes > der.size) return null
            var value = 0
            repeat(bytes) { value = (value shl 8) or (der[start++].toInt() and 0xFF) }
            value
        }
        return if (start + length > der.size) null else Element(tag, start, start + length)
    }

    fun children(der: ByteArray, parent: Element): List<Element>? {
        val children = mutableListOf<Element>()
        var offset = parent.start
        while (offset < parent.end) {
            val child = at(der, offset)?.takeIf { it.end <= parent.end } ?: return null
            children += child
            offset = child.end
        }
        return children
    }

    fun oids(der: ByteArray, list: Element): List<ByteArray>? =
        children(der, list)?.map { if (it.tag != OID) return null else der.copyOfRange(it.start, it.end) }
}

/** A trust manager over the JDK's default roots and [roots]. */
internal fun trustManagerWith(roots: Collection<X509Certificate>): X509TrustManager {
    val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
    val anchors = defaultTrustManager().acceptedIssuers.asList() + roots
    anchors.forEachIndexed { index, certificate -> store.setCertificateEntry("root-$index", certificate) }
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
    return factory.trustManagers.filterIsInstance<X509TrustManager>().single()
}

private fun defaultTrustManager(): X509TrustManager {
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
    return factory.trustManagers.filterIsInstance<X509TrustManager>().single()
}
