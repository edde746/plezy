package com.edde746.plezy.desktop.linux

import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/** The desktop's notifications (`org.freedesktop.Notifications`). */
internal object LinuxNotifications {
    /** Shows [title] and [text] as long as the desktop does; without a session bus or its service it says so on stderr. */
    fun show(title: String, text: String) = try {
        DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
            bus.getRemoteObject("org.freedesktop.Notifications", "/org/freedesktop/Notifications", Notifications::class.java)
                .Notify("Plezy", UInt32(0), "plezy", title, text, emptyList(), emptyMap(), -1)
        }
        Unit
    } catch (e: DBusException) {
        System.err.println("plezy: no notification shown: ${e.message}")
    } catch (e: DBusExecutionException) {
        System.err.println("plezy: no notification shown: ${e.message}")
    }
}

/** The notification service: a [Notify] with a timeout of -1 stays as long as the desktop's own setting says. */
@Suppress("FunctionName")
@DBusInterfaceName("org.freedesktop.Notifications")
internal interface Notifications : DBusInterface {
    fun Notify(
        appName: String,
        replaces: UInt32,
        icon: String,
        summary: String,
        body: String,
        actions: List<String>,
        hints: Map<String, Variant<*>>,
        timeoutMillis: Int,
    ): UInt32
}
