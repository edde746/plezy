pluginManagement {
    includeBuild("gradle/build-logic")
    repositories {
        // dev.edde746's plugins (kmp-kit, mpv-build) come only from their Maven repository, markers dev.edde746.<id>.
        exclusiveContent {
            forRepository { maven("https://maven.edde746.dev/") }
            filter { includeGroupByRegex("""dev\.edde746(\..+)?""") }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Provisions the JDK toolchains a host lacks: 27 (shared, dev, ui-compose) and 25 (the
    // desktop modules; Temurin, Microsoft's OpenJDK on Windows arm64).
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        // dev.edde746's libraries (kmp-kit, mpv-build, compose-dcomp) come only from their Maven repository.
        exclusiveContent {
            forRepository { maven("https://maven.edde746.dev/") }
            filter { includeGroup("dev.edde746") }
        }
        // SDL's Windows builds (the desktop app's game controllers) come only from SDL's GitHub releases.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/libsdl-org/SDL/releases/download") {
                    patternLayout { artifact("release-[revision]/[module]-[revision]-[classifier].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("org.libsdl", "SDL3") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "plezy"

// Android modules need an Android SDK. Hosts without one (the Windows/Linux desktop test machines) build with
// -Pplezy.android=false or PLEZY_ANDROID=false; shared and ui-compose then drop their Android target too.
val androidEnabled = providers.gradleProperty("plezy.android").orElse(providers.environmentVariable("PLEZY_ANDROID"))
    .map { it.toBoolean() }.getOrElse(true)

// The app's version, shared with the Apple project (version.xcconfig): `plezy.version` is MARKETING_VERSION
// (major.minor.patch), `plezy.build` CURRENT_PROJECT_VERSION (the build number that grows with every release).
val appVersion = providers.fileContents(layout.rootDirectory.file("version.xcconfig")).asText.get().lineSequence()
    .mapNotNull { Regex("""^(\w+)\s*=\s*(\S+)$""").matchEntire(it.trim())?.destructured?.let { (key, value) -> key to value } }
    .toMap()
val marketingVersion = checkNotNull(appVersion["MARKETING_VERSION"]) { "version.xcconfig: no MARKETING_VERSION" }
val buildNumber = checkNotNull(appVersion["CURRENT_PROJECT_VERSION"]) { "version.xcconfig: no CURRENT_PROJECT_VERSION" }

// Where the Android and desktop builds are distributed (the shared BuildFlavor): store for Google Play and the
// Microsoft Store, amazon for the Amazon Appstore (Android only), sideloaded (the default) for the GitHub release's
// APKs and desktop packages. Set with -Pplezy.flavor=<name> or PLEZY_FLAVOR=<name>; `plezy.flavor` is the BuildFlavor
// constant's name. The Apple apps take theirs from apple/project.yml's PLEZY_APPLE_FLAVOR
// (another name: Xcode passes its build settings to the Gradle phase's environment).
val flavor = providers.gradleProperty("plezy.flavor").orElse(providers.environmentVariable("PLEZY_FLAVOR"))
    .getOrElse("sideloaded")
check(flavor in setOf("store", "amazon", "sideloaded")) { "plezy.flavor must be store, amazon or sideloaded, not '$flavor'" }

gradle.beforeProject {
    extensions.extraProperties["plezy.android"] = androidEnabled
    extensions.extraProperties["plezy.version"] = marketingVersion
    extensions.extraProperties["plezy.build"] = buildNumber.toInt()
    extensions.extraProperties["plezy.flavor"] = flavor.uppercase()
}

// The Android and desktop modules live in android/ and desktop/ under project names of their own, which name their
// outputs (app-android-debug.apk, ...).
include(":shared", ":dev", ":ui-compose", ":app-desktop")
project(":app-desktop").projectDir = file("desktop/app")
if (androidEnabled) {
    include(":app-android", ":baselineprofile")
    project(":app-android").projectDir = file("android/app")
    project(":baselineprofile").projectDir = file("android/baselineprofile")
}
