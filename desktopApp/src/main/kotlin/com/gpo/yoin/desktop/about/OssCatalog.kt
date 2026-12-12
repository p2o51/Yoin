package com.gpo.yoin.desktop.about

import java.io.File

/** One Maven module on the app's runtime classpath, as the build read it from the dependency graph (oss/modules.tsv). */
data class OssModule(val group: String, val name: String, val version: String, val licenses: List<String>, val url: String) {
    val coordinates: String get() = "$group:$name:$version"
}

/** One license or notice text shown in full: a resource in licenses/, or a file of the Java runtime's legal folder. */
data class OssText(val title: String, val resource: String? = null, val file: File? = null) {
    fun read(): String {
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
        "MPL-2.0" to "Mozilla Public License 2.0",
        "OFL-1.1" to "SIL Open Font License 1.1",
        "BSD-3-Clause" to "BSD 3-Clause License",
        "GPL-2.0-with-classpath-exception" to "GNU GPL 2.0 with the Classpath Exception",
        "GPL-3.0-or-later" to "GNU GPL 3.0 or later",
    )

    /** SPDX id → the text in licenses/ for modules that use the plain license. MIT has no plain text: each needs its own. */
    val LICENSE_TEXTS = mapOf(
        "Apache-2.0" to "Apache-2.0.txt",
        "LGPL-2.1-or-later" to "LGPL-2.1.txt",
        "MPL-2.0" to "MPL-2.0.txt",
        "GPL-3.0-or-later" to "GPL-3.0.txt",
    )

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
        // The Windows app's player (VlcDesktopPlayer); not in the Mac app.
        Group("vlcj", "vlcj", "Copyright Caprica Software Limited", "https://github.com/caprica/vlcj") { g, _ -> g == "uk.co.caprica" },
        Group("jbr-api", "JetBrains Runtime API", "Copyright JetBrains s.r.o.", "https://github.com/JetBrains/JetBrainsRuntimeApi") { g, _ -> g == "org.jetbrains.runtime" },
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
        val texts = lead + spdx.filter { it !in covers }.mapNotNull { id -> LICENSE_TEXTS[id]?.let { OssText(LICENSE_NAMES[id] ?: id, it) } }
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

    /**
     * libVLC, when the app carries it (the Windows app, in its resources' vlc/ folder): VLC's own COPYING.txt (LGPL 2.1
     * or later for libVLC; GPL 2.0 or later for some plugins) and the LGPL's text.
     */
    fun libVlcComponent(dir: File? = com.gpo.yoin.desktop.player.VlcBundle.dir()): OssComponent? {
        dir ?: return null
        return OssComponent(
            "libvlc", "libVLC (VLC media player)", "Copyright VideoLAN and the VLC authors", OssSection.INSIDE,
            listOf(LICENSE_NAMES.getValue("LGPL-2.1-or-later"), "GNU GPL 2.0 or later (some plugins)"),
            listOfNotNull(
                File(dir, "COPYING.txt").takeIf { it.isFile }?.let { OssText("VLC's license notice (COPYING.txt)", file = it) },
                OssText(LICENSE_NAMES.getValue("LGPL-2.1-or-later"), "LGPL-2.1.txt"),
            ),
            url = "https://www.videolan.org/vlc/libvlc.html",
        )
    }

    /** Everything, in the view's order. */
    fun all(): List<OssComponent> =
        (listOf(runtimeComponent()) + libraryComponents() + EXTRAS + listOfNotNull(libVlcComponent())).sortedBy { it.section.ordinal }
}
