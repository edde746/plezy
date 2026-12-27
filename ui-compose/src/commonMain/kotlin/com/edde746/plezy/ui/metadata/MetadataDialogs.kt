package com.edde746.plezy.ui.metadata

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.DatePickerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.edde746.plezy.presentation.metadata.EditorDialog
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.metadata.QuickTagStore
import com.edde746.plezy.presentation.metadata.TagEditStore
import com.edde746.plezy.presentation.metadata.TagEditUiState
import com.edde746.plezy.presentation.settings.civilDate
import com.edde746.plezy.ui.adaptive.LocalWindowLayout
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.GroupRow
import com.edde746.plezy.ui.components.ModalOverlay
import com.edde746.plezy.ui.components.OverlayActions
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.PlezyChip
import com.edde746.plezy.ui.components.PlezyIconButton
import com.edde746.plezy.ui.components.PlezySheet
import com.edde746.plezy.ui.components.SheetOption
import com.edde746.plezy.ui.components.groupShape
import dev.edde746.focus.inViewAboveKeyboard
import com.edde746.plezy.ui.focus.rememberKeyboardOnSelect
import dev.edde746.focus.remoteLeavesField
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.strings.InterfaceLocale
import java.util.Locale
import kotlin.math.floor

/**
 * The release date's picker, 1800 to 2200, on the field's day (else today's month); Save stores the picked day. The
 * card leaves its margin to Material's picker, which needs 360 dp for its week, so a phone shows all seven days; in a
 * window too short for it (a phone in landscape) the card scrolls as a whole.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun DateDialog(dialog: EditorDialog.Date, onSave: (Int, Int, Int) -> Unit, onCancel: () -> Unit) {
    val initial = if (dialog.year != null && dialog.month != null && dialog.day != null) {
        epochDay(dialog.year!!, dialog.month!!, dialog.day!!) * MILLIS_PER_DAY
    } else {
        null
    }
    // In the app's language, not the device's: the picker's headline takes the device's from the picker.
    val locale = remember { Locale.forLanguageTag(InterfaceLocale.tag.value) }
    val picker = remember { DatePickerState(locale, initial, yearRange = 1800..2200) }
    val formatter = remember { FormatterIn(locale, DatePickerDefaults.dateFormatter()) }
    val saveFocus = remember { FocusRequester() }
    // TV's panel keeps its own margin. The remote can't leave the picker's month for the buttons under it (Down pages
    // to the next month): there the dialog opens on Save, the panel scrolled to it, and Up goes into the month.
    val tv = LocalWindowLayout.current.formFactor == FormFactor.TV
    ModalOverlay(title = null, onDismiss = onCancel, initialFocus = saveFocus.takeIf { tv }, maxWidth = 360.dp, padded = false) {
        // Android TV pivots a focused element to 30 % of its row: Up from Save onto the month's last row would scroll
        // the months half a page. In the picker focus moves the months by whole pages only, past the grid's edge.
        CompositionLocalProvider(LocalBringIntoViewSpec provides WholePages) {
            DatePicker(
                picker,
                Modifier.layoutProbe("metadata.date.picker"),
                dateFormatter = formatter,
                title = { Text(dialog.title, Modifier.padding(start = 24.dp, top = 16.dp)) },
                colors = DatePickerDefaults.colors(containerColor = Color.Transparent),
            )
        }
        OverlayActions(if (tv) Modifier else Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp), primary = saveFocus) {
            PlezyButton(dialog.cancelLabel, onCancel, Modifier.layoutProbe("metadata.date.cancel"), style = ButtonStyle.TEXT)
            PlezyButton(
                dialog.saveLabel,
                {
                    picker.selectedDateMillis?.let { millis ->
                        val (y, m, d) = civilDate(Math.floorDiv(millis, MILLIS_PER_DAY))
                        onSave(y, m, d)
                    }
                },
                Modifier.focusRequester(saveFocus).layoutProbe("metadata.date.save"),
                style = ButtonStyle.PRIMARY,
                enabled = picker.selectedDateMillis != null,
            )
        }
    }
}

/** [formatter] in [locale], whichever one it is asked for. */
@OptIn(ExperimentalMaterial3Api::class)
private class FormatterIn(private val locale: Locale, private val formatter: DatePickerFormatter) : DatePickerFormatter {
    override fun formatMonthYear(monthMillis: Long?, locale: Locale): String? = formatter.formatMonthYear(monthMillis, this.locale)

