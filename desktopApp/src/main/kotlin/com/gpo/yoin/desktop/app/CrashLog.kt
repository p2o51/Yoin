package com.gpo.yoin.desktop.app

import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import java.io.OutputStream
import java.io.PrintStream
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Takes secrets out of text before it reaches a log: Subsonic's credential parameters ([SubsonicClient.redactCredentials]),
 * OAuth parameters and JSON fields (tokens, codes, verifiers, secrets), `Authorization` / `Bearer` values, JWTs (Apple
 * Music developer and user tokens, Google id tokens) and Google access / refresh tokens.
 */
object LogRedactor {
    private const val R = "REDACTED"
    private const val KEYS =
        "access_token|refresh_token|id_token|code|code_verifier|client_secret|token|key|api_?key|password|passwd|secret|sig|signature"
    private val queryParams = Regex("""(?i)([?&#;](?:$KEYS)=)[^&#\s"'<>]*""")
    private val jsonFields = Regex(
        """(?i)("(?:access_?token|refresh_?token|id_?token|token|salt|password|secret|client_?secret|code_?verifier|""" +
            """developer_?token|music_?user_?token|user_?token|authorization|api_?key)"\s*:\s*")(?:[^"\\]|\\.)*"""",
    )
    private val authHeader = Regex("""(?i)(authorization\s*[:=]\s*)(?:(bearer|basic)\s+)?[^\s,;"']+""")
    private val bearer = Regex("""(?i)\b(bearer)\s+[A-Za-z0-9._~+/=-]+""")
    private val keyValue = Regex("""(?i)\b((?:access_token|refresh_token|id_token|client_secret|code_verifier|password|secret|token)\s*[=:]\s*)[^\s,&"';]+""")
    private val jwt = Regex("""eyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]*""")
    private val googleAccess = Regex("""\bya29\.[A-Za-z0-9._-]+""")
    private val googleRefresh = Regex("""\b1//[A-Za-z0-9._-]{10,}""")

    fun redact(text: String): String {
        var s = SubsonicClient.redactCredentials(text)
        s = jwt.replace(s, R)
        s = googleAccess.replace(s, R)
        s = googleRefresh.replace(s, R)
        s = jsonFields.replace(s) { it.groupValues[1] + R + "\"" }
        s = authHeader.replace(s) { m -> m.groupValues[1] + (m.groupValues[2].takeIf { it.isNotEmpty() }?.let { "$it " } ?: "") + R }
        s = bearer.replace(s) { it.groupValues[1] + " " + R }
        s = queryParams.replace(s) { it.groupValues[1] + R }
        s = keyValue.replace(s) { it.groupValues[1] + R }
        return s
    }
}

/**
 * A rolling log file: [dir]/yoin.log, moved to yoin.log.1 (… yoin.log.[keep]-1) when it passes [maxBytes]. Owner-only
 * permissions; every line goes through [LogRedactor]. Writing never throws (a log that can't be written is skipped).
 */
class RollingLog(val dir: Path, private val maxBytes: Long = 1_000_000, private val keep: Int = 3) {
    val file: Path = dir.resolve("yoin.log")
    private val stamp = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    @Synchronized
    fun write(level: String, tag: String, message: String, error: Throwable? = null) {
        runCatching {
            val text = buildString {
                append(OffsetDateTime.now().format(stamp)).append(' ').append(level).append(' ').append(tag).append(": ")
                append(message).append('\n')
                if (error != null) {
                    val sw = StringWriter()
                    error.printStackTrace(PrintWriter(sw))
                    append(sw.toString())
                    if (!endsWith('\n')) append('\n')
                }
            }
            val bytes = LogRedactor.redact(text).toByteArray(Charsets.UTF_8)
            Files.createDirectories(dir)
            if (Files.exists(file) && Files.size(file) + bytes.size > maxBytes) roll()
            val existed = Files.exists(file)
            Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            if (!existed) runCatching { Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------")) }
        }
    }

    private fun roll() {
        for (i in keep - 1 downTo 1) {
            val from = if (i == 1) file else dir.resolve("yoin.log.${i - 1}")
            if (Files.exists(from)) Files.move(from, dir.resolve("yoin.log.$i"), StandardCopyOption.REPLACE_EXISTING)
        }
        if (keep <= 1) Files.deleteIfExists(file)
    }
}

/**
 * The desktop app's error log, `~/Library/Logs/Yoin Desktop/yoin.log` (Console.app shows it under Log Reports):
 * uncaught exceptions on any thread, coroutine failures on the app's scopes ([coroutineHandler]), store and sync
 * trouble, and a copy of the app's own `System.err` lines — all redacted ([LogRedactor]). Before [install] (tests)
 * nothing is written.
 */
object CrashLog {
    @Volatile
    var log: RollingLog? = null
        private set

