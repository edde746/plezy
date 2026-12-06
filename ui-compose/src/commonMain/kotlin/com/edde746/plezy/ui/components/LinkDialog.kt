package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.PlezyColors

/**
 * A `plezy://` link (an item's Show link, a profile's Show profile link) as a QR code and as text, with what opening it
 * does ([hint]), Close ([onDismiss]) and Copy, its main action and first focus (the link to the clipboard; [onCopied]
 * says so). A null [link] is still loading: the dialog shows at its size with a loading indicator in the code's place
 * and Copy disabled, and Copy takes focus as the link comes. The text keeps the room of its four lines whatever the
 * link's length, so the dialog keeps its size. Harness names [probe], `<probe>.qr` and `<probe>.loading`. [option] goes
 * under the hint (Show link's "Open as {profile}" switch).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LinkDialog(
    link: String?,
    hint: String,
    probe: String,
    onCopied: () -> Unit,
    onDismiss: () -> Unit,
    option: (@Composable () -> Unit)? = null,
) {
    val platform = LocalPlezyPlatform.current
    val copy = remember { FocusRequester() }
    var waiting by remember { mutableStateOf(link == null) }
    if (waiting && link != null) {
        LaunchedEffect(Unit) {
            // The enabled Copy is laid out a frame later.
            withFrameNanos { }
            copy.requestFocus()
            waiting = false
        }
    }
    ModalOverlay(T.deepLinks.dialogTitle, onDismiss, Modifier.layoutProbe(probe), initialFocus = copy) {
        // On a TV's short window the code and text scroll, so the actions keep their height.
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val size = qrSize()
            if (link == null) {
                Box(Modifier.size(size).layoutProbe("$probe.loading", reportsFocus = false), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else {
                QrCodeImage(link, T.deepLinks.dialogTitle, size, Modifier.layoutProbe("$probe.qr"))
            }
            val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("", Modifier.clearAndSetSemantics { }, style = style, minLines = LINK_LINES)
                if (link != null) {
                    SelectionContainer {
                        Text(link, style = style, color = PlezyColors.Text, textAlign = TextAlign.Center, maxLines = LINK_LINES, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Text(hint, style = MaterialTheme.typography.bodySmall, color = PlezyColors.TextMuted, textAlign = TextAlign.Center)
            option?.invoke()
        }
        OverlayActions(primary = copy) {
            PlezyButton(T.common.close, onDismiss)
            PlezyButton(T.deepLinks.copy, {
                if (link != null) {
                    platform.setClipboardText(link, sensitive = false)
                    onCopied()
                }
            }, Modifier.focusRequester(copy), style = ButtonStyle.PRIMARY, icon = PlezyIcons.ContentCopy, enabled = link != null)
        }
    }
}

/** The lines a link's text shows, and always takes the room of. */
private const val LINK_LINES = 4
