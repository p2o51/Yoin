package com.gpo.yoin.desktop.about

import java.io.File

/** One Maven module on the app's runtime classpath, as the build read it from the dependency graph (oss/modules.tsv). */
data class OssModule(val group: String, val name: String, val version: String, val licenses: List<String>, val url: String) {
    val coordinates: String get() = "$group:$name:$version"
}

/** One license or notice text shown in full: a resource in licenses/, a file (the Java runtime's legal folder), or [text] itself. */
data class OssText(val title: String, val resource: String? = null, val file: File? = null, val text: String? = null) {
    fun read(): String {
        text?.let { return it }
        resource?.let { r -> return OssCatalog::class.java.getResourceAsStream("/licenses/$r")?.use { it.readBytes().decodeToString() }.orEmpty() }
        file?.let { f -> return runCatching { f.readText() }.getOrDefault("") }
        return ""
    }
}

/** Where a component sits in the licenses view. */
enum class OssSection { RUNTIME, LIBRARIES, INSIDE, FONTS, PORTED }

/**
 * One acknowledged component: a group of Maven modules (Compose, Ktor…) or something the build can't see as a module
 * (the Java runtime, Skia and its libraries inside skiko, libffi inside JNA, the fonts, Yoin Symbols, the code :shared
 * ports). [licenses] are display names; [texts] are shown in full.
 */
data class OssComponent(
    val id: String,
    val name: String,
    val copyright: String,
    val section: OssSection,
    val licenses: List<String>,
    val texts: List<OssText>,
    val modules: List<OssModule> = emptyList(),
    val url: String? = null,
)

/**
 * Every bundled component with its license, for the About window's licenses view. The Maven modules come from the
 * dependency graph (desktopApp/build.gradle.kts `generateOssModules` → oss/modules.tsv, which fails the build on a module
 * without a known license); [GROUPS] names them, and [EXTRAS] lists what isn't a Maven module. The license texts are in
 * src/main/resources/licenses/; the Java runtime's own notices are read from its legal folder.
 */
object OssCatalog {
    /** SPDX id → display name. */
    val LICENSE_NAMES = mapOf(
        "Apache-2.0" to "Apache License 2.0",
        "MIT" to "MIT License",
        "LGPL-2.1-or-later" to "GNU LGPL 2.1 or later",
        "LGPL-3.0-or-later" to "GNU LGPL 3.0 or later",
        "MPL-2.0" to "Mozilla Public License 2.0",
        "OFL-1.1" to "SIL Open Font License 1.1",
        "BSD-3-Clause" to "BSD 3-Clause License",
        "GPL-2.0-with-classpath-exception" to "GNU GPL 2.0 with the Classpath Exception",
    )

    /** SPDX id → the text in licenses/ for modules that use the plain license. MIT has no plain text: each needs its own. */
    val LICENSE_TEXTS = mapOf(
        "Apache-2.0" to "Apache-2.0.txt",
        "LGPL-2.1-or-later" to "LGPL-2.1.txt",
        "LGPL-3.0-or-later" to "LGPL-3.0.txt",
        "MPL-2.0" to "MPL-2.0.txt",
    )

    /**
     * Texts a license needs shipped beside its own: the LGPL 3.0 is a set of additional permissions on the GPL 3.0 and
     * refers to it throughout, so the GPL 3.0's text goes with it (YOI-80: Nettle and GMP in libVLC's TLS plugin).
     */
    val LICENSE_COMPANIONS = mapOf(
        "LGPL-3.0-or-later" to listOf(OssText("GNU General Public License 3.0 (the LGPL 3.0 is built on it)", "GPL-3.0.txt")),
    )

    /** The full texts for an SPDX id: its own, then its companions. */
    fun licenseTexts(id: String): List<OssText> =
        listOfNotNull(LICENSE_TEXTS[id]?.let { OssText(LICENSE_NAMES[id] ?: id, it) }) + LICENSE_COMPANIONS[id].orEmpty()

    private class Group(
        val id: String,
        val name: String,
        val copyright: String,
        val url: String,
        /** Texts shown before the plain license texts (a notice, or the license with its own copyright line). */
        val texts: List<OssText> = emptyList(),
        /** SPDX ids whose text [texts] already carries. */
        val covers: Set<String> = emptySet(),
        val matches: (group: String, name: String) -> Boolean,
    )

