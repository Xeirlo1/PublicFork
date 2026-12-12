package pro.cslauncher.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pro.cslauncher.app.ui.theme.AppIcon
import pro.cslauncher.app.ui.theme.pressable

/** Machined-silver launch plate: vector brushed grain, cut corners, inset black key and crisp bevels.
 * No downloaded artwork, bitmap stretching or animation timer. All existing launch actions/states are retained.
 */
private val LaunchPlate = GenericShape { size, _ ->
    val cut = size.height * .22f
    moveTo(cut, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height - cut)
    lineTo(size.width - cut, size.height); lineTo(0f, size.height); lineTo(0f, cut); close()
}

@Composable
internal fun ForgedPlayButton(label: String, icon: String, enabled: Boolean, danger: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ink = if (danger) Color(0xFF4B101A) else Color(0xFF180713)
    val finish = if (danger) listOf(Color(0xFFFFD8D9), Color(0xFFE89AA8), Color(0xFFFFD5DD))
        else listOf(Color(0xFFFFDDF6), Color(0xFFFF8BE4), Color(0xFFE9B2DD))
    Box(modifier.height(54.dp).clip(LaunchPlate)
        .background(Brush.linearGradient(finish))
        .drawBehind {
            // Hairline brushed metal grain and a shallow top/bottom bevel.
            val step = 5.dp.toPx()
            var x = -size.height
            while (x < size.width) {
                drawLine(Color.White.copy(alpha = .18f), Offset(x, size.height), Offset(x + size.height, 0f), .5.dp.toPx())
                x += step
            }
            drawLine(Color.White.copy(alpha = .92f), Offset(14.dp.toPx(), 1.dp.toPx()), Offset(size.width - 2.dp.toPx(), 1.dp.toPx()), 1.dp.toPx())
            drawLine(ink.copy(alpha = .35f), Offset(1.dp.toPx(), size.height - 2.dp.toPx()), Offset(size.width - 14.dp.toPx(), size.height - 2.dp.toPx()), 2.dp.toPx())
            if (!enabled) drawRect(Color(0x99777D89))
        }
        .border(1.dp, Color.White.copy(alpha = if (enabled) .7f else .25f), LaunchPlate)
        .pressable(enabled = enabled, scaleTo = .98f, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(42.dp)) {
                Text("ARCLIGHT", color = ink.copy(alpha = .75f), fontSize = 9.sp, letterSpacing = .8.sp, fontWeight = FontWeight.Black)
                Text("LAUNCH", color = ink.copy(alpha = .55f), fontSize = 6.sp, letterSpacing = 1.sp)
            }
            Box(Modifier.width(1.dp).height(23.dp).background(ink.copy(alpha = .2f)))
            Text(label, color = ink, fontWeight = FontWeight.Black, fontSize = 15.sp, letterSpacing = 1.7.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            Box(Modifier.size(34.dp).background(ink, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                AppIcon(icon, size = 18.dp, tint = Color(0xFFFFDDF6))
            }
        }
    }
}
