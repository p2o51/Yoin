package com.gpo.yoin.desktop.data

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.assertEquals

/** The file system has POSIX permissions (not Windows: there the user's profile folder is private instead). */
val posixFileSystem: Boolean = "posix" in FileSystems.getDefault().supportedFileAttributeViews()

/** [path] is readable and writable by its owner only — where the file system has POSIX permissions. */
fun assertOwnerOnly(path: Path) {
    if (!posixFileSystem) return
    assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(path)))
}
