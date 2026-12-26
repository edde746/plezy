@file:OptIn(ExperimentalFoundationApi::class)

package com.edde746.plezy.ui.libraries

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.edde746.plezy.model.FilterEditorKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.LibraryFilter
import com.edde746.plezy.model.LibraryFilterOperator
import com.edde746.plezy.model.MediaFilter
import com.edde746.plezy.model.MediaFilterValue
import com.edde746.plezy.presentation.libraries.BrowseUiState
import com.edde746.plezy.presentation.libraries.HeldLibraries
import com.edde746.plezy.presentation.libraries.LibrariesUiState
import com.edde746.plezy.presentation.libraries.LibraryBrowseStore
import com.edde746.plezy.presentation.libraries.LibraryListEntry
import com.edde746.plezy.presentation.libraries.RELATIVE_DATE_WINDOWS
import com.edde746.plezy.presentation.libraries.booleanFilterState
import com.edde746.plezy.presentation.libraries.filterFieldSummary
import com.edde746.plezy.presentation.libraries.foldedFilterValue
import com.edde746.plezy.presentation.libraries.isFilterExcluded
import com.edde746.plezy.presentation.libraries.numberBound
import com.edde746.plezy.presentation.libraries.relativeDateLabel
import com.edde746.plezy.presentation.libraries.selectedFilterValues
import com.edde746.plezy.presentation.libraries.textMatchLabel
import com.edde746.plezy.presentation.libraries.textMatchModes
import com.edde746.plezy.presentation.libraries.toggleFilterValue
import com.edde746.plezy.presentation.libraries.withBooleanFilter
import com.edde746.plezy.presentation.libraries.withDateWindow
import com.edde746.plezy.presentation.libraries.withFilterExcluded
import com.edde746.plezy.presentation.libraries.withNumberRange
import com.edde746.plezy.presentation.libraries.withTextMatch
import com.edde746.plezy.model.clausesFor
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.LocalWindowLayout
import dev.edde746.focus.OnTextChange
import com.edde746.plezy.ui.focus.rememberKeyboardOnSelect
import dev.edde746.focus.remoteLeavesField
import com.edde746.plezy.ui.components.MoreFooter
import com.edde746.plezy.ui.components.BooleanFilterRow
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.FilterFieldRow
import com.edde746.plezy.ui.components.OverlayActions
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.IconButtonStyle
import com.edde746.plezy.ui.components.PlezyChip
import com.edde746.plezy.ui.components.ItemMenuEntry
import com.edde746.plezy.ui.components.ItemMenuSection
import com.edde746.plezy.ui.components.PlezyIconButton
import com.edde746.plezy.ui.components.PlezySheet
import com.edde746.plezy.ui.components.SectionedItemMenu
import com.edde746.plezy.ui.components.RowSwitch
import com.edde746.plezy.ui.components.SCROLL_EDGE_FADE
import com.edde746.plezy.ui.components.SheetOption
import com.edde746.plezy.ui.components.directionKey
import com.edde746.plezy.ui.components.hidesRowsAbove
import com.edde746.plezy.ui.components.hidesRowsBelow
import com.edde746.plezy.ui.components.scrollEdgeFades
import com.edde746.plezy.ui.focus.StayInViewSpec
import com.edde746.plezy.ui.focus.focusReach
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors

/**
 * The library chip, first in the filter row: the selected library's name with its kind's icon where [icon]. It opens the
 * visible libraries under their servers' headers as the setting says, the selected one checked, as a menu
 * ([SectionedItemMenu]). Harness names: the chip `libraries.picker`, its entries `libraries.pick.<title>`.
 */
@Composable
internal fun LibraryPicker(
    state: LibrariesUiState,
    onLibrary: (String) -> Unit,
    icon: Boolean = true,
) {
    val selected = state.selected
    if (state.entries.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        PlezyChip(
            selected?.title ?: T.libraries.title,
            selected = false,
            onClick = { open = true },
            leadingIcon = selected?.let { libraryIcon(it.kind) }.takeIf { icon },
            dropdown = true,
            contentLabel = selected != null,
            modifier = Modifier.layoutProbe("libraries.picker"),
        )
        SectionedItemMenu(open, onDismiss = { open = false }, sections = librarySections(state.entries, selected?.globalKey, onLibrary), probe = "libraries.pick", title = T.libraries.selectLibrary)
    }
}

/**
 * The library switcher a hold on the phone bar's Libraries item opens while [held] (the bar's [HeldLibraries]): the
 * library chip's list as a bottom sheet, the library Libraries shows checked. A pick goes to [onLibrary]; it, a tap
 * outside and Back close it ([onDismiss]). Harness names: the sheet `libraries.held.sheet`, its entries
 * `libraries.held.<title>`.
 */
