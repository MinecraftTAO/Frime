/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.data.theme

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.fcitx.fcitx5.android.utils.appContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Imports Tigcitr theme bundles containing themes and optional icons. */
object ThemeBundleArchive {
    const val FILE_EXTENSION = "tgskin"
    const val MANIFEST_FILE = "manifest.json"
    private const val BUNDLE_TYPE = "tigcitr_theme_bundle"
    private const val BUNDLE_VERSION = 1
    private const val MAX_ARCHIVE_BYTES = 128 * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 192L * 1024 * 1024
    private const val MAX_ENTRIES = 512
    private const val MAX_MANIFEST_BYTES = 1024 * 1024
    private const val MAX_JSON_BYTES = 4 * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    data class ComponentRef(val name: String, val entry: String)

    @Serializable
    data class Manifest(
        val type: String = BUNDLE_TYPE,
        val version: Int = BUNDLE_VERSION,
        val name: String,
        val themeEntry: String = "theme/theme.json",
        val darkThemeEntry: String? = null,
        val layout: ComponentRef? = null,
        val iconTheme: ComponentRef? = null,
        val soundSet: ComponentRef? = null,
    )

    data class ImportResult(
        val themes: List<Theme.Custom>,
        val iconThemeName: String?,
        val migratedCount: Int,
    )

    private data class IconPlan(val preferredName: String, val theme: IconTheme)

    fun readArchive(src: InputStream): ByteArray = readBounded(src, MAX_ARCHIVE_BYTES)

