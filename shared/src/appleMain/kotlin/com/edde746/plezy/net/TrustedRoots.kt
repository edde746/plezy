@file:OptIn(ExperimentalForeignApi::class)

package com.edde746.plezy.net

import com.edde746.plezy.log.Log
import kotlin.experimental.ExperimentalNativeApi
import kotlin.io.encoding.Base64
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSLock
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionAuthChallengeDisposition
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.serverTrust
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.Security.SecCertificateCopyData
import platform.Security.SecTrustCopyCertificateChain
import platform.Security.SecTrustEvaluateWithError
import platform.Security.SecTrustRef
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.QOS_CLASS_UTILITY

/**
 * mpv's `tls-ca-file` on Apple platforms. The platforms give an app no list of the roots they trust, and mpv's FFmpeg
 * (OpenSSL) reads none of their trust, so the file holds two sets:
 * - Mozilla's root certificates as curl publishes them (`cacert.pem` in the app's resources, from
 *   https://curl.se/docs/caextract.html), for any host with a public certificate: a CDN a stream redirects to, a remote
 *   `.strm` URL;
 * - the certificate authorities, roots and intermediates, of every server chain the app's HTTP client (URLSession)
 *   accepted in this process ([takeTrustedRoots]): a server under a CA in a profile the user trusts plays too.
 *
 * The second set starts over with each process, so a CA the user removed counts from the next start. A file that is
 * gone is written again when a player opens.
 */
fun trustedRootsFile(): String = TrustedRoots.file()

/**
 * The Darwin engine's challenge handler: a server certificate the system trusts for its host has its authorities taken
 * into [trustedRootsFile]. The system then decides every challenge as it does with no handler.
 */
internal fun takeTrustedRoots(
    session: NSURLSession,
    task: NSURLSessionTask,
    challenge: NSURLAuthenticationChallenge,
    completionHandler: (NSURLSessionAuthChallengeDisposition, NSURLCredential?) -> Unit,
) {
    val trust = challenge.protectionSpace.serverTrust
    if (challenge.protectionSpace.authenticationMethod != NSURLAuthenticationMethodServerTrust || trust == null) {
        return completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, challenge.proposedCredential)
    }
    // An evaluation can fetch over the network (revocation, a missing intermediate): off URLSession's delegate queue.
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY.convert(), 0u)) {
        if (SecTrustEvaluateWithError(trust, null)) TrustedRoots.add(authorities(trust))
        completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, challenge.proposedCredential)
    }
}

/** The DER certificates of [trust]'s evaluated chain but the server's own; that one alone when it is its own root. */
private fun authorities(trust: SecTrustRef): List<ByteArray> {
    val chain = SecTrustCopyCertificateChain(trust) ?: return emptyList()
    try {
        val certificates = (0L until CFArrayGetCount(chain)).map { index ->
            val data = checkNotNull(SecCertificateCopyData(CFArrayGetValueAtIndex(chain, index)?.reinterpret())) { "certificate without data" }
            try {
                checkNotNull(CFDataGetBytePtr(data)).reinterpret<ByteVar>().readBytes(CFDataGetLength(data).toInt())
            } finally {
                CFRelease(data)
            }
        }
        return certificates.drop(1).ifEmpty { certificates }
    } finally {
        CFRelease(chain)
    }
}

private object TrustedRoots {
    private const val TAG = "TrustedRoots"

    private val path: String = "${directory()}/${NSBundle.mainBundle.bundleIdentifier ?: "plezy"}.mpv-ca.pem"
    private val lock = NSLock()
    private val bundled: String = NSBundle.mainBundle.pathForResource("cacert", "pem")
        ?.let { NSString.stringWithContentsOfFile(it, NSUTF8StringEncoding, null) }
        ?: "".also { Log.w(TAG) { "The app has no cacert.pem: mpv trusts only the servers the app reached" } }
    private val certificates = LinkedHashMap<String, ByteArray>()

    init {
        write()
    }

    /**
     * On the Mac the app's own folder: the system clears old files out of the temporary directory while the app runs,
     * and a player that plays on reads the file again for each new server. Elsewhere it clears that directory only while
     * the app doesn't run.
     */
    @OptIn(ExperimentalNativeApi::class)
    private fun directory(): String {
        if (Platform.osFamily != OsFamily.MACOSX) return NSTemporaryDirectory().trimEnd('/')
        val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        val directory = "$support/${NSBundle.mainBundle.bundleIdentifier ?: "plezy"}"
        NSFileManager.defaultManager.createDirectoryAtPath(directory, withIntermediateDirectories = true, attributes = null, error = null)
        return directory
    }

    fun file(): String = locked {
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) write()
        path
    }

    fun add(chain: List<ByteArray>) = locked {
        val added = chain.count { certificates.put(Base64.encode(it), it) == null }
        if (added > 0) write()
    }

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    private fun write() {
        val pem = NSString.create(string = bundled + "\n" + pemCertificates(certificates.values))
        if (!pem.writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)) {
            Log.w(TAG) { "Couldn't write $path" }
        }
    }
}