@Composable
internal fun HeldLibrariesSheet(held: HeldLibraries?, onLibrary: (String) -> Unit, onDismiss: () -> Unit) {
    // The list as it opened stays through the sheet's exit.
    var shown by remember { mutableStateOf(held) }
    if (held != null) shown = held
    val list = shown ?: return
    SectionedItemMenu(held != null, onDismiss, librarySections(list.entries, list.shown, onLibrary), probe = "libraries.held", title = T.libraries.selectLibrary, media = true)
}

/** A library list's [entries] as menu sections, one per server header, the [selected] library checked. */
private fun librarySections(entries: List<LibraryListEntry>, selected: String?, onLibrary: (String) -> Unit): List<ItemMenuSection> = buildList {
    var title: String? = null
    val rows = mutableListOf<ItemMenuEntry>()
    fun flush() {
        if (rows.isNotEmpty() || title != null) add(ItemMenuSection(title, rows.toList()))
        rows.clear()
    }
    for (entry in entries) {
        when (entry) {
            is LibraryListEntry.Header -> {
                flush()
                title = entry.serverName
            }
            is LibraryListEntry.Row -> rows += ItemMenuEntry(
                entry.library.title,
                probe = entry.library.title,
                selected = entry.library.globalKey == selected,
                icon = libraryIcon(entry.library.kind),
                contentLabel = true,
                detail = entry.library.serverName.takeIf { entry.showServerName },
            ) { onLibrary(entry.library.globalKey) }
        }
    }
    flush()
}

/**
 * Browse's filters as a sheet. Filter edits are staged and committed once as the sheet closes; on touch screens the
 * pages end with Cancel, which drops them, and Apply (harness names `libraries.filters.cancel`,
 * `libraries.filters.apply`), a swipe down still committing them. A focused row already on screen and clear of the
 * page's fades doesn't scroll the page ([StayInViewSpec]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrowseOptionsSheet(browse: LibraryBrowseStore, onDismiss: () -> Unit) {
    val state by browse.state.collectAsState()
    var staged by remember { mutableStateOf(state.selectedFilters) }
    var field by remember { mutableStateOf<MediaFilter?>(null) }
    val libraryKey = remember { browse.libraryKey }
    val close = {
        browse.applyFilters(staged, libraryKey)
        onDismiss()
    }
    val back: () -> Unit = if (field != null) ({ field = null }) else close
    val title = field?.title ?: T.libraries.filters
    val touch = LocalWindowLayout.current.formFactor == FormFactor.HANDHELD
    // The header as one row: Back (on a field's page), then the title. A partial sheet
    // closes by its drag handle, a swipe down, the scrim or Back; a docked panel adds its close button to this row.
    PlezySheet(
        onDismiss = close,
        onBack = back,
        label = title,
        probe = "libraries.optionsSheet",
        header = {
            if (back !== close) {
                PlezyIconButton(PlezyIcons.ArrowBack, T.common.back, onClick = back, style = IconButtonStyle.PLAIN, modifier = Modifier.layoutProbe("libraries.sheet.back"))
            }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        },
    ) {
        // Each page scrolls itself: the sheet doesn't. Fades over its top and bottom while it holds more there, past its
        // padding.
        val scroll = rememberScrollState()
        val reach = LocalPlezyDimens.current.focusReach
        val reachPx = with(LocalDensity.current) { reach.roundToPx() }
        val platformScroll = LocalBringIntoViewSpec.current
        val fade = with(LocalDensity.current) { SCROLL_EDGE_FADE.toPx() }
        val stayInView = remember(platformScroll, fade) { StayInViewSpec(platformScroll, before = fade, after = fade) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides stayInView) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .scrollEdgeFades({ scroll.hidesRowsAbove(reachPx) }, { scroll.hidesRowsBelow(reachPx) })
                    .verticalScroll(scroll)
                    .padding(vertical = reach),
            ) {
                FiltersEditor(browse, state, staged, field, onStaged = { staged = it }, onField = { field = it })
            }
        }
        if (touch) {
            OverlayActions {
                PlezyButton(T.common.cancel, onDismiss, Modifier.layoutProbe("libraries.filters.cancel"), style = ButtonStyle.TEXT)
                PlezyButton(T.common.apply, close, Modifier.layoutProbe("libraries.filters.apply"), style = ButtonStyle.PRIMARY)
            }
        }
    }
}

/**
 * The desktop filters popup's content at its chip, 380 wide and at most 560 tall: the header (Back on a field's page,
 * else the filter icon; the title; Close) over the editor. Edits are staged and committed once, as the popup closes
 * by any route.
 */
