package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.os.Handler
import app.padlink.link.ConnectionLog

/**
 * Temporarily renames the local Bluetooth adapter to "PadLink" while waiting for a PC to pair
 * so the user can tell the LE pad apart from the phone's classic Bluetooth entry.
 * Saves the original name synchronously before renaming and restores it on every exit path.
 */
internal class BleAdapterNameManager(
    private val appCtx: Context,
    private val handler: Handler,
    private val onPersistSettings: (String) -> Unit,
) {
    private val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var pendingReady: (() -> Unit)? = null
    private val renameTimeoutRunnable = Runnable {
        val cb = pendingReady ?: return@Runnable
        pendingReady = null
        ConnectionLog.record("ble_name_set_timeout")
        cb()
    }

    @SuppressLint("MissingPermission")
    fun prepareForAdvertising(adapter: BluetoothAdapter, onReady: () -> Unit) {
        cancelPending()
        if (!BlePermissions.hasAll(appCtx)) {
            onReady()
            return
        }
        val current = readNameSafe(adapter)
        if (current.isNotEmpty() && current != PADLINK_NAME && getSavedName().isEmpty()) {
            saveName(current)
            ConnectionLog.record("ble_name_saved len=${current.length}")
        }
        if (current == PADLINK_NAME) {
            ConnectionLog.record("ble_name_already_padlink")
            onReady()
            return
        }
        val ok = try {
            adapter.setName(PADLINK_NAME)
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            ConnectionLog.record("ble_name_set_fail")
            onReady()
            return
        }
        ConnectionLog.record("ble_name_set_start")
        pendingReady = onReady
        handler.postDelayed(renameTimeoutRunnable, RENAME_TIMEOUT_MS)
    }

    fun onLocalNameChanged(newName: String?) {
        if (pendingReady == null) return
        if (newName == PADLINK_NAME) {
            val cb = pendingReady
            cancelPending()
            ConnectionLog.record("ble_name_changed name=$PADLINK_NAME")
            cb?.invoke()
        }
    }

    @SuppressLint("MissingPermission")
    fun restoreIfNeeded(adapter: BluetoothAdapter?, reason: String) {
        cancelPending()
        val saved = getSavedName()
        if (saved.isBlank() || saved == PADLINK_NAME) {
            if (saved == PADLINK_NAME) clearSavedName()
            return
        }
        if (adapter == null || !adapter.isEnabled || !BlePermissions.hasAll(appCtx)) {
            return
        }
        val current = readNameSafe(adapter)
        if (current == saved) {
            clearSavedName()
            ConnectionLog.record("ble_name_restore_noop reason=$reason")
            return
        }
        val ok = try {
            adapter.setName(saved)
        } catch (_: Throwable) {
            false
        }
        if (ok) {
            clearSavedName()
        }
        ConnectionLog.record("ble_name_restore reason=$reason ok=$ok")
    }

    fun restoreStaleOnStartup(
        adapter: BluetoothAdapter?,
        settingsSavedName: String,
        bleActive: Boolean,
    ) {
        val prefsSaved = getSavedName()
        val merged = when {
            prefsSaved.isNotBlank() && prefsSaved != PADLINK_NAME -> prefsSaved
            settingsSavedName.isNotBlank() && settingsSavedName != PADLINK_NAME -> settingsSavedName
            else -> ""
        }
        if (merged.isEmpty()) {
            if (prefsSaved == PADLINK_NAME || settingsSavedName == PADLINK_NAME) clearSavedName()
            return
        }
        if (prefsSaved != merged) {
            saveName(merged)
        }
        if (!bleActive) {
            restoreIfNeeded(adapter, "startup")
        }
    }

    private fun cancelPending() {
        handler.removeCallbacks(renameTimeoutRunnable)
        pendingReady = null
    }

    private fun getSavedName(): String =
        prefs.getString(KEY_ORIGINAL_NAME, "").orEmpty().trim()

    private fun saveName(name: String) {
        if (name.isBlank() || name == PADLINK_NAME) return
        prefs.edit().putString(KEY_ORIGINAL_NAME, name).commit()
        onPersistSettings(name)
    }

    private fun clearSavedName() {
        prefs.edit().remove(KEY_ORIGINAL_NAME).commit()
        onPersistSettings("")
    }

    @SuppressLint("MissingPermission")
    private fun readNameSafe(adapter: BluetoothAdapter): String =
        try {
            adapter.name?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }

    companion object {
        const val PADLINK_NAME = "PadLink"
        private const val RENAME_TIMEOUT_MS = 2_000L
        private const val PREFS_NAME = "padlink_ble_name"
        private const val KEY_ORIGINAL_NAME = "original_adapter_name"
    }
}
