package app.padlink.ui.connect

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.padlink.R
import app.padlink.core.DiscoveredPc
import app.padlink.core.QrLinkParser
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@Composable
internal fun UdpDiscoveredPcList(
    discoveredPcs: List<DiscoveredPc>,
    onSelect: (DiscoveredPc) -> Unit,
) {
    if (discoveredPcs.isEmpty()) return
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
                .clickable { onSelect(pc) },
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

@Composable
internal fun UdpManualConnectSection(
    lastHost: String,
    ipInput: String,
    onIpChange: (String) -> Unit,
    onScanQr: () -> Unit,
    onConnectHost: (host: String, port: Int, name: String) -> Unit,
    onInvalidIp: () -> Unit,
) {
    if (lastHost.isNotBlank()) {
        val parsedLast = QrLinkParser.parse(lastHost)
        if (parsedLast != null) {
            OutlinedButton(
                onClick = { onConnectHost(parsedLast.host, parsedLast.port, parsedLast.host) },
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
        OutlinedButton(onClick = onScanQr, modifier = Modifier.weight(1f)) {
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
            onValueChange = onIpChange,
            label = { Text(text = stringResource(R.string.udp_ip_label)) },
            placeholder = { Text(text = stringResource(R.string.udp_ip_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = {
                val parsed = QrLinkParser.parse(ipInput)
                if (parsed == null) onInvalidIp()
                else onConnectHost(parsed.host, parsed.port, parsed.host)
            },
        ) {
            Text(text = stringResource(R.string.udp_connect_ip))
        }
    }
}
