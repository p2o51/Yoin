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
    id("yoin.ui-text")
}

apply(from = rootProject.file("gradle/ui-cmp-floor.gradle.kts"))

val uiText = tasks.named<GenerateUiText>("generateUiText") {
    packageName = "com.gpo.yoin.ui.text"
    rClass = "com.gpo.yoin.ui.components.R"
}

kotlin {
    android {
        namespace = "com.gpo.yoin.ui.components"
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
            kotlin.srcDir(uiText.flatMap { it.common })
            dependencies {
                api(project(":ui:core"))
            }
        }
        androidMain {
            kotlin.srcDir(uiText.flatMap { it.android })
        }
        jvmMain {
            kotlin.srcDir(uiText.flatMap { it.jvm })
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addStaticSourceDirectory(layout.projectDirectory.dir("src/sharedRes").asFile.path)
    }
}
