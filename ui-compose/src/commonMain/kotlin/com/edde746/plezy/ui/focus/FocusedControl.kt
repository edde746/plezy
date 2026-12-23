package com.edde746.plezy.ui.focus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement

/**
 * The focused control inside an element marked with [focusedControl]: [entered] once focus has first come inside it,
 * [rect] the control's bounds in the element's coordinates (null while the focus is elsewhere).
 */
internal class FocusedControl {
    var entered by mutableStateOf(false)
    var target: FocusTargetModifierNode? = null

    fun rect(): Rect? = target?.getFocusedRect()
}

/** Follows the focus inside this element for [control]: a focus group (a focus target that never takes focus itself). */
internal fun Modifier.focusedControl(control: FocusedControl): Modifier = this then FocusedControlElement(control)

private data class FocusedControlElement(val control: FocusedControl) : ModifierNodeElement<FocusedControlNode>() {
    override fun create() = FocusedControlNode(control)

    override fun update(node: FocusedControlNode) {
        node.control.target = null
        node.control = control
        control.target = node.target
    }
}

private class FocusedControlNode(var control: FocusedControl) : DelegatingNode() {
    val target = delegate(FocusTargetModifierNode(Focusability.Never) { _, current -> if (current.hasFocus) control.entered = true })

    override fun onAttach() {
        control.target = target
    }

    override fun onDetach() {
        control.target = null
    }
}
