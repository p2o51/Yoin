import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * :ui:core — what every Compose surface of Yoin is made of, one copy for Android, the Mac and Windows: colours,
 * type, shapes and icons. The app shells and :ui:components take them from here (AGENTS.md, "Shared UI").
 *
 * commonMain is plain Compose Multiplatform: no android.*, java.*, R or Coil (SharedUiGuardrailTest), and only API
 * that Compose Multiplatform 1.12 already has (-Pyoin.uiCmpFloor=true, gradle/ui-cmp-floor.gradle.kts).
 * iOS stays SwiftUI and never links this module; logic without Compose belongs in :shared.
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    // The Android sources here keep the API-level checks they had in :app.
    id("com.android.lint")
}

apply(from = rootProject.file("gradle/ui-cmp-floor.gradle.kts"))

// Yoin Symbols, the only icon set. Its Kotlin is plain Compose, so both targets compile the checkout's sources here
// and the apps get the icons with this module. Its drawables go along for the widgets' preview layouts (XML can't
// use an ImageVector). -PyoinSymbolsDir overrides the location (settings.gradle.kts).
val yoinSymbolsMain = rootProject.file(
    providers.gradleProperty("yoinSymbolsDir").getOrElse("../yoin-symbols") + "/android/yoin-symbols/src/main",
)
check(yoinSymbolsMain.isDirectory) {
    "Yoin Symbols not found at $yoinSymbolsMain (clone p2o51/yoin-symbols next to Yoin)"
}

// Google Sans Flex, once: an Android res folder (R.font) that is also the desktop's classpath resources (font/…).
val fontResources = layout.projectDirectory.dir("src/sharedRes")

kotlin {
    android {
        namespace = "com.gpo.yoin.ui.core"
        // Compose foundation 1.13 needs the 37.1 minor SDK, as in :app.
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = 26
        androidResources { enable = true }
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        withHostTest {}
    }
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(yoinSymbolsMain.resolve("kotlin"))
            dependencies {
                api(project(":shared"))
                api(libs.cmp.runtime)
                api(libs.cmp.foundation)
                api(libs.cmp.animation)
                api(libs.cmp.ui)
                api(libs.cmp.material3)
                api(libs.graphics.shapes)
            }
        }
        jvmMain {
            resources.srcDir(fontResources)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addStaticSourceDirectory(fontResources.asFile.path)
        variant.sources.res?.addStaticSourceDirectory(yoinSymbolsMain.resolve("res").path)
    }
}
