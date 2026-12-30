/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.data.theme

import android.content.res.Configuration
import android.graphics.Bitmap
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.fcitx.fcitx5.android.FcitxApplication
import org.fcitx.fcitx5.android.ui.main.settings.behavior.editor.EditorApplicationShadow
import org.fcitx.fcitx5.android.utils.appContext
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = FcitxApplication::class, shadows = [EditorApplicationShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeBundleArchiveTest {
    @Before fun initialize() { ThemeManager.init(Configuration()) }

    private fun archive(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(content); zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun entries(name: String = "bundle-test"): LinkedHashMap<String, ByteArray> {
        val light = ThemePreset.PixelLight.deriveCustomNoBackground(name + " Light")
        val dark = ThemePreset.PixelDark.deriveCustomNoBackground(name + " Dark")
        val manifest = ThemeBundleArchive.Manifest(
            name = name, darkThemeEntry = "theme_dark/theme.json",
        )
        return linkedMapOf(
            "manifest.json" to Json.encodeToString(manifest).toByteArray(),
            "theme/theme.json" to Json.encodeToString(CustomThemeSerializer, light).toByteArray(),
            "theme_dark/theme.json" to Json.encodeToString(CustomThemeSerializer, dark).toByteArray(),
        )
    }

    @Test fun dualBundleImportsBothModesWithoutChangingActiveTheme() {
        val active = ThemeManager.activeTheme
        val bytes = archive(entries())
        assertTrue(ThemeBundleArchive.containsBundleManifest(bytes))
        val imported = ThemeBundleArchive.importBundle(bytes).getOrThrow()
        assertEquals(setOf(false, true), imported.themes.map { it.isDark }.toSet())
        assertEquals(1, ThemeFamily.group(imported.themes).size)
        assertEquals(active, ThemeManager.activeTheme)
    }

    @Test fun distributableKitsImportTheirOwnIconsAndRestoreThePreviousSelection() {
        val previous = ThemeManager.activeTheme
        val previousIcons = IconThemeManager.activeTheme.name
        try {
            for ((file, name) in listOf("watercolor.tgskin" to "水彩", "prussian-blue.tgskin" to "普蓝")) {
                val bytes = appContext.assets.open("bundled/skins/$file").use { it.readBytes() }
                val imported = ThemeBundleArchive.importBundle(bytes).getOrThrow()
                val theme = imported.themes.single()
                assertEquals(name, theme.name)
                assertEquals(imported.iconThemeName, theme.boundIconTheme)
                ThemeManager.refreshThemes(ThemeFilesManager.listThemes())
                ThemeManager.selectThemeFamily(ThemeManager.getAllThemeFamilies().single { it.containsName(name) })
                val expectedIcons = Json { ignoreUnknownKeys = true }.decodeFromString<IconTheme>(
                    File("src/main/assets/bundled/icon_themes/$name.json").readText())
                assertEquals(expectedIcons.icons, IconThemeManager.activeTheme.icons)
            }
        } finally {
            ThemeManager.setNormalModeTheme(previous)
        }
        assertEquals(previousIcons, IconThemeManager.activeTheme.name)
    }

    @Test fun bundledBraunWeChatAndCaramelArchivesImportAsDualModeFamilies() {
        for (archiveName in listOf("braun-minimal.tgskin", "wechat.tgskin", "caramel.tgskin")) {
            val bytes = appContext.assets.open("bundled/skins/$archiveName").use { it.readBytes() }
            val imported = ThemeBundleArchive.importBundle(bytes).getOrThrow()

            assertEquals(archiveName, 2, imported.themes.size)
            val family = ThemeFamily.group(imported.themes).single()
            assertTrue(archiveName, family.isDualMode)
            assertNotNull(archiveName, family.light)
            assertNotNull(archiveName, family.dark)
        }
    }

    @Test fun manifestNeedNotBeFirstAndInvalidManifestsStillUseTheBundleParser() {
        val values = entries("manifest-last")
        val manifest = values.remove("manifest.json")!!
        values["manifest.json"] = manifest
        assertTrue(ThemeBundleArchive.containsBundleManifest(archive(values)))
        assertEquals(2, ThemeBundleArchive.importBundle(archive(values)).getOrThrow().themes.size)
        for (invalid in listOf("{}", "{broken", Json.encodeToString(
            ThemeBundleArchive.Manifest(name = "bad-version", version = 999),
        ))) {
            values["manifest.json"] = invalid.toByteArray()
            val bytes = archive(values)
            assertTrue(ThemeBundleArchive.containsBundleManifest(bytes))
            assertTrue(ThemeBundleArchive.importBundle(bytes).isFailure)
        }
    }

    @Test fun fileIconBindingsAreRejectedBeforeInstallingAnyResources() {
        val values = entries("file-icons")
        values["manifest.json"] = Json.encodeToString(ThemeBundleArchive.Manifest(
            name = "file-icons",
            iconTheme = ThemeBundleArchive.ComponentRef("file-icons", "icons/icon_theme.json"),
        )).toByteArray()
        values["icons/icon_theme.json"] = Json.encodeToString(IconTheme(
            name = "file-icons", icons = mapOf("keys.space" to "file:button_icons/missing.png"),
        )).toByteArray()
        assertTrue(ThemeBundleArchive.importBundle(archive(values)).isFailure)
    }

    @Test fun sameBatchFamilyNamesRemainDistinctEvenWhenOneVariantNameIsOccupied() {
        val bytes = archive(entries())
        val first = ThemeBundleArchive.importBundle(bytes, setOf("bundle-test·深色")).getOrThrow()
        val second = ThemeBundleArchive.importBundle(bytes, first.themes.map { it.name }.toSet() + "bundle-test·深色").getOrThrow()
        assertTrue(first.themes.none { a -> second.themes.any { it.name == a.name } })
        assertTrue(first.themes.none { it.name == "bundle-test·深色" })
        assertEquals(2, ThemeFamily.group(first.themes + second.themes).size)
    }

    @Test fun pairFailureOnSecondVariantRemovesCopiedDefinitionAndAssets() {
        val root = File(appContext.getExternalFilesDir(null), "theme").apply { mkdirs() }
        val crop = File(root, "pair-cropped.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val source = File(root, "pair-source.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val background = Theme.Custom.CustomBackground(crop.name, source.name, cropRect = null)
        val light = ThemePreset.PixelLight.deriveCustomNoBackground("pair original light").copy(backgroundImage = background)
        val dark = ThemePreset.PixelDark.deriveCustomNoBackground("pair original dark").copy(
            backgroundImage = background.copy(srcFilePath = "missing.png"),
        )
        ThemeFilesManager.saveThemeFiles(light)
        ThemeFilesManager.saveThemeFiles(dark)
        val before = root.walkTopDown().map { it.relativeTo(root).path }.toSet()

        assertThrows(IllegalArgumentException::class.java) {
            ThemeFilesManager.duplicateThemePair(light, dark, "pair rollback", listOf(light, dark))
        }

        assertEquals(before, root.walkTopDown().map { it.relativeTo(root).path }.toSet())
        assertArrayEquals(byteArrayOf(1, 2, 3), crop.readBytes())
        assertArrayEquals(byteArrayOf(4, 5, 6), source.readBytes())
    }

    @Test fun legacyFontBindingsAreIgnoredWithoutChangingUserFilesOrReexportingFonts() {
        val fonts = File(appContext.getExternalFilesDir(null), "fonts").apply { mkdirs() }
        val existing = File(fonts, "fontset.json").apply { writeText("keep me") }
        val values = entries().apply {
            put("manifest.json", """{"name":"bundle-test","fontSet":{"name":"old","entry":"fonts/fontset.json"}}""".toByteArray())
            val theme = getValue("theme/theme.json").decodeToString()
            put("theme/theme.json", theme.replaceFirst("{", """{"boundFontSet":"old","boundFont":"letters.ttf",""").toByteArray())
            put("fonts/fontset.json", "not valid JSON".toByteArray())
            put("fonts/files/letters.ttf", byteArrayOf(1, 2, 3))
        }
        val imported = ThemeBundleArchive.importBundle(archive(values)).getOrThrow()
        assertEquals(2, imported.themes.size)
        val output = ByteArrayOutputStream()
        ThemeBundleArchive.exportBundle(imported.themes, output).getOrThrow()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertFalse(entry.name.startsWith("fonts/"))
                if (entry.name.endsWith(".json")) {
                    val json = zip.readBytes().decodeToString()
                    assertFalse("boundFont" in json || "fontSet" in json)
                }
            }
        }
        assertEquals("keep me", existing.readText())
        assertEquals(setOf(existing.name), fonts.list()!!.toSet())
    }

    @Test fun failureInDarkVariantRollsBackLightVariant() {
        val values = entries("rollback-bundle")
        val broken = ThemePreset.PixelDark.deriveCustomNoBackground("broken Dark").copy(surfaceImages = mapOf(ThemeSurface.KEY to "missing.png"))
        values["theme_dark/theme.json"] = Json.encodeToString(CustomThemeSerializer, broken).toByteArray()
        val themesDir = File(appContext.getExternalFilesDir(null), "theme")
        val before = themesDir.list()?.toSet().orEmpty()
        assertTrue(ThemeBundleArchive.importBundle(archive(values)).isFailure)
        assertEquals(before, themesDir.list()?.toSet().orEmpty())
    }

    @Test fun traversalDuplicateCanonicalPathsAreRejected() {
        assertTrue(ThemeBundleArchive.importBundle(archive(entries().apply { put("../escape", byteArrayOf(1)) })).isFailure)
        assertTrue(ThemeBundleArchive.importBundle(archive(entries().apply { put("theme/./theme.json", byteArrayOf(1)) })).isFailure)
    }

    @Test fun exportedFamilyRoundTripsImages() {
        val png = ByteArrayOutputStream().also { output ->
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output)
        }.toByteArray()
        val values = entries("round-trip")
        val light = ThemePreset.PixelLight.deriveCustomNoBackground("round-trip Light").copy(
            standaloneBarBackground = true, barUsesSurfaceImage = true,
            surfaceImages = mapOf(ThemeSurface.BAR to "surfaces/bar.png"),
            keySurfaceImages = mapOf("text/1/1" to KeySurfaceImages(normal = "surfaces/bar.png", joinRight = true)),
        )
        values["theme/theme.json"] = Json.encodeToString(CustomThemeSerializer, light).toByteArray()
        values["theme/surfaces/bar.png"] = png
        val imported = ThemeBundleArchive.importBundle(archive(values)).getOrThrow()
        val exported = ByteArrayOutputStream().also { ThemeBundleArchive.exportBundle(imported.themes, it).getOrThrow() }.toByteArray()
        val again = ThemeBundleArchive.importBundle(exported, imported.themes.map { it.name }.toSet()).getOrThrow()
        val actual = again.themes.first { !it.isDark }
        assertTrue(actual.standaloneBarBackground)
        assertTrue(actual.keySurfaceImages["text/1/1"]!!.joinRight)
        assertArrayEquals(png, File(actual.surfaceImages[ThemeSurface.BAR]!!).readBytes())
    }

    @Test fun sourceBundleFixtureDirectoryImportsEveryCurrentPackageWhenProvided() {
        // Private artwork stays outside the source PR. CI still runs every synthetic case above.
        val directory = System.getenv("TIGCITR_SKINS_DIR")?.let(::File) ?: return
        val packages = directory.listFiles { file -> file.extension == "tgskin" }!!.sortedBy { it.name }
        assertTrue(packages.isNotEmpty())
        val reserved = mutableSetOf<String>()
        packages.forEach { file ->
            val result = ThemeBundleArchive.importBundle(file.inputStream().use(ThemeBundleArchive::readArchive), reserved).getOrThrow()
            assertEquals(file.name, 2, result.themes.size)
            assertEquals(file.name, 1, ThemeFamily.group(result.themes).size)
            result.themes.forEach { theme ->
                reserved += theme.name
                theme.surfacePaths().forEach { assertTrue("$file: $it", File(it).isFile) }
            }
        }
    }
}
