// /android/app/src/main/java/pt/radarflip/app/ui/components/SignalBadge.kt
package pt.radarflip.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pt.radarflip.app.ui.theme.RfGreen
import pt.radarflip.app.ui.theme.RfGreenContainer
import pt.radarflip.app.ui.theme.RfRed
import pt.radarflip.app.ui.theme.RfRedContainer
import pt.radarflip.app.ui.theme.RfYellow
import pt.radarflip.app.ui.theme.RfYellowContainer

@Composable
fun SignalBadge(
    signal: String,
    score: Int? = null,
    modifier: Modifier = Modifier,
) {
    val (bg, fg, label) = when (signal.uppercase()) {
        "GREEN" -> Triple(RfGreenContainer, RfGreen, "🟢 COMPRAR JÁ")
        "YELLOW" -> Triple(RfYellowContainer, RfYellow, "🟡 ANALISAR")
        else -> Triple(RfRedContainer, RfRed, "🔴 DESCARTAR")
    }

    Row(
        modifier = modifier
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, fg.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (score != null) "$label · $score/100" else label,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun signalColor(signal: String): Color = when (signal.uppercase()) {
    "GREEN" -> RfGreen
    "YELLOW" -> RfYellow
    else -> RfRed
}
