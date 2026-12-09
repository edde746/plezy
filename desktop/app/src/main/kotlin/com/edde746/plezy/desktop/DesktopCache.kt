package com.edde746.plezy.desktop

import com.edde746.plezy.data.desktopCacheDirectory
import java.io.File

/** Where the desktop app caches artwork: `artwork` in [desktopCacheDirectory], a folder of this user's alone. */
internal fun desktopArtworkCacheDirectory(system: DesktopSystem = DesktopSystem(), home: String = System.getProperty("user.home")): File =
    desktopCacheDirectory(system.osName, system.env, home).resolve("artwork").toFile()
