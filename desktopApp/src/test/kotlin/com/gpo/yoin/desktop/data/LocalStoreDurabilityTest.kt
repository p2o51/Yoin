package com.gpo.yoin.desktop.data

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/** Mac 0.8 WP2: a damaged or half-written store.json never turns into an empty store that overwrites it. */
class LocalStoreDurabilityTest {
    private val dir: Path = Files.createTempDirectory("yoin-durable")
    private val file: Path = dir.resolve("store.json")

    /** No background saves (a stopped scope): each test writes with flush(), so the backups it counts are its own. */
    private val noBackground = CoroutineScope(Job().apply { cancel() })

    private fun store(interval: Duration = Duration.ZERO, clock: () -> Long = System::currentTimeMillis) =
        LocalStore(file, noBackground, backupInterval = interval, clock = clock)

    private fun LocalStore.writeNote(text: String) {
        addNote("subsonic:1", Note(id = text, text = text))
        assertTrue(flush())
    }

    private fun notesOf(s: LocalStore) = s.data.value.notes["subsonic:1"].orEmpty().map { it.text }

    private fun corruptCopies() = dir.listDirectoryEntries("store.json.corrupt-*")

    @Test
    fun should_keepTheDamagedFileAndLoadTheLastBackup_when_storeJsonIsCorrupt() {
        store().apply { writeNote("first"); writeNote("second") } // bak.1 = [first], store.json = [first, second]
        file.writeText("{\"settings\": {nope")

        val s = store()

        val opened = assertIs<StoreOpen.Recovered>(s.opened)
        assertEquals(dir.resolve("store.json.bak.1"), opened.backup)
        assertEquals("{\"settings\": {nope", assertNotNull(opened.corruptCopy).readText(), "the damaged file is kept as it was")
        assertEquals(listOf("first"), notesOf(s))
        assertFalse(s.readOnly)
        // store.json is whole again straight away, and the next store reads it normally.
        assertEquals(listOf("first"), notesOf(store()))
        assertIs<StoreOpen.Loaded>(store().opened)
    }

    @Test
    fun should_recoverFromTheBackup_when_storeJsonIsHalfWritten() {
        store().apply { writeNote("first"); writeNote("second") }
        val whole = Files.readAllBytes(file)
        Files.write(file, whole.copyOf(whole.size / 2)) // a write cut off half way (an older build, a full disk)

        val s = store()

        assertIs<StoreOpen.Recovered>(s.opened)
        assertEquals(listOf("first"), notesOf(s))
        assertEquals(whole.copyOf(whole.size / 2).toList(), Files.readAllBytes(corruptCopies().single()).toList())
    }

    @Test
    fun should_treatAnEmptyFileAsDamaged_when_storeJsonHasZeroBytes() {
        store().apply { writeNote("first"); writeNote("second") }
        Files.write(file, ByteArray(0))

        val s = store()

        assertIs<StoreOpen.Recovered>(s.opened)
        assertEquals(listOf("first"), notesOf(s))
    }

    @Test
    fun should_ignoreTheLeftoverTempFile_when_aWriteWasInterrupted() {
        store().writeNote("kept")
        dir.resolve("store.json.tmp").writeText("{\"notes\": {\"subsonic:1\": [{\"text\": \"half") // the crash happened here

        val s = store()

        assertIs<StoreOpen.Loaded>(s.opened)
        assertEquals(listOf("kept"), notesOf(s))
        assertFalse(Files.exists(dir.resolve("store.json.tmp")), "the stale temp file is cleared")
        assertTrue(corruptCopies().isEmpty())
    }

    @Test
    fun should_startEmptyButKeepTheFile_when_noBackupReads() {
        file.writeText("not json at all")
        dir.resolve("store.json.bak.1").writeText("[also broken")

        val s = store()

        val opened = assertIs<StoreOpen.Recovered>(s.opened)
        assertNull(opened.backup)
        assertTrue(notesOf(s).isEmpty())
        s.writeNote("new")
        s.writeNote("newer")
        assertEquals("not json at all", corruptCopies().single().readText(), "later saves never touch the damaged copy")
    }

