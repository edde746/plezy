package com.edde746.plezy.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.downloads.FolderPicker
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.ui.app.AppContent
import com.edde746.plezy.ui.app.PlezyFrame
import com.edde746.plezy.ui.app.PlezyPlatform
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

/**
 * An app session started on [start], [content] of it in the app's frame in a window of [size], then [test] with the
 * probes placed. The session runs on the UI thread, as on the desktop (Main is Swing's event thread, where the navigation
 * display's screens make their lifecycles); its files are deleted with it.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.appSession(
    start: TopLevelDestination,
    size: () -> DpSize = { DpSize(1280.dp, 720.dp) },
    formFactor: FormFactor = FormFactor.DESKTOP,
    folderPicker: FolderPicker = NoFolderPicker,
    content: @Composable (AppSession) -> Unit = { AppContent(it) },
    test: ComposeUiTest.(AppSession, PlacedProbes) -> Unit,
) {
    TestMain.install(Dispatchers.Swing)
    SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    val directory = Files.createTempDirectory("app-session").toFile()
    try {
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val platform = object : PlezyPlatform by TestDesktop(directory.path, folderPicker) {
                override val formFactor = formFactor
            }
            val app = runOnUiThread { AppSession(boot.graph, platform, start) }
            try {
                val placed = PlacedProbes()
                setContent {
                    CompositionLocalProvider(LocalLayoutProbe provides placed) {
                        PlezyFrame(boot.graph, platform, appearance = null, Modifier.size(size())) { content(app) }
                    }
                }
                test(app, placed)
            } finally {
                mainClock.autoAdvance = true
                runOnUiThread { app.close() }
            }
        }
    } finally {
        TestMain.install()
        directory.deleteRecursively()
    }
}

/** The probes placed now, by name, each with where, and the one that has focus. */
internal class PlacedProbes private constructor(private val placed: ConcurrentHashMap<String, Rect>) : LayoutProbe, Map<String, Rect> by placed {
    constructor() : this(ConcurrentHashMap())

    @Volatile
    var focused: String? = null
        private set

    override fun place(name: String, bounds: Rect?) {
        if (bounds == null) placed.remove(name) else placed[name] = bounds
    }

    override fun focus(name: String, focused: Boolean) {
        if (focused) this.focused = name else if (this.focused == name) this.focused = null
    }
}