    private var originalErr: PrintStream = System.err

    /** `-Dyoin.desktop.logDir` (tests, screenshots), else ~/Library/Logs/Yoin Desktop ([com.gpo.yoin.desktop.DesktopOs.logDir]). */
    fun defaultDir(): Path = (System.getProperty("yoin.desktop.logDir") ?: System.getenv("YOIN_DESKTOP_LOGDIR"))?.let { Paths.get(it) }
        ?: com.gpo.yoin.desktop.DesktopOs.logDir()

    /** Logs to [dir] from now on: the default uncaught-exception handler, and `System.err` copied into the log. */
    @Synchronized
    fun install(dir: Path = defaultDir(), teeStdErr: Boolean = true) {
        val l = RollingLog(dir)
        log = l
        l.write(
            "INFO", "app",
            "start: ${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, Java ${System.getProperty("java.runtime.version")}",
        )
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            error("uncaught", "on thread \"${t.name}\"", e)
            if (previous != null) {
                previous.uncaughtException(t, e)
            } else {
                originalErr.println("Exception in thread \"${t.name}\" ${LogRedactor.redact(e.toString())}")
            }
        }
        if (teeStdErr) {
            originalErr = System.err
            System.setErr(PrintStream(TeeLines(originalErr) { line -> l.write("ERR", "stderr", line) }, true, Charsets.UTF_8))
        }
    }

    /** Undoes [install] (tests): no log, the previous uncaught handler and stderr back. */
    @Synchronized
    internal fun uninstall(previousHandler: Thread.UncaughtExceptionHandler?) {
        log = null
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        if (System.err !== originalErr) System.setErr(originalErr)
    }

    fun info(tag: String, message: String) = log?.write("INFO", tag, message)

    fun warn(tag: String, message: String, error: Throwable? = null) = log?.write("WARN", tag, message, error)

    fun error(tag: String, message: String, error: Throwable? = null) = log?.write("ERROR", tag, message, error)

    /** For the app's coroutine scopes: a failure in a launched job is logged instead of only reaching stderr. */
    val coroutineHandler = CoroutineExceptionHandler { context, e ->
        error("coroutine", "job ${context[kotlinx.coroutines.CoroutineName]?.name ?: ""} failed", e)
        originalErr.println("Coroutine failure: ${LogRedactor.redact(e.toString())}")
    }
}

/** Passes bytes on to [out] unchanged and hands each complete line (UTF-8) to [line]. */
private class TeeLines(private val out: OutputStream, private val line: (String) -> Unit) : OutputStream() {
    private val buf = java.io.ByteArrayOutputStream()

    @Synchronized
    override fun write(b: Int) {
        out.write(b)
        if (b == '\n'.code) emit() else buf.write(b)
    }

    @Synchronized
    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        for (i in off until off + len) if (b[i] == '\n'.code.toByte()) emit() else buf.write(b[i].toInt())
    }

    override fun flush() = out.flush()

    private fun emit() {
        val s = buf.toString(Charsets.UTF_8).trimEnd('\r')
        buf.reset()
        if (s.isNotBlank()) line(s)
    }
}