@Composable
internal fun FiltersMenu(browse: LibraryBrowseStore, close: () -> Unit) {
    val state by browse.state.collectAsState()
    var staged by remember { mutableStateOf(state.selectedFilters) }
    var field by remember { mutableStateOf<MediaFilter?>(null) }
    val libraryKey = remember { browse.libraryKey }
    val latest by rememberUpdatedState(staged)
    DisposableEffect(browse) { onDispose { browse.applyFilters(latest, libraryKey) } }
    Column(Modifier.width(380.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (field != null) {
                PlezyIconButton(PlezyIcons.ArrowBack, T.common.back, onClick = { field = null }, style = IconButtonStyle.PLAIN, modifier = Modifier.layoutProbe("libraries.sheet.back"))
            } else {
                Icon(PlezyIcons.FilterAlt, contentDescription = null, Modifier.padding(horizontal = 12.dp).size(20.dp))
            }
            Text(field?.title ?: T.libraries.filters, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            PlezyIconButton(PlezyIcons.Close, T.common.close, onClick = close, style = IconButtonStyle.PLAIN, modifier = Modifier.layoutProbe("libraries.sheet.close"))
        }
        FiltersEditor(browse, state, staged, field, onStaged = { staged = it }, onField = { field = it })
    }
}

/**
 * The filter editor: the fields (yes/no ones as Any/Yes/No in place), each other field a page of its values. A page
 * opens with focus on its first entry (a value list then on its chosen value, [ValuePage]); back from it, on its field's
 * row.
 */
@Composable
private fun ColumnScope.FiltersEditor(
    browse: LibraryBrowseStore,
    state: BrowseUiState,
    staged: List<LibraryFilter>,
    field: MediaFilter?,
    onStaged: (List<LibraryFilter>) -> Unit,
    onField: (MediaFilter?) -> Unit,
) {
    val serverId = browse.serverId
    val rows = remember { HashMap<String, FocusRequester>() }
    var opened by remember { mutableStateOf<String?>(null) }
    if (field == null) {
        LaunchedEffect(Unit) {
            val row = opened?.let(rows::get) ?: return@LaunchedEffect
            opened = null
            // The row is laid out by the next frame.
            withFrameNanos { }
            row.requestFocus()
        }
        if (staged.isNotEmpty()) SheetOption(T.libraries.clearAll, onClick = { onStaged(emptyList()) }, icon = PlezyIcons.ClearAll, choice = false, modifier = Modifier.layoutProbe("libraries.filters.clear"))
        // Jellyfin's and Emby's fields still on their way (the chip shows from the start).
        if (state.filtersPending && state.filters.isEmpty()) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        if (state.filtersFailed) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { MoreFooter(T.libraries.filtersLoadFailed, browse::retryFilters) }
        for (filter in state.filters) {
            if (filter.isBoolean) {
                BooleanFilterRow(
                    filter.title,
                    booleanFilterState(staged, filter.filter),
                    filter.supportsExclusion,
                    onChange = { onStaged(withBooleanFilter(staged, filter.filter, it)) },
                    modifier = Modifier.layoutProbe("libraries.filter.${filter.filter}"),
                )
            } else {
                key(filter.filter) {
                    val row = remember { FocusRequester() }
                    SideEffect { rows[filter.filter] = row }
                    FilterFieldRow(
                        filter.title,
                        filterFieldSummary(filter, staged, serverId, browse.libraryKey),
                        onClick = {
                            opened = filter.filter
                            onField(filter)
                        },
                        modifier = Modifier.focusRequester(row).layoutProbe("libraries.filter.${filter.filter}"),
                    )
                }
            }
        }
        return
    }
    val page = remember(field) { FocusRequester() }
    LaunchedEffect(field) {
        // The page is laid out by the next frame.
        withFrameNanos { }
        page.requestFocus()
    }
    Column(Modifier.fillMaxWidth().focusRequester(page).focusGroup()) {
        when (field.editorKind) {
            FilterEditorKind.VALUE_LIST -> ValuePage(browse, field, staged, onStaged)
            FilterEditorKind.NUMBER -> NumberPage(field, staged, onStaged)
            FilterEditorKind.DATE -> DatePage(field, staged, onStaged)
            else -> TextPage(field, staged, onStaged)
        }
    }
}

/** Exclude for a value list: one focus stop with its switch; Select turns it over, Left includes, Right excludes. */
@Composable
internal fun IncludeExcludeRow(excluded: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    SheetOption(
        T.libraries.advancedFilters.exclude,
        onClick = { onChange(!excluded) },
        choice = false,
        badge = { RowSwitch(excluded) },
        modifier = modifier.onPreviewKeyEvent { event -> directionKey(event)?.let { onChange(it); true } ?: false },
    )
}

/**
 * A value list: All, then Include/Exclude where the field can be negated, then the values (a search past 15). A list
 * can run to tens of thousands of values (a large library's actors), which the page can't lay out in time, so at most
 * [SHOWN_VALUES] of the values the search matches show, the picked ones always, and a line under them says how many
 * more the search finds.
 */
@Composable
private fun ColumnScope.ValuePage(browse: LibraryBrowseStore, field: MediaFilter, staged: List<LibraryFilter>, onStaged: (List<LibraryFilter>) -> Unit) {
    // Each value with the id it is picked by.
    var values by remember(field) { mutableStateOf<List<Pair<MediaFilterValue, String>>?>(null) }
    var failed by remember(field) { mutableStateOf(false) }
    var attempt by remember(field) { mutableIntStateOf(0) }
    val query = remember(field) { TextFieldState() }
    LaunchedEffect(field, attempt) {
        failed = false
        values = runCatching { browse.filterValues(field).map { it to browse.valueId(field, it) } }.onFailure { failed = true }.getOrNull()
    }
    val selected = selectedFilterValues(staged, field.filter)
    val excluded = isFilterExcluded(staged, field.filter)
    SheetOption(T.libraries.all, onClick = { onStaged(staged.filterNot { it.field == field.filter }) }, selected = selected.isEmpty())
    if (field.supportsExclusion) {
        IncludeExcludeRow(excluded, onChange = { onStaged(withFilterExcluded(staged, field.filter, it)) }, modifier = Modifier.layoutProbe("libraries.filter.exclude"))
    }
    val loaded = values
    when {
        failed -> SheetOption(T.errors.unableToLoad(field.title), onClick = { attempt++ }, choice = false, icon = PlezyIcons.Refresh)
        loaded == null -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> {
            if (loaded.size > 15) SearchField(query)
            val typed = query.text.toString()
            // Folded once, by the first letter typed.
            val folded = remember(loaded) { lazy(LazyThreadSafetyMode.NONE) { loaded.map { foldedFilterValue(it.first.title) } } }
            val matching = remember(loaded, typed) {
                if (typed.isEmpty()) return@remember loaded
                val needle = foldedFilterValue(typed)
                loaded.filterIndexed { index, _ -> needle in folded.value[index] }
            }
            val shown = if (matching.size <= SHOWN_VALUES) matching else matching.take(SHOWN_VALUES) + matching.drop(SHOWN_VALUES).filter { it.second in selected }
            if (shown.isEmpty()) Text(T.libraries.advancedFilters.noValues, color = PlezyColors.TextMuted, modifier = Modifier.padding(16.dp))
            // The page opens at the first selected value, which takes focus once, when the values come: not again as a
            // search hides and shows it.
            val firstSelected = shown.firstOrNull { it.second in selected }
            val bring = remember(field) { BringIntoViewRequester() }
            val chosen = remember(field) { FocusRequester() }
            var opened by remember(field) { mutableStateOf(false) }
            if (!opened) {
                LaunchedEffect(field) {
                    if (firstSelected != null) {
                        bring.bringIntoView()
                        chosen.requestFocus()
                    }
                    opened = true
                }
            }
            for (entry in shown) {
                val (value, id) = entry
                SheetOption(
                    value.title,
                    onClick = { onStaged(toggleFilterValue(staged, field.filter, id, exclude = excluded)) },
                    selected = id in selected,
                    contentLabel = true,
                    modifier = Modifier
                        .then(if (entry == firstSelected) Modifier.bringIntoViewRequester(bring).focusRequester(chosen) else Modifier)
                        .layoutProbe("libraries.value.${value.title}"),
                )
            }
            if (matching.size > shown.size) {
                Text(
                    T.libraries.advancedFilters.moreValues(matching.size - shown.size),
                    color = PlezyColors.TextMuted,
                    modifier = Modifier.padding(16.dp).layoutProbe("libraries.values.more"),
                )
            }
        }
    }
}

/** The most of a value list's matching values its page shows. */
private const val SHOWN_VALUES = 200

@Composable
private fun SearchField(query: TextFieldState) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp)
            .background(PlezyColors.Text.copy(alpha = 0.08f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PlezyIcons.Search, contentDescription = null, Modifier.size(20.dp), tint = PlezyColors.TextMuted)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.text.isEmpty()) Text(T.libraries.advancedFilters.searchValues, color = PlezyColors.TextMuted)
            FilterTextField(query, Modifier)
        }
    }
}

