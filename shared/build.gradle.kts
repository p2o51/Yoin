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
        // The watch app (:wear, minSdk 30) uses this module too: the phone app's 31 would shut it out.
        minSdk = 30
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

    // jvmCommon: code for the two JVMs only (Android and the desktop), which may use java.* (DLNA's XML and sockets;
    // Sing's memory-mapped vocal tracks and FloatBuffer DSP); iOS never sees it. The default hierarchy (common → native /
    // apple / ios) stays as it is.
    applyDefaultHierarchyTemplate {
        common {
            group("jvmCommon") {
                withJvm()
                withCompilations { it.platformType == org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.androidJvm }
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
        named("jvmCommonMain") {
            dependencies {
                implementation(libs.ktor.client.okhttp)
            }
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

// The 潮汐码 degradation bench (YOI-146, TideCodeHarnessTest): off unless asked for, e.g.
// ./gradlew :shared:jvmTest --tests '*TideCodeHarnessTest*' -Pyoin.tidecodeReport=$PWD/build/tidecode
tasks.named<Test>("jvmTest") {
    systemProperty("java.awt.headless", "true")
    providers.gradleProperty("yoin.tidecodeReport").orNull?.let { systemProperty("tidecode.report", it) }
    providers.gradleProperty("yoin.tidecodeTrials").orNull?.let { systemProperty("tidecode.trials", it) }
    // The real-image bench (TideRealImageTest, docs/tidecode-prototype.md "Real-image test").
    providers.gradleProperty("yoin.tidecodeReal").orNull?.let { systemProperty("tidecode.real", it) }
    providers.gradleProperty("yoin.tidecodeThreads").orNull?.let { systemProperty("tidecode.threads", it) }
    providers.gradleProperty("yoin.tidecodeTrace").orNull?.let { systemProperty("tidecode.trace", it) }
    providers.gradleProperty("yoin.tidecodeOnly").orNull?.let { systemProperty("tidecode.only", it) }
    providers.gradleProperty("yoin.tidecodeResults").orNull?.let { systemProperty("tidecode.results", it) }
    // The greetings' special days asked of a real model (YOI-227, HomeGreetingDaysReport).
    providers.gradleProperty("yoin.greetingDays").orNull?.let { systemProperty("greeting.days", it) }
}
