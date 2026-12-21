package app.padlink.ui.connect

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.padlink.R
import app.padlink.core.DiscoveredPc
import app.padlink.core.LinkStatus
import app.padlink.core.QrLinkParser
import app.padlink.link.udp.TetheringIntents
import app.padlink.link.udp.UdpMode
import app.padlink.link.udp.UdpQrScanner
import app.padlink.ui.play.formatStatusText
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
    lastHost: String,
    onStartDiscovery: () -> Unit,
    onConnectHost: (host: String, port: Int, name: String) -> Unit,
    onDisconnect: () -> Unit,
) {
    var ipInput by remember { mutableStateOf(lastHost) }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var autoReconnectDone by remember(mode) { mutableStateOf(false) }

    val effectiveStatus = if (isActiveMode) status else LinkStatus.Idle

    // Reconnect automatically when a discovered PC matches the last used host.
    LaunchedEffect(isActiveMode, effectiveStatus, discoveredPcs, lastHost, autoReconnectDone) {
        if (!isActiveMode || effectiveStatus !is LinkStatus.Waiting || autoReconnectDone || lastHost.isBlank()) return@LaunchedEffect
        val parsedLast = QrLinkParser.parse(lastHost) ?: return@LaunchedEffect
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
                        if (!opened) {
                            inlineError = context.getString(R.string.udp_tethering_unavailable)
                        } else {
                            inlineError = null
                        }
                        onStartDiscovery()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.udp_open_tethering))
                }
            }

            when (effectiveStatus) {
                is LinkStatus.Connected -> {
                    Text(
                        text = formatStatusText(effectiveStatus, jitterMs),
                        style = MaterialTheme.typography.titleMedium,
                        color = PadColors.Success,
                    )
                    OutlinedButton(onClick = {
                        autoReconnectDone = true
                        onDisconnect()
                    }) {
                        Text(text = stringResource(R.string.action_disconnect_full))
                    }
                }
                is LinkStatus.Connecting -> {
                    Text(
                        text = formatStatusText(effectiveStatus),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedButton(onClick = onDisconnect) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
                is LinkStatus.Waiting -> {
                    Text(
                        text = stringResource(R.string.udp_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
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
                is LinkStatus.Idle -> {
                    if (mode == UdpMode.WIFI) {
                        Button(onClick = onStartDiscovery) {
                            Text(text = stringResource(R.string.action_connect))
                        }
                    }
                }
            }

            if (effectiveStatus !is LinkStatus.Connected) {
                if (discoveredPcs.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.udp_pc_list_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = PadColors.TextSecondary,
                    )
                    discoveredPcs.forEach { pc ->
                        Surface(
                            shape = RoundedCornerShape(PadSpacing.CardRadius),
                            color = PadColors.SurfaceElevated,
                            border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = PadSpacing.RowMinHeight)
                                .clickable {
                                    inlineError = null
                                    onConnectHost(pc.host, pc.port, pc.name)
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pc.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PadColors.TextPrimary,
                                    )
                                    Text(
                                        text = "${pc.host}:${pc.port}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PadColors.TextSecondary,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.udp_connect_ip),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                if (lastHost.isNotBlank()) {
                    val parsedLast = QrLinkParser.parse(lastHost)
                    if (parsedLast != null) {
                        OutlinedButton(
                            onClick = {
                                inlineError = null
                                onConnectHost(parsedLast.host, parsedLast.port, parsedLast.host)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.udp_reconnect_last, lastHost))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                ) {
                    OutlinedButton(
                        onClick = {
                            inlineError = null
                            UdpQrScanner.scan(
                                context = context,
                                onResult = { parsed ->
                                    ipInput = "${parsed.host}:${parsed.port}"
                                    onConnectHost(parsed.host, parsed.port, parsed.host)
                                },
                                onInvalid = {
                                    inlineError = context.getString(R.string.udp_qr_invalid)
                                },
                                onError = {
                                    inlineError = context.getString(R.string.udp_qr_failed)
                                },
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.udp_scan_qr))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                ) {
                    OutlinedTextField(
                        value = ipInput,
                        onValueChange = {
                            ipInput = it
                            inlineError = null
                        },
                        label = { Text(text = stringResource(R.string.udp_ip_label)) },
                        placeholder = { Text(text = stringResource(R.string.udp_ip_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val parsed = QrLinkParser.parse(ipInput)
                            if (parsed == null) {
                                inlineError = context.getString(R.string.udp_error_invalid_ip)
                            } else {
                                inlineError = null
                                onConnectHost(parsed.host, parsed.port, parsed.host)
                            }
                        },
                    ) {
                        Text(text = stringResource(R.string.udp_connect_ip))
                    }
                }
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
