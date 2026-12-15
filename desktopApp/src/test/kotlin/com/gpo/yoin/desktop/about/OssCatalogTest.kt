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

    /** YOI-80: the app carries no GPL library (vlcj, GPL-3.0, was replaced by Yoin's own libVLC binding). */
    @Test
    fun should_carryNoGplModule_when_listingTheClasspath() {
        assertTrue(modules.none { it.group == "uk.co.caprica" }, "vlcj is back on the runtime classpath")
        modules.forEach { m -> assertTrue(m.licenses.none { it.startsWith("GPL") || it.startsWith("AGPL") }, "${m.coordinates}: ${m.licenses}") }
        assertTrue(OssCatalog.LICENSE_NAMES.keys.none { it.startsWith("GPL-3") }, "a GPL-3.0 license is listed")
        // The GPL 3.0's text ships only as the LGPL 3.0's companion (Nettle and GMP, used under the LGPL 3.0), never as
        // a license of its own.
        assertEquals(mapOf("LGPL-3.0-or-later" to listOf("GPL-3.0.txt")), OssCatalog.LICENSE_COMPANIONS.mapValues { (_, t) -> t.map { it.resource } })
        assertTrue(OssCatalog.LICENSE_TEXTS.values.none { it == "GPL-3.0.txt" })
    }

    @Test
    fun should_listLibVlcUnderTheLgpl_when_theAppCarriesIt() {
        val dir = Files.createTempDirectory("vlc").toFile()
        try {
            File(dir, "COPYING.txt").writeText("VLC notice ".repeat(40))
            val c = OssCatalog.libVlcComponent(dir)!!
            assertEquals(listOf("GNU LGPL 2.1 or later"), c.licenses)
            assertEquals("libVLC 3.0.24 (VLC media player)", c.name)
            assertEquals(listOf("The libVLC files Yoin bundles", "GNU LGPL 2.1 or later", "VLC's license notice (COPYING.txt)"), c.texts.map { it.title })
            c.texts.forEach { assertTrue(it.read().length > 300, it.title) }
            OssCatalog.libVlcFiles.forEach { f -> assertTrue(f.path in c.texts.first().read(), "${f.path} not in the list of files") }
            assertEquals(listOf("libvlc", "vlc-tls"), listOfNotNull(c, OssCatalog.vlcTlsComponent(dir)).map { it.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * YOI-80 (51: option A): the TLS plugin's Nettle and GMP are "LGPL 3.0 or later, or GPL 2.0 or later"; Yoin uses
     * them under the LGPL 3.0, so the view names them with their versions and shows the LGPL 3.0 with the GPL 3.0 it
     * builds on, next to the LGPL 2.1 (GnuTLS, libtasn1).
     */
    @Test
    fun should_shipTheLgpl3AndGpl3Texts_when_theTlsPluginIsBundled() {
        val dir = Files.createTempDirectory("vlc").toFile()
        try {
            val c = OssCatalog.vlcTlsComponent(dir)!!
            assertEquals(OssSection.INSIDE, c.section)
            assertEquals(listOf("GNU LGPL 3.0 or later", "GNU LGPL 2.1 or later"), c.licenses)
            assertEquals(listOf("vlc-tls-NOTICE.txt", "LGPL-3.0.txt", "GPL-3.0.txt", "LGPL-2.1.txt"), c.texts.map { it.resource })
            val (notice, lgpl3, gpl3, lgpl21) = c.texts.map { it.read() }
            assertTrue(lgpl3.contains("GNU LESSER GENERAL PUBLIC LICENSE") && lgpl3.contains("Version 3, 29 June 2007"), "LGPL 3.0 text")
            assertTrue(gpl3.contains("GNU GENERAL PUBLIC LICENSE") && gpl3.contains("Version 3, 29 June 2007") && gpl3.length > 30_000, "GPL 3.0 text")
            assertTrue(lgpl21.contains("Version 2.1, February 1999"), "LGPL 2.1 text")
            // The notice names each library with the version the plugin was built from, says which license Yoin uses
            // and where the corresponding source is; the file table says the same versions.
            val gnutlsRow = OssCatalog.libVlcFiles.single { it.path == "plugins/misc/libgnutls_plugin.dll" }
            assertEquals(listOf("LGPL-2.1-or-later", "LGPL-3.0-or-later"), gnutlsRow.licenses)
            listOf("GnuTLS" to "3.8.13", "libtasn1" to "4.20.0", "Nettle" to "3.10.2", "GMP" to "6.3.0").forEach { (lib, v) ->
                assertTrue(Regex("$lib\\s+$v").containsMatchIn(notice), "$lib $v not in the notice")
                assertTrue("$lib $v" in gnutlsRow.inside.orEmpty(), "$lib $v not in libvlc-files.tsv")
            }
            assertTrue("libunistring" in notice && "libunistring" in gnutlsRow.inside.orEmpty())
            assertTrue("GNU Lesser" in notice && "General Public License, version 3" in notice, "the notice says Yoin uses them under the LGPL 3.0")
            listOf(
                "vlc-${OssCatalog.libVlcVersion}.tar.xz", "gnutls-3.8.13.tar.xz", "nettle-3.10.2.tar.gz", "gmp-6.3.0.tar.xz",
                "/${OssCatalog.libVlcVersion}/contrib/src",
            ).forEach { assertTrue(it in notice, "no source pointer $it") }
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * YOI-80: every native library the Windows app bundles from libVLC has a row in licenses/libvlc-files.tsv (which
     * fetchVlc keeps exactly) with licenses the view can show in full. With a real libVLC folder (-Pyoin.vlcDir, the
     * Windows CI job) its DLLs are checked against the table; a fake folder checks the check.
     */
    @Test
    fun should_haveALicenseForEveryBundledNativeLibrary_when_listingLibVlc() {
        val files = OssCatalog.libVlcFiles
        assertEquals("3.0.24", OssCatalog.libVlcVersion)
        assertTrue(files.size > 50, "${files.size} rows in libvlc-files.tsv")
        assertTrue(files.any { it.path == "libvlc.dll" } && files.any { it.path == "libvlccore.dll" })
        assertEquals(files.size, files.map { it.path }.toSet().size, "a file listed twice")
        files.forEach { f ->
            assertTrue(f.path.endsWith(".dll"), f.path)
            assertTrue(f.licenses.isNotEmpty(), "${f.path} has no license")
            f.licenses.forEach { id ->
                assertTrue(id in OssCatalog.LICENSE_NAMES, "${f.path}: no name for $id")
                assertTrue(!id.startsWith("GPL"), "${f.path}: $id")
                val texts = OssCatalog.licenseTexts(id)
                assertTrue(texts.isNotEmpty(), "${f.path}: no text for $id")
                texts.forEach { t -> assertTrue(t.read().length > 300, "${f.path}: ${t.resource} missing") }
            }
        }
        // Every license a file uses is shown by a libVLC component of the view.
        val dir = Files.createTempDirectory("vlc").toFile()
        try {
            val shown = listOfNotNull(OssCatalog.libVlcComponent(dir), OssCatalog.vlcTlsComponent(dir)).flatMap { it.licenses }.toSet()
            files.flatMap { it.licenses }.distinct().forEach { assertTrue(OssCatalog.LICENSE_NAMES.getValue(it) in shown, "$it not shown") }
            // The check itself: a DLL the table doesn't list is reported, listed ones aren't.
            File(dir, "libvlc.dll").writeText("")
            File(dir, "plugins/misc").mkdirs()
            File(dir, "plugins/misc/libgnutls_plugin.dll").writeText("")
            File(dir, "plugins/misc/libstats_plugin.dll").writeText("")
            File(dir, "plugins/codec").mkdirs()
            File(dir, "plugins/codec/libfaad_plugin.dll").writeText("")
            File(dir, "COPYING.txt").writeText("")
            assertEquals(listOf("plugins/codec/libfaad_plugin.dll", "plugins/misc/libstats_plugin.dll"), OssCatalog.libVlcFilesWithoutLicense(dir))
        } finally {
            dir.deleteRecursively()
        }
        // The real folder, when there is one (Windows CI: -Pyoin.vlcDir; the packaged app's resources).
        com.gpo.yoin.desktop.player.VlcBundle.dir()?.let { real ->
            assertEquals(emptyList(), OssCatalog.libVlcFilesWithoutLicense(real), "native libraries in $real without a license entry")
            val listed = files.map { it.path }.filter { !File(real, it).isFile }
            assertEquals(emptyList(), listed, "listed in libvlc-files.tsv but not bundled")
            listOf("libvlc-files.tsv", "vlc-tls-NOTICE.txt", "LGPL-2.1.txt", "LGPL-3.0.txt", "GPL-3.0.txt", "../COPYING.txt").forEach {
                assertTrue(File(real, "licenses/$it").isFile, "the installed vlc folder lacks licenses/$it")
            }
        }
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
