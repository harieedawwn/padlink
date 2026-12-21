package app.padlink

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.padlink.data.AppStorage
import app.padlink.data.LayoutListOps
import app.padlink.data.LayoutShareHelper
import app.padlink.link.LinkController
import app.padlink.ui.Screen
import app.padlink.ui.connect.ConnectSheet
import app.padlink.ui.editor.EditorScreen
import app.padlink.ui.home.HomeScreen
import app.padlink.ui.play.PlayScreen
import app.padlink.ui.settings.LatencyTestScreen
import app.padlink.ui.settings.MultiTouchTestScreen
import app.padlink.ui.settings.SettingsScreen
import app.padlink.ui.theme.PadLinkTheme
import app.padlink.ui.theme.ThemeCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var storage: AppStorage
    private var activeKeyHandler: ((KeyEvent) -> Boolean)? = null
    private val neutralizeSignal = mutableIntStateOf(0)
    private val pendingImportUri = MutableStateFlow<Uri?>(null)
    private var connectSheetVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyCutoutMode()
        applyImmersiveMode()

        LinkController.ensureInitialized(applicationContext)
        storage = AppStorage(applicationContext)
        captureIncomingUri(intent)
        val themeCatalog = ThemeCatalog.load(assets)

        setContent {
            LaunchedEffect(Unit) { storage.loadAll() }
            val layouts by storage.layouts.collectAsStateWithLifecycle()
            val settings by storage.settings.collectAsStateWithLifecycle()
            val storageLoaded by storage.loaded.collectAsStateWithLifecycle()
            val recoveredNotice by storage.recoveredNotice.collectAsStateWithLifecycle()
            val incomingUri by pendingImportUri.collectAsStateWithLifecycle()
            val linkMode by LinkController.mode.collectAsStateWithLifecycle()
            val linkStatus by LinkController.status.collectAsStateWithLifecycle()
            val bleFailureKind by LinkController.bleFailureKind.collectAsStateWithLifecycle()
            val coexWarning by LinkController.bleCoexWarning.collectAsStateWithLifecycle()
            val bleRepairHint by LinkController.bleRepairHint.collectAsStateWithLifecycle()
            val bleBondedPcHint by LinkController.bleBondedPcHint.collectAsStateWithLifecycle()
            val blePhyLabel by LinkController.blePhyLabel.collectAsStateWithLifecycle()
            val discoveredPcs by LinkController.discoveredPcs.collectAsStateWithLifecycle()
            val udpJitterMs by LinkController.udpJitterMs.collectAsStateWithLifecycle()
            val udpMetrics by LinkController.udpMetrics.collectAsStateWithLifecycle()
            val udpNoBeaconFallback by LinkController.udpNoBeaconFallback.collectAsStateWithLifecycle()
            val wifi24Warning by LinkController.wifi24Warning.collectAsStateWithLifecycle()

            var screen by rememberSaveable(stateSaver = Screen.Saver) { mutableStateOf<Screen>(Screen.Home) }
            var connectSheetOpen by remember { mutableStateOf(false) }
            connectSheetVisible = connectSheetOpen
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            fun importUri(uri: Uri) {
                scope.launch {
                    val message = withContext(Dispatchers.IO) { importLayoutFromUri(storage, uri) }
                    screen = Screen.Home
                    snackbarHostState.showSnackbar(message)
                }
            }

            val importLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri -> if (uri != null) importUri(uri) }

            LaunchedEffect(storageLoaded, incomingUri) {
                val uri = incomingUri
                if (storageLoaded && uri != null) {
                    pendingImportUri.value = null
                    importUri(uri)
                }
            }

            fun openEditor(layoutId: String) {
                val (next, editId) = LayoutListOps.prepareEditCopyIfPreset(
                    layouts = storage.layouts.value,
                    id = layoutId,
                    customNameFormat = getString(R.string.home_custom_suffix),
                )
                if (next !== storage.layouts.value) storage.updateLayouts(next)
                screen = Screen.Edit(editId)
            }

            LaunchedEffect(Unit) {
                LinkController.onSaveClientId = { id ->
                    storage.updateSettingsTransform { cur -> if (cur.clientId != id) cur.copy(clientId = id) else cur }
                }
                LinkController.onSaveLastHost = { host ->
                    storage.updateSettingsTransform { cur -> if (cur.lastHost != host) cur.copy(lastHost = host) else cur }
                }
                LinkController.onSaveBtAdapterName = { name ->
                    storage.updateSettingsNow { cur -> if (cur.savedBtAdapterName != name) cur.copy(savedBtAdapterName = name) else cur }
                }
            }

            LaunchedEffect(storageLoaded) {
                if (storageLoaded) {
                    LinkController.restoreStaleBleNameIfNeeded(storage.settings.value.savedBtAdapterName)
                }
            }

            LaunchedEffect(storageLoaded, settings) {
                if (storageLoaded) LinkController.applySettings(settings)
                applyOrientation(settings.orientation)
            }

            val accent = remember(settings.accent, themeCatalog) {
                ThemeCatalog.accentColor(themeCatalog, settings.accent)
            }

            PadLinkTheme(accent = accent) {
                when (val current = screen) {
                    is Screen.Home -> HomeScreen(
                        layouts = layouts, storageLoaded = storageLoaded, settings = settings,
                        catalog = themeCatalog, linkStatus = linkStatus, coexWarning = coexWarning,
                        wifi24Warning = wifi24Warning, recoveredNotice = recoveredNotice,
                        snackbarHostState = snackbarHostState,
                        onDismissCoexWarning = LinkController::dismissCoexWarning,
                        onDismissWifi24Warning = LinkController::dismissWifi24Warning,
                        onDismissNotice = storage::dismissRecoveredNotice,
                        onOpenConnect = { connectSheetOpen = true },
                        onDisconnect = { LinkController.disconnect(applicationContext) },
                        onSelectLayout = { id -> screen = Screen.Play(id) },
                        onEditLayout = ::openEditor,
                        onRenameLayout = { id, newName -> storage.updateLayouts(LayoutListOps.rename(layouts, id, newName)) },
                        onDuplicateLayout = { id -> storage.updateLayouts(LayoutListOps.duplicate(layouts, id, getString(R.string.home_copy_suffix))) },
                        onShareLayout = { layout ->
                            try { LayoutShareHelper.shareAsFile(this@MainActivity, layout) } catch (_: Throwable) {
                                scope.launch { snackbarHostState.showSnackbar(getString(R.string.home_share_error)) }
                            }
                        },
                        onDeleteLayout = { layout ->
                            val (next, removed) = LayoutListOps.removeWithIndex(layouts, layout.id)
                            if (removed != null) storage.updateLayouts(next)
                            removed
                        },
                        onRestoreLayout = { index, restored -> storage.updateLayouts(LayoutListOps.restore(storage.layouts.value, index, restored)) },
                        onCreateLayout = {
                            val (next, newId) = LayoutListOps.createNew(layouts, getString(R.string.home_new_layout_name))
                            storage.updateLayouts(next); screen = Screen.Edit(newId)
                        },
                        onImportLayout = { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                        onOpenSettings = { screen = Screen.Settings },
                    )
                    is Screen.Play -> {
                        val activeLayout = layouts.firstOrNull { it.id == current.id } ?: layouts.firstOrNull()
                        if (activeLayout != null) {
                            PlayScreen(
                                layout = activeLayout, allLayouts = layouts, settings = settings,
                                catalog = themeCatalog, status = linkStatus, jitterMs = udpJitterMs,
                                linkMode = linkMode, metrics = udpMetrics, readPps = LinkController::currentPacketsPerSec,
                                coexWarning = coexWarning, wifi24Warning = wifi24Warning,
                                onDismissCoexWarning = LinkController::dismissCoexWarning,
                                onDismissWifi24Warning = LinkController::dismissWifi24Warning,
                                stateSink = LinkController.pump, haptics = LinkController.haptics,
                                neutralizeSignal = neutralizeSignal.intValue,
                                onRegisterKeyHandler = { handler -> activeKeyHandler = handler },
                                onSetPlayScreenActive = LinkController::setPlayScreenActive,
                                onOpenConnect = { connectSheetOpen = true },
                                onDisconnect = { LinkController.disconnect(applicationContext) },
                                onSwitchLayout = { nextId -> screen = Screen.Play(nextId) },
                                onEditLayout = ::openEditor,
                                onSelectOrientation = { mode -> storage.updateSettings(settings.copy(orientation = mode)) },
                                onExit = { screen = Screen.Home },
                            )
                        } else if (storageLoaded) LaunchedEffect(current) { screen = Screen.Home }
                    }
                    is Screen.Edit -> {
                        val editingLayout = layouts.firstOrNull { it.id == current.id }
                        if (editingLayout != null) {
                            EditorScreen(
                                initialLayout = editingLayout, settings = settings, catalog = themeCatalog,
                                onSaveLayout = { updated -> storage.updateLayouts(LayoutListOps.replaceOrAppend(storage.layouts.value, updated)) },
                                onExit = { screen = Screen.Home },
                            )
                        } else if (storageLoaded) LaunchedEffect(current) { screen = Screen.Home }
                    }
                    is Screen.Settings -> SettingsScreen(
                        settings = settings, onUpdateSettings = storage::updateSettings,
                        onOpenTouchTest = { screen = Screen.TouchTest },
                        onOpenLatencyTest = { screen = Screen.LatencyTest },
                        onBack = { screen = Screen.Home },
                    )
                    is Screen.TouchTest -> {
                        val testLayout = layouts.firstOrNull()
                        if (testLayout != null) {
                            MultiTouchTestScreen(testLayout, settings, themeCatalog, onBack = { screen = Screen.Settings })
                        } else if (storageLoaded) LaunchedEffect(current) { screen = Screen.Settings }
                    }
                    is Screen.LatencyTest -> {
                        val testLayout = layouts.firstOrNull()
                        if (testLayout != null) {
                            LatencyTestScreen(
                                layout = testLayout, settings = settings, catalog = themeCatalog,
                                linkMode = linkMode, linkStatus = linkStatus, blePhyLabel = blePhyLabel,
                                stateSink = LinkController.pump, haptics = LinkController.haptics,
                                onSetPlayScreenActive = LinkController::setPlayScreenActive,
                                onOpenConnect = { connectSheetOpen = true }, onBack = { screen = Screen.Settings },
                            )
                        } else if (storageLoaded) LaunchedEffect(current) { screen = Screen.Settings }
                    }
                }

                if (connectSheetOpen) {
                    ConnectSheet(
                        activeMode = linkMode, status = linkStatus, bleFailureKind = bleFailureKind,
                        coexWarning = coexWarning, bleRepairHint = bleRepairHint, bleBondedPcHint = bleBondedPcHint,
                        discoveredPcs = discoveredPcs, jitterMs = udpJitterMs, noBeaconFallback = udpNoBeaconFallback,
                        wifi24Warning = wifi24Warning, lastHost = settings.lastHost,
                        onDismiss = { connectSheetOpen = false },
                        onStartBluetooth = { LinkController.startBluetooth(applicationContext) },
                        onStartUdpDiscovery = { mode -> LinkController.startUdpDiscovery(applicationContext, mode) },
                        onConnectUdp = { host, port, name, mode -> LinkController.connectUdp(applicationContext, host, port, name, mode) },
                        onDisconnect = { LinkController.disconnect(applicationContext) },
                        onDismissCoexWarning = LinkController::dismissCoexWarning,
                        onDismissWifi24Warning = LinkController::dismissWifi24Warning,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingUri(intent)
    }

    override fun onStop() {
        super.onStop()
        if (::storage.isInitialized) storage.flushPending()
        if (!isChangingConfigurations && ::storage.isInitialized &&
            !storage.settings.value.keepConnectedInBackground && !connectSheetVisible
        ) {
            LinkController.disconnect(applicationContext)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        neutralizeSignal.intValue++
        LinkController.submitNeutralSafe()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
        else {
            neutralizeSignal.intValue++
            LinkController.submitNeutralSafe()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        if (activeKeyHandler?.invoke(event) == true) true else super.dispatchKeyEvent(event)

    private fun captureIncomingUri(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            pendingImportUri.value = intent.data
            intent.data = null
        }
    }
}
