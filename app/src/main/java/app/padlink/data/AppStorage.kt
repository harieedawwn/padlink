package app.padlink.data

import android.content.Context
import androidx.core.util.AtomicFile
import app.padlink.core.Layout
import app.padlink.core.LayoutCodec
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Atomic, debounced (300 ms) JSON storage on Dispatchers.IO for layouts and settings.
 * Corrupt files are renamed to `.bad`, presets are reloaded from assets, and a one-time notice is exposed.
 */
class AppStorage(private val appContext: Context) {
    companion object {
        private const val LAYOUTS_FILE = "layouts.json"
        private const val SETTINGS_FILE = "settings.json"
        private const val PRESETS_ASSET = "presets.json"
        private const val DEBOUNCE_MS = 300L
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saveLock = Any()
    private var saveLayoutsJob: Job? = null
    private var saveSettingsJob: Job? = null
    private var layoutsDirty = false
    private var settingsDirty = false

    private val _layouts = MutableStateFlow<List<Layout>>(emptyList())
    val layouts: StateFlow<List<Layout>> = _layouts.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _recoveredNotice = MutableStateFlow(false)
    val recoveredNotice: StateFlow<Boolean> = _recoveredNotice.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    suspend fun loadAll() = withContext(Dispatchers.IO) {
        val loadedLayouts = loadLayoutsInternal()
        val loadedSettings = loadSettingsInternal()
        _layouts.value = loadedLayouts
        _settings.value = loadedSettings
        _loaded.value = true
    }

    fun dismissRecoveredNotice() {
        _recoveredNotice.value = false
    }

    fun updateLayouts(next: List<Layout>) {
        synchronized(saveLock) {
            _layouts.value = next
            layoutsDirty = true
            saveLayoutsJob?.cancel()
            saveLayoutsJob = scope.launch {
                delay(DEBOUNCE_MS)
                persistLayoutsNow()
            }
        }
    }

    fun updateSettings(next: AppSettings) {
        updateSettingsTransform { next }
    }

    fun updateSettingsTransform(transform: (AppSettings) -> AppSettings) {
        synchronized(saveLock) {
            val next = transform(_settings.value)
            if (next == _settings.value) return
            _settings.value = next
            settingsDirty = true
            saveSettingsJob?.cancel()
            saveSettingsJob = scope.launch {
                delay(DEBOUNCE_MS)
                persistSettingsNow()
            }
        }
    }

    /** Immediately writes updated settings to disk so crash-recovery fields survive before radio calls. */
    fun updateSettingsNow(transform: (AppSettings) -> AppSettings) {
        synchronized(saveLock) {
            val next = transform(_settings.value)
            if (next == _settings.value) return
            _settings.value = next
            settingsDirty = false
            saveSettingsJob?.cancel()
            saveSettingsJob = null
        }
        persistSettingsNow()
    }

    fun flushPending() {
        synchronized(saveLock) {
            if (layoutsDirty) {
                saveLayoutsJob?.cancel()
                saveLayoutsJob = scope.launch { persistLayoutsNow() }
            }
            if (settingsDirty) {
                saveSettingsJob?.cancel()
                saveSettingsJob = scope.launch { persistSettingsNow() }
            }
        }
    }

    private fun persistLayoutsNow() {
        val snapshot = synchronized(saveLock) {
            layoutsDirty = false
            _layouts.value
        }
        writeAtomic(File(appContext.filesDir, LAYOUTS_FILE), LayoutCodec.encodeFile(snapshot))
    }

    private fun persistSettingsNow() {
        val snapshot = synchronized(saveLock) {
            settingsDirty = false
            _settings.value
        }
        val raw = json.encodeToString(AppSettings.serializer(), snapshot)
        writeAtomic(File(appContext.filesDir, SETTINGS_FILE), raw)
    }

    fun loadPresetsFromAssets(): List<Layout> {
        val raw = appContext.assets.open(PRESETS_ASSET).bufferedReader().use { it.readText() }
        return LayoutCodec.decodeLayouts(raw)
    }

    private fun loadLayoutsInternal(): List<Layout> {
        val file = File(appContext.filesDir, LAYOUTS_FILE)
        if (!file.exists()) {
            val presets = loadPresetsFromAssets()
            writeAtomic(file, LayoutCodec.encodeFile(presets))
            return presets
        }
        return try {
            val raw = AtomicFile(file).readFully().decodeToString()
            LayoutCodec.decodeLayouts(raw)
        } catch (_: Exception) {
            renameToBad(file)
            _recoveredNotice.value = true
            val presets = loadPresetsFromAssets()
            writeAtomic(file, LayoutCodec.encodeFile(presets))
            presets
        }
    }

    private fun loadSettingsInternal(): AppSettings {
        val file = File(appContext.filesDir, SETTINGS_FILE)
        if (!file.exists()) return AppSettings()
        return try {
            val raw = AtomicFile(file).readFully().decodeToString()
            json.decodeFromString(AppSettings.serializer(), raw)
        } catch (_: Exception) {
            renameToBad(file)
            _recoveredNotice.value = true
            AppSettings()
        }
    }

    private fun renameToBad(file: File) {
        val bad = File(file.parentFile, "${file.name}.bad")
        if (bad.exists()) bad.delete()
        file.renameTo(bad)
    }

    private fun writeAtomic(file: File, content: String) {
        val atomic = AtomicFile(file)
        val out = try {
            atomic.startWrite()
        } catch (_: IOException) {
            return
        }
        try {
            out.write(content.encodeToByteArray())
            out.flush()
            atomic.finishWrite(out)
        } catch (_: IOException) {
            atomic.failWrite(out)
        }
    }
}
