package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.MultiServerState
import com.edde746.plezy.servers.NamedServer
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals

/** A sync rule's server line status: offline whenever the server can't be reached, not available only online. */
class SyncRuleServerStatusTest {
    private val srv = ServerId("srv")
    private val other = ServerId("other")

    @Test
    fun theProfilesServerOnlineIsAvailable() {
        val state = MultiServerState(serverIds = listOf(srv), onlineServerIds = listOf(srv))
        assertEquals(T.downloads.syncRuleAvailable, syncRuleServerStatus(srv, state, offline = false))
    }

    @Test
    fun theAppOfflineSaysOfflineForAServerItHasNoClientFor() {
        assertEquals(T.downloads.syncRuleOffline, syncRuleServerStatus(srv, MultiServerState(), offline = true))
    }

    @Test
    fun aServerTheProfileHasButCannotReachIsOffline() {
        val connectedUnreachable = MultiServerState(serverIds = listOf(srv, other), onlineServerIds = listOf(other))
        assertEquals(T.downloads.syncRuleOffline, syncRuleServerStatus(srv, connectedUnreachable, offline = false))
        val expectedOnly = MultiServerState(serverIds = listOf(other), onlineServerIds = listOf(other), expectedServerIds = listOf(srv, other))
        assertEquals(T.downloads.syncRuleOffline, syncRuleServerStatus(srv, expectedOnly, offline = false))
    }

    @Test
    fun onlineAServerTheProfileDoesNotHaveIsNotAvailableForIt() {
        val state = MultiServerState(serverIds = listOf(other), onlineServerIds = listOf(other), expectedServerIds = listOf(other))
        assertEquals(T.downloads.syncRuleNotAvailableForProfile, syncRuleServerStatus(srv, state, offline = false))
    }

    @Test
    fun aRefusalWinsOverReachability() {
        val state = MultiServerState(
            serverIds = listOf(srv, other),
            authErrorServers = listOf(NamedServer(srv, "Srv")),
            accessDeniedServers = listOf(NamedServer(other, "Other")),
        )
        assertEquals(T.downloads.syncRuleSignInRequired, syncRuleServerStatus(srv, state, offline = true))
        assertEquals(T.downloads.syncRuleAccessDenied, syncRuleServerStatus(other, state, offline = false))
    }

    @Test
    fun aRuleThatFailedOnItsOnlineServerSaysWhy() {
        val gone = MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "not found", statusCode = 404)
        val online = MultiServerState(serverIds = listOf(srv), onlineServerIds = listOf(srv))
        assertEquals(T.downloads.syncRuleFailed(reason = T.errors.reasonNotFound), syncRuleServerStatus(srv, online, offline = false, gone))
        assertEquals(T.downloads.syncRuleOffline, syncRuleServerStatus(srv, MultiServerState(serverIds = listOf(srv)), offline = false, gone))
    }
}
