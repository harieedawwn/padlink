package app.padlink.ui.connect

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import app.padlink.R
import app.padlink.core.LinkStatus
import app.padlink.link.ble.BleFailureKind
import app.padlink.link.ble.BlePermissions
import app.padlink.ui.play.formatStatusText
import app.padlink.ui.play.statusDotColor
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@Composable
internal fun BleDetailPanel(
    context: Context,
    status: LinkStatus,
    bleFailureKind: BleFailureKind,
    permDenied: Boolean,
    coexWarning: Boolean,
    repairHint: Boolean,
    bondedPcHint: Boolean,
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
                            text = formatStatusText(status),
                            style = MaterialTheme.typography.titleMedium,
                            color = PadColors.Success,
                        )
                    }
                    OutlinedButton(onClick = onDisconnect) {
                        Text(text = stringResource(R.string.action_disconnect_full))
                    }
                }
                status is LinkStatus.Waiting || status is LinkStatus.Connecting -> {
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
                            text = formatStatusText(status),
                            style = MaterialTheme.typography.titleMedium,
                            color = PadColors.AccentDefault,
                        )
                    }
                    BlePairingSteps()
                    if (repairHint) {
                        BleHintBanner(text = stringResource(R.string.ble_repair_timeout_hint))
                    } else if (status is LinkStatus.Waiting && bondedPcHint) {
                        BleHintBanner(text = stringResource(R.string.ble_bonded_pc_hint))
                    }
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

@Composable
private fun BlePairingSteps() {
    Column(verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs)) {
        Text(
            text = stringResource(R.string.ble_pair_step_1),
            style = MaterialTheme.typography.bodySmall,
            color = PadColors.TextSecondary,
        )
        Text(
            text = stringResource(R.string.ble_pair_step_2),
            style = MaterialTheme.typography.bodySmall,
            color = PadColors.TextSecondary,
        )
        Text(
            text = stringResource(R.string.ble_pair_step_3),
            style = MaterialTheme.typography.bodySmall,
            color = PadColors.TextSecondary,
        )
        val step4 = buildAnnotatedString {
            append(stringResource(R.string.ble_pair_step_4_prefix))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = PadColors.TextPrimary)) {
                append(stringResource(R.string.ble_pair_step_4_name))
            }
        }
        Text(
            text = step4,
            style = MaterialTheme.typography.bodySmall,
            color = PadColors.TextSecondary,
        )
    }
}

@Composable
private fun BleHintBanner(text: String) {
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.WarningBg,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.AccentDefault),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = PadColors.TextPrimary,
            modifier = Modifier.padding(horizontal = PadSpacing.Sm, vertical = PadSpacing.Xs),
        )
    }
}
