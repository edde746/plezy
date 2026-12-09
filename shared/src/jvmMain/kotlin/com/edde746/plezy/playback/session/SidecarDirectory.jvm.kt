package com.edde746.plezy.playback.session

import com.edde746.plezy.data.createPrivateDirectories
import com.edde746.plezy.data.desktopCacheDirectory
import kotlinx.io.files.Path

internal actual fun sidecarDirectory(): Path = Path(createPrivateDirectories(desktopCacheDirectory().resolve("subtitles")).toString())
