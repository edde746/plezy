package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/** A sync rule's symbol: a playlist's by what it holds, as its server types it. */
class SyncRuleIconTest {
    private fun playlist(backend: BackendKind, field: String, type: String) =
        testMediaItem("pl", MediaKind.PLAYLIST, "srv", backend).copy(raw = JsonObject(mapOf(field to JsonPrimitive(type))))

    @Test
    fun anAudioPlaylistIsAMusicPlaylist() {
        assertEquals(SyncRuleIcon.MUSIC_PLAYLIST, syncRuleIcon(SyncRuleTarget.PLAYLIST, playlist(BackendKind.PLEX, "playlistType", "audio")))
        assertEquals(SyncRuleIcon.MUSIC_PLAYLIST, syncRuleIcon(SyncRuleTarget.PLAYLIST, playlist(BackendKind.JELLYFIN, "MediaType", "Audio")))
    }

    @Test
    fun aVideoPlaylistAndOneNotLoadedYetAreVideoPlaylists() {
        assertEquals(SyncRuleIcon.PLAYLIST, syncRuleIcon(SyncRuleTarget.PLAYLIST, playlist(BackendKind.PLEX, "playlistType", "video")))
        assertEquals(SyncRuleIcon.PLAYLIST, syncRuleIcon(SyncRuleTarget.PLAYLIST, playlist(BackendKind.JELLYFIN, "MediaType", "Video")))
        assertEquals(SyncRuleIcon.PLAYLIST, syncRuleIcon(SyncRuleTarget.PLAYLIST, null))
    }

    @Test
    fun showsSeasonsAndCollectionsKeepTheirSymbols() {
        assertEquals(SyncRuleIcon.SHOW, syncRuleIcon(SyncRuleTarget.SEASON, null))
        assertEquals(SyncRuleIcon.COLLECTION, syncRuleIcon(SyncRuleTarget.COLLECTION, null))
    }
}
