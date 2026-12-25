package com.edde746.plezy.ui.onboarding

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.appSession
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals

/** Adding a Jellyfin user: a sign-in the server refuses leaves focus on Sign in, where the remote pressed it. */
@OptIn(ExperimentalTestApi::class)
class AddMediaBrowserFocusTest {
    @Test
    fun aRefusedSignInLeavesFocusOnSignIn() = runComposeUiTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val (status, body) = when (exchange.requestURI.path) {
                "/System/Info/Public" -> 200 to """{"Id":"jf-machine","ServerName":"Home","Version":"10.10.7","ProductName":"Jellyfin Server"}"""
                "/QuickConnect/Enabled" -> 200 to "false"
                "/Users/AuthenticateByName" -> 401 to ""
                else -> 404 to ""
            }
            val bytes = body.encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            appSession(TopLevelDestination.SETTINGS) { app, placed ->
                runOnUiThread { app.navigator.navigate(Route.AddMediaBrowser(MediaBrowserDialect.JELLYFIN, null)) }
                waitUntil(timeoutMillis = 10_000) { "addserver.url" in placed }
                onAllNodes(hasSetTextAction())[0].performTextReplacement("http://127.0.0.1:${server.address.port}")
                onNode(hasText(T.addServer.findServer) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
                waitUntil(timeoutMillis = 10_000) { "addserver.signin" in placed }
                onAllNodes(hasSetTextAction())[1].performTextReplacement("maestro")
                onAllNodes(hasSetTextAction())[2].performTextReplacement("wrong")
                val signIn = onNode(hasText(T.addServer.signIn) and hasClickAction())
                signIn.requestFocus()
                waitForIdle()
                signIn.performSemanticsAction(SemanticsActions.OnClick)
                waitUntil(timeoutMillis = 10_000) { "addserver.error" in placed }
                waitForIdle()
                assertEquals("addserver.signin", placed.focused)
            }
        } finally {
            server.stop(0)
        }
    }
}
