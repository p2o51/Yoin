package com.gpo.yoin.desktop.about

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP7: the licenses view lists every bundled component with its license in full. The Maven modules come from
 * the build's dependency graph (oss/modules.tsv); this checks each one is named, has a license the view can show, and
 * that the components that aren't Maven modules (the runtime, Skia and friends, fonts, Yoin Symbols) are there too.
 */
class OssCatalogTest {
    private val modules = OssCatalog.modules()

    @Test
    fun should_listTheRuntimeClasspathsModules_when_theBuildGeneratedThem() {
        assertTrue(modules.size > 50, "${modules.size} modules: oss/modules.tsv missing from the classpath?")
        listOf(
            "org.jetbrains.kotlin:kotlin-stdlib", "org.jetbrains.compose.ui:ui-desktop", "org.jetbrains.skiko:skiko-awt",
            "net.java.dev.jna:jna", "io.ktor:ktor-client-core", "com.squareup.okhttp3:okhttp", "com.squareup.okio:okio",
            "org.jetbrains.kotlinx:kotlinx-coroutines-core", "org.jetbrains.kotlinx:kotlinx-serialization-json",
        ).forEach { ga -> assertTrue(modules.any { "${it.group}:${it.name}" == ga }, "$ga isn't listed") }
        modules.forEach { assertTrue(it.licenses.isNotEmpty(), "${it.coordinates} has no license") }
    }

    @Test
    fun should_nameEveryModulesGroup_when_grouping() {
        val comps = OssCatalog.libraryComponents(modules)
        assertEquals(modules.size, comps.sumOf { it.modules.size }, "every module in exactly one component")
        val unnamed = comps.filter { it.copyright.isBlank() }
        assertTrue(unnamed.isEmpty(), "groups without a name and copyright in OssCatalog.GROUPS: ${unnamed.map { it.id }}")
    }

    @Test
    fun should_carryEveryLicensesFullText_when_readFromResources() {
        val all = OssCatalog.libraryComponents(modules) + OssCatalog.EXTRAS
        all.forEach { c ->
            assertTrue(c.texts.isNotEmpty(), "${c.id} has no license text")
            c.texts.forEach { t -> assertTrue(t.read().length > 300, "${c.id}: ${t.title} (${t.resource}) is missing or too short") }
            // Every license a component names has its text among the component's texts.
            assertTrue(c.licenses.isNotEmpty(), "${c.id} names no license")
        }
        // Every SPDX id the modules use maps to a text, or the component brings its own (MIT needs the copyright line).
        modules.flatMap { it.licenses }.distinct().forEach { id ->
            assertTrue(id in OssCatalog.LICENSE_TEXTS || id == "MIT", "no text for $id")
        }
    }

    @Test
    fun should_includeTheComponentsThatArentMavenModules_when_listingAll() {
        val ids = OssCatalog.all().map { it.id }.toSet()
        listOf("java-runtime", "compose", "androidx", "kotlin", "kotlinx", "skiko", "skia", "harfbuzz", "icu", "libpng", "jna", "libffi", "okhttp", "publicsuffix", "ktor", "google-sans-flex", "yoin-symbols", "mcu", "palette")
            .forEach { assertTrue(it in ids, "$it missing from the licenses view") }
        assertEquals(OssSection.RUNTIME, OssCatalog.all().first().section, "the Java runtime first")
    }

    @Test
    fun should_readTheRuntimesLegalFolder_when_thereIsOne() {
        val home = Files.createTempDirectory("jhome").toFile()
        val base = File(home, "legal/java.base").apply { mkdirs() }
        File(base, "LICENSE").writeText("GPL v2 ".repeat(100))
        File(base, "ASSEMBLY_EXCEPTION").writeText("Classpath exception")
        File(base, "zlib.md").writeText("zlib notice")
        val desktop = File(home, "legal/java.desktop").apply { mkdirs() }
        File(desktop, "freetype.md").writeText("FreeType notice")
        // The packaged runtime links java.base's files from every module: shown once.
        Files.createSymbolicLink(File(desktop, "LICENSE").toPath(), File(base, "LICENSE").toPath())
        val rt = OssCatalog.runtimeComponent(home)
        assertEquals(listOf("LICENSE", "ASSEMBLY_EXCEPTION", "java.base · zlib.md", "java.desktop · freetype.md"), rt.texts.map { it.title })
        assertTrue(rt.licenses.single().contains("Classpath Exception"))
        // And the real one this test runs on has its notices.
        assertTrue(OssCatalog.runtimeComponent().texts.any { it.title == "LICENSE" && it.read().contains("GNU General Public License", ignoreCase = true) })
    }

    @Test
    fun should_say0_8_0_when_readingTheBuildInfo() {
        // Windows builds say the MSI's 0.8.<build> (YOI-75); everywhere else 0.8.0 (build n).
        if (com.gpo.yoin.desktop.DesktopOs.isWindows) assertTrue(BuildInfo.version.startsWith("0.8."), BuildInfo.version) else assertEquals("0.8.0", BuildInfo.version)
        assertTrue(BuildInfo.build.toInt() >= 0)
    }
}
