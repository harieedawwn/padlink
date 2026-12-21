package app.padlink.ui.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import app.padlink.R
import app.padlink.core.Layout
import app.padlink.core.LinkStatus
import app.padlink.data.AppSettings
import app.padlink.haptics.PadHaptics
import app.padlink.link.LatencyTestRecorder
import app.padlink.link.LinkMode
import app.padlink.link.PadStateSink
import app.padlink.ui.common.BackArrowIcon
import app.padlink.ui.play.PadView
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TEST_DURATION_SECONDS = 60

@Composable
fun LatencyTestScreen(
    layout: Layout,
    settings: AppSettings,
    catalog: ThemeCatalogSpec,
    linkMode: LinkMode,
    linkStatus: LinkStatus,
    blePhyLabel: String,
    stateSink: PadStateSink,
    haptics: PadHaptics,
    onSetPlayScreenActive: (Boolean) -> Unit,
    onOpenConnect: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copiedMsg = stringResource(R.string.latency_test_copied)

    var running by remember { mutableStateOf(false) }
    var remainingSec by remember { mutableIntStateOf(TEST_DURATION_SECONDS) }
    var report by remember { mutableStateOf<LatencyTestReport?>(null) }
    var padViewRef by remember { mutableStateOf<PadView?>(null) }

    val connected = linkStatus is LinkStatus.Connected

    fun finishRun() {
        running = false
        padViewRef?.cancelAllAndNeutralize()
        val snap = LatencyTestRecorder.finish(blePhy = blePhyLabel)
        report = buildLatencyTestReport(context, snap, settings)
    }

    fun startRun() {
        report = null
        remainingSec = TEST_DURATION_SECONDS
        LatencyTestRecorder.start(linkMode)
        running = true
    }

    BackHandler {
        LatencyTestRecorder.cancel()
        padViewRef?.cancelAllAndNeutralize()
        onBack()
    }

    DisposableEffect(activity) {
        onSetPlayScreenActive(true)
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            LatencyTestRecorder.cancel()
            padViewRef?.cancelAllAndNeutralize()
            onSetPlayScreenActive(false)
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        while (remainingSec > 0 && running) {
            delay(1_000L)
            remainingSec--
        }
        if (running) finishRun()
    }

    Scaffold(
        containerColor = PadColors.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(innerPadding),
        ) {
            Surface(
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                color = PadColors.Surface,
                border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(PadSpacing.Xs),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PadSpacing.Xs, vertical = PadSpacing.Xxs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                ) {
                    val backDesc = stringResource(R.string.action_back)
                    IconButton(
                        onClick = {
                            LatencyTestRecorder.cancel()
                            padViewRef?.cancelAllAndNeutralize()
                            onBack()
                        },
                        modifier = Modifier
                            .size(PadSpacing.TouchTargetMin)
                            .semantics { contentDescription = backDesc },
                    ) {
                        BackArrowIcon(tint = PadColors.TextPrimary)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
                    ) {
                        Text(
                            text = if (running) stringResource(R.string.latency_test_countdown, remainingSec)
                            else stringResource(R.string.latency_test_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = PadColors.TextPrimary,
                        )
                        Text(
                            text = stringResource(R.string.latency_test_instruction),
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextSecondary,
                        )
                    }
                    if (running) {
                        OutlinedButton(onClick = ::finishRun) {
                            Text(stringResource(R.string.latency_test_stop))
                        }
                    } else if (connected && report == null) {
                        Button(onClick = ::startRun) {
                            Text(stringResource(R.string.latency_test_start))
                        }
                    } else if (!connected) {
                        Button(onClick = onOpenConnect) {
                            Text(stringResource(R.string.action_connect))
                        }
                    }
                }
            }

            val currentReport = report
            if (currentReport != null) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(PadSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
                ) {
                    SettingsCard {
                        Text(
                            text = currentReport.diagnosisLine,
                            style = MaterialTheme.typography.titleMedium,
                            color = PadColors.TextPrimary,
                        )
                        currentReport.metricLines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = PadColors.TextSecondary,
                            )
                        }
                        Text(
                            text = currentReport.switchesLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextSecondary,
                        )
                        Text(
                            text = currentReport.disclaimerLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextSecondary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
                    ) {
                        Button(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("PadLink latency test", currentReport.clipboardText))
                                scope.launch { snackbarHostState.showSnackbar(copiedMsg) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = PadSpacing.TouchTargetMin),
                        ) {
                            Text(stringResource(R.string.latency_test_copy))
                        }
                        OutlinedButton(
                            onClick = { if (connected) startRun() else onOpenConnect() },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = PadSpacing.TouchTargetMin),
                        ) {
                            Text(stringResource(R.string.latency_test_restart))
                        }
                    }
                }
            } else {
                if (!connected) {
                    Text(
                        text = stringResource(R.string.latency_test_not_connected),
                        style = MaterialTheme.typography.bodySmall,
                        color = PadColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Xs),
                    )
                }
                AndroidView(
                    factory = { ctx ->
                        PadView(ctx).apply {
                            showChrome = false
                            this.stateSink = stateSink
                            this.haptics = haptics
                            this.unbufferedTouchEnabled = settings.advUnbufferedTouch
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
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}
