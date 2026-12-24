package com.edde746.plezy.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.engine.darwin.DarwinClientEngineConfig
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData

/** Darwin, whose accepted server certificates give mpv its trusted roots ([takeTrustedRoots]). */
internal actual val platformHttpEngine: HttpClientEngineFactory<HttpClientEngineConfig> = object : HttpClientEngineFactory<DarwinClientEngineConfig> {
    override fun create(block: DarwinClientEngineConfig.() -> Unit): HttpClientEngine = Darwin.create {
        configureSession {
            // Honour PlezyHttpClient's no-HTTP-cache contract: keep API responses out of URLCache.shared.
            setURLCache(null)
            setRequestCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
        }
        handleChallenge(::takeTrustedRoots)
        block()
    }
}

// URLSession closes its connections itself when the device's network path changes.
internal actual fun HttpClient.closeIdleConnections() = Unit
