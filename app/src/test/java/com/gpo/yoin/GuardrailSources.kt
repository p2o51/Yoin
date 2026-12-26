package com.gpo.yoin

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.streams.asSequence

/** Where the guardrail tests look, and how they read a line. */

internal fun resolveProjectRoot(): Path {
    val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
    return if (Files.exists(userDir.resolve("app/src/main/java"))) userDir else userDir.parent
}

internal fun walkKotlinFiles(dir: Path): Sequence<Path> =
    Files.walk(dir).asSequence().filter { Files.isRegularFile(it) && it.extension == "kt" }

internal fun Path.rel(root: Path): String = root.relativize(this.normalize()).invariantSeparatorsPathString

/** The shared UI modules, `ui/<name>`: every folder with a build script, so a new one is covered from its first commit. */
internal fun sharedUiModules(root: Path): List<Path> =
    Files.list(root.resolve("ui")).use { dirs ->
        dirs.asSequence().filter { Files.isRegularFile(it.resolve("build.gradle.kts")) }.sorted().toList()
    }

/** The shared UI's shipped source sets (`commonMain`, `androidMain`, `jvmMain` …), tests left out. */
internal fun sharedUiSourceSets(root: Path): List<Path> = sharedUiModules(root).flatMap { module ->
    Files.list(module.resolve("src")).use { sets ->
        sets.asSequence().filter { it.isDirectory() && it.name.endsWith("Main") }.sorted().toList()
    }
}

/** The shared UI's test source sets (`commonTest`, `jvmTest`, `androidHostTest` …). */
internal fun sharedUiTestSets(root: Path): List<Path> = sharedUiModules(root).flatMap { module ->
    Files.list(module.resolve("src")).use { sets ->
        sets.asSequence().filter { it.isDirectory() && it.name.endsWith("Test") }.sorted().toList()
    }
}

/** The app's Kotlin and the shared UI's: the rules for UI code follow a file when it moves out of `:app`. */
internal fun appAndSharedUiSources(root: Path): List<Path> =
    listOf(root.resolve("app/src/main/java")) + sharedUiSourceSets(root)

/** [line] without its comment; empty for a line inside a doc comment. */
internal fun codeOf(line: String): String {
    val code = line.trim()
    if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//")) return ""
    return code.substringBefore(" //")
}

private val multiplatformAndroidx =
    listOf("lifecycle", "navigation3", "navigationevent", "savedstate", "annotation", "collection", "graphics.shapes")

private val androidOnlyCompose = Regex(
    """\.(LocalContext|LocalView|LocalConfiguration|LocalResources|ComposeView|AbstractComposeView|""" +
        """nativeCanvas|as(Android|Compose)\w+|asImageBitmap|toAndroid\w+|dynamic(Light|Dark)ColorScheme)$|""" +
        """\.ui\.viewinterop\.""",
)

private val androidQualifiedName = Regex("""(?<![\w."])android\.[a-z]+\.""")

internal fun touchesAndroid(line: String): Boolean {
    val code = line.trim()
    if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//")) return false
    if (!code.startsWith("import ")) return androidQualifiedName.containsMatchIn(code.substringBefore("//"))
    val imported = code.removePrefix("import ").substringBefore(" as ").trim()
    return when {
        imported.startsWith("android.") -> true
        imported.startsWith("androidx.compose.") -> androidOnlyCompose.containsMatchIn(imported)
        imported.startsWith("androidx.") -> multiplatformAndroidx.none { imported.startsWith("androidx.$it.") }
        else -> false
    }
}
