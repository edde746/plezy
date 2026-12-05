package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.edde746.plezy.presentation.browse.SortMenu
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.menu.vector
import com.edde746.plezy.ui.probe.layoutProbe

/**
 * The sort control of every page that sorts (Libraries' Browse, a hub's View all, an Explore shelf's View all), from
 * its [SortMenu]: a dropdown chip naming the order shown after its direction's arrow (the sort icon while none is
 * shown), heard as the menu's spoken label ("Sort By: Title, Ascending"); where the row gives it no room for the name
 * ([label] false) a round chip of the arrow alone, its tooltip the spoken label. It opens the menu's rows as a
 * [ChoiceMenu] titled Sort (a dropdown at the chip, a sheet on TV), [onPick] taking a row's index. Harness names: the
 * chip [probe], each row `[rows].<name>` ([com.edde746.plezy.presentation.browse.SortRow.name]).
 */
@Composable
fun SortChip(menu: SortMenu, onPick: (Int) -> Unit, probe: String, rows: String, modifier: Modifier = Modifier, label: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    val shown = menu.shown
    val icon = when {
        shown == null -> PlezyIcons.Sort
        menu.shownDescending -> PlezyIcons.ArrowDownward
        else -> PlezyIcons.ArrowUpward
    }
    val choices = remember(menu, rows) {
        menu.rows.map { MenuChoice(it.label, it.selected, icon = it.icon?.vector, heading = it.heading, probe = "$rows.${it.name}") }
    }
    Box {
        PlezyChip(
            if (label) menu.label else "",
            selected = false,
            onClick = { open = true },
            modifier = modifier.semantics { contentDescription = menu.spoken }.layoutProbe(probe),
            dropdown = true,
            leadingIcon = icon,
            tooltip = menu.spoken.takeIf { !label },
        )
        ChoiceMenu(expanded = open, onDismiss = { open = false }, title = T.libraries.sort, choices = choices, onPick = onPick, probe = probe)
    }
}
