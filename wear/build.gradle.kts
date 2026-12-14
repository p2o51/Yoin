/*
 * :wear — Yoin on Wear OS (docs/wear.md). P1 is a companion: it shows and drives what Yoin plays on the
 * phone through the Wearable Data Layer. P2 also streams a Subsonic / Navidrome account on the watch itself
 * (Media3 ExoPlayer + MediaSessionService, the shared Ktor SubsonicClient), signed in with a token the phone
 * grants. Same applicationId and signing key as :app (the Data Layer and Play both require it).
 */
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "com.gpo.yoin.wear"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.gpo.yoin"
        // Wear OS 3 (API 30) is the oldest Wear OS Play still serves new apps to; nothing here needs newer.
        minSdk = 30
        targetSdk = 36
        // Play needs the watch build's version codes apart from the phone's (same listing): 1_000_000 + the
        // phone's code it shipped with. P4 (release) settles the scheme.
        versionCode = 1_000_037
        versionName = "0.6.4"
    }

    androidResources {
        // values/ is English; res/resources.properties names it (as in :app).
        generateLocaleConfig = true
    }

    buildTypes {
        debug {
            (project.findProperty("yoinAppIdSuffix") as String?)?.let { applicationIdSuffix = it }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
                // Screen renders (WearScreenshotTest) go here when -PyoinWearShotsDir is set.
                (project.findProperty("yoinWearShotsDir") as String?)?.let { dir ->
                    it.systemProperty("yoin.wear.shotsDir", dir)
                }
            }
        }
    }
}

dependencies {
    // The Data Layer protocol (com.gpo.yoin.shared.wear) and MCU for the cover-seeded colour scheme.
    implementation(project(":shared"))
    implementation(libs.yoin.symbols)

    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    // MaterialShapes (the score emblem's cookie) from the phone's Material 3 Expressive; no phone components.
    implementation(libs.material3.expressive)
    implementation(libs.graphics.shapes)

    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.tooling.preview)
    implementation(libs.wear.input)
    debugImplementation(libs.wear.compose.ui.tooling)

    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.androidx.concurrent.futures.ktx)
    // The Yoin chip on the watch face while the phone plays (Ongoing Activity, Wear OS before 7.1).
    implementation(libs.wear.ongoing)

    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.core.ktx)

    // P2: streaming on the watch. OkHttp carries the streams (the shared SubsonicClient's Ktor engine too).
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.okhttp)

    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(composeBom)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

// Robolectric's android-all jars: reuse :app's Gradle-resolved list (app/build.gradle.kts explains why) instead
// of letting Robolectric download them mid-run. The screen renders run on SDK 36, which that list covers.
val appRobolectricDeps = rootProject.layout.projectDirectory.file("app/build/robolectric/robolectric-deps.properties")
tasks.withType<Test>().configureEach {
    dependsOn(":app:robolectricDepsProperties")
    systemProperty("robolectric-deps.properties", appRobolectricDeps.asFile.absolutePath)
}
