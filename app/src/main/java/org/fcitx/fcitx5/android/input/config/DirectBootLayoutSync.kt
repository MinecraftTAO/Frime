/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.config

import android.content.Context
import android.os.FileObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import org.fcitx.fcitx5.android.data.prefs.ManagedPreference
import org.fcitx.fcitx5.android.input.picker.SymbolCatalogType
import org.fcitx.fcitx5.android.input.picker.SymbolCatalogs
import org.fcitx.fcitx5.android.input.popup.PopupProfiles
import timber.log.Timber
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Watches unlocked storage independently of keyboard visibility and editor file getters. */
internal class DirectBootLayoutSync(
    private val context: Context,
    private val profile: ManagedPreference.PString,
    destination: File,
    popupDestination: File? = null,
    buttonsDestination: File? = null,
    symbolCatalogTargets: List<SymbolCatalogTarget> = emptyList(),
    keySoundsDestination: File? = null,
    buttonIconsDestination: File? = null,
    private val initialRetryMillis: Long = 1_000L
) : Closeable {
    data class SymbolCatalogTarget(
        val type: SymbolCatalogType,
        val preference: ManagedPreference.PString,
        val destination: File
    )

    private inner class SymbolCatalogEntry(val target: SymbolCatalogTarget) {
        val store = DirectBootLayoutStore(
            target.destination,
            stripLineComments = true,
            maxBytes = SymbolCatalogs.MAX_DIRECT_BOOT_CATALOG_BYTES
        ) { json ->
            runCatching { SymbolCatalogs.parse(json.toString()).groups.isNotEmpty() }.getOrDefault(false)
        }
        @Volatile var selectedFileName: String? = resolveSymbolFileName(target.preference.getValue())
        val listener = ManagedPreference.OnChangeListener<String> { _, _ ->
            selectedFileName = resolveSymbolFileName(target.preference.getValue())
            requestSync()
        }
        var watcher: DirectoryObserverRegistry.Subscription? = null
    }

    init {
        require(initialRetryMillis in 1..30_000L)
    }

    private val store = DirectBootLayoutStore(destination)
    private val popupStore = popupDestination?.let {
        DirectBootLayoutStore(it) { json -> runCatching { PopupProfiles.validate(json) }.isSuccess }
    }
    private val buttonsStore = buttonsDestination?.let {
        DirectBootLayoutStore(it, stripLineComments = false) { json ->
            runCatching {
                UserJsonConfigStore.parser.decodeFromJsonElement<ButtonsLayoutConfig>(json)
            }.isSuccess
        }
    }
    private val symbolCatalogEntries = symbolCatalogTargets.map(::SymbolCatalogEntry)
    private val keySoundsStore = keySoundsDestination?.let {
        DirectBootDirectoryStore(
            destination = it,
            maxFileBytes = KEY_SOUND_MAX_FILE_BYTES,
            maxTotalBytes = ASSET_DIR_MAX_TOTAL_BYTES,
            maxDepth = 0
        ) { _, file -> UserConfigFiles.isValidKeySoundName(file.name) }
    }
    private val buttonIconsStore = buttonIconsDestination?.let {
        DirectBootDirectoryStore(
            destination = it,
            maxFileBytes = BUTTON_ICON_MAX_FILE_BYTES,
            maxTotalBytes = ASSET_DIR_MAX_TOTAL_BYTES,
            maxDepth = 2
        )
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val rewatch = AtomicBoolean(false)
    @Volatile private var refreshingSelf = false
    private val observers = DirectoryObservers.shared
    private var rootWatcher: DirectoryObserverRegistry.Subscription? = null
    private var configWatcher: DirectoryObserverRegistry.Subscription? = null
    private var symbolCatalogsRootWatcher: DirectoryObserverRegistry.Subscription? = null
    private var keySoundsWatcher: DirectoryObserverRegistry.Subscription? = null
    private var buttonIconsWatcher: DirectoryObserverRegistry.Subscription? = null
    private val buttonIconSubdirWatchers = linkedMapOf<String, DirectoryObserverRegistry.Subscription>()
    private var watchedRoot: File? = null
    @Volatile private var selectedFileName: String? = resolveSelectedFileName()
    private val profileListener = ManagedPreference.OnChangeListener<String> { _, _ ->
        selectedFileName = resolveSelectedFileName()
        requestSync()
    }

    private val worker = scope.launch {
        var retryMillis: Long? = null
        try {
            while (isActive) {
                val timeout = retryMillis
                if (timeout == null) changes.receive()
                else withTimeoutOrNull(timeout) { changes.receive() }
                val synced = try {
                    sync()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Failed to sync Direct Boot snapshots")
                    false
                }
                retryMillis = if (synced) null
                    else if (timeout == null) initialRetryMillis
                    else (timeout * 2).coerceAtMost(30_000L)
            }
        } finally {
            releaseWatches()
        }
    }

    init {
        profile.registerOnChangeListener(profileListener)
        symbolCatalogEntries.forEach { it.target.preference.registerOnChangeListener(it.listener) }
        requestSync()
    }

    private fun resolveSelectedFileName(): String? =
        UserConfigFiles.normalizeTextKeyboardLayoutProfile(profile.getValue())
            ?.let(UserConfigFiles::textKeyboardLayoutFileName)

    private fun resolveSymbolFileName(raw: String): String? =
        if (raw == UserConfigFiles.SYMBOL_CATALOG_BUILTIN || !UserConfigFiles.isValidCatalogName(raw)) null
        else raw

    fun requestSync() {
        changes.trySend(Unit)
    }

    private fun releaseWatches() {
        rootWatcher?.close()
        configWatcher?.close()
        symbolCatalogsRootWatcher?.close()
        keySoundsWatcher?.close()
        buttonIconsWatcher?.close()
        buttonIconSubdirWatchers.values.forEach { it.close() }
        buttonIconSubdirWatchers.clear()
        symbolCatalogEntries.forEach {
            it.watcher?.close()
            it.watcher = null
        }
        rootWatcher = null
        configWatcher = null
        symbolCatalogsRootWatcher = null
        keySoundsWatcher = null
        buttonIconsWatcher = null
        watchedRoot = null
    }

    private fun refreshObserver(directory: File) {
        refreshingSelf = true
        try {
            observers.refresh(directory)
        } finally {
            refreshingSelf = false
        }
    }

    private fun sync(): Boolean {
        val root = context.getExternalFilesDir(null)?.canonicalFile
        if (root == null || !root.isDirectory) {
            releaseWatches()
            rewatch.set(true)
            return false
        }
        if (watchedRoot != null && watchedRoot != root) {
            releaseWatches()
            rewatch.set(true)
        }
        if (rootWatcher == null) {
            rootWatcher = observers.subscribe(root, ROOT_EVENTS) { event, path ->
                if (path == "config" ||
                    (buttonIconsStore != null && path == ButtonIconFile.DIR) ||
                    event and SELF_EVENTS != 0
                ) {
                    rewatch.set(true)
                    requestSync()
                }
            }
            watchedRoot = root
        } else if (rootWatcher?.isWatching != true) {
            refreshObserver(root)
        }
        if (rootWatcher?.isWatching != true) return false

        val config = File(root, "config")
        val needsRewatch = rewatch.getAndSet(false)
        if (needsRewatch) refreshObserver(config)
        val configMask = if (symbolCatalogEntries.isNotEmpty() || keySoundsStore != null) {
            LAYOUT_EVENTS or FileObserver.CREATE
        } else {
            LAYOUT_EVENTS
        }
        if (configWatcher == null) {
            configWatcher = observers.subscribe(config, configMask) { event, path ->
                if (event and SELF_EVENTS != 0) {
                    rewatch.set(true)
                    requestSync()
                } else if (event != 0 && ((symbolCatalogEntries.isNotEmpty() && path == UserConfigFiles.SYMBOL_CATALOG_DIR_NAME) ||
                    (keySoundsStore != null && path == UserConfigFiles.KEY_SOUND_DIR_NAME))
                ) {
                    rewatch.set(true)
                    requestSync()
                } else if (event and FileObserver.CREATE != 0) {
                    // Only directory creation events above need handling; wait for CLOSE_WRITE/MOVED_TO for files.
                } else if (event == 0) {
                    if (!refreshingSelf) requestSync()
                } else if (path == selectedFileName ||
                    (popupStore != null && path == UserConfigFiles.POPUP_PRESET_FILE_NAME) ||
                    (buttonsStore != null && path == UserConfigFiles.BUTTONS_LAYOUT_FILE_NAME)) {
                    requestSync()
                }
            }
        } else if (config.isDirectory && configWatcher?.isWatching != true) {
            refreshObserver(config)
        }
        val symbolCatalogsRoot = File(config, UserConfigFiles.SYMBOL_CATALOG_DIR_NAME)
        if (symbolCatalogEntries.isNotEmpty()) {
            if (needsRewatch) refreshObserver(symbolCatalogsRoot)
            if (symbolCatalogsRootWatcher == null) {
                symbolCatalogsRootWatcher = observers.subscribe(symbolCatalogsRoot, ROOT_EVENTS) { event, path ->
                    if (event and SELF_EVENTS != 0) {
                        rewatch.set(true)
                        requestSync()
                    } else if (event == 0) {
                        if (!refreshingSelf) requestSync()
                    } else if (symbolCatalogEntries.any { it.target.type.subDir == path }) {
                        rewatch.set(true)
                        requestSync()
                    }
                }
            } else if (symbolCatalogsRoot.isDirectory && symbolCatalogsRootWatcher?.isWatching != true) {
                refreshObserver(symbolCatalogsRoot)
            }
            for (entry in symbolCatalogEntries) {
                val subDir = File(symbolCatalogsRoot, entry.target.type.subDir)
                if (needsRewatch) refreshObserver(subDir)
                if (entry.watcher == null) {
                    entry.watcher = observers.subscribe(subDir, LAYOUT_EVENTS) { event, path ->
                        if (event and SELF_EVENTS != 0) {
                            rewatch.set(true)
                            requestSync()
                        } else if (event == 0) {
                            if (!refreshingSelf) requestSync()
                        } else if (path == entry.selectedFileName) {
                            requestSync()
                        }
                    }
                } else if (subDir.isDirectory && entry.watcher?.isWatching != true) {
                    refreshObserver(subDir)
                }
            }
        }
        val keySoundsDir = File(config, UserConfigFiles.KEY_SOUND_DIR_NAME)
        if (keySoundsStore != null) {
            if (needsRewatch) refreshObserver(keySoundsDir)
            if (keySoundsWatcher == null) {
                keySoundsWatcher = observers.subscribe(keySoundsDir, LAYOUT_EVENTS) { event, path ->
                    if (event and SELF_EVENTS != 0) {
                        rewatch.set(true)
                        requestSync()
                    } else if (event == 0) {
                        if (!refreshingSelf) requestSync()
                    } else if (path != null && UserConfigFiles.isValidKeySoundName(path)) {
                        requestSync()
                    }
                }
            } else if (keySoundsDir.isDirectory && keySoundsWatcher?.isWatching != true) {
                refreshObserver(keySoundsDir)
            }
        }
        val buttonIconsDir = File(root, ButtonIconFile.DIR)
        if (buttonIconsStore != null) {
            if (needsRewatch) refreshObserver(buttonIconsDir)
            if (buttonIconsWatcher == null) {
                buttonIconsWatcher = observers.subscribe(buttonIconsDir, LAYOUT_EVENTS or FileObserver.CREATE) { event, path ->
                    if (event and SELF_EVENTS != 0) {
                        rewatch.set(true)
                        requestSync()
                    } else if (event == 0) {
                        if (!refreshingSelf) requestSync()
                    } else if (event and FileObserver.CREATE != 0) {
                        if (path != null && !path.endsWith(".tmp") && File(buttonIconsDir, path).isDirectory) {
                            rewatch.set(true)
                            requestSync()
                        }
                    } else if (path != null && !path.endsWith(".tmp")) {
                        requestSync()
                    }
                }
            } else if (buttonIconsDir.isDirectory && buttonIconsWatcher?.isWatching != true) {
                refreshObserver(buttonIconsDir)
            }
            val currentSubdirs = buttonIconsDir.listFiles()
                ?.filter { it.isDirectory && it.name != "." && it.name != ".." }
                ?.associateBy { it.name }
                .orEmpty()
            val staleKeys = buttonIconSubdirWatchers.keys - currentSubdirs.keys
            staleKeys.forEach { key ->
                buttonIconSubdirWatchers.remove(key)?.close()
            }
            for ((subName, subDir) in currentSubdirs) {
                if (needsRewatch) refreshObserver(subDir)
                val existing = buttonIconSubdirWatchers[subName]
                if (existing == null) {
                    buttonIconSubdirWatchers[subName] = observers.subscribe(subDir, LAYOUT_EVENTS) { event, path ->
                        if (event and SELF_EVENTS != 0) {
                            rewatch.set(true)
                            requestSync()
                        } else if (event == 0) {
                            if (!refreshingSelf) requestSync()
                        } else if (path != null && !path.endsWith(".tmp")) {
                            requestSync()
                        }
                    }
                } else if (!existing.isWatching) {
                    refreshObserver(subDir)
                }
            }
        }
        selectedFileName = resolveSelectedFileName()
        val name = selectedFileName
        var failure: Exception? = null
        try {
            if (name == null) store.clear()
            else store.syncFrom(File(config, name))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
        }
        try {
            popupStore?.syncFrom(File(config, UserConfigFiles.POPUP_PRESET_FILE_NAME))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (failure == null) failure = e else failure.addSuppressed(e)
        }
        try {
            buttonsStore?.syncFrom(File(config, UserConfigFiles.BUTTONS_LAYOUT_FILE_NAME))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (failure == null) failure = e else failure.addSuppressed(e)
        }
        for (entry in symbolCatalogEntries) {
            entry.selectedFileName = resolveSymbolFileName(entry.target.preference.getValue())
            val catalogName = entry.selectedFileName
            try {
                if (catalogName == null) entry.store.clear()
                else entry.store.syncFrom(File(File(symbolCatalogsRoot, entry.target.type.subDir), catalogName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (failure == null) failure = e else failure.addSuppressed(e)
            }
        }
        try {
            keySoundsStore?.syncFrom(keySoundsDir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (failure == null) failure = e else failure.addSuppressed(e)
        }
        try {
            buttonIconsStore?.syncFrom(buttonIconsDir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (failure == null) failure = e else failure.addSuppressed(e)
        }
        if (failure != null) throw failure
        // The parent watch handles creation; do not mkdir and race a directory restore.
        val configReady = !config.isDirectory || configWatcher?.isWatching == true
        val symbolsRootReady = symbolCatalogEntries.isEmpty() ||
            !symbolCatalogsRoot.isDirectory || symbolCatalogsRootWatcher?.isWatching == true
        val symbolDirsReady = symbolCatalogEntries.all { entry ->
            val subDir = File(symbolCatalogsRoot, entry.target.type.subDir)
            !subDir.isDirectory || entry.watcher?.isWatching == true
        }
        val keySoundsReady = keySoundsStore == null || !keySoundsDir.isDirectory || keySoundsWatcher?.isWatching == true
        val buttonIconsReady = buttonIconsStore == null || !buttonIconsDir.isDirectory ||
            (buttonIconsWatcher?.isWatching == true && buttonIconSubdirWatchers.values.all { it.isWatching })
        return configReady && symbolsRootReady && symbolDirsReady && keySoundsReady && buttonIconsReady
    }

    override fun close() {
        profile.unregisterOnChangeListener(profileListener)
        symbolCatalogEntries.forEach { it.target.preference.unregisterOnChangeListener(it.listener) }
        scope.cancel()
        changes.close()
    }

    internal suspend fun join() = worker.join()

    companion object {
        private const val KEY_SOUND_MAX_FILE_BYTES = 16L * 1024 * 1024
        private const val BUTTON_ICON_MAX_FILE_BYTES = 4L * 1024 * 1024
        private const val ASSET_DIR_MAX_TOTAL_BYTES = 32L * 1024 * 1024
        private const val SELF_EVENTS = FileObserver.DELETE_SELF or FileObserver.MOVE_SELF
        private const val ROOT_EVENTS = FileObserver.CREATE or FileObserver.MOVED_TO or
            FileObserver.DELETE or FileObserver.MOVED_FROM or SELF_EVENTS
        private const val LAYOUT_EVENTS = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or
            FileObserver.MOVED_FROM or FileObserver.DELETE or SELF_EVENTS
    }
}
