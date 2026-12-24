# The harness build while the device tests instrument it (-Pplezy.testBuildType=harness); no shipped build has these.
# The test APK leaves out the classes the app has and calls the app's: what it calls stays as it is written.
# The instrumentation runner's tracing.
-keep class androidx.tracing.** { *; }
# The Kotlin runtime the tests and androidx.test call.
-keep class kotlin.jvm.internal.** { *; }
-keep class kotlin.jvm.functions.** { *; }
-keep class kotlin.io.CloseableKt { *; }
-keep class kotlin.text.Charsets { *; }
-keep class kotlin.LazyKt** { *; }
# The app's API the tests call (src/androidTest), not what native code reaches: that is what they check.
-keep class com.edde746.plezy.PlezyMpvEngine { public <init>(...); public long load(...); public void release(); }
-keep interface dev.edde746.mpv.engine.android.MpvEngineEvents { *; }
-keep class com.edde746.plezy.data.settings.DeviceSettings { public static ** Companion; }
-keep class com.edde746.plezy.data.settings.DeviceSettings$Companion { public ** getDEFAULT(); }
-keep class dev.edde746.mpv.engine.LoadRequest { <init>(...); }
-keep class dev.edde746.mpv.engine.PlaybackOptions { public static ** Companion; }
-keep class dev.edde746.mpv.engine.PlaybackOptions$Companion
-keep class com.edde746.plezy.playback.PlaybackOptionsKt { public static ** of(...); }
-keep class dev.edde746.mpv.engine.HardwareDecoder { public static ** ANDROID; }
