package com.gpo.yoin.desktop.app

import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Mac 0.8 WP2: the error log rolls, catches uncaught exceptions, and never holds a token. */
class CrashLogTest {
    private val secrets = listOf(
        "s3cr3tT0ken", "saltyS4lt", "hunter2pw", "BQDyRefresh", "AQBaccess", "ya29.a0AfH6SMBx", "1//0gLongGoogleRefresh",
        "eyJhbGciOiJFUzI1NiJ9.eyJpc3MiOiJURUFNIn0.c2lnbmF0dXJl", "authC0de", "verif1er", "cl1entS3cret", "AIzaKeyValue",
    )

    private val samples = listOf(
        "GET https://nd.example/rest/ping.view?u=me&t=s3cr3tT0ken&s=saltyS4lt&v=1.16.1&c=Yoin",
        "https://nd.example/rest/stream.view?id=1&u=me&p=hunter2pw",
        """{"access_token":"AQBaccess","token_type":"Bearer","refresh_token":"BQDyRefresh","expires_in":3600}""",
        "Authorization: Bearer ya29.a0AfH6SMBx",
        "header authorization=Bearer AQBaccess",
        "refresh failed for 1//0gLongGoogleRefresh",
        "Music-User-Token eyJhbGciOiJFUzI1NiJ9.eyJpc3MiOiJURUFNIn0.c2lnbmF0dXJl rejected",
        "yoin://auth/spotify/callback?code=authC0de&state=xyz",
        "POST /token grant_type=authorization_code&code_verifier=verif1er&client_secret=cl1entS3cret",
        "https://www.googleapis.com/drive/v3/files?key=AIzaKeyValue&fields=id",
        """{"developerToken": "eyJhbGciOiJFUzI1NiJ9.eyJpc3MiOiJURUFNIn0.c2lnbmF0dXJl"}""",
        "password=hunter2pw",
    )

    @Test
    fun should_removeEveryToken_when_redacting() {
        samples.forEach { line ->
            val out = LogRedactor.redact(line)
            secrets.forEach { secret -> assertFalse(secret in out, "\"$secret\" survived in: $out") }
            assertTrue("REDACTED" in out, out)
        }
    }

    @Test
    fun should_keepOrdinaryText_when_nothingIsSecret() {
        val plain = "yoin.spotify: 404 on /v1/me/player (device gone); retrying in 2 s, 3 tokens left"
        assertEquals(plain, LogRedactor.redact(plain))
        assertEquals(
            "https://nd.example/rest/getAlbum.view?id=al-1&u=REDACTED&v=1.16.1",
            LogRedactor.redact("https://nd.example/rest/getAlbum.view?id=al-1&u=me&v=1.16.1"),
        )
    }

    @Test
    fun should_redactAndRoll_when_writingTheLog() {
        val dir = Files.createTempDirectory("yoin-log")
        val log = RollingLog(dir, maxBytes = 600, keep = 3)
        repeat(20) { i -> log.write("WARN", "net", "try $i: ${samples[i % samples.size]}") }

        val files = dir.listDirectoryEntries().map { it.name }.sorted()
        assertEquals(listOf("yoin.log", "yoin.log.1", "yoin.log.2"), files)
        val all = files.joinToString("\n") { dir.resolve(it).readText() }
        secrets.forEach { assertFalse(it in all, "\"$it\" reached the log") }
        assertTrue("try 19" in dir.resolve("yoin.log").readText(), "the newest lines are in yoin.log")
        files.forEach { assertTrue(Files.size(dir.resolve(it)) <= 600 + 200) }
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("yoin.log"))))
    }

    @Test
    fun should_logTheStackTraceRedacted_when_aThreadDiesUncaught() {
        val dir = Files.createTempDirectory("yoin-crash")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        try {
            CrashLog.install(dir, teeStdErr = false)
            val t = Thread({ throw IllegalStateException("boom at https://nd.example/rest/x?u=me&t=s3cr3tT0ken&s=saltyS4lt") }, "worker-7")
            t.start()
            t.join()
            CrashLog.warn("store", "save failed", RuntimeException("Bearer AQBaccess"))
        } finally {
            CrashLog.uninstall(previous)
        }
        val text = dir.resolve("yoin.log").readText()
        assertTrue("ERROR uncaught: on thread \"worker-7\"" in text, text)
        assertTrue("java.lang.IllegalStateException: boom at https://nd.example/rest/x?u=REDACTED&t=REDACTED&s=REDACTED" in text, text)
        assertTrue("at com.gpo.yoin.desktop.app.CrashLogTest" in text, "the stack trace is there")
        assertTrue("WARN store: save failed" in text)
        listOf("s3cr3tT0ken", "saltyS4lt", "AQBaccess").forEach { assertFalse(it in text, "\"$it\" reached the log") }
        CrashLog.warn("after", "uninstall writes nothing")
        assertFalse("uninstall writes nothing" in dir.resolve("yoin.log").readText())
    }
}
