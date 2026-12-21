package app.padlink.ui.connect

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.DiscoveredPc
import app.padlink.core.LinkStatus
import app.padlink.core.QrLinkParser
import app.padlink.link.ConnectionLog
import app.padlink.link.LinkController
import app.padlink.link.udp.TetheringIntents
import app.padlink.link.udp.UdpMode
import app.padlink.link.udp.UdpQrScanner
import app.padlink.ui.play.formatStatusText
import app.padlink.ui.play.statusDotColor
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@Composable
internal fun UdpDetailPanel(
    context: Context,
    mode: UdpMode,
    isActiveMode: Boolean,
    status: LinkStatus,
    jitterMs: Int?,
    discoveredPcs: List<DiscoveredPc>,
    noBeaconFallback: Boolean,
    wifi24Warning: Boolean = false,
    lastHost: String,
    onStartDiscovery: () -> Unit,
    onConnectHost: (host: String, port: Int, name: String) -> Unit,
    onDisconnect: () -> Unit,
    onDismissWifi24Warning: () -> Unit = {},
) {
    var ipInput by remember { mutableStateOf(lastHost) }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var autoReconnectDone by remember(mode) { mutableStateOf(false) }

    val effectiveStatus = if (isActiveMode) status else LinkStatus.Idle

    // Reconnect automatically when a discovered PC matches the last used host (skip Wi-Fi host in USB mode).
    LaunchedEffect(isActiveMode, effectiveStatus, discoveredPcs, lastHost, autoReconnectDone) {
        if (!isActiveMode || effectiveStatus !is LinkStatus.Waiting || autoReconnectDone || lastHost.isBlank()) return@LaunchedEffect
        val parsedLast = QrLinkParser.parse(lastHost) ?: return@LaunchedEffect
        if (mode == UdpMode.USB && LinkController.isHostOnWifiSubnet(parsedLast.host)) return@LaunchedEffect
        val match = discoveredPcs.firstOrNull { it.host == parsedLast.host && it.port == parsedLast.port } ?: return@LaunchedEffect
        autoReconnectDone = true
        onConnectHost(match.host, match.port, match.name)
    }

    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Background,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PadSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
        ) {
            if (mode == UdpMode.USB) {
                Text(
                    text = stringResource(R.string.udp_usb_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = PadColors.TextSecondary,
                )
                Button(
                    onClick = {
                        val opened = TetheringIntents.open(context)
                        ConnectionLog.record("usb_tether_open ok=$opened")
                        inlineError = if (opened) null else context.getString(R.string.udp_tethering_unavailable)
                        onStartDiscovery()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.udp_open_tethering))
                }
            }

            when (effectiveStatus) {
                is LinkStatus.Connected -> {
                    UdpStatusRow(effectiveStatus, formatStatusText(effectiveStatus, jitterMs), PadColors.Success)
                    if (mode == UdpMode.WIFI && wifi24Warning) {
                        Surface(
                            shape = RoundedCornerShape(PadSpacing.CardRadius),
                            color = PadColors.WarningBg,
                            border = BorderStroke(PadSpacing.BorderWidth, PadColors.AccentDefault),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = PadSpacing.Sm, vertical = PadSpacing.Xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.wifi_24ghz_warning),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PadColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onDismissWifi24Warning) {
                                    Text(text = stringResource(R.string.action_dismiss))
                                }
                            }
                        }
                    }
                    OutlinedButton(onClick = {
                        autoReconnectDone = true
                        onDisconnect()
                    }) {
                        Text(text = stringResource(R.string.action_disconnect_full))
                    }
                }
                is LinkStatus.Connecting -> {
                    UdpStatusRow(effectiveStatus, formatStatusText(effectiveStatus), PadColors.AccentDefault)
                    OutlinedButton(onClick = onDisconnect) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
                is LinkStatus.Waiting -> {
                    UdpStatusRow(effectiveStatus, stringResource(R.string.udp_searching), PadColors.AccentDefault)
                    if (noBeaconFallback && discoveredPcs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.udp_no_beacon_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextSecondary,
                        )
                    }
                    OutlinedButton(onClick = onDisconnect) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
                is LinkStatus.Error -> {
                    Text(
                        text = effectiveStatus.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PadColors.Danger,
                    )
                    Button(onClick = onStartDiscovery) {
                        Text(text = stringResource(R.string.action_retry))
                    }
                }
                is LinkStatus.Idle -> if (mode == UdpMode.WIFI) {
                    Button(onClick = onStartDiscovery) {
                        Text(text = stringResource(R.string.action_connect))
                    }
                }
            }

            if (effectiveStatus !is LinkStatus.Connected) {
                UdpDiscoveredPcList(discoveredPcs) { pc ->
                    inlineError = null
                    onConnectHost(pc.host, pc.port, pc.name)
                }
                UdpManualConnectSection(
                    lastHost = lastHost,
                    ipInput = ipInput,
                    onIpChange = { ipInput = it; inlineError = null },
                    onScanQr = {
                        inlineError = null
                        UdpQrScanner.scan(
                            context = context,
                            onResult = { parsed ->
                                ipInput = "${parsed.host}:${parsed.port}"
                                onConnectHost(parsed.host, parsed.port, parsed.host)
                            },
                            onInvalid = { inlineError = context.getString(R.string.udp_qr_invalid) },
                            onError = { inlineError = context.getString(R.string.udp_qr_failed) },
                        )
                    },
                    onConnectHost = { h, p, n -> inlineError = null; onConnectHost(h, p, n) },
                    onInvalidIp = { inlineError = context.getString(R.string.udp_error_invalid_ip) },
                )
            }

            if (inlineError != null) {
                Text(
                    text = inlineError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = PadColors.Danger,
                )
            }
        }
    }
}

@Composable
private fun UdpStatusRow(status: LinkStatus, text: String, textColor: androidx.compose.ui.graphics.Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
    ) {
        Box(
            modifier = Modifier
                .size(PadSpacing.StatusDotSize)
                .background(statusDotColor(status), CircleShape),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = textColor,
        )
    }
}
