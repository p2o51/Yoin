package com.gpo.yoin.desktop.app

import java.io.BufferedReader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Mac 0.8 WP2: two Yoin processes never run on one data dir (one store.json). */
class SingleInstanceTest {
    // Unix socket paths are limited to ~104 bytes: keep the dir short (Windows' temp folder is short enough).
    private val dir: Path = if (com.gpo.yoin.desktop.DesktopOs.isWindows) Files.createTempDirectory("yoin-si") else Files.createTempDirectory(Paths.get("/tmp"), "yoin-si")
    private var child: Process? = null

    @AfterTest
    fun tearDown() {
        child?.let { p ->
            runCatching { p.outputStream.close() }
            if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly()
        }
        dir.toFile().deleteRecursively()
    }

    /** Another JVM that takes [dir] (SingleInstanceChild); returns once it holds it. */
    private fun startChild(): BufferedReader {
        val java = Paths.get(System.getProperty("java.home"), "bin", "java").toString()
        val p = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), SingleInstanceChild::class.java.name, dir.toString())
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        child = p
        val out = p.inputStream.bufferedReader()
        assertEquals("primary", out.readLine())
        return out
    }

    @Test
    fun should_handOffToTheRunningApp_when_launchedAgainInAnotherProcess() {
        val childOut = startChild()

        val second = SingleInstance.acquire(dir) { error("the second launch must not become primary") }

        assertEquals(SingleInstance.Outcome.HandedOff, second)
        assertEquals("activated", childOut.readLine(), "the first app was asked to come to the front")
    }

    @Test
    fun should_refuse_when_theRunningAppDoesNotAnswer() {
        startChild()
        Files.delete(SingleInstance.socketFor(dir)) // the first app holds the lock but can't be reached

        assertEquals(SingleInstance.Outcome.Refused, SingleInstance.acquire(dir) {})
    }

    @Test
    fun should_takeTheDataDir_when_theOtherProcessHasQuit() {
        startChild()
        val p = child!!
        p.outputStream.close() // the child quits (its lock goes with the process)
        assertTrue(p.waitFor(10, TimeUnit.SECONDS))

        val again = assertIs<SingleInstance.Outcome.Primary>(SingleInstance.acquire(dir) {})
        again.instance.close()
    }

    @Test
    fun should_useAShortSocketPath_when_theDataDirIsDeep() {
        val deep = dir.resolve("a".repeat(60)).resolve("b".repeat(60))
        val socket = SingleInstance.socketFor(deep)
        assertTrue(socket.toString().toByteArray().size <= 104, "$socket")
        assertEquals(socket, SingleInstance.socketFor(deep), "the same dir finds the same socket")
        val activated = CountDownLatch(1)
        val first = assertIs<SingleInstance.Outcome.Primary>(SingleInstance.acquire(deep) { activated.countDown() })
        try {
            assertTrue(first.instance.listening)
            assertEquals(SingleInstance.Outcome.HandedOff, SingleInstance.acquire(deep) {})
            assertTrue(activated.await(5, TimeUnit.SECONDS))
        } finally {
            first.instance.close()
        }
    }

    @Test
    fun should_activateThePrimary_when_askedFromTheSameProcess() {
        val activated = CountDownLatch(1)
        val first = assertIs<SingleInstance.Outcome.Primary>(SingleInstance.acquire(dir) { activated.countDown() })
        try {
            assertTrue(first.instance.listening)
            assertEquals(SingleInstance.Outcome.HandedOff, SingleInstance.acquire(dir) {})
            assertTrue(activated.await(5, TimeUnit.SECONDS))
        } finally {
            first.instance.close()
        }
        assertIs<SingleInstance.Outcome.Primary>(SingleInstance.acquire(dir) {}).instance.close()
    }
}

/** The "first app" for [SingleInstanceTest]: takes the dir, says so, reports activations, quits when stdin closes. */
object SingleInstanceChild {
    @JvmStatic
    fun main(args: Array<String>) {
        val outcome = SingleInstance.acquire(Paths.get(args[0])) {
            println("activated")
            System.out.flush()
        }
        println(if (outcome is SingleInstance.Outcome.Primary) "primary" else "not primary: $outcome")
        System.out.flush()
        System.`in`.read() // until the test closes our stdin
        (outcome as? SingleInstance.Outcome.Primary)?.instance?.close()
    }
}
