import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * :ui:components — Yoin's small components, one copy for Android, the Mac and Windows. They are drawn with :ui:core's
 * tokens and reach the platform only through its interfaces (AGENTS.md, "Shared UI"). Pages, navigation, menus and
 * windows are the apps' own.
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    id("com.android.lint")
}

apply(from = rootProject.file("gradle/ui-cmp-floor.gradle.kts"))

kotlin {
    android {
        namespace = "com.gpo.yoin.ui.components"
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        withHostTest {}
    }
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":ui:core"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