    override fun formatDate(dateMillis: Long?, locale: Locale, forContentDescription: Boolean): String? =
        formatter.formatDate(dateMillis, this.locale, forContentDescription)
}

/**
 * Scrolling that keeps a pager-like row on whole pages: an element in view stays; one past the view's edge brings in
 * the page it is on (the view's size from where the view is), or, partly in view, comes just inside the edge.
 */
@OptIn(ExperimentalFoundationApi::class)
private object WholePages : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset >= 0f && offset + size <= containerSize -> 0f
        offset >= containerSize || offset + size <= 0f -> floor(offset / containerSize) * containerSize
        offset < 0f -> offset
        else -> offset + size - containerSize
    }
}

/**
 * A choice's options as a sheet of options (a side panel on TV), the selected one checked and focused; Back or the
 * scrim cancels. Harness names `metadata.choice.<index>`.
 */
@Composable
internal fun ChoiceDialog(dialog: EditorDialog.Choice, onChoose: (String) -> Unit, onCancel: () -> Unit) {
    val selected = remember { FocusRequester() }
    val selectedIndex = dialog.options.indexOfFirst { it.value == dialog.selected }
    PlezySheet(onDismiss = onCancel, title = dialog.title, initialFocus = if (selectedIndex >= 0) selected else null, probe = "metadata.choice") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            dialog.options.forEachIndexed { index, option ->
                SheetOption(
                    option.label,
                    onClick = { onChoose(option.value) },
                    modifier = (if (index == selectedIndex) Modifier.focusRequester(selected) else Modifier).layoutProbe("metadata.choice.$index"),
                    selected = index == selectedIndex,
                )
            }
        }
    }
}

