package app.padlink.ui.connect

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.LinkStatus
import app.padlink.link.ble.BleFailureKind
import app.padlink.link.ble.BlePermissions
import app.padlink.ui.play.formatStatusText
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@Composable
internal fun BleDetailPanel(
    context: Context,
    status: LinkStatus,
    bleFailureKind: BleFailureKind,
    permDenied: Boolean,
    coexWarning: Boolean,
    onRequestPerms: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onTurnOnBluetooth: () -> Unit,
    onRetry: () -> Unit,
    onDisconnect: () -> Unit,
    onDismissCoexWarning: () -> Unit,
) {
    val hasPerms = BlePermissions.hasAll(context)
    val btOn = isBluetoothEnabled(context)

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
            when {
                !hasPerms -> {
                    Text(
                        text = stringResource(if (permDenied) R.string.ble_perm_denied else R.string.ble_perm_needed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PadColors.TextPrimary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs)) {
                        Button(onClick = onRequestPerms) {
                            Text(text = stringResource(R.string.ble_perm_grant))
                        }
                        if (permDenied) {
                            OutlinedButton(onClick = onOpenAppSettings) {
                                Text(text = stringResource(R.string.ble_open_app_settings))
                            }
                        }
                    }
                }
                !btOn || bleFailureKind == BleFailureKind.BLUETOOTH_OFF -> {
                    Text(
                        text = stringResource(R.string.ble_off_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PadColors.TextPrimary,
                    )
                    Button(onClick = onTurnOnBluetooth) {
                        Text(text = stringResource(R.string.ble_turn_on))
                    }
                }
                bleFailureKind == BleFailureKind.NO_ADVERTISER || status is LinkStatus.Error -> {
                    Text(
                        text = (status as? LinkStatus.Error)?.reason ?: stringResource(R.string.ble_no_advertiser),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PadColors.Danger,
                    )
                    OutlinedButton(onClick = onRetry) {
                        Text(text = stringResource(R.string.action_retry))
                    }
                }
                status is LinkStatus.Connected -> {
                    Text(
                        text = formatStatusText(status),
                        style = MaterialTheme.typography.titleMedium,
                        color = PadColors.Success,
                    )
                    OutlinedButton(onClick = onDisconnect) {
                        Text(text = stringResource(R.string.action_disconnect_full))
                    }
                }
                status is LinkStatus.Waiting || status is LinkStatus.Connecting -> {
                    Text(
                        text = formatStatusText(status),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.ble_pair_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = PadColors.TextSecondary,
                    )
                    OutlinedButton(onClick = onDisconnect) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
                else -> {
                    Button(onClick = onRetry) {
                        Text(text = stringResource(R.string.action_connect))
                    }
                }
            }

            if (coexWarning) {
                Surface(
                    shape = RoundedCornerShape(PadSpacing.CardRadius),
                    color = PadColors.WarningBg,
                    border = BorderStroke(PadSpacing.BorderWidth, PadColors.AccentDefault),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = PadSpacing.Sm, vertical = PadSpacing.Xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.ble_coex_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissCoexWarning) {
                            Text(text = stringResource(R.string.action_dismiss))
                        }
                    }
                }
            }
        }
    }
}

internal fun isBluetoothEnabled(context: Context): Boolean {
    val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    return mgr?.adapter?.isEnabled == true
}

internal fun requestEnableBluetooth(context: Context, launch: (Intent) -> Unit) {
    try {
        launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    } catch (_: Throwable) {
        try {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
        }
    }
}

internal fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: Throwable) {
    }
}
