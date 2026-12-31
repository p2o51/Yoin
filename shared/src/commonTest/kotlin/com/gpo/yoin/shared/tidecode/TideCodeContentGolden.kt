package com.gpo.yoin.shared.tidecode

/**
 * The golden vectors of what a tide code says (YOI-246, shared/src/commonTest/resources/golden/tide-code-content.json),
 * for ports that can't call :shared (HarmonyOS's Dart) and for iOS and desktop tests. The songs and albums are public
 * catalogue numbers.
 */
internal object TideCodeContentGolden {
    const val FILE = "shared/src/commonTest/resources/golden/tide-code-content.json"

    private const val ABOUT =
        "Golden vectors for the 40-bit ID of a tide code: 5 bits kind, 35 bits Apple Music catalogue number " +
            "(TideCodeContent), and the 75 slots a v2 code prints for it (TideCode.slotBits, 1 = a dot). Generated from " +
            ":shared Kotlin by TideCodeContentGoldenTest (androidHostTest); do not edit by hand. unknown: IDs that are no " +
            "code Yoin knows. IDs are strings: a JSON number may lose their low bits."

    val known = listOf(
        TideCodeContent(TideCodeKind.Song, 1_440_316_771),
        TideCodeContent(TideCodeKind.Song, 6_817_316_271),
        TideCodeContent(TideCodeKind.Song, 1),
        TideCodeContent(TideCodeKind.Song, TideCodeContent.MAX_NUMBER),
        TideCodeContent(TideCodeKind.Album, 1_440_315_799),
        TideCodeContent(TideCodeKind.Album, 1),
        TideCodeContent(TideCodeKind.Album, TideCodeContent.MAX_NUMBER),
    )

    /** Kind 0 with and without a number, a song and an album without one, the first reserved kind, the last. */
    val unknown = listOf(0L, 1_440_316_771L, 1L shl 35, 2L shl 35, (3L shl 35) or 1_440_316_771L, TideCode.MAX_ID)

    fun render(): String = buildString {
        append("{\n  \"about\": \"").append(ABOUT).append("\",\n  \"known\": [\n")
        append(
            known.joinToString(",\n") {
                "    {\"kind\": \"${it.kind.name}\", \"number\": \"${it.number}\", \"id\": \"${it.id}\", \"slots\": \"${slots(it.id)}\"}"
            },
        )
        append("\n  ],\n  \"unknown\": [\n")
        append(unknown.joinToString(",\n") { "    {\"id\": \"$it\", \"slots\": \"${slots(it)}\"}" })
        append("\n  ]\n}\n")
    }

    private fun slots(id: Long) = TideCode.slotBits(id).joinToString("") { if (it) "1" else "0" }
}