/**
 * A tag list's dialog ([TagEditStore]): the "Add tag" field with its + button (Enter adds too), then, in an area of
 * one height from the first frame (on TV the panel's rest), a spinner while the tags load and then up to 12 suggestion
 * chips (at most 120 dp high) over the tags (a press removes one, focus back to the field); Cancel and Save, a spinner
 * in Save while [saving]. The field has focus as the dialog opens; on a touch screen its keyboard waits for a tap, so
 * the chips (the main action) stay in view and the dialog keeps its place until the user types. Down from the field
 * goes to the first chip while any shows; from the chips the D-pad moves on by direction, to the tags and the buttons.
 * Harness names `metadata.tags.<field|add|loading|chip.N|tag.N|cancel|save>`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditDialog(store: TagEditStore, onSave: () -> Unit, onCancel: () -> Unit, saving: Boolean = false) {
    val state by store.state.collectAsState()
    val tv = LocalWindowLayout.current.formFactor == FormFactor.TV
    val keyboard = rememberKeyboardOnSelect()
    val field = remember { FocusRequester() }
    val firstChip = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val text = remember { TextFieldState() }
    LaunchedEffect(text) {
        snapshotFlow { text.text.toString() }.collect(store::setQuery)
    }
    val add = {
        if (store.add(text.text.toString())) text.clearText()
        field.requestFocus()
    }
    ModalOverlay(title = state.title, onDismiss = onCancel, initialFocus = field, maxWidth = 440.dp) {
        OutlinedTextField(
            state = text,
            label = { Text(state.addTagLabel) },
            lineLimits = TextFieldLineLimits.SingleLine,
            readOnly = keyboard.readOnly,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, showKeyboardOnFocus = tv),
            onKeyboardAction = { add() },
            trailingIcon = { PlezyIconButton(PlezyIcons.Add, state.addTagLabel, { add() }, Modifier.layoutProbe("metadata.tags.add")) },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(field)
                .then(keyboard.modifier)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Enter, Key.NumPadEnter -> {
                            add()
                            true
                        }
                        // The chips are the main action here: Down lands on the first (most recent) one.
                        Key.DirectionDown -> if (store.state.value.suggestions.isNotEmpty()) {
                            firstChip.requestFocus()
                            true
                        } else {
                            focusManager.moveFocus(FocusDirection.Down)
                        }
                        else -> false
                    }
                }
                .remoteLeavesField(text, keyboard)
                .inViewAboveKeyboard()
                .layoutProbe("metadata.tags.field"),
        )
        // Weighted: in a window the keyboard has shortened, the area scrolls and the buttons keep their height.
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = tv).then(if (tv) Modifier else Modifier.height(TAG_AREA_HEIGHT)),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.loading) {
                Box(Modifier.fillMaxSize().layoutProbe("metadata.tags.loading"), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                }
            } else {
                TagLists(state, store, field, firstChip)
            }
        }
        OverlayActions(primary = saveFocus) {
            PlezyButton(state.cancelLabel, onCancel, Modifier.layoutProbe("metadata.tags.cancel"), style = ButtonStyle.TEXT)
            PlezyButton(state.saveLabel, onSave, Modifier.focusRequester(saveFocus).layoutProbe("metadata.tags.save"), style = ButtonStyle.PRIMARY, busy = saving)
        }
    }
}

/** The tag dialog's chips over its tags, scrolling together in the area left to them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagLists(state: TagEditUiState, store: TagEditStore, field: FocusRequester, firstChip: FocusRequester) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state.suggestions.isNotEmpty()) {
            FlowRow(
                Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.suggestions.forEachIndexed { index, suggestion ->
                    PlezyChip(
                        label = suggestion,
                        selected = false,
                        onClick = {
                            store.add(suggestion)
                            field.requestFocus()
                        },
                        modifier = (if (index == 0) Modifier.focusRequester(firstChip) else Modifier).layoutProbe("metadata.tags.chip.$index"),
                        leadingIcon = PlezyIcons.Add,
                        contentLabel = true,
                    )
                }
            }
        }
        if (state.tags.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                state.tags.forEachIndexed { index, tag ->
                    GroupRow(
                        title = tag,
                        onClick = {
                            store.remove(index)
                            field.requestFocus()
                        },
                        modifier = Modifier.layoutProbe("metadata.tags.tag.$index"),
                        shape = groupShape(index, state.tags.size),
                        trailing = { Icon(PlezyIcons.Close, contentDescription = null) },
                    )
                }
            }
        }
    }
}

/** The tag dialog's area for its chips and tags off TV: about three rows of chips and three tags. */
private val TAG_AREA_HEIGHT = 280.dp

/**
 * Quick Tag of an item's menu ([com.edde746.plezy.presentation.metadata.MetadataEditing.open]): the Label dialog at
 * once, loading in place; [onDone] once it is over.
 */
@Composable
fun QuickTagHost(store: QuickTagStore, onDone: () -> Unit) {
    val state by store.state.collectAsState()
    LaunchedEffect(state.done) { if (state.done) onDone() }
    if (!state.done) TagEditDialog(state.tags, onSave = store::save, onCancel = store::cancel, saving = state.saving)
}

private const val MILLIS_PER_DAY = 86_400_000L

/** Days since 1970-01-01 of a proleptic Gregorian date (the date picker's UTC midnight). */
internal fun epochDay(year: Int, month: Int, day: Int): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = Math.floorDiv(y, 400L)
    val yoe = y - era * 400
    val mp = (month + 9) % 12
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}