    /** Export the family and its installed bindings in the same portable format. */
    fun exportBundle(themes: List<Theme.Custom>, dest: OutputStream): Result<Unit> = runCatching {
        require(themes.size in 1..2) { "请选择一套皮肤" }
        val first = themes.first()
        require(themes.all { it.boundIconTheme == first.boundIconTheme }) {
            "浅深配色绑定的资源不同，请分别导出"
        }
        require(themes.all { it.boundKeyboardLayout == null && it.boundSoundSet == null }) {
            "此版本不支持导出布局或音效绑定"
        }
        val icon = first.boundIconTheme?.let { name ->
            IconThemeManager.iconThemes.firstOrNull { it.name == name } ?: error("找不到绑定图标主题：" + name)
        }
        require(icon == null || IconThemeManager.collectFileReferences(icon).isEmpty()) {
            "文件图标请使用图标主题的 ZIP 导出"
        }
        val ordered = themes.sortedBy { it.isDark }
        val manifest = Manifest(
            name = ThemeFamily.parseBase(first).first,
            darkThemeEntry = if (ordered.size == 2) "theme_dark/theme.json" else null,
            iconTheme = icon?.let { ComponentRef(it.name, "icons/icon_theme.json") },
        )
        ZipOutputStream(dest.buffered()).use { zip ->
            var total = 0L
            var count = 0
            fun write(entry: String, bytes: ByteArray) {
                total += bytes.size
                require(++count <= MAX_ENTRIES && bytes.size <= MAX_ENTRY_BYTES && total <= MAX_TOTAL_BYTES) {
                    "主题集合包超过导出限制"
                }
                zip.putNextEntry(ZipEntry(entry))
                zip.write(bytes)
                zip.closeEntry()
            }
            write(MANIFEST_FILE, json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            ordered.forEachIndexed { index, theme ->
                val bytes = ByteArrayOutputStream().also { ThemeFilesManager.exportTheme(theme, it).getOrThrow() }.toByteArray()
                val prefix = if (index == 0) "theme/" else "theme_dark/"
                ZipInputStream(bytes.inputStream()).use { legacy ->
                    while (true) {
                        val entry = legacy.nextEntry ?: break
                        val name = if (entry.name.endsWith(".json")) "theme.json" else entry.name
                        write(prefix + name, readBounded(legacy, MAX_ENTRY_BYTES.toInt()))
                    }
                }
            }
            icon?.let { write("icons/icon_theme.json", json.encodeToString(it).toByteArray(Charsets.UTF_8)) }
        }
    }

    /** Presence selects the bundle parser even when its manifest is invalid or unsupported. */
    fun containsBundleManifest(bytes: ByteArray): Boolean = runCatching {
        if (bytes.size > MAX_ARCHIVE_BYTES || bytes.size < 4 ||
            bytes[0] != 0x50.toByte() || bytes[1] != 0x4B.toByte()) return false
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            var total = 0L
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: return false
                require(++count <= MAX_ENTRIES) { "主题集合包文件数量超过限制" }
                val name = entry.name.replace('\\', '/').split('/').filter { it != "." }.joinToString("/")
                if (!entry.isDirectory && name == MANIFEST_FILE) return true
                var size = 0L
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    size += read
                    total += read
                    require(size <= MAX_ENTRY_BYTES && total <= MAX_TOTAL_BYTES) { "主题集合包超过解压限制" }
                }
            }
        }
        false
    }.getOrDefault(false)

    @Synchronized
    fun importBundle(
        bytes: ByteArray,
        reservedThemeNames: Set<String> = emptySet(),
    ): Result<ImportResult> = runCatching {
        require(bytes.size <= MAX_ARCHIVE_BYTES) { "主题集合包超过导入大小限制" }
        val tempDir = File(appContext.cacheDir, "theme-bundle-" + UUID.randomUUID()).apply { mkdirs() }
        val importedThemes = mutableListOf<Theme.Custom>()
        var importedIconName: String? = null
        var createdIconTheme = false
        try {
            val extracted = unpack(bytes, tempDir)
            val manifestFile = extracted[MANIFEST_FILE] ?: error("主题集合包缺少 manifest.json")
            require(manifestFile.length() <= MAX_MANIFEST_BYTES) { "主题集合包清单过大" }
            val manifest = json.decodeFromString<Manifest>(manifestFile.readText(Charsets.UTF_8))
            require(manifest.type == BUNDLE_TYPE && manifest.version == BUNDLE_VERSION) {
                "不支持此主题集合包版本"
            }
            require(manifest.layout == null && manifest.soundSet == null) {
                "该主题集合包包含中州鹅当前尚未支持的布局或音效组件"
            }

            val themeEntries = buildList {
                add(manifest.themeEntry)
                val darkEntry = manifest.darkThemeEntry?.takeIf(String::isNotBlank)
                    ?: "theme_dark/theme.json".takeIf { it in extracted }
                if (darkEntry != null && darkEntry != manifest.themeEntry) add(darkEntry)
            }
            require(themeEntries.size <= 2) { "主题集合包包含过多主题变体" }
            val decodedThemes = themeEntries.map { entry ->
                val file = extracted[entry] ?: error("主题集合包缺少主题配置：" + entry)
                val raw = file.readText(Charsets.UTF_8)
                require(raw.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) { "主题配置过大" }
                entry to ThemeFilesManager.decodeDefinition(raw).first
            }

            val iconPlan = prepareIconPlan(manifest.iconTheme, extracted)
            val occupied = ThemeManager.getAllThemes().map { it.name }.toMutableSet().apply {
                addAll(reservedThemeNames)
                addAll(ThemeFilesManager.installedThemeNames())
            }
            val familyBase = (manifest.name.trim().takeIf(String::isNotEmpty)
                ?: ThemeFamily.parseBase(decodedThemes.first().second).first)
            ThemeStoragePaths.requireName(familyBase)
            require(decodedThemes.size == 1 || decodedThemes.map { it.second.isDark }.distinct().size == 2) {
                "双模皮肤必须包含一浅一深两种配色"
            }
            val suffixes = decodedThemes.map { if (it.second.isDark) "·深色" else "·浅色" }
            var uniqueFamilyBase = familyBase
            var familyIndex = 1
            while (suffixes.any { uniqueFamilyBase + it in occupied }) {
                uniqueFamilyBase = familyBase.take(160) + " (imported " + familyIndex++ + ")"
            }

            val iconImport = iconPlan?.let(::installIconTheme)
            importedIconName = iconImport?.first
            createdIconTheme = iconImport?.second == true

            val migratedCount = 0
            decodedThemes.forEach { (entry, decoded) ->
                val finalName = if (decodedThemes.size > 1) {
                    val suffix = if (decoded.isDark) "·深色" else "·浅色"
                    uniqueFamilyBase + suffix
                } else {
                    allocateUniqueName(decoded.name, occupied)
                }
                require(finalName !in occupied) {
                    "主题名称冲突：" + finalName
                }
                val boundTheme = decoded.copy(
                    name = finalName,
                    boundIconTheme = importedIconName,
                )
                val bundleRoot = entry.substringBeforeLast('/', "")
                val prefix = bundleRoot.takeIf(String::isNotEmpty)?.plus('/') ?: ""
                val localFiles = extracted.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
                val imported = ThemeFilesManager.importExtractedTheme(
                    boundTheme, File(tempDir, bundleRoot), localFiles,
                ).getOrThrow()
                importedThemes += imported
                occupied += imported.name
            }

            ImportResult(importedThemes.toList(), importedIconName, migratedCount)
        } catch (error: Throwable) {
            val installed = ThemeManager.getAllThemes().filterIsInstance<Theme.Custom>() + importedThemes
            importedThemes.asReversed().forEach { theme ->
                runCatching {
                    ThemeFilesManager.deleteThemeFiles(theme, installed.filterNot { it.name == theme.name })
                }
            }
            importedIconName?.takeIf { createdIconTheme }?.let { runCatching { IconThemeManager.deleteTheme(it) } }
            throw error
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun prepareIconPlan(ref: ComponentRef?, entries: Map<String, File>): IconPlan? {
        if (ref == null) return null
        val file = entries[ref.entry] ?: error("主题集合包缺少图标主题配置")
        val theme = json.decodeFromString(IconTheme.serializer(), file.readText(Charsets.UTF_8))
        require(IconThemeManager.collectFileReferences(theme).isEmpty()) {
            "文件图标请使用图标主题的 ZIP 导入"
        }
        return IconPlan(ref.name, theme)
    }

    private fun installIconTheme(plan: IconPlan): Pair<String, Boolean> {
        val existing = IconThemeManager.iconThemes.firstOrNull { current ->
            current.icons == plan.theme.icons &&
                current.thumbnailSvg == plan.theme.thumbnailSvg &&
                current.toolbarIconScale == plan.theme.toolbarIconScale &&
                current.keyIconScale == plan.theme.keyIconScale &&
                current.spaceIconScale == plan.theme.spaceIconScale &&
                current.disabledCategories == plan.theme.disabledCategories
        }
        if (existing != null) return existing.name to false
        val names = IconThemeManager.iconThemes.map { it.name }.toSet()
        val name = allocateUniqueName(plan.preferredName, names)
        IconThemeManager.saveTheme(plan.theme.copy(name = name))
        require(IconThemeManager.iconThemes.any { it.name == name }) { "无法保存图标主题：" + name }
        return name to true
    }

    private fun allocateUniqueName(preferred: String, reserved: Set<String>): String {
        val base = ThemeStoragePaths.requireName(preferred.trim().take(160).ifBlank { "主题" })
        if (base !in reserved) return base
        val imported = base + " (imported)"
        if (imported !in reserved) return imported
        var index = 2
        while (true) {
            val candidate = imported + " " + index
            if (candidate !in reserved) return candidate
            index++
        }
    }

    private fun unpack(bytes: ByteArray, tempDir: File): Map<String, File> {
        val extracted = linkedMapOf<String, File>()
        val seen = mutableSetOf<String>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++count > MAX_ENTRIES) error("主题集合包文件数量超过限制")
                val normalized = entry.name.replace('\\', '/')
                require(normalized.isNotEmpty() && !normalized.startsWith('/') &&
                    !Regex("^[A-Za-z]:").containsMatchIn(normalized) &&
                    normalized.split('/').none { it == ".." }
                ) { "主题集合包包含非法路径" }
                if (!entry.isDirectory) {
                    val target = ThemeStoragePaths.within(tempDir, File(tempDir, normalized))
                    val key = target.relativeTo(tempDir.canonicalFile).invariantSeparatorsPath
                    require(seen.add(key)) { "主题集合包包含重复文件" }
                    val entryLimit = if (key.endsWith(".json", ignoreCase = true)) MAX_JSON_BYTES.toLong() else MAX_ENTRY_BYTES
                    // Count legacy font entries against archive limits without staging them.
                    val skip = key.startsWith("fonts/")
                    if (!skip) target.parentFile?.mkdirs()
                    total += copyBounded(zip, if (skip) null else target, entryLimit, MAX_TOTAL_BYTES - total)
                    if (!skip) extracted[key] = target
                } else {
                    val payload = readBounded(zip, minOf(MAX_ENTRY_BYTES, MAX_TOTAL_BYTES - total).toInt())
                    total += payload.size
                }
                zip.closeEntry()
            }
        }
        return extracted
    }

    private fun copyBounded(input: InputStream, target: File?, perLimit: Long, remaining: Long): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        target?.outputStream()?.buffered().use { output ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                require(total <= perLimit && total <= remaining) { "主题集合包解压内容超过限制" }
                output?.write(buffer, 0, read)
            }
        }
        return total
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            total += read
            require(total <= limit) { "主题集合包条目过大" }
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }
}
