package com.edde746.plezy.servers

import com.edde746.plezy.net.okHttpEngine
import kotlin.time.Duration.Companion.seconds

/** The same connection past OkHttp's transport pings, sent every second here: a server that answers them keeps it. */
class LibraryEventPingTest : LibraryEventConnectorTest() {
    override val engine get() = okHttpEngine(webSocketPing = 1.seconds)
}
