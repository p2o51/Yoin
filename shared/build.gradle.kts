import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

/*
 * :shared — Kotlin Multiplatform code both apps use: the Material Color
 * Utilities (MCU) port, the Palette port, YoinTokens and the pure layout /
 * colour algorithms. Android consumes it as a library; iOS links the
 * YoinShared XCFramework (iosApp/docs/shared-kmp.md).
 *
 * com.gpo.yoin.shared.data (Subsonic client, neutral models, LRC parser) is
 * used by iOS only for now; Android keeps its Retrofit client in app/
 * (iosApp/docs/shared-data.md).
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.gpo.yoin.shared"
        compileSdk = 37
        minSdk = 26
        withHostTest {}
    }

    // Desktop JVM (the macOS Compose shell, :desktopApp). A macosArm64() native
    // target would not help there: a JVM app can only load JVM bytecode.
    jvm()

    val xcf = XCFramework("YoinShared")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "YoinShared"
            isStatic = true
            // Swift may start suspend calls (SubsonicClient) from any thread /
            // Task, not only the main thread (iosApp/docs/shared-data.md).
            binaryOption("objcExportSuspendFunctionLaunchThreadRestriction", "none")
            xcf.add(this)
        }
    }

    // jvmCommonMain: code for the two JVM targets only (Android and the desktop) that needs java.* — Sing's
    // on-device core (com.gpo.yoin.shared.sing: memory-mapped vocal tracks, the DSP on FloatBuffers). The
    // default hierarchy (iosMain, …) stays as it is; this only adds the group.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("jvmCommon") {
                withJvm()
                withCompilations { it.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.ktor.client.core)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        jvmTest.dependencies {
            // Test only: the desktop's Traditional → Simplified table is checked against ICU4J itself (HantHansTableTest);
            // the app ships the 54 KB table, not this 15 MB jar.
            implementation("com.ibm.icu:icu4j:79.1")
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.coroutines.test)
        }
    }
}
