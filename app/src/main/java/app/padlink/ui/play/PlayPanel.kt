package app.padlink.ui.play

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.Layout
import app.padlink.core.LinkMetrics
import app.padlink.core.LinkStatus
import app.padlink.data.OrientationMode
import app.padlink.link.LinkMode
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayPanelOverlay(
    status: LinkStatus,
    jitterMs: Int? = null,
    linkMode: LinkMode = LinkMode.NONE,
    metrics: LinkMetrics = LinkMetrics(),
    readPps: () -> Int = { metrics.packetsPerSec },
    layouts: List<Layout>,
    activeLayoutId: String,
    orientation: OrientationMode,
    onDismiss: () -> Unit,
    onOpenConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectLayout: (String) -> Unit,
    onEditLayout: () -> Unit,
    onSelectOrientation: (OrientationMode) -> Unit,
    onExit: () -> Unit,
) {
    var livePps by remember { mutableIntStateOf(readPps()) }
    LaunchedEffect(status) {
        while (true) {
            livePps = readPps()
            delay(500L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PadColors.Background.copy(alpha = 0.72f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(PadSpacing.SheetRadius),
            color = PadColors.Surface,
            border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
            modifier = Modifier
                .padding(PadSpacing.Md)
                .widthIn(max = PadSpacing.PanelMaxWidth)
                .fillMaxWidth()
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(PadSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.play_panel_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = PadColors.TextPrimary,
                    )
                    TextButton(onClick = onDismiss) {
                        Text(text = stringResource(R.string.action_dismiss))
                    }
                }

                // Connection row inside panel
                Surface(
                    shape = RoundedCornerShape(PadSpacing.CardRadius),
                    color = PadColors.SurfaceElevated,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PadSpacing.Sm, vertical = PadSpacing.Xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(PadSpacing.StatusDotSize)
                                    .background(statusDotColor(status), CircleShape),
                            )
                            Text(
                                text = formatStatusText(status, jitterMs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = PadColors.TextPrimary,
                            )
                        }
                        if (status is LinkStatus.Connected || status is LinkStatus.Waiting || status is LinkStatus.Connecting) {
                            TextButton(onClick = onDisconnect) {
                                Text(text = stringResource(R.string.action_disconnect))
                            }
                        } else {
                            TextButton(onClick = onOpenConnect) {
                                Text(text = stringResource(R.string.action_connect))
                            }
                        }
                    }
                }

                if (status is LinkStatus.Connected) {
                    val isUdp = linkMode == LinkMode.WIFI || linkMode == LinkMode.USB
                    val metricsLine = if (isUdp) {
                        val med = metrics.rttMedianMs ?: status.rttMs ?: 0
                        val p95 = metrics.rttP95Ms ?: med
                        val lossPct = (metrics.lossPermille ?: 0) / 10.0
                        val lossText = String.format(Locale.forLanguageTag("vi-VN"), "%.1f%%", lossPct)
                        stringResource(R.string.play_metrics_udp, med, p95, livePps, lossText)
                    } else {
                        stringResource(R.string.play_metrics_pps, livePps)
                    }
                    Text(
                        text = metricsLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = PadColors.TextSecondary,
                    )
                }

                HorizontalDivider(color = PadColors.Border)

                // Switch layout
                Text(
                    text = stringResource(R.string.play_panel_switch_layout),
                    style = MaterialTheme.typography.labelMedium,
                    color = PadColors.TextSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                ) {
                    layouts.forEach { item ->
                        FilterChip(
                            selected = item.id == activeLayoutId,
                            onClick = { onSelectLayout(item.id) },
                            label = { Text(text = item.name) },
                            shape = RoundedCornerShape(PadSpacing.PillRadius),
                        )
                    }
                }

                // Lock orientation
                Text(
                    text = stringResource(R.string.play_panel_orientation),
                    style = MaterialTheme.typography.labelMedium,
                    color = PadColors.TextSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                ) {
                    OrientationMode.entries.forEach { mode ->
                        FilterChip(
                            selected = mode == orientation,
                            onClick = { onSelectOrientation(mode) },
                            label = { Text(text = orientationLabel(mode)) },
                            shape = RoundedCornerShape(PadSpacing.PillRadius),
                        )
                    }
                }

                if (status is LinkStatus.Connected) {
                    val isUdp = linkMode == LinkMode.WIFI || linkMode == LinkMode.USB
                    val metricsLine = if (isUdp) {
                        val med = metrics.rttMedianMs ?: status.rttMs ?: 0
                        val p95 = metrics.rttP95Ms ?: med
                        val lossPct = (metrics.lossPermille ?: 0) / 10.0
                        val lossText = String.format(Locale.forLanguageTag("vi-VN"), "%.1f%%", lossPct)
                        stringResource(R.string.play_metrics_udp, med, p95, livePps, lossText)
                    } else {
                        stringResource(R.string.play_metrics_pps, livePps)
                    }
                    Text(
                        text = metricsLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = PadColors.TextSecondary,
                    )
                }

                HorizontalDivider(color = PadColors.Border)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                ) {
                    OutlinedButton(
                        onClick = onEditLayout,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = PadSpacing.TouchTargetMin),
                    ) {
                        Text(text = stringResource(R.string.action_edit))
                    }
                    Button(
                        onClick = onExit,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = PadSpacing.TouchTargetMin),
                    ) {
                        Text(text = stringResource(R.string.action_exit))
                    }
                }
            }
        }
    }
}

@Composable
fun formatStatusText(status: LinkStatus, jitterMs: Int? = null): String = when (status) {
    is LinkStatus.Idle -> stringResource(R.string.status_idle)
    is LinkStatus.Waiting -> stringResource(R.string.status_waiting)
    is LinkStatus.Connecting -> stringResource(R.string.status_connecting)
    is LinkStatus.Connected -> {
        val ms = status.rttMs
        when {
            ms != null && jitterMs != null ->
                stringResource(R.string.status_connected_ms_jitter, status.name, ms, jitterMs)
            ms != null -> stringResource(R.string.status_connected_ms, status.name, ms)
            else -> stringResource(R.string.status_connected, status.name)
        }
    }
    is LinkStatus.Error -> status.reason
}

fun statusDotColor(status: LinkStatus) = when (status) {
    is LinkStatus.Connected -> PadColors.Success
    is LinkStatus.Waiting, is LinkStatus.Connecting -> PadColors.AccentDefault
    is LinkStatus.Error -> PadColors.Danger
    is LinkStatus.Idle -> PadColors.TextSecondary
}

@Composable
private fun orientationLabel(mode: OrientationMode): String = when (mode) {
    OrientationMode.AUTO -> stringResource(R.string.orientation_auto)
    OrientationMode.LANDSCAPE -> stringResource(R.string.orientation_landscape)
    OrientationMode.PORTRAIT -> stringResource(R.string.orientation_portrait)
}