    private val GROUPS = listOf(
        Group("compose", "Compose Multiplatform", "Copyright JetBrains s.r.o. and The Android Open Source Project", "https://github.com/JetBrains/compose-multiplatform") { g, _ ->
            g.startsWith("org.jetbrains.compose")
        },
        Group("androidx", "Jetpack libraries (AndroidX)", "Copyright The Android Open Source Project; multiplatform builds by JetBrains s.r.o.", "https://developer.android.com/jetpack/androidx") { g, _ ->
            g.startsWith("androidx.") || g.startsWith("org.jetbrains.androidx.")
        },
        Group("skiko", "Skiko", "Copyright JetBrains s.r.o.", "https://github.com/JetBrains/skiko") { g, _ -> g == "org.jetbrains.skiko" },
        Group("kotlin", "Kotlin standard library", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors", "https://kotlinlang.org") { g, _ -> g == "org.jetbrains.kotlin" },
        Group("kotlinx", "kotlinx libraries (coroutines, serialization, datetime, io, atomicfu)", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors", "https://github.com/Kotlin") { g, _ ->
            g == "org.jetbrains.kotlinx"
        },
        Group("jb-annotations", "JetBrains Java Annotations", "Copyright JetBrains s.r.o.", "https://github.com/JetBrains/java-annotations") { g, n -> g == "org.jetbrains" && n == "annotations" },
        Group("ktor", "Ktor", "Copyright JetBrains s.r.o. and Ktor contributors", "https://ktor.io") { g, _ -> g.startsWith("io.ktor") },
        Group("okhttp", "OkHttp and Okio", "Copyright Square, Inc.", "https://square.github.io/okhttp/") { g, _ ->
            g.startsWith("com.squareup.okhttp3") || g == "com.squareup.okio"
        },
        Group(
            "jna", "Java Native Access (JNA)", "Copyright Timothy Wall and the JNA contributors", "https://github.com/java-native-access/jna",
            texts = listOf(OssText("JNA licensing", "jna-NOTICE.txt")),
        ) { g, _ -> g == "net.java.dev.jna" },
        Group("jbr-api", "JetBrains Runtime API", "Copyright JetBrains s.r.o.", "https://github.com/JetBrains/JetBrainsRuntimeApi") { g, _ -> g == "org.jetbrains.runtime" },
        // The Inbox's audio file tags; LGPL-2.1, shipped as the unmodified jar (replaceable in the app's lib folder).
        Group("jaudiotagger", "jaudiotagger", "Copyright Paul Taylor and the jaudiotagger contributors", "https://bitbucket.org/ijabz/jaudiotagger") { g, _ -> g == "net.jthink" },
        Group("jspecify", "JSpecify annotations", "Copyright The JSpecify Authors", "https://jspecify.dev") { g, _ -> g == "org.jspecify" },
        Group(
            "slf4j", "SLF4J API", "Copyright QOS.ch Sarl (Switzerland)", "https://www.slf4j.org",
            texts = listOf(OssText("MIT License", "slf4j-MIT.txt")), covers = setOf("MIT"),
        ) { g, _ -> g == "org.slf4j" },
    )

    private fun extra(id: String, name: String, copyright: String, section: OssSection, license: String, vararg texts: OssText, url: String? = null) =
        OssComponent(id, name, copyright, section, listOf(LICENSE_NAMES[license] ?: license), texts.toList(), url = url)

    private val APACHE = OssText("Apache License 2.0", "Apache-2.0.txt")

    /** What the build can't list as a Maven module. */
    val EXTRAS: List<OssComponent> = listOf(
        // Inside skiko's native library (libskiko-macos-arm64.dylib): Skia and the libraries Skia builds in.
        extra("skia", "Skia (inside Skiko)", "Copyright 2011 Google Inc.", OssSection.INSIDE, "BSD-3-Clause", OssText("BSD 3-Clause License", "skia.txt"), url = "https://skia.org"),
        extra("expat", "Expat (inside Skia)", "Copyright Thai Open Source Software Center Ltd, Clark Cooper and the Expat maintainers", OssSection.INSIDE, "MIT", OssText("MIT License", "expat.txt")),
        extra("harfbuzz", "HarfBuzz (inside Skia)", "Copyright the HarfBuzz authors", OssSection.INSIDE, "MIT", OssText("Old MIT License", "harfbuzz.txt")),
        extra("icu", "ICU (inside Skia)", "Copyright Unicode, Inc. and others", OssSection.INSIDE, "Unicode License v3", OssText("Unicode License v3 and third-party notices", "icu.txt")),
        extra("libjpeg-turbo", "libjpeg-turbo (inside Skia)", "Copyright the libjpeg-turbo Project and the Independent JPEG Group", OssSection.INSIDE, "IJG and BSD 3-Clause", OssText("IJG License and BSD 3-Clause License", "libjpeg-turbo.txt")),
        extra("libpng", "libpng (inside Skia)", "Copyright Cosmin Truta, Glenn Randers-Pehrson and the libpng contributors", OssSection.INSIDE, "libpng License", OssText("PNG Reference Library License", "libpng.txt")),
        extra("libwebp", "libwebp (inside Skia)", "Copyright 2010 Google Inc.", OssSection.INSIDE, "BSD-3-Clause", OssText("BSD 3-Clause License and patent grant", "libwebp.txt")),
        extra("zlib", "zlib (inside Skia)", "Copyright Jean-loup Gailly and Mark Adler", OssSection.INSIDE, "zlib License", OssText("zlib License", "zlib.txt")),
        extra("wuffs", "Wuffs (inside Skia)", "Copyright The Wuffs Authors", OssSection.INSIDE, "Apache-2.0", APACHE),
        extra("piex", "PIEX (inside Skia)", "Copyright Google Inc.", OssSection.INSIDE, "Apache-2.0", APACHE),
        extra("dng-sdk", "DNG SDK (inside Skia)", "Copyright Adobe Systems Incorporated", OssSection.INSIDE, "DNG SDK License", OssText("DNG SDK License Agreement", "dng_sdk.txt")),
        // Inside JNA's libjnidispatch and OkHttp's jar.
        extra("libffi", "libffi (inside JNA)", "Copyright Anthony Green, Red Hat, Inc and others", OssSection.INSIDE, "MIT", OssText("MIT License", "libffi.txt")),
        extra("publicsuffix", "Public Suffix List (inside OkHttp)", "Mozilla Foundation and the Public Suffix List contributors", OssSection.INSIDE, "MPL-2.0", OssText("Mozilla Public License 2.0", "MPL-2.0.txt"), url = "https://publicsuffix.org"),
        // Fonts and symbols.
        extra("google-sans-flex", "Google Sans Flex", "Copyright 2022 The Google Sans Flex Project Authors", OssSection.FONTS, "OFL-1.1", OssText("SIL Open Font License 1.1", "google-sans-flex-OFL.txt")),
        extra("yoin-symbols", "Yoin Symbols", "Copyright (c) 2026 p2o51", OssSection.FONTS, "MIT", OssText("MIT License", "yoin-symbols-MIT.txt"), url = "https://github.com/p2o51/yoin-symbols"),
        // Code Yoin's shared module ports (each file keeps its header).
        extra("mcu", "Material Color Utilities (ported in Yoin's shared code)", "Copyright 2022 Google LLC", OssSection.PORTED, "Apache-2.0", APACHE, url = "https://github.com/material-foundation/material-color-utilities"),
        extra("palette", "AndroidX Palette (ported in Yoin's shared code)", "Copyright 2014 The Android Open Source Project", OssSection.PORTED, "Apache-2.0", APACHE),
        extra("icu-data", "ICU data: Traditional to Simplified Chinese and Han to pinyin tables", "Copyright Unicode, Inc. and others", OssSection.PORTED, "Unicode License v3", OssText("Unicode License v3 and third-party notices", "icu.txt"), url = "https://icu.unicode.org"),
    )

    /** The Maven modules the build listed (oss/modules.tsv on the classpath). */
    fun modules(): List<OssModule> {
        val tsv = OssCatalog::class.java.getResourceAsStream("/oss/modules.tsv")?.use { it.readBytes().decodeToString() } ?: return emptyList()
        return tsv.lines().filter { it.isNotBlank() }.map { line ->
            val p = line.split("\t")
            OssModule(p[0], p[1], p[2], p.getOrElse(3) { "" }.split(",").filter { it.isNotBlank() }, p.getOrElse(4) { "" })
        }
    }

    /** Maven modules grouped into components; a group no rule names becomes a component of its own (named by its group). */
    fun libraryComponents(modules: List<OssModule> = modules()): List<OssComponent> {
        val byGroup = modules.groupBy { m -> GROUPS.firstOrNull { it.matches(m.group, m.name) } }
        val named = GROUPS.mapNotNull { g ->
            val mods = byGroup[g] ?: return@mapNotNull null
            component(g.id, g.name, g.copyright, g.url, mods, g.texts, g.covers)
        }
        val others = byGroup[null].orEmpty().groupBy { it.group }.map { (group, mods) ->
            component(group, group, "", mods.first().url, mods, emptyList(), emptySet())
        }
        return named + others
    }

    private fun component(id: String, name: String, copyright: String, url: String, mods: List<OssModule>, lead: List<OssText>, covers: Set<String>): OssComponent {
        val spdx = mods.flatMap { it.licenses }.distinct()
        val texts = lead + spdx.filter { it !in covers }.flatMap { licenseTexts(it) }
        return OssComponent(id, name, copyright, OssSection.LIBRARIES, spdx.map { LICENSE_NAMES[it] ?: it }, texts, mods.sortedBy { it.coordinates }, url)
    }

    /** The runtime's own license first, then its exception, then the notices of what it bundles. */
    private val LEGAL_ORDER = listOf("LICENSE", "ASSEMBLY_EXCEPTION", "ADDITIONAL_LICENSE_INFO", "README.JAVASE")

    /** The Java runtime the app runs on, with every notice in its legal folder (the packaged app's jlinked runtime keeps them). */
    fun runtimeComponent(javaHome: File = File(System.getProperty("java.home", ""))): OssComponent {
        val legal = File(javaHome, "legal")
        val seen = HashSet<String>()
        val files = legal.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.flatMap { module ->
            module.listFiles().orEmpty().filter { it.isFile }.sortedWith(compareBy({ LEGAL_ORDER.indexOf(it.name).let { i -> if (i < 0) LEGAL_ORDER.size else i } }, { it.name })).mapNotNull { f ->
                // java.base's LICENSE / ASSEMBLY_EXCEPTION / ADDITIONAL_LICENSE_INFO are links from every module: show them once.
                // toRealPath, not canonicalFile: only it follows symbolic links on Windows too.
                val real = runCatching { f.toPath().toRealPath().toFile() }.getOrDefault(f)
                if (seen.add(real.path)) OssText(if (module.name == "java.base" && f.name.first().isUpperCase()) f.name else "${module.name} · ${f.name}", file = real) else null
            }
        }
        return OssComponent(
            id = "java-runtime",
            name = BuildInfo.runtime,
            copyright = "Copyright Oracle and/or its affiliates; JetBrains s.r.o.",
            section = OssSection.RUNTIME,
            licenses = listOf(LICENSE_NAMES.getValue("GPL-2.0-with-classpath-exception")),
            texts = files,
            url = "https://github.com/JetBrains/JetBrainsRuntime",
        )
    }

    /** One file the Windows app bundles from libVLC (licenses/libvlc-files.tsv): its path in vlc/, SPDX ids, what's built in. */
    data class LibVlcFile(val path: String, val licenses: List<String>, val inside: String?)

    /** The libVLC version the table describes (its "vlc" line; fetchVlc checks it against the one it downloads). */
    val libVlcVersion: String get() = libVlcTable().first

    /** Every file fetchVlc keeps from libVLC, with its licenses (licenses/libvlc-files.tsv, which fetchVlc also reads). */
    val libVlcFiles: List<LibVlcFile> get() = libVlcTable().second

    private fun libVlcTable(): Pair<String, List<LibVlcFile>> {
        val tsv = OssCatalog::class.java.getResourceAsStream("/licenses/libvlc-files.tsv")?.use { it.readBytes().decodeToString() }.orEmpty()
        var version = ""
        val files = mutableListOf<LibVlcFile>()
        tsv.lines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            val p = line.split("\t")
            if (p[0] == "vlc") version = p[1] else files += LibVlcFile(p[0], p[1].split(",").map { it.trim() }, p.getOrNull(2)?.takeIf { it != "-" })
        }
        return version to files
    }

