package pro.cslauncher.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pro.cslauncher.app.ui.theme.pressable

/** Arclight Launcher opening screen. */
@Composable
fun IntroSplash(reduceMotion: Boolean, onReveal: (Float) -> Unit, onFinished: () -> Unit) {
    var ended by remember { mutableStateOf(false) }
    val reveal by rememberUpdatedState(onReveal)
    val finish by rememberUpdatedState(onFinished)
    fun complete() { ended = true }
    LaunchedEffect(ended) { if (ended) { reveal(1f); finish() } }
    LaunchedEffect(Unit) { delay(if (reduceMotion) 150L else 2500L); complete() }
    Box(Modifier.fillMaxSize().background(Color(0xFF050509)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(pro.cslauncher.app.R.drawable.arclight_logo),
                contentDescription = "Arclight Launcher logo",
                modifier = Modifier.size(112.dp)
            )
            Text("ARCLIGHT LAUNCHER", color = Color.White, fontWeight = FontWeight.ExtraBold,
                fontSize = 22.sp, letterSpacing = 2.sp)
        }
        Text("Skip intro", color = Color.White, modifier = Modifier.align(Alignment.BottomEnd)
            .padding(20.dp).pressable { complete() }.padding(12.dp))
    }
}
