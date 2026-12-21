package app.padlink.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import app.padlink.R
import app.padlink.core.Btn
import app.padlink.core.Layout
import app.padlink.data.AppSettings
import app.padlink.ui.common.BackArrowIcon
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec
import java.util.Locale
import kotlin.math.abs

@Composable
fun MultiTouchTestScreen(
    layout: Layout,
    settings: AppSettings,
    catalog: ThemeCatalogSpec,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var snapshot by remember { mutableStateOf(TouchTestSnapshot()) }
    val pressedText = formatPressedControls(snapshot)

    Surface(modifier = Modifier.fillMaxSize(), color = PadColors.Background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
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
                        onClick = onBack,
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
                            text = stringResource(R.string.touch_test_fingers, snapshot.fingerCount),
                            style = MaterialTheme.typography.titleMedium,
                            color = PadColors.TextPrimary,
                        )
                        Text(
                            text = pressedText,
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextSecondary,
                        )
                    }
                }
            }

            AndroidView(
                factory = { ctx ->
                    MultiTouchTestView(ctx).apply {
                        onSnapshot = { next -> snapshot = next }
                        bind(layout, catalog, settings.accent, settings.style)
                    }
                },
                update = { view ->
                    view.bind(layout, catalog, settings.accent, settings.style)
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun formatPressedControls(s: TouchTestSnapshot): String {
    val parts = ArrayList<String>(12)
    val b = s.buttons
    if ((b and Btn.A) != 0) parts.add("A")
    if ((b and Btn.B) != 0) parts.add("B")
    if ((b and Btn.X) != 0) parts.add("X")
    if ((b and Btn.Y) != 0) parts.add("Y")
    if ((b and Btn.LB) != 0) parts.add("LB")
    if ((b and Btn.RB) != 0) parts.add("RB")
    if ((b and Btn.L3) != 0) parts.add("L3")
    if ((b and Btn.R3) != 0) parts.add("R3")
    if ((b and Btn.UP) != 0) parts.add("UP")
    if ((b and Btn.DOWN) != 0) parts.add("DOWN")
    if ((b and Btn.LEFT) != 0) parts.add("LEFT")
    if ((b and Btn.RIGHT) != 0) parts.add("RIGHT")
    if ((b and Btn.VIEW) != 0) parts.add("VIEW")
    if ((b and Btn.MENU) != 0) parts.add("MENU")
    if ((b and Btn.GUIDE) != 0) parts.add("Home")
    if (s.lt > 0.01f) parts.add("LT ${formatViDecimal(s.lt)}")
    if (s.rt > 0.01f) parts.add("RT ${formatViDecimal(s.rt)}")
    if (abs(s.lx) > 0.02f || abs(s.ly) > 0.02f) {
        parts.add("L(${formatViDecimal(s.lx)}, ${formatViDecimal(s.ly)})")
    }
    if (abs(s.rx) > 0.02f || abs(s.ry) > 0.02f) {
        parts.add("R(${formatViDecimal(s.rx)}, ${formatViDecimal(s.ry)})")
    }
    return if (parts.isEmpty()) stringResource(R.string.touch_test_none) else parts.joinToString(" · ")
}

private fun formatViDecimal(v: Float): String =
    String.format(Locale.US, "%.2f", v).replace('.', ',')