/** A number range: All, then From and To in the field's unit. */
@Composable
internal fun ColumnScope.NumberPage(field: MediaFilter, staged: List<LibraryFilter>, onStaged: (List<LibraryFilter>) -> Unit) {
    val unit = field.unit
    val from = remember(field) { TextFieldState(numberBound(staged, field.filter, LibraryFilterOperator.AT_LEAST, unit)?.toString().orEmpty()) }
    val to = remember(field) { TextFieldState(numberBound(staged, field.filter, LibraryFilterOperator.AT_MOST, unit)?.toString().orEmpty()) }
    val commit = { onStaged(withNumberRange(staged, field.filter, from.text.toString().toLongOrNull(), to.text.toString().toLongOrNull(), unit)) }
    OnTextChange(from) { commit() }
    OnTextChange(to) { commit() }
    SheetOption(T.libraries.all, onClick = { from.clearText(); to.clearText(); commit() }, selected = staged.clausesFor(field.filter).isEmpty())
    for ((label, value) in listOf(T.libraries.advancedFilters.from to from, T.libraries.advancedFilters.to to to)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = PlezyColors.Text, modifier = Modifier.width(80.dp))
            FilterTextField(
                value,
                Modifier.weight(1f).background(PlezyColors.Text.copy(alpha = 0.08f), RoundedCornerShape(8.dp)).padding(10.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                inputTransformation = {
                    val digits = asCharSequence().filter { it in '0'..'9' }
                    if (digits.length != length) replace(0, length, digits)
                },
            )
            unit.suffix?.let { Text(it, color = PlezyColors.TextMuted, modifier = Modifier.padding(start = 8.dp)) }
        }
    }
}