    /**
     * The native libraries in a libVLC folder that have no row in licenses/libvlc-files.tsv (paths relative to [dir],
     * with '/'): what must never ship, since the licenses view and the MSI's notices wouldn't name it.
     */
    fun libVlcFilesWithoutLicense(dir: File): List<String> {
        val listed = libVlcFiles.map { it.path }.toSet()
        return dir.walkTopDown().filter { it.isFile && it.extension.lowercase() in setOf("dll", "so", "dylib") }
            .map { it.relativeTo(dir).invariantSeparatorsPath }.filter { it !in listed }.sorted().toList()
    }

    /**
     * libVLC, when the app carries it (the Windows app, in its resources' vlc/ folder): libvlc, libvlccore and only
     * LGPL-2.1+ plugins (desktopApp/build.gradle.kts `fetchVlc`), each file with its license, the LGPL's text and VLC's
     * own COPYING.txt. The TLS plugin's GnuTLS, Nettle and GMP are a component of their own ([vlcTlsComponent]).
     */
    fun libVlcComponent(dir: File? = com.gpo.yoin.desktop.player.VlcBundle.dir()): OssComponent? {
        dir ?: return null
        val files = libVlcFiles.joinToString("\n") { f ->
            "${f.path}\n    ${f.licenses.joinToString(", ") { LICENSE_NAMES[it] ?: it }}" + (f.inside?.let { "\n    with $it" } ?: "")
        }
        return OssComponent(
            "libvlc", "libVLC $libVlcVersion (VLC media player)", "Copyright VideoLAN and the VLC authors", OssSection.INSIDE,
            listOf(LICENSE_NAMES.getValue("LGPL-2.1-or-later")),
            listOfNotNull(
                OssText("The libVLC files Yoin bundles", text = "From VideoLAN's VLC $libVlcVersion for Windows x64, unmodified:\n\n$files\n"),
                OssText(LICENSE_NAMES.getValue("LGPL-2.1-or-later"), "LGPL-2.1.txt"),
                File(dir, "COPYING.txt").takeIf { it.isFile }?.let { OssText("VLC's license notice (COPYING.txt)", file = it) },
            ),
            url = "https://www.videolan.org/vlc/libvlc.html",
        )
    }

