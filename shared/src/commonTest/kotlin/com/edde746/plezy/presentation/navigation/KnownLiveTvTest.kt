package com.edde746.plezy.presentation.navigation

import com.edde746.plezy.model.ServerId
import com.edde746.plezy.profiles.ProfileBindState
import com.edde746.plezy.servers.LiveTvServerEntry
import com.edde746.plezy.servers.MultiServerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class KnownLiveTvTest {
    private val server = ServerId("server_1")
    private val binding = ProfileBindState(binding = true, profileId = "kids")
    private val bound = ProfileBindState(bound = true, profileId = "kids")
    private val connecting = MultiServerState(serverIds = listOf(server))
    private val asking = connecting.copy(onlineServerIds = listOf(server), liveTvChecked = false)
    private val withLiveTv = asking.copy(liveTvServers = listOf(LiveTvServerEntry(server, "dvr")), liveTvChecked = true)
    private val withoutLiveTv = asking.copy(liveTvChecked = true)

    private class Known(scope: TestScope, stored: Map<String, Boolean>, profile: String? = "kids") {
        val records = stored.toMutableMap()
        val profile = MutableStateFlow(profile)
        val servers = MutableStateFlow(MultiServerState())
        val bind = MutableStateFlow(ProfileBindState(binding = true, profileId = "kids"))
        val known = KnownLiveTv(
            this.profile,
            servers,
            bind,
            load = { records[it] },
            save = { id, hasLiveTv -> records[id] = hasLiveTv },
            scope = CoroutineScope(scope.backgroundScope.coroutineContext + UnconfinedTestDispatcher(scope.testScheduler)),
        )
        val offer: LiveTvOffer get() = known.state.value
    }

    @Test
    fun `Live TV the servers offered last time shows before they answer`() = runTest {
        val known = Known(this, mapOf("kids" to true))
        known.servers.value = asking
        runCurrent()
        assertEquals(LiveTvOffer(hasLiveTv = true, decided = true), known.offer)
    }

    @Test
    fun `a profile its servers never answered for is undecided until they do and their answer is kept`() = runTest {
        val known = Known(this, emptyMap())
        known.servers.value = asking
        runCurrent()
        assertEquals(false, known.offer.decided)

        known.servers.value = withLiveTv
        known.bind.value = bound
        runCurrent()
        assertEquals(LiveTvOffer(hasLiveTv = true, decided = true), known.offer)
        assertEquals(mapOf("kids" to true), known.records)
    }

    @Test
    fun `an answer that changed replaces the one kept`() = runTest {
        val known = Known(this, mapOf("kids" to true))
        known.servers.value = withoutLiveTv
        known.bind.value = bound
        runCurrent()
        assertEquals(LiveTvOffer(hasLiveTv = false, decided = true), known.offer)
        assertEquals(mapOf("kids" to false), known.records)

        // A rebind asks again: until it answers, the answer kept stands.
        known.bind.value = binding
        known.servers.value = asking
        runCurrent()
        assertEquals(LiveTvOffer(hasLiveTv = false, decided = true), known.offer)
    }

    @Test
    fun `a bind that reached no server decides without Live TV and keeps no answer`() = runTest {
        val known = Known(this, emptyMap())
        known.servers.value = connecting
        known.bind.value = bound
        runCurrent()
        assertEquals(LiveTvOffer(hasLiveTv = false, decided = true), known.offer)
        assertEquals(emptyMap(), known.records)
    }

    @Test
    fun `the last profiles answer is neither offered nor kept for the next one before its bind starts`() = runTest {
        val known = Known(this, emptyMap())
        known.servers.value = withLiveTv
        known.bind.value = bound
        runCurrent()

        known.profile.value = "guest"
        runCurrent()
        assertEquals(LiveTvOffer(hasLiveTv = false, decided = false), known.offer)
        assertEquals(mapOf("kids" to true), known.records)
    }

    @Test
    fun `another profile starts from its own answer not the last ones`() = runTest {
        val known = Known(this, mapOf("kids" to true))
        known.servers.value = withLiveTv
        known.bind.value = bound
        runCurrent()

        // The switch starts the new profile's bind before anything else sees it.
        known.bind.value = binding
        known.profile.value = "guest"
        runCurrent()
        assertEquals(false, known.offer.decided)

        known.profile.value = "kids"
        runCurrent()
        assertEquals(LiveTvOffer(hasLiveTv = true, decided = true), known.offer)
    }
}
