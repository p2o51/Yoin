pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Yoin"
include(":app")
// Yoin on Wear OS (docs/wear.md): the watch companion, same applicationId as :app
include(":wear")
// Sing's LiteRT models, a Play AI Pack (on demand, per device group): see sing-model-pack/build.gradle.kts
include(":sing-model-pack")
include(":shared")
// The Compose UI Android, the Mac and Windows share (AGENTS.md, "Shared UI"): tokens and platform seams.
include(":ui:core", ":ui:components")
// Yoin for macOS (Compose Multiplatform desktop/JVM, :shared's jvm() target): docs/mac-ui.md.
// -Pyoin.desktop=false leaves it out, so Android-only builds (the Android CI jobs, release) don't configure
// Compose Desktop or need its JDK 21 toolchain; the Desktop CI job builds and tests it.
if (providers.gradleProperty("yoin.desktop").orNull != "false") include(":desktopApp")
include(":playground:track-match")

// Yoin Symbols (io.github.p2o51:yoin-symbols) is built from source until it is on Maven Central:
// by default from a checkout next to this repo; CI passes -PyoinSymbolsDir=<path>.
val yoinSymbolsDir = providers.gradleProperty("yoinSymbolsDir").getOrElse("../yoin-symbols")
val yoinSymbolsBuild = file("$yoinSymbolsDir/android")
if (yoinSymbolsBuild.isDirectory) includeBuild(yoinSymbolsBuild)
