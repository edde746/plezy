package com.edde746.plezy.desktop.linux

import com.edde746.plezy.desktop.SystemAccessibility
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/**
 * The desktop's accessibility settings ([SystemAccessibility]) as the desktop portal's settings
 * (`org.freedesktop.portal.Settings`, which a Flatpak may read too) have them. No screen reader can use the app on
 * Linux (Compose has no AT-SPI bridge), so none is reported. Call off the UI thread: it waits for the portal.
 */
internal object LinuxAccessibility {
    private const val APPEARANCE = "org.freedesktop.appearance"
    private const val GNOME = "org.gnome.desktop.interface"
    private const val KDE = "org.kde.kdeglobals.KDE"

    /** The settings, or none asked for when there is no session bus or no portal on it (said on stderr). */
    fun read(): SystemAccessibility = try {
        DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
            val settings = bus.getRemoteObject("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", PortalSettings::class.java)
            of(settings.ReadAll(listOf(APPEARANCE, GNOME, KDE)), gnome = "GNOME" in System.getenv("XDG_CURRENT_DESKTOP").orEmpty().split(':'))
        }
    } catch (e: DBusException) {
        System.err.println("plezy: the desktop's accessibility settings couldn't be read: ${e.message}")
        SystemAccessibility()
    } catch (e: DBusExecutionException) {
        System.err.println("plezy: the desktop's accessibility settings couldn't be read: ${e.message}")
        SystemAccessibility()
    }

    /**
     * The settings in the portal's [settings] (namespace → key → value):
     * - less motion: the portal's own `reduced-motion` where the desktop gives it; else GNOME's `enable-animations`
     *   off (KDE Plasma keeps it in step with its own); else KDE Plasma's animation speed at instant
     *   (`AnimationDurationFactor` 0);
     * - the text scale: GNOME's `text-scaling-factor`;
     * - the clock: GNOME's `clock-format` in a [gnome] session (other desktops' portals give its default, unused).
     */
    internal fun of(settings: Map<String, Map<String, Variant<*>>>, gnome: Boolean): SystemAccessibility {
        fun value(namespace: String, key: String): Any? = settings[namespace]?.get(key)?.value
        val reducedMotion = (value(APPEARANCE, "reduced-motion") as? UInt32)?.let { it.toInt() == 1 }
            ?: (value(GNOME, "enable-animations") as? Boolean)?.not()
            ?: (value(KDE, "AnimationDurationFactor") as? String)?.toDoubleOrNull()?.let { it == 0.0 }
            ?: false
        val textScale = (value(GNOME, "text-scaling-factor") as? Double)?.toFloat()
        val clock24 = if (gnome) (value(GNOME, "clock-format") as? String)?.let { it == "24h" } else null
        return SystemAccessibility(reducedMotion = reducedMotion, textScale = textScale ?: 1f, clock24 = clock24)
    }
}

/** The desktop portal's settings: [ReadAll] the keys of the namespaces asked for. */
@Suppress("FunctionName")
@DBusInterfaceName("org.freedesktop.portal.Settings")
internal interface PortalSettings : DBusInterface {
    fun ReadAll(namespaces: List<String>): Map<String, Map<String, Variant<*>>>
}
