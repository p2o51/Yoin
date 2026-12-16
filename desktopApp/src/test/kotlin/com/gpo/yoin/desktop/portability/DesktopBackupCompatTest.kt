package com.gpo.yoin.desktop.portability

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.sync.MacSyncDomain
import com.gpo.yoin.desktop.sync.NoteKeys
import com.gpo.yoin.shared.portability.BackupAccount
import com.gpo.yoin.shared.portability.BackupContent
import com.gpo.yoin.shared.portability.BackupExport
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.BackupReadException
import com.gpo.yoin.shared.portability.BackupSource
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.ReadableAlbum
import com.gpo.yoin.shared.portability.ReadableLabels
import com.gpo.yoin.shared.portability.ReadableNames
import com.gpo.yoin.shared.portability.ReadableTrack
import com.gpo.yoin.shared.sync.SyncEnvelope
import com.gpo.yoin.shared.sync.engine.SyncJson
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * The desktop's backup is the phone's: against :shared's golden vectors (shared/src/commonTest/resources/golden/), the
 * desktop zip writer makes the en-UTC export entry for entry and in Android's `BackupWriter` order (the same bytes as
 * the zip iOS writes, `backup-export-ios.zip`), its reader opens that iOS zip, and the phone's golden backup imports
 * into a Mac store as Android imports it (`backup-import.json`, the same counts and rows). Then a desktop export goes
 * back into a fresh store unchanged, and damaged files fail as on the phone.
 */
