package com.edde746.plezy.net

import kotlin.io.encoding.Base64

/** [certificates], each DER-encoded, as one PEM text: a CA file as OpenSSL and GnuTLS read it (mpv's `tls-ca-file`). */
internal fun pemCertificates(certificates: Iterable<ByteArray>): String = buildString {
    for (der in certificates) {
        append("-----BEGIN CERTIFICATE-----\n")
        for (line in Base64.encode(der).chunked(64)) append(line).append('\n')
        append("-----END CERTIFICATE-----\n")
    }
}
