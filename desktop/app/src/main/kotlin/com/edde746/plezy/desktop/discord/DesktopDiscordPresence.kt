package com.edde746.plezy.desktop.discord

import com.edde746.plezy.desktop.desktopLog
import com.edde746.plezy.presentation.player.DiscordActivity
import com.edde746.plezy.presentation.player.DiscordRpc
import com.edde746.plezy.presentation.player.UpdateLimitingDiscordHost
import dev.edde746.desktop.discord.DiscordMessages
import dev.edde746.desktop.discord.DiscordPresence

/**
 * Discord's Rich Presence as the Discord application [applicationId], over the local Discord client's IPC (kmp-kit's
 * [DiscordPresence]): Plezy's activities in Discord's messages ([DiscordRpc]), at most 5 updates per 20 s and 1 s
 * apart, an activity equivalent to the shown one ([DiscordActivity.sameAs]) sending nothing. The kit keeps Discord's
 * limit, so Plezy's playbacks hand it every new activity ([UpdateLimitingDiscordHost]). Its thread starts with the
 * first activity; [close] takes the activity down.
 */
internal class DesktopDiscordPresence(applicationId: String) : UpdateLimitingDiscordHost, AutoCloseable {
    private val presence = DiscordPresence(
        messages = object : DiscordMessages<DiscordActivity> {
            override fun handshake() = DiscordRpc.handshake(applicationId)

            override fun setActivity(activity: DiscordActivity?, pid: Long, nonce: String) = DiscordRpc.setActivity(activity, pid, nonce)

            override fun isReady(payload: String) = DiscordRpc.isReady(payload)

            override fun errorOf(payload: String) = DiscordRpc.errorOf(payload)
        },
        equivalent = DiscordActivity::sameAs,
        log = desktopLog,
    )

    override fun publish(activity: DiscordActivity?) = presence.publish(activity)

    override fun close() = presence.close()
}
