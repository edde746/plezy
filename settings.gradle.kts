pluginManagement {
    includeBuild("gradle/build-logic")
    repositories {
        // Until the libraries' first release on Maven Central: kmp-kit's and mpv-build's artifacts from the local Maven
        // folders they are published to (-Pplezy.kitRepo or PLEZY_KIT_REPO, -Pplezy.mpvRepo or PLEZY_MPV_REPO; else
        // Maven Local). Remove both once they are on Central.
        exclusiveContent {
            forRepository {
                maven {
                    name = "kmpKit"
                    url = uri(
                        providers.gradleProperty("plezy.kitRepo").orElse(providers.environmentVariable("PLEZY_KIT_REPO"))
                            .getOrElse(System.getProperty("user.home") + "/.m2/repository"),
                    )
                }
            }
            filter {
                includeGroup("dev.edde746.strings")
                includeModuleByRegex("dev\\.edde746", "strings.*|trackers.*|desktop-platform.*|compose-focus.*")
            }
        }
        exclusiveContent {
            forRepository {
                maven {
                    name = "mpvBuild"
                    url = uri(
                        providers.gradleProperty("plezy.mpvRepo").orElse(providers.environmentVariable("PLEZY_MPV_REPO"))
                            .getOrElse(System.getProperty("user.home") + "/.m2/repository"),
                    )
                }
            }
            filter {
                includeGroup("dev.edde746.mpv-artifacts")
                includeModuleByRegex("dev\\.edde746", "mpv-.*")
            }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Provisions the JDK toolchains a host lacks: 27 (shared, dev, ui-compose) and 25 (the
    // desktop modules; JetBrains Runtime on Linux).
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        // Until the libraries' first release on Maven Central: the same local folders as the plugins above.
        exclusiveContent {
            forRepository {
                maven {
                    name = "kmpKit"
                    url = uri(
                        providers.gradleProperty("plezy.kitRepo").orElse(providers.environmentVariable("PLEZY_KIT_REPO"))
                            .getOrElse(System.getProperty("user.home") + "/.m2/repository"),
                    )
                }
            }
            filter { includeModuleByRegex("dev\\.edde746", "strings.*|trackers.*|desktop-platform.*|compose-focus.*") }
        }
        exclusiveContent {
            forRepository {
                maven {
                    name = "mpvBuild"
                    url = uri(
                        providers.gradleProperty("plezy.mpvRepo").orElse(providers.environmentVariable("PLEZY_MPV_REPO"))
                            .getOrElse(System.getProperty("user.home") + "/.m2/repository"),
                    )
                }
            }
            filter { includeModuleByRegex("dev\\.edde746", "mpv-.*") }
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
