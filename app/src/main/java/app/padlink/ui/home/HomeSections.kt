package app.padlink.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.text.style.TextOverflow
import app.padlink.R
import app.padlink.core.LinkStatus
import app.padlink.ui.play.formatStatusText
import app.padlink.ui.play.statusDotColor
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@Composable
internal fun ConnectionRow(
    status: LinkStatus,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val isActive = status is LinkStatus.Connected || status is LinkStatus.Waiting || status is LinkStatus.Connecting
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Surface,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onConnect),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PadSpacing.RowMinHeight)
                .padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = PadSpacing.Xs),
            ) {
                Box(
                    modifier = Modifier
                        .size(PadSpacing.StatusDotSize)
                        .background(statusDotColor(status), CircleShape),
                )
                Text(
                    text = formatStatusText(status),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PadColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isActive) {
                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
                ) {
                    Text(text = stringResource(R.string.action_disconnect))
                }
            } else {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
                ) {
                    Text(text = stringResource(R.string.action_connect))
                }
            }
        }
    }
}

@Composable
internal fun NoticeBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.WarningBg,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.AccentDefault),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = PadColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_dismiss))
            }
        }
    }
}
