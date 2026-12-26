/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.config

import org.fcitx.fcitx5.android.utils.FileUtil
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Incrementally mirrors a directory of small user assets into device-protected storage.
 *
 * Unchanged files (same length and lastModified) are skipped, changed files are replaced
 * atomically, deleted files and empty subdirectories are pruned, symlink escapes are ignored,
 * and per-file/total byte budgets prevent filling device-protected storage.
 *
 * All calls run on the sync worker, never in a getter.
 */
internal class DirectBootDirectoryStore(
    private val destination: File,
    private val maxFileBytes: Long,
    private val maxTotalBytes: Long,
    private val maxDepth: Int = 2,
    private val fileFilter: (relativePath: String, file: File) -> Boolean = { _, _ -> true }
) {
    init {
        require(maxFileBytes > 0)
        require(maxTotalBytes >= maxFileBytes)
        require(maxDepth >= 0)
    }

    fun syncFrom(sourceDir: File?) {
        // An unavailable external volume is different from an explicitly deleted directory.
        if (sourceDir == null) return
        if (!sourceDir.isDirectory) {
            clear()
            return
        }
        val canonicalRoot = runCatching { sourceDir.canonicalPath }.getOrNull() ?: return
        val collected = mutableListOf<Pair<String, File>>()
        collectEligibleFiles(sourceDir, canonicalRoot, "", 0, collected)
        collected.sortBy { it.first }

        val desired = LinkedHashMap<String, File>()
        var totalBytes = 0L
        for ((relPath, file) in collected) {
            val size = file.length()
            if (size <= 0L || size > maxFileBytes) {
                Timber.w("Skipping Direct Boot asset %s (size=%d, limit=%d)", relPath, size, maxFileBytes)
                continue
            }
            if (totalBytes + size > maxTotalBytes) {
                Timber.w(
                    "Skipping Direct Boot asset %s (total=%d + %d exceeds %d)",
                    relPath, totalBytes, size, maxTotalBytes
                )
                continue
            }
            desired[relPath] = file
            totalBytes += size
        }

        if (desired.isEmpty()) {
            clear()
            return
        }

        if (destination.isFile && !destination.delete()) {
            throw IOException("Cannot replace file with Direct Boot directory: ${destination.name}")
        }
        if (!destination.isDirectory && !destination.mkdirs()) {
            throw IOException("Cannot create Direct Boot directory: ${destination.name}")
        }

        for ((relPath, sourceFile) in desired) {
            val targetFile = File(destination, relPath)
            val sourceLength = sourceFile.length()
            val sourceMtime = sourceFile.lastModified()
            if (targetFile.isFile && targetFile.length() == sourceLength && targetFile.lastModified() == sourceMtime) {
                continue
            }
            FileUtil.writeAtomically(targetFile) { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
            targetFile.setLastModified(sourceMtime)
        }

        pruneStaleEntries(destination, "", desired.keys)
    }

    private fun collectEligibleFiles(
        dir: File,
        canonicalRoot: String,
        prefix: String,
        depth: Int,
        out: MutableList<Pair<String, File>>
    ) {
        val children = dir.listFiles() ?: return
        val rootPrefix = canonicalRoot + File.separator
        for (child in children) {
            val name = child.name
            if (name.isEmpty() || name == "." || name == ".." || name.endsWith(".tmp")) continue
            val canonicalChild = runCatching { child.canonicalPath }.getOrNull() ?: continue
            if (!canonicalChild.startsWith(rootPrefix)) continue
            val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.isDirectory) {
                if (depth < maxDepth) {
                    collectEligibleFiles(child, canonicalRoot, relPath, depth + 1, out)
                }
            } else if (child.isFile) {
                if (fileFilter(relPath, child)) {
                    out += relPath to child
                }
            }
        }
    }

    private fun pruneStaleEntries(dir: File, prefix: String, desiredPaths: Set<String>) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            val relPath = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
            if (child.isDirectory) {
                pruneStaleEntries(child, relPath, desiredPaths)
                if (child.listFiles().isNullOrEmpty() && !child.delete()) {
                    throw IOException("Cannot remove empty Direct Boot directory: $relPath")
                }
            } else if (relPath !in desiredPaths) {
                if (!child.delete()) {
                    throw IOException("Cannot remove stale Direct Boot asset: $relPath")
                }
            }
        }
    }

    fun clear() {
        deleteNoFollow(destination)
    }

    private fun deleteNoFollow(target: File) {
        val path = target.toPath()
        if (!Files.exists(path) && !Files.isSymbolicLink(path)) return
        if (!Files.isSymbolicLink(path) && target.isDirectory) {
            target.listFiles()?.forEach { deleteNoFollow(it) }
        }
        if (!Files.deleteIfExists(path) && (Files.exists(path) || Files.isSymbolicLink(path))) {
            throw IOException("Cannot remove Direct Boot snapshot entry: ${target.name}")
        }
    }
}
