package com.edde746.plezy.app

/** The platforms the apps run on, as the notices and reports name them. */
object DevicePlatform {
    const val IOS: String = "ios"
    const val IPADOS: String = "ipados"
    const val MACOS: String = "macos"
    const val TVOS: String = "tvos"
    const val ANDROID: String = "android"
    const val ANDROID_TV: String = "android_tv"
    const val WINDOWS: String = "windows"
    const val LINUX: String = "linux"

    internal fun supportsTvInterfaceScale(os: String): Boolean = os == ANDROID_TV || os == TVOS
}