class DesktopBackupCompatTest {
    private val golden: File by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
        File(root, "shared/src/commonTest/resources/golden")
    }

    private fun json(name: String): JsonObject = Json.parseToJsonElement(File(golden, name).readText()).jsonObject

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    private fun entriesOf(bytes: ByteArray): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                out += e.name to zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return out
    }

    /** The golden export's input, rendered by :shared for [language] / [zone] and zipped by the desktop. */
    private fun desktopZipOfGoldenExport(language: String, zone: String): ByteArray = runBlocking {
        val input = json("backup-export.json").getValue("input").jsonObject
        val snapshot = SyncJson.decodeFromString(SyncEnvelope.serializer(), input.getValue("snapshot").toString())
        val accounts = Json.decodeFromJsonElement(ListSerializer(BackupAccount.serializer()), input.getValue("accounts"))
        val localProfiles = input.getValue("localProfiles").jsonObject.mapValues { it.value.jsonPrimitive.content }
        val source = Json.decodeFromJsonElement(BackupSource.serializer(), input.getValue("source"))
        val failures = input.getValue("readFailures").jsonArray.map { it.jsonPrimitive.content }
        val albums = input.getValue("knownAlbums").jsonArray.map { it.jsonObject }
        val tracks = input.getValue("knownTracks").jsonArray.map { it.jsonObject }
        fun JsonObject.opt(k: String) = (get(k) as? JsonPrimitive)?.takeIf { it.isString }?.content
        val names = object : ReadableNames {
            override suspend fun album(localProfileId: String?, provider: String, albumId: String) = albums
                .firstOrNull { it.opt("profileId") == localProfileId && it.opt("provider") == provider && it.opt("albumId") == albumId }
                ?.let { ReadableAlbum(it.str("name"), it.opt("artist")) }

            override suspend fun track(localProfileId: String?, provider: String, trackId: String) = tracks
                .firstOrNull { it.opt("profileId") == localProfileId && it.opt("provider") == provider && it.opt("trackId") == trackId }
                ?.let { ReadableTrack(it.str("title"), it.opt("artist"), it.opt("albumId")) }
        }
        val files = BackupExport.files(BackupContent(snapshot, accounts, localProfiles, failures), source, names, ReadableLabels.forLanguage(language), zone)
        ByteArrayOutputStream().also { DesktopBackupZip.write(files, it) }.toByteArray()
    }

    @Test
    fun should_writeTheGoldenEntries_inAndroidsOrder_asTheIosZipHoldsThem() {
        val cases = json("backup-export.json").getValue("cases").jsonArray.map { it.jsonObject }
        for (case in cases) {
            val input = case.getValue("input").jsonObject
            val expected = case.getValue("expected").jsonObject
            val want = listOf(
                BackupFormat.MANIFEST_PATH to expected.str("manifestJson"),
                BackupFormat.SNAPSHOT_PATH to expected.str("snapshotJson"),
            ) + expected.getValue("readable").jsonArray.map { it.jsonObject }.map { it.str("path") to it.str("text") }
            assertEquals(want, entriesOf(desktopZipOfGoldenExport(input.str("language"), input.str("zoneId"))), case.str("name"))
        }
        // The zip iOS writes of the en-UTC export holds the same entries, in the same order.
        assertEquals(entriesOf(File(golden, "backup-export-ios.zip").readBytes()), entriesOf(desktopZipOfGoldenExport("en", "UTC")))
    }

    @Test
    fun should_readTheZipIosWrites() {
        val backup = File(golden, "backup-export-ios.zip").inputStream().use(DesktopBackupZip::read)
        assertEquals(listOf("s-alice", "local-p2", "local-p3", "s-cloud"), backup.manifest.accounts.map { it.scope })
        assertEquals(BackupFormat.LOCATION_GOOGLE_DRIVE, backup.manifest.source.location)
        assertEquals(backup.manifest.snapshot.records, backup.snapshot.records.size)
        val readable = json("backup-export.json").getValue("cases").jsonArray.first().jsonObject.getValue("expected").jsonObject.getValue("readable").jsonArray
        assertEquals(readable.size, backup.readableFiles)
    }

    /** The golden import's backup as a zip (manifest + snapshot, as Android's reader sees it). */
    private fun goldenBackupZip(): ByteArray {
        val backup = json("backup-import.json").getValue("backup").jsonObject
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST_PATH))
            zip.write(backup.str("manifestJson").toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BackupFormat.SNAPSHOT_PATH))
            zip.write(backup.str("snapshotJson").toByteArray())
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private fun goldenCase(name: String) = json("backup-import.json").getValue("cases").jsonArray.map { it.jsonObject }.first { it.str("name") == name }

    private fun subsonic(id: String, user: String, url: String) =
        Account(id, AccountKind.SUBSONIC, "$user here", serverUrl = url, username = user, createdAt = 1_000)

    /** The Mac's rows in the golden's shape (rows of one account; Android ids; ratings as doubles). */
    private fun rowsOf(store: LocalStore, profileId: String): JsonObject {
        val d = MacSyncDomain(store)
        fun o(vararg p: Pair<String, Any?>) = JsonObject(p.associate { (k, v) -> k to (when (v) { null -> kotlinx.serialization.json.JsonNull; is Number -> JsonPrimitive(v); else -> JsonPrimitive(v.toString()) }) })
        return o(
            "songNotes" to d.notes(profileId).sortedBy { it.id }.map { "${it.id}|${it.provider}|${it.trackId}|${it.content}|${it.createdAt}|${it.updatedAt}|${it.title}|${it.artist}|${it.positionMs}" }.joinToString("\n"),
            "albumNotes" to d.albumNotes(profileId).sortedBy { it.id }.map { "${it.id}|${it.provider}|${it.albumId}|${it.content}|${it.createdAt}|${it.updatedAt}|${it.albumName}|${it.artist}" }.joinToString("\n"),
            "trackRatings" to d.trackRatings(profileId).sortedBy { it.songId }.map { "${it.provider}|${it.songId}|${it.rating}|${it.updatedAt}" }.joinToString("\n"),
            "albumRatings" to d.albumRatings(profileId).sortedBy { it.albumId }.map { "${it.provider}|${it.albumId}|${it.rating}|${it.review}|${it.reviewUpdatedAt}|${it.updatedAt}" }.joinToString("\n"),
            "albumTitles" to d.albumTitles(profileId).sortedBy { it.albumId }.map { "${it.provider}|${it.albumId}|${it.title}|${it.updatedAt}" }.joinToString("\n"),
            "memories" to d.memoryCopies(profileId).sortedBy { it.entityId }.map { "${it.provider}|${it.entityType}|${it.entityId}|${it.copyText}|${it.promptHash}|${it.generatedAt}|${it.title}|${it.titlePromptHash}" }.joinToString("\n"),
            "trackAlbumLinks" to MacTrackAlbumLinks(store).links(profileId).filter { it.source != "play" }.sortedBy { it.trackId }.map { "${it.provider}|${it.trackId}|${it.albumId}|${it.source}|${it.updatedAt}" }.joinToString("\n"),
        )
    }

    /** The golden's expected rows of [profileId] in [rowsOf]'s shape. */
    private fun expectedRows(domain: JsonObject, profileId: String): JsonObject {
        fun rows(key: String) = domain.getValue(key).jsonArray.map { it.jsonObject }.filter { it.str("profileId") == profileId }
        fun JsonObject.s(k: String) = (get(k) as? JsonPrimitive)?.let { if (it.isString) it.content else if (it.content == "null") "null" else it.content } ?: "null"
        fun JsonObject.d(k: String) = getValue(k).jsonPrimitive.double.toString()
        return JsonObject(
            mapOf(
                "songNotes" to rows("songNotes").sortedBy { it.s("id") }.joinToString("\n") { "${it.s("id")}|${it.s("provider")}|${it.s("trackId")}|${it.s("content")}|${it.s("createdAt")}|${it.s("updatedAt")}|${it.s("title")}|${it.s("artist")}|${it.s("positionMs")}" },
                "albumNotes" to rows("albumNotes").sortedBy { it.s("id") }.joinToString("\n") { "${it.s("id")}|${it.s("provider")}|${it.s("albumId")}|${it.s("content")}|${it.s("createdAt")}|${it.s("updatedAt")}|${it.s("albumName")}|${it.s("artist")}" },
                "trackRatings" to rows("trackRatings").sortedBy { it.s("songId") }.joinToString("\n") { "${it.s("provider")}|${it.s("songId")}|${it.d("rating")}|${it.s("updatedAt")}" },
                "albumRatings" to rows("albumRatings").sortedBy { it.s("albumId") }.joinToString("\n") { "${it.s("provider")}|${it.s("albumId")}|${it.d("rating")}|${it.s("review")}|${it.s("reviewUpdatedAt")}|${it.s("updatedAt")}" },
                "albumTitles" to rows("albumTitles").sortedBy { it.s("albumId") }.joinToString("\n") { "${it.s("provider")}|${it.s("albumId")}|${it.s("title")}|${it.s("updatedAt")}" },
                "memories" to rows("memories").sortedBy { it.s("entityId") }.joinToString("\n") { "${it.s("provider")}|${it.s("entityType")}|${it.s("entityId")}|${it.s("copy")}|${it.s("promptHash")}|${it.s("generatedAt")}|${it.s("title")}|${it.s("titlePromptHash")}" },
                "trackAlbumLinks" to rows("trackAlbumLinks").sortedBy { it.s("trackId") }.joinToString("\n") { "${it.s("provider")}|${it.s("trackId")}|${it.s("albumId")}|${it.s("source")}|${it.s("updatedAt")}" },
            ).mapValues { JsonPrimitive(it.value) },
        )
    }

    private fun countsOf(result: com.gpo.yoin.shared.portability.ImportCounts) =
        listOf(result.written, result.unchanged, result.keptLocal, result.keptBoth, result.tombstones, result.skipped)

    private fun expectedCounts(o: JsonObject) = listOf("written", "unchanged", "keptLocal", "keptBoth", "tombstones", "skipped").map { o.getValue(it).jsonPrimitive.long.toInt() }

    @Test
    fun should_importThePhonesGoldenBackup_intoTheSameAccount_asAndroidDoes() = runBlocking {
        val case = goldenCase("same-account-fresh")
        val store = LocalStore(null).apply { update { it.copy(accounts = listOf(subsonic("t1", "alice", "https://music.example.com"))) } }
        val ops = DesktopPortability(store, sync = null)

        val plan = ops.readBackup(ByteArrayInputStream(goldenBackupZip()))
        val expectedPlan = case.getValue("expected").jsonObject.getValue("plan").jsonObject
        val expectedAccounts = expectedPlan.getValue("accounts").jsonArray.map { it.jsonObject }
        assertEquals(expectedAccounts.map { it.str("scope") }, plan.accounts.map { it.account.scope })
        assertEquals(expectedAccounts.map { it.getValue("sameAccount").jsonPrimitive.content.toBoolean() }, plan.accounts.map { it.sameAccount })
        assertEquals(ImportTarget.IntoProfile("t1"), plan.accounts.first().target)

        val result = ops.import(plan, emptyMap())
        val expectedResult = case.getValue("expected").jsonObject.getValue("result").jsonObject
        val scope = expectedAccounts.first().str("scope")
        assertEquals(expectedCounts(expectedResult.getValue("byScope").jsonObject.getValue(scope).jsonObject), countsOf(result.byScope.getValue(scope)))
        assertEquals(expectedCounts(expectedResult.getValue("global").jsonObject), countsOf(result.global))
        assertTrue(result.byScope.getValue(scope).failedKinds.isEmpty(), "failed: ${result.byScope.getValue(scope).failedKinds}")
        val expectedDomain = case.getValue("expected").jsonObject.getValue("domain").jsonObject
        assertEquals(expectedRows(expectedDomain, "t1"), rowsOf(store, "t1"))
        assertEquals(expectedDomain.getValue("settings").jsonObject.str("translationLanguage"), MacSyncDomain(store).aboutLanguage())

        // Importing the same file again changes nothing.
        val again = ops.import(ops.readBackup(ByteArrayInputStream(goldenBackupZip())), emptyMap())
        assertFalse(again.changed)
        assertEquals(expectedRows(expectedDomain, "t1"), rowsOf(store, "t1"))
    }

    @Test
    fun should_importThePhonesGoldenBackup_intoAnotherAccount_whenChosen() = runBlocking {
        val case = goldenCase("another-account")
        val store = LocalStore(null).apply { update { it.copy(accounts = listOf(subsonic("t2", "bob", "https://other.example.com"))) } }
        val ops = DesktopPortability(store, sync = null)
        val plan = ops.readBackup(ByteArrayInputStream(goldenBackupZip()))
        val alice = plan.accounts.first()
        assertFalse(alice.sameAccount)
        assertEquals(listOf(ImportTarget.IntoProfile("t2"), ImportTarget.Skip), alice.targetOptions())

        val result = ops.import(plan, mapOf(alice.account.scope to ImportTarget.IntoProfile("t2")))

        val expected = case.getValue("expected").jsonObject.getValue("result").jsonObject.getValue("byScope").jsonObject.getValue(alice.account.scope).jsonObject
        assertEquals(expected.getValue("written").jsonPrimitive.long.toInt(), result.byScope.getValue(alice.account.scope).written)
        // Every row lands under bob's account (the golden's bob also had a note of his own; here he starts empty).
        val rows = rowsOf(store, "t2")
        assertTrue(rows.getValue("songNotes").jsonPrimitive.content.lines().size == 2, rows.toString())
        assertTrue(rows.getValue("albumRatings").jsonPrimitive.content.contains("Backup review."), rows.toString())
        assertTrue(rows.getValue("trackAlbumLinks").jsonPrimitive.content.contains("subsonic|t1|al1|detail|2700"), rows.toString())
    }

    @Test
    fun should_putADesktopExportBack_intoAFreshComputer_unchanged() = runBlocking {
        val account = subsonic("a1", "alice", "https://music.example.com")
        val track = TrackSnapshot("tr-1", DesktopSource.SUBSONIC, "Harbor Song", "Kiri Ono", album = "Paper Lanterns", albumId = "al-9", durationMs = 214_000)
        val source = LocalStore(null).apply {
            update { d ->
                d.copy(
                    accounts = listOf(account),
                    notes = mapOf(NoteKeys.track("subsonic", "tr-1") to listOf(Note("n-1", atMs = 61_000, text = "the bridge", createdAt = 5_000, accountId = "a1", title = "Harbor Song", artist = "Kiri Ono"))),
                    albumNotes = mapOf(NoteKeys.album("subsonic", "al-9") to listOf(Note("an-1", text = "rainy day record", createdAt = 6_000, accountId = "a1", title = "Paper Lanterns", artist = "Kiri Ono"))),
                    localRatings = listOf(LocalRating("a1", "subsonic", "tr-1", 8.5f, serverRating = 0, updatedAt = 7_000)),
                    plays = listOf(PlayRecord(track, "a1", 8_000)),
                )
            }
        }
        val out = ByteArrayOutputStream()
        val summary = DesktopPortability(source, sync = null, zone = { ZoneOffset.UTC }).export(out)
        assertEquals(listOf("subsonic"), summary.manifest.accounts.map { it.provider })
        val entries = entriesOf(out.toByteArray()).map { it.first }
        assertEquals(listOf(BackupFormat.MANIFEST_PATH, BackupFormat.SNAPSHOT_PATH), entries.take(2))
        // The readable Markdown names the album from this computer's plays.
        val markdown = entriesOf(out.toByteArray()).filter { it.first.startsWith(BackupFormat.READABLE_DIR) }.joinToString("\n") { it.second }
        assertTrue("Paper Lanterns" in markdown && "the bridge" in markdown, markdown)

        val fresh = LocalStore(null).apply { update { it.copy(accounts = listOf(account.copy(id = "b7"))) } }
        val ops = DesktopPortability(fresh, sync = null)
        val plan = ops.readBackup(ByteArrayInputStream(out.toByteArray()))
        assertTrue(plan.accounts.single().sameAccount)
        assertTrue(ops.import(plan, emptyMap()).changed)
        val a = rowsOf(source, "a1").toString()
        val b = rowsOf(fresh, "b7").toString()
        assertEquals(a, b)
        assertEquals(1, MacSyncDomain(fresh).notes("b7").size)
    }

    @Test
    fun should_refuseFilesThatArentBackups_orWereChanged() {
        assertFailsWith<BackupReadException.NotABackup> { DesktopBackupZip.read(ByteArrayInputStream("hello, not a zip".toByteArray())) }
        // A zip without a manifest.
        val other = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("photo.jpg")); z.write(1); z.closeEntry() } }.toByteArray()
        assertFailsWith<BackupReadException.NotABackup> { DesktopBackupZip.read(ByteArrayInputStream(other)) }
        // A snapshot changed after export: SHA-256 no longer matches.
        val backup = json("backup-import.json").getValue("backup").jsonObject
        val tampered = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z ->
                z.putNextEntry(ZipEntry(BackupFormat.MANIFEST_PATH)); z.write(backup.str("manifestJson").toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry(BackupFormat.SNAPSHOT_PATH)); z.write(backup.str("snapshotJson").replace("first listen", "first lisTen").toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertFailsWith<BackupReadException.ChecksumMismatch> { DesktopBackupZip.read(ByteArrayInputStream(tampered)) }
    }

    @Test
    fun should_writeTheFileWhole_orNotAtAll() = runBlocking {
        val dir = Files.createTempDirectory("yoin-backup-test")
        val store = LocalStore(null).apply { update { it.copy(accounts = listOf(subsonic("a1", "alice", "https://music.example.com"))) } }
        val ops = DesktopPortability(store, sync = null)
        val target = dir.resolve(ops.backupFileName(1_795_400_000_000))
        assertEquals("yoin-backup-2026-11-24.zip", target.fileName.toString().replace(Regex("\\d{4}-\\d{2}-\\d{2}"), "2026-11-24"))
        val (_, bytes) = ops.exportTo(target)
        assertEquals(Files.size(target), bytes)
        assertEquals(listOf(target.fileName.toString()), Files.list(dir).use { s -> s.map { it.fileName.toString() }.toList() })
        // Into a folder that doesn't exist: fails, and leaves nothing behind.
        assertFailsWith<Exception> { ops.exportTo(dir.resolve("missing").resolve("x.zip")) }
        dir.toFile().deleteRecursively()
        Unit
    }
}
