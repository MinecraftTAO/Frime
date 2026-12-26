/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.config

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class DirectBootDirectoryStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun destination() = File(temp.root, "de/assets")

    @Test fun incrementalSyncSkipsUnchangedFilesAndUpdatesChangedOnes() {
        val src = temp.newFolder("src")
        val a = File(src, "a.bin").apply { writeBytes(byteArrayOf(1, 2, 3)); setLastModified(10_000L) }
        val nested = File(File(src, "theme1").apply { mkdirs() }, "icon.png").apply {
            writeBytes(byteArrayOf(4, 5, 6, 7))
            setLastModified(20_000L)
        }
        val store = DirectBootDirectoryStore(destination(), maxFileBytes = 1024, maxTotalBytes = 4096)
        store.syncFrom(src)

        val dstA = File(destination(), "a.bin")
        val dstNested = File(destination(), "theme1/icon.png")
        assertArrayEquals(byteArrayOf(1, 2, 3), dstA.readBytes())
        assertEquals(10_000L, dstA.lastModified())
        assertArrayEquals(byteArrayOf(4, 5, 6, 7), dstNested.readBytes())
        assertEquals(20_000L, dstNested.lastModified())

        // Tamper dstA content with identical length & mtime: incremental sync must skip it.
        dstA.writeBytes(byteArrayOf(9, 9, 9))
        dstA.setLastModified(10_000L)
        store.syncFrom(src)
        assertArrayEquals(byteArrayOf(9, 9, 9), dstA.readBytes())

        // Change source mtime: incremental sync must refresh dstA.
        a.setLastModified(30_000L)
        store.syncFrom(src)
        assertArrayEquals(byteArrayOf(1, 2, 3), dstA.readBytes())
        assertEquals(30_000L, dstA.lastModified())

        // Delete nested file: destination file and empty subdirectory are pruned.
        assertTrue(nested.delete())
        store.syncFrom(src)
        assertFalse(dstNested.exists())
        assertFalse(File(destination(), "theme1").exists())
        assertTrue(dstA.isFile)
    }

    @Test fun enforcesPerFileAndTotalByteLimitsAndIgnoresTmpFiles() {
        val src = temp.newFolder("src-limits")
        File(src, "01.bin").writeBytes(ByteArray(60) { 1 })
        File(src, "02.bin").writeBytes(ByteArray(60) { 2 })
        File(src, "03-too-big.bin").writeBytes(ByteArray(120) { 3 })
        File(src, "04.bin.tmp").writeBytes(ByteArray(10) { 4 })

        val store = DirectBootDirectoryStore(destination(), maxFileBytes = 100, maxTotalBytes = 100)
        store.syncFrom(src)

        assertTrue(File(destination(), "01.bin").isFile)
        assertFalse("Total budget exceeded", File(destination(), "02.bin").exists())
        assertFalse("Per-file budget exceeded", File(destination(), "03-too-big.bin").exists())
        assertFalse("Temp files must be skipped", File(destination(), "04.bin.tmp").exists())
    }

    @Test fun ignoresSymlinksPointingOutsideSourceRoot() {
        val src = temp.newFolder("src-sym")
        val outside = temp.newFile("secret.bin").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        File(src, "ok.bin").writeBytes(byteArrayOf(1, 2))
        Files.createSymbolicLink(File(src, "escape.bin").toPath(), outside.toPath())

        val store = DirectBootDirectoryStore(destination(), maxFileBytes = 1024, maxTotalBytes = 4096)
        store.syncFrom(src)

        assertTrue(File(destination(), "ok.bin").isFile)
        assertFalse(File(destination(), "escape.bin").exists())
    }

    @Test fun unavailableStoragePreservesSnapshotWhileDeletedSourceClearsIt() {
        val src = temp.newFolder("src-state")
        File(src, "sound.wav").writeBytes(byteArrayOf(1, 2, 3, 4))
        val store = DirectBootDirectoryStore(destination(), maxFileBytes = 1024, maxTotalBytes = 4096)
        store.syncFrom(src)
        assertTrue(File(destination(), "sound.wav").isFile)

        store.syncFrom(null)
        assertTrue(File(destination(), "sound.wav").isFile)

        assertTrue(src.deleteRecursively())
        store.syncFrom(src)
        assertFalse(destination().exists())
    }
}
