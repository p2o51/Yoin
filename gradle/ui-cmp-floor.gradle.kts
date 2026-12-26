/*
 * Applied by the shared UI modules (:ui:core, :ui:components). They build against the same Compose Multiplatform as
 * the apps, but may only use API that 1.12 already has: the HarmonyOS fork of Compose is on 1.12, and this keeps that
 * way open. -Pyoin.uiCmpFloor=true swaps the JVM target's Compose for 1.12, so the compiler is the check:
 *
 *   ./gradlew checkUiCmpFloor -Pyoin.uiCmpFloor=true
 *
 * Material 3's 1.12 line only ever had alphas on Maven Central; the last one is the floor for it. API that has to be
 * newer goes behind an expect/actual or into the app shell, with the reason next to it.
 */
val floor = "1.12.2"
val material3Floor = "1.12.0-alpha03"
val floorOn = providers.gradleProperty("yoin.uiCmpFloor").orNull == "true"

if (floorOn) {
    // Its own output, so a check never leaves 1.12 classes where the apps look for theirs.
    layout.buildDirectory.set(layout.projectDirectory.dir("build/cmp-floor"))
    configurations.matching { it.name.startsWith("jvm") }.configureEach {
        resolutionStrategy.eachDependency {
            when {
                requested.group == "org.jetbrains.compose.material3" -> useVersion(material3Floor)
                requested.group.startsWith("org.jetbrains.compose") -> useVersion(floor)
            }
        }
    }
}

tasks.register("checkUiCmpFloor") {
    group = "verification"
    description = "Compiles the shared UI against Compose Multiplatform $floor (needs -Pyoin.uiCmpFloor=true)."
    dependsOn("compileKotlinJvm")
    val on = floorOn
    doFirst { check(on) { "Run with -Pyoin.uiCmpFloor=true: without it this only compiles against the apps' version." } }
}
