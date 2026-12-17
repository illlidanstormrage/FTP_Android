package com.ftpserver.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertTrue
import org.junit.Test

class ListFormatterTest {

    @Test
    fun readOnlyFileLosesWriteBits() {
        val file = tempFile()
        val line = ListFormatter.unixLine(file, "a.txt", FtpPermissions.ReadOnlyAccess)
        assertTrue(line.startsWith("-r--r--r--"))
    }

    @Test
    fun fullAccessFileGainsWriteBit() {
        val file = tempFile()
        val line = ListFormatter.unixLine(file, "a.txt", FtpPermissions.FullAccess)
        assertTrue(line.startsWith("-rw-r--r--"))
    }

    @Test
    fun directoryKeepsExecuteBitWhenReadOnly() {
        val dir = Files.createTempDirectory("listfmt").toFile()
        try {
            val line = ListFormatter.unixLine(dir, dir.name, FtpPermissions.ReadOnlyAccess)
            assertTrue(line.startsWith("dr-xr-xr-x"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun filePermReflectsEveryCommand() {
        val file = tempFile()
        val full = ListFormatter.mlsdLine(file, "a.txt", "file", FtpPermissions.FullAccess)
        assertTrue(full.contains("perm=rwadf;"))
        val readOnly = ListFormatter.mlsdLine(file, "a.txt", "file", FtpPermissions.ReadOnlyAccess)
        assertTrue(readOnly.contains("perm=r;"))
        val uploadOnly = ListFormatter.mlsdLine(file, "a.txt", "file", FtpPermissions.UploadAccess)
        assertTrue(uploadOnly.contains("perm=rwa;"))
    }

    @Test
    fun directoryPermReflectsEveryCommand() {
        val dir = Files.createTempDirectory("listfmtdir").toFile()
        try {
            val full = ListFormatter.mlsdLine(dir, ".", "cdir", FtpPermissions.FullAccess)
            assertTrue(full.contains("perm=elcwmpdf;"))
            val readOnly = ListFormatter.mlsdLine(dir, ".", "cdir", FtpPermissions.ReadOnlyAccess)
            assertTrue(readOnly.contains("perm=el;"))
            val noList = ListFormatter.mlsdLine(dir, ".", "cdir", FtpPermissions.FullAccess.copy(list = false))
            assertTrue(noList.contains("perm=ecwmpdf;"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun tempFile(): File {
        val file = Files.createTempFile("listfmt", ".txt").toFile()
        file.writeText("x")
        file.deleteOnExit()
        return file
    }
}