    @Test
    fun should_skipADamagedBackup_when_restoring() {
        store().apply { writeNote("a"); writeNote("b"); writeNote("c") } // bak.1 = [a, b], bak.2 = [a]
        dir.resolve("store.json.bak.1").writeText("{broken")
        file.writeText("{broken too")

        val s = store()

        assertEquals(dir.resolve("store.json.bak.2"), assertIs<StoreOpen.Recovered>(s.opened).backup)
        assertEquals(listOf("a"), notesOf(s))
    }

    @Test
    fun should_keepThreeBackupsNewestFirst_when_savingOften() {
        val s = store()
        listOf("1", "2", "3", "4", "5").forEach { s.writeNote(it) }

        val backups = dir.listDirectoryEntries("store.json.bak.*").map { it.name }.sorted()
        assertEquals(listOf("store.json.bak.1", "store.json.bak.2", "store.json.bak.3"), backups)
        fun countIn(name: String) = LocalStore(Files.copy(dir.resolve(name), dir.resolve("probe-$name.json")), noBackground).data.value
            .notes["subsonic:1"].orEmpty().size
        assertEquals(listOf(4, 3, 2), listOf("store.json.bak.1", "store.json.bak.2", "store.json.bak.3").map(::countIn))
        backups.forEach {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve(it))))
        }
    }

    @Test
    fun should_backUpOncePerInterval_when_savesComeQuickly() {
        var now = 0L
        val s = store(interval = 1.hours) { now }
        s.writeNote("1") // first write of the run: nothing on disk yet to back up
        s.writeNote("2") // within the hour: no new backup
        s.writeNote("3")
        assertTrue(dir.listDirectoryEntries("store.json.bak.*").isEmpty())
        now += 2.hours.inWholeMilliseconds
        s.writeNote("4")
        assertEquals(listOf("1", "2", "3"), notesOf(LocalStore(Files.copy(dir.resolve("store.json.bak.1"), dir.resolve("probe.json")), noBackground)))
        // A new run backs up before its first write.
        val next = store(interval = 1.hours) { now }
        next.writeNote("5")
        assertEquals(listOf("1", "2", "3", "4"), notesOf(LocalStore(Files.copy(dir.resolve("store.json.bak.1"), dir.resolve("probe2.json")), noBackground)))
    }

    @Test
    fun should_reportTheFailureAndKeepTheOldFile_when_aSaveFails() {
        val s = store()
        s.writeNote("on disk")
        val before = file.readText()
        // The temp file's place is taken by a directory that can't be removed: the write can't happen.
        val blocker = Files.createDirectory(dir.resolve("store.json.tmp"))
        Files.createFile(blocker.resolve("x"))
        s.addNote("subsonic:1", Note(id = "lost?", text = "lost?"))

        assertFalse(s.flush())
        assertNotNull(s.saveError.value)
        assertEquals(before, file.readText(), "store.json is the last whole write")

        Files.delete(blocker.resolve("x"))
        Files.delete(blocker)
        assertTrue(s.flush())
        assertNull(s.saveError.value)
        assertEquals(listOf("on disk", "lost?"), notesOf(store()))
    }

    @Test
    fun should_neverWrite_when_theDamagedFileCantBeSetAside() {
        file.writeText("garbage")
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-x------"))
        try {
            val s = store()
            val opened = assertIs<StoreOpen.Recovered>(s.opened)
            assertNull(opened.corruptCopy)
            assertTrue(s.readOnly)
            s.addNote("subsonic:1", Note(text = "x"))
            assertFalse(s.flush())
            assertNotNull(s.saveError.value)
            assertEquals("garbage", file.readText())
        } finally {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
        }
    }

    @Test
    fun should_keepOwnerOnlyPermissions_when_writingAtomically() {
        val target = dir.resolve("sub/x.json")
        AtomicFiles.write(target, "{}".toByteArray())
        AtomicFiles.write(target, "{\"a\":1}".toByteArray())
        assertEquals("{\"a\":1}", target.readText())
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)))
        assertEquals(listOf("x.json"), target.parent.listDirectoryEntries().map { it.name }, "no temp file left behind")
    }
}
