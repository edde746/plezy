package com.edde746.plezy.net

import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.X509Certificate

// Android's own trust store (with the user's CAs as the app's network security config allows) and proxy apply already.
internal actual fun OkHttpClient.Builder.useSystemTrust() = Unit

/** `AndroidCAStore`: the system's CAs but those the user turned off, and the CAs the user added. */
internal actual fun trustedRoots(): Collection<X509Certificate> {
    val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
    return store.aliases().toList().mapNotNull { store.getCertificate(it) as? X509Certificate }
}
