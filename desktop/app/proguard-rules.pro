# ProGuard's rules for the release image (createReleaseDistributable), beside Compose's (Kotlin, Skiko, coroutines,
# kotlinx.serialization). ProGuard only shrinks (desktop/app/build.gradle.kts): names stay, and so do line numbers, so
# crash reports read as written.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*

# Plezy's own code, whole: it reaches much by name (FFM upcalls through MethodHandles, D-Bus interfaces), and the
# harness launcher, which runs on these jars, calls into all of it.
-keep class com.edde746.plezy.** { *; }
# kmp-kit's desktop-platform, whole for the same reasons: FFM upcalls, D-Bus interfaces and exported objects (MPRIS).
-keep class dev.edde746.desktop.** { *; }
# mpv-build's engine (mpv-engine-core and -desktop), whole: it finds its FFM upcalls (mpv's callbacks, the Wayland
# dispatcher) through MethodHandles by name. None of mpv-build's or kmp-kit's jars ships consumer rules; kmp-kit's
# trackers and compose-focus find nothing by name, and their serializers are kotlinx.serialization's, which Compose's
# rules keep.
-keep class dev.edde746.mpv.** { *; }
# compose-dcomp (the window), whole: its FFM upcalls bound by name, its main dispatcher factory
# (META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory) and the shims it checks for by reflection, as
# its jars' own rules (META-INF/proguard/, which ProGuard doesn't read) keep them.
-keep class dev.composedcomp.** { *; }
-keep class androidx.compose.ui.Actuals_desktopKt {
    public static kotlin.coroutines.CoroutineContext getPostDelayedDispatcher();
}
-keep class androidx.compose.foundation.text.input.internal.selection.ClipboardPasteState {
    public static final int $stable;
}
-keep class org.jetbrains.skia.** { *; }
-keep class org.jetbrains.skiko.Library {
    public static final org.jetbrains.skiko.Library INSTANCE;
    public void load();
}
# The shims replace Compose classes without the members only Compose's AWT paths call: their callers below are those
# paths' (scroll configs, clipboards, the undecorated window's resizer), which nothing reaches with the shims.
-dontwarn androidx.compose.foundation.gestures.DesktopScrollConfig
-dontwarn androidx.compose.foundation.gestures.LinuxGnomeConfig
-dontwarn androidx.compose.foundation.gestures.MacOSCocoaConfig
-dontwarn androidx.compose.foundation.gestures.WindowsWinUIConfig
-dontwarn androidx.compose.foundation.internal.AnnotatedStringTransferable
-dontwarn androidx.compose.foundation.internal.ClipboardUtils_desktopKt$readAnnotatedString$3
-dontwarn androidx.compose.ui.platform.AwtClipboardManager
-dontwarn androidx.compose.ui.platform.AwtPlatformClipboard
-dontwarn androidx.compose.ui.window.UndecoratedWindowResizer

# Fields that atomicfu's and the JDK's field updaters find by name.
-keepclassmembers class * {
    volatile <fields>;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ServiceLoader's implementations (META-INF/services), which ProGuard doesn't keep by itself.
-keep class * implements io.ktor.client.HttpClientEngineContainer
-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
-keep class * implements coil3.util.DecoderServiceLoaderTarget { *; }
-keep class * implements dev.whyoleg.cryptography.CryptographyProviderContainer { *; }

# The SQLite JDBC driver (java.sql.Driver's service), whose native library calls into its Java classes by name.
-keep class org.sqlite.** { *; }
# Sentry's Java SDK, which finds its integrations and serializers by name.
-keep class io.sentry.** { *; }
# dbus-java (Linux only: MPRIS, the portals, the Secret Service): its transports by service loader, its proxies and
# exported objects by reflection. Absent from the Windows image.
-keep class org.freedesktop.dbus.** { *; }
-dontwarn org.freedesktop.dbus.**
# JetBrains Runtime's API, bound to the runtime by name.
-keep class com.jetbrains.** { *; }

# MethodHandle.invokeExact's signature-polymorphic calls (FFM downcalls), which no library class declares.
-dontwarn java.lang.invoke.MethodHandle
# Optional providers OkHttp and cryptography-kotlin look for at run time; the app ships none of them.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
# OkHttp's GraalVM native-image feature.
-dontwarn com.oracle.svm.**
-dontwarn org.graalvm.**
