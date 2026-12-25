package com.edde746.plezy.desktop.linux

import com.edde746.plezy.desktop.SystemAccessibility
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import kotlin.test.Test
import kotlin.test.assertEquals

class LinuxAccessibilityTest {
    private val appearance = "org.freedesktop.appearance"
    private val gnome = "org.gnome.desktop.interface"
    private val kde = "org.kde.kdeglobals.KDE"

    private fun of(vararg settings: Pair<String, Map<String, Variant<*>>>) = LinuxAccessibility.of(mapOf(*settings), gnome = true)

    @Test
    fun `nothing set asks for nothing`() {
        assertEquals(SystemAccessibility(), of())
    }

    @Test
    fun `the portals reduced motion decides over the desktops own keys`() {
        assertEquals(true, of(appearance to mapOf("reduced-motion" to Variant(UInt32(1)))).reducedMotion)
        val noPreference = of(appearance to mapOf("reduced-motion" to Variant(UInt32(0))), gnome to mapOf("enable-animations" to Variant(false)))
        assertEquals(false, noPreference.reducedMotion)
    }

    @Test
    fun `GNOME animations off reduce motion`() {
        assertEquals(true, of(gnome to mapOf("enable-animations" to Variant(false))).reducedMotion)
        assertEquals(false, of(gnome to mapOf("enable-animations" to Variant(true))).reducedMotion)
    }

    @Test
    fun `KDE animations at instant reduce motion`() {
        assertEquals(true, of(kde to mapOf("AnimationDurationFactor" to Variant("0"))).reducedMotion)
        assertEquals(false, of(kde to mapOf("AnimationDurationFactor" to Variant("0.5"))).reducedMotion)
    }

    @Test
    fun `GNOME text scaling is the text scale`() {
        assertEquals(1.5f, of(gnome to mapOf("text-scaling-factor" to Variant(1.5))).textScale)
    }

    @Test
    fun `the clock is GNOMEs in its own session alone`() {
        val twelveHours = mapOf(gnome to mapOf("clock-format" to Variant("12h")))
        assertEquals(false, LinuxAccessibility.of(twelveHours, gnome = true).clock24)
        assertEquals(true, of(gnome to mapOf("clock-format" to Variant("24h"))).clock24)
        assertEquals(null, LinuxAccessibility.of(twelveHours, gnome = false).clock24)
    }
}