/** A date: All, the last 7/30/90 days and year, then older than each. One clause. */
@Composable
private fun ColumnScope.DatePage(field: MediaFilter, staged: List<LibraryFilter>, onStaged: (List<LibraryFilter>) -> Unit) {
    val clause = staged.clausesFor(field.filter).firstOrNull()
    SheetOption(T.libraries.all, onClick = { onStaged(withDateWindow(staged, field.filter, null, false)) }, selected = clause == null)
    for (older in listOf(false, true)) {
        for (window in RELATIVE_DATE_WINDOWS) {
            val op = if (older) LibraryFilterOperator.AT_MOST else LibraryFilterOperator.AT_LEAST
            SheetOption(
                relativeDateLabel(window, older),
                onClick = { onStaged(withDateWindow(staged, field.filter, window, older)) },
                selected = clause?.op == op && clause.values.firstOrNull() == window,
            )
        }
    }
}

/** Text: All first, the text, then the match modes the field supports. */
@Composable
private fun ColumnScope.TextPage(field: MediaFilter, staged: List<LibraryFilter>, onStaged: (List<LibraryFilter>) -> Unit) {
    val clause = staged.clausesFor(field.filter).firstOrNull()
    val text = remember(field) { TextFieldState(clause?.values?.firstOrNull().orEmpty()) }
    var mode by remember(field) { mutableStateOf(clause?.op ?: LibraryFilterOperator.IS) }
    OnTextChange(text) { onStaged(withTextMatch(staged, field.filter, it, mode)) }
    SheetOption(T.libraries.all, onClick = { text.clearText(); onStaged(withTextMatch(staged, field.filter, "", mode)) }, selected = clause == null)
    Box(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 8.dp).background(PlezyColors.Text.copy(alpha = 0.08f), RoundedCornerShape(12.dp)).padding(12.dp)) {
        if (text.text.isEmpty()) Text(T.libraries.advancedFilters.textHint, color = PlezyColors.TextMuted)
        FilterTextField(text, Modifier.fillMaxWidth())
    }
    for (op in textMatchModes(field)) {
        SheetOption(textMatchLabel(op), onClick = { mode = op; onStaged(withTextMatch(staged, field.filter, text.text.toString(), op)) }, selected = op == mode)
    }
}

/** A filter page's single-line text field: on TV its keyboard waits for Select and the arrows leave it. */
@Composable
private fun FilterTextField(
    state: TextFieldState,
    modifier: Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    inputTransformation: InputTransformation? = null,
) {
    val keyboard = rememberKeyboardOnSelect()
    BasicTextField(
        state = state,
        modifier = modifier.then(keyboard.modifier).remoteLeavesField(state, keyboard, inputTransformation),
        readOnly = keyboard.readOnly,
        inputTransformation = inputTransformation,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = PlezyColors.Text),
        keyboardOptions = keyboardOptions,
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(PlezyColors.Text),
    )
}
