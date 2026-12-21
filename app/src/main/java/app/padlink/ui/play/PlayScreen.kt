package app.padlink.ui.play

import android.app.Activity
import android.os.Build
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.padlink.R
import app.padlink.core.Layout
import app.padlink.core.LinkMetrics
import app.padlink.core.LinkStatus
import app.padlink.data.AppSettings
import app.padlink.data.OrientationMode
import app.padlink.haptics.PadHaptics
import app.padlink.link.LinkMode
import app.padlink.link.PadStateSink
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec

@Composable
fun PlayScreen(
    layout: Layout,
    allLayouts: List<Layout>,
    settings: AppSettings,
    catalog: ThemeCatalogSpec,
    status: LinkStatus,
    jitterMs: Int?,
    linkMode: LinkMode = LinkMode.NONE,
    metrics: LinkMetrics = LinkMetrics(),
    readPps: () -> Int = { metrics.packetsPerSec },
    coexWarning: Boolean,
    wifi24Warning: Boolean = false,
    onDismissCoexWarning: () -> Unit,
    onDismissWifi24Warning: () -> Unit = {},
    stateSink: PadStateSink,
    haptics: PadHaptics,
    neutralizeSignal: Int,
    onRegisterKeyHandler: (((KeyEvent) -> Boolean)?) -> Unit,
    onSetPlayScreenActive: (Boolean) -> Unit,
    onOpenConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchLayout: (String) -> Unit,
    onEditLayout: (String) -> Unit,
    onSelectOrientation: (OrientationMode) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    var panelOpen by remember { mutableStateOf(false) }
    var padViewRef by remember { mutableStateOf<PadView?>(null) }

    // Intercept Back: opens panel, never exits Play by accident.
    BackHandler {
        if (panelOpen) {
            panelOpen = false
        } else {
            padViewRef?.cancelAllAndNeutralize()
            panelOpen = true
        }
    }

    // Neutralize when MainActivity notifies rotation / configuration change.
    LaunchedEffect(neutralizeSignal) {
        if (neutralizeSignal > 0) {
            padViewRef?.cancelAllAndNeutralize()
        }
    }

    // Keep screen on + request highest refresh rate while on Play screen.
    DisposableEffect(activity) {
        onSetPlayScreenActive(true)
        activity?.let { act ->
            act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            applyHighestRefreshRate(act)
        }
        onDispose {
            padViewRef?.cancelAllAndNeutralize()
            onSetPlayScreenActive(false)
            onRegisterKeyHandler(null)
            activity?.let { act ->
                act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                clearPreferredRefreshRate(act)
            }
        }
    }

    // Release all controls and send neutral state on pause / background / call interruption.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                padViewRef?.cancelAllAndNeutralize()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Route volume keys to PadView only while Play screen is active and panel is closed.
    DisposableEffect(padViewRef, panelOpen) {
        val view = padViewRef
        if (view != null && !panelOpen) {
            onRegisterKeyHandler { event -> view.handleKeyEvent(event) }
        } else {
            onRegisterKeyHandler(null)
        }
        onDispose { onRegisterKeyHandler(null) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PadView(ctx).apply {
                    this.stateSink = stateSink
                    this.haptics = haptics
                    this.unbufferedTouchEnabled = settings.advUnbufferedTouch
                    this.onOpenPanel = {
                        cancelAllAndNeutralize()
                        panelOpen = true
                    }
                    bind(layout, catalog, settings.accent, settings.style)
                    padViewRef = this
                }
            },
            update = { view ->
                view.stateSink = stateSink
                view.haptics = haptics
                view.unbufferedTouchEnabled = settings.advUnbufferedTouch
                view.bind(layout, catalog, settings.accent, settings.style)
            },
        )

        val bannerText = when {
            coexWarning -> stringResource(R.string.ble_coex_warning)
            wifi24Warning -> stringResource(R.string.wifi_24ghz_warning)
            else -> null
        }
        if (bannerText != null) {
            Surface(
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                color = PadColors.WarningBg,
                border = BorderStroke(PadSpacing.BorderWidth, PadColors.AccentDefault),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(PadSpacing.Sm)
                    .fillMaxWidth(0.92f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = PadSpacing.Sm, vertical = PadSpacing.Xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = PadColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = if (coexWarning) onDismissCoexWarning else onDismissWifi24Warning) {
                        Text(text = stringResource(R.string.action_dismiss))
                    }
                }
            }
        }

        if (panelOpen) {
            PlayPanelOverlay(
                status = status,
                jitterMs = jitterMs,
                linkMode = linkMode,
                metrics = metrics,
                readPps = readPps,
                layouts = allLayouts,
                activeLayoutId = layout.id,
                orientation = settings.orientation,
                onDismiss = { panelOpen = false },
                onOpenConnect = {
                    panelOpen = false
                    onOpenConnect()
                },
                onDisconnect = onDisconnect,
                onSelectLayout = { nextId ->
                    panelOpen = false
                    onSwitchLayout(nextId)
                },
                onEditLayout = {
                    panelOpen = false
                    onEditLayout(layout.id)
                },
                onSelectOrientation = onSelectOrientation,
                onExit = {
                    panelOpen = false
                    padViewRef?.cancelAllAndNeutralize()
                    onExit()
                },
            )
        }
    }
}

@Suppress("DEPRECATION")
private fun applyHighestRefreshRate(activity: Activity) {
    val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.display
    } else {
        activity.windowManager.defaultDisplay
    } ?: return
    val current = display.mode
    val best = display.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .maxByOrNull { it.refreshRate }
        ?: return
    val lp = activity.window.attributes
    if (lp.preferredDisplayModeId != best.modeId) {
        lp.preferredDisplayModeId = best.modeId
        activity.window.attributes = lp
    }
}

private fun clearPreferredRefreshRate(activity: Activity) {
    val lp = activity.window.attributes
    if (lp.preferredDisplayModeId != 0) {
        lp.preferredDisplayModeId = 0
        activity.window.attributes = lp
    }
}
