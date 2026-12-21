package app.padlink.ui.connect

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.DiscoveredPc
import app.padlink.core.LinkStatus
import app.padlink.link.LinkMode
import app.padlink.link.ble.BleFailureKind
import app.padlink.link.ble.BlePermissions
import app.padlink.link.udp.UdpMode
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSheet(
    activeMode: LinkMode,
    status: LinkStatus,
    bleFailureKind: BleFailureKind,
    coexWarning: Boolean,
    bleRepairHint: Boolean,
    bleBondedPcHint: Boolean,
    discoveredPcs: List<DiscoveredPc>,
    jitterMs: Int?,
    noBeaconFallback: Boolean,
    wifi24Warning: Boolean = false,
    lastHost: String,
    onDismiss: () -> Unit,
    onStartBluetooth: () -> Unit,
    onStartUdpDiscovery: (UdpMode) -> Unit,
    onConnectUdp: (host: String, port: Int, name: String, mode: UdpMode) -> Unit,
    onDisconnect: () -> Unit,
    onDismissCoexWarning: () -> Unit,
    onDismissWifi24Warning: () -> Unit = {},
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedTab by remember { mutableStateOf(activeMode) }
    var permDenied by remember { mutableStateOf(false) }

    val enableBtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        if (isBluetoothEnabled(context)) onStartBluetooth()
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val granted = result.values.all { it } && BlePermissions.hasAll(context)
        permDenied = !granted
        if (granted) {
            if (isBluetoothEnabled(context)) onStartBluetooth()
            else requestEnableBluetooth(context, enableBtLauncher::launch)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PadColors.Surface,
        shape = RoundedCornerShape(topStart = PadSpacing.SheetRadius, topEnd = PadSpacing.SheetRadius),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Sm)
                .padding(bottom = PadSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.connect_sheet_title),
                style = MaterialTheme.typography.headlineSmall,
                color = PadColors.TextPrimary,
            )

            TransportRow(
                title = stringResource(R.string.connect_ble_title),
                subtitle = stringResource(R.string.connect_ble_sub),
                selected = selectedTab == LinkMode.BLE,
                onClick = {
                    selectedTab = LinkMode.BLE
                    if (!BlePermissions.hasAll(context)) {
                        val perms = BlePermissions.required()
                        if (perms.isNotEmpty()) permLauncher.launch(perms)
                    } else if (!isBluetoothEnabled(context) || activeMode != LinkMode.BLE || status is LinkStatus.Idle || status is LinkStatus.Error) {
                        onStartBluetooth()
                    }
                },
            )

            if (selectedTab == LinkMode.BLE) {
                BleDetailPanel(
                    context = context,
                    status = if (activeMode == LinkMode.BLE) status else LinkStatus.Idle,
                    bleFailureKind = bleFailureKind,
                    permDenied = permDenied,
                    coexWarning = coexWarning,
                    repairHint = bleRepairHint,
                    bondedPcHint = bleBondedPcHint,
                    onRequestPerms = {
                        val perms = BlePermissions.required()
                        if (perms.isNotEmpty()) permLauncher.launch(perms)
                    },
                    onOpenAppSettings = { openAppSettings(context) },
                    onTurnOnBluetooth = { requestEnableBluetooth(context, enableBtLauncher::launch) },
                    onRetry = onStartBluetooth,
                    onDisconnect = onDisconnect,
                    onDismissCoexWarning = onDismissCoexWarning,
                )
            }

            TransportRow(
                title = stringResource(R.string.connect_wifi_title),
                subtitle = stringResource(R.string.connect_wifi_sub),
                selected = selectedTab == LinkMode.WIFI,
                onClick = {
                    selectedTab = LinkMode.WIFI
                    if (activeMode != LinkMode.WIFI || status is LinkStatus.Idle || status is LinkStatus.Error) {
                        onStartUdpDiscovery(UdpMode.WIFI)
                    }
                },
            )

            if (selectedTab == LinkMode.WIFI) {
                UdpDetailPanel(
                    context = context,
                    mode = UdpMode.WIFI,
                    isActiveMode = activeMode == LinkMode.WIFI,
                    status = status,
                    jitterMs = jitterMs,
                    discoveredPcs = discoveredPcs,
                    noBeaconFallback = noBeaconFallback,
                    wifi24Warning = wifi24Warning,
                    lastHost = lastHost,
                    onStartDiscovery = { onStartUdpDiscovery(UdpMode.WIFI) },
                    onConnectHost = { host, port, name -> onConnectUdp(host, port, name, UdpMode.WIFI) },
                    onDisconnect = onDisconnect,
                    onDismissWifi24Warning = onDismissWifi24Warning,
                )
            }

            TransportRow(
                title = stringResource(R.string.connect_usb_title),
                subtitle = stringResource(R.string.connect_usb_sub),
                selected = selectedTab == LinkMode.USB,
                onClick = {
                    selectedTab = LinkMode.USB
                    if (activeMode != LinkMode.USB || status is LinkStatus.Idle || status is LinkStatus.Error) {
                        onStartUdpDiscovery(UdpMode.USB)
                    }
                },
            )

            if (selectedTab == LinkMode.USB) {
                UdpDetailPanel(
                    context = context,
                    mode = UdpMode.USB,
                    isActiveMode = activeMode == LinkMode.USB,
                    status = status,
                    jitterMs = jitterMs,
                    discoveredPcs = discoveredPcs,
                    noBeaconFallback = noBeaconFallback,
                    lastHost = lastHost,
                    onStartDiscovery = { onStartUdpDiscovery(UdpMode.USB) },
                    onConnectHost = { host, port, name -> onConnectUdp(host, port, name, UdpMode.USB) },
                    onDisconnect = onDisconnect,
                )
            }
        }
    }
}

@Composable
private fun TransportRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else PadColors.Border
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.SurfaceElevated,
        border = BorderStroke(PadSpacing.BorderWidth, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PadSpacing.RowMinHeight)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
            ) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = PadColors.TextPrimary)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
            }
        }
    }
}