    /**
     * GnuTLS, libtasn1, Nettle, GMP and libunistring, built into libVLC's TLS plugin (https:// streams), when the app
     * carries libVLC. Nettle and GMP (and parts of libunistring) are "LGPL 3.0 or later, or GPL 2.0 or later"; Yoin uses
     * them under the LGPL 3.0 (YOI-80, 51: option A), so their notice, the LGPL 3.0 and the GPL 3.0 it builds on are
     * shown, then the LGPL 2.1 for GnuTLS and libtasn1.
     */
    fun vlcTlsComponent(dir: File? = com.gpo.yoin.desktop.player.VlcBundle.dir()): OssComponent? {
        dir ?: return null
        return OssComponent(
            "vlc-tls", "GnuTLS, Nettle and GMP (inside libVLC's TLS plugin)",
            "Copyright Free Software Foundation, Inc., Niels Möller and the GnuTLS, Nettle and GMP contributors", OssSection.INSIDE,
            listOf(LICENSE_NAMES.getValue("LGPL-3.0-or-later"), LICENSE_NAMES.getValue("LGPL-2.1-or-later")),
            listOf(OssText("GnuTLS 3.8.13, libtasn1 4.20.0, Nettle 3.10.2, GMP 6.3.0: versions, licenses, source", "vlc-tls-NOTICE.txt")) +
                licenseTexts("LGPL-3.0-or-later") + licenseTexts("LGPL-2.1-or-later"),
            url = "https://www.gnutls.org",
        )
    }

    /** Everything, in the view's order. */
    fun all(): List<OssComponent> =
        (listOf(runtimeComponent()) + libraryComponents() + EXTRAS + listOfNotNull(libVlcComponent(), vlcTlsComponent())).sortedBy { it.section.ordinal }
}
