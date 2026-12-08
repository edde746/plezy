package com.edde746.plezy.playback.session

import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory

internal actual fun sidecarDirectory(): Path = Path(SystemTemporaryDirectory, "plezy-subtitles")
