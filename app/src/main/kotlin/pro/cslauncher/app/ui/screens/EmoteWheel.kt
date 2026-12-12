package pro.cslauncher.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pro.cslauncher.app.audio.MinecraftSound
import pro.cslauncher.app.ui.theme.*
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Frosted dark-glass radial emote wheel matching CS Launcher X's monochrome glassmorphism theme:
 * custom-drawn emote icons, live 3D character preview, drag-to-scrub slice highlight, and one-tap playback.
 */
@Composable
internal fun EmoteWheel(
    repeat: Boolean,
    onRepeat: (Boolean) -> Unit,
    onAuto: () -> Unit,
    onEmote: (PlayerEmote) -> Unit,
    onDismiss: () -> Unit,
    skin: ImageBitmap? = null,
    slim: Boolean = false,
    cape: ImageBitmap? = null,
    activeEmote: PlayerEmote = PlayerEmote.SIX_SEVEN,
    isAuto: Boolean = false,
) {
    val p = LocalPalette.current
    val reduce = LocalReduceMotion.current
    val all = remember { PlayerEmote.entries.filterNot { it == PlayerEmote.IDLE || it == PlayerEmote.DOWNLOADING } }
    val pages = (all.size + 7) / 8
    var page by remember { mutableIntStateOf(0) }
    val pageItems = remember(page) { all.drop(page * 8).take(8) }
    var hoveredIndex by remember(page) { mutableIntStateOf(-1) }
    val previewEmote = pageItems.getOrNull(hoveredIndex) ?: activeEmote.takeIf { it != PlayerEmote.IDLE && it != PlayerEmote.DOWNLOADING } ?: PlayerEmote.SIX_SEVEN

    val body: @Composable () -> Unit = {
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .background(Color(0xD608090C))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
        ) {
            val compact = maxHeight < 370.dp || maxWidth < 760.dp
            // Reserve ample vertical space for the Prev / Next pagination bar so it never clips on small phones
            val disk = minOf(maxHeight - (if (compact) 82.dp else 96.dp), maxWidth * 0.52f).coerceIn(156.dp, 286.dp)
            val panelWidth = (maxWidth * 0.27f).coerceIn(148.dp, 206.dp)
            val density = LocalDensity.current
            val diskPx = with(density) { disk.toPx() }
            val outerR = diskPx * 0.49f
            val innerR = diskPx * 0.165f

            Row(
                Modifier.fillMaxSize().padding(horizontal = if (compact) 12.dp else 22.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 22.dp, Alignment.CenterHorizontally)
            ) {
                // ==================== LEFT: FROSTED GLASS 3D EMOTE PREVIEW CARD ====================
                GlassCard(
                    Modifier.width(panelWidth)
                        .heightIn(max = disk + 26.dp)
                        .pointerInput(Unit) { detectTapGestures { /* consume clicks inside card */ } },
                    strong = true,
                    padding = if (compact) 10.dp else 13.dp,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("EMOTES", color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.8.sp)
                        Text("${page + 1} / $pages", color = p.textMuted, fontWeight = FontWeight.SemiBold, fontSize = 9.5.sp)
                    }

                    Spacer(Modifier.height(6.dp))

                    // Inset frosted glass stage with live 3D player preview
                    Box(
                        Modifier.weight(1f, fill = true)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (p.reduceTransparency) Color(0xFF140D17) else Color(0x35000000))
                            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        SkinModel3D(
                            skin = skin,
                            slim = slim,
                            modifier = Modifier.fillMaxSize().padding(4.dp),
                            emote = previewEmote,
                            cape = cape,
                            pitch = 0.16f,
                            interactive = false
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Text(
                        previewEmote.label,
                        color = p.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 12.sp else 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        emoteTagline(previewEmote),
                        color = p.textSecondary,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(8.dp))

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassButton(
                            text = "Auto",
                            onClick = { MinecraftSound.playSelect(); onAuto() },
                            modifier = Modifier.weight(1f),
                            style = if (isAuto) GlassStyle.SELECTED else GlassStyle.GLASS,
                            height = 30.dp,
                            fontSize = 10.sp
                        )
                        GlassButton(
                            text = if (repeat) "Loop ON" else "Loop",
                            onClick = { MinecraftSound.playPop(); onRepeat(!repeat) },
                            modifier = Modifier.weight(1f),
                            style = if (repeat) GlassStyle.SELECTED else GlassStyle.GLASS,
                            height = 30.dp,
                            fontSize = 10.sp
                        )
                    }
                }

                // ==================== CENTER/RIGHT: FROSTED GLASS RADIAL WHEEL ====================
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val slotCount = pageItems.size.coerceAtLeast(1)

                    fun sliceAt(pos: Offset): Int {
                        val cx = diskPx / 2f
                        val cy = diskPx / 2f
                        val dx = pos.x - cx
                        val dy = pos.y - cy
                        val dist = hypot(dx, dy)
                        if (dist < innerR || dist > outerR * 1.06f) return -1
                        val rawDeg = ((atan2(dy, dx) * 180.0 / PI).toFloat() + 90f + 22.5f + 360f) % 360f
                        val idx = (rawDeg / 45f).toInt().coerceIn(0, 7)
                        return if (idx < pageItems.size) idx else -1
                    }

                    Box(
                        Modifier.size(disk)
                            .pointerInput(page, pageItems) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    val cx = diskPx / 2f
                                    val cy = diskPx / 2f
                                    val downDist = hypot(down.position.x - cx, down.position.y - cy)
                                    val startedInCenter = downDist <= innerR
                                    hoveredIndex = if (startedInCenter) -1 else sliceAt(down.position)
                                    var lastPos = down.position
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull() ?: break
                                        lastPos = change.position
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        change.consume()
                                        if (!startedInCenter) {
                                            hoveredIndex = sliceAt(lastPos)
                                        }
                                    }
                                    val endDist = hypot(lastPos.x - cx, lastPos.y - cy)
                                    if (startedInCenter && endDist <= innerR) {
                                        MinecraftSound.playClose()
                                        onDismiss()
                                    } else {
                                        val chosen = if (hoveredIndex in pageItems.indices) hoveredIndex else sliceAt(lastPos)
                                        if (chosen in pageItems.indices) {
                                            MinecraftSound.playPop()
                                            onEmote(pageItems[chosen])
                                        }
                                    }
                                    hoveredIndex = -1
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val glowSweep by animateFloatAsState(
                            targetValue = if (hoveredIndex >= 0) 1f else 0f,
                            animationSpec = tween(if (reduce) 0 else 120),
                            label = "sliceGlow"
                        )

                        // Smoked frosted glass radial disk with subtle white specular rim
                        Canvas(Modifier.fillMaxSize()) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val rOut = size.minDimension * 0.485f
                            val rIn = size.minDimension * 0.165f

                            // Base smoky glass fill
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(
                                        if (p.reduceTransparency) Color(0xFF1A111B) else Color(0xCC100912),
                                        if (p.reduceTransparency) Color(0xFF100912) else Color(0xDD08070B)
                                    ),
                                    center = center,
                                    radius = rOut
                                ),
                                radius = rOut,
                                center = center
                            )

                            // Subtle top-left glass specular sheen (matches Modifier.glass in Glass.kt)
                            if (!p.reduceTransparency) {
                                drawCircle(
                                    brush = Brush.linearGradient(
                                        listOf(Color(0x1EFFFFFF), Color.Transparent, Color(0x28000000)),
                                        start = Offset(center.x - rOut, center.y - rOut),
                                        end = Offset(center.x + rOut, center.y + rOut)
                                    ),
                                    radius = rOut,
                                    center = center
                                )
                            }

                            // 8 radial sectors
                            for (i in 0 until 8) {
                                val startDeg = -90f - 22.5f + i * 45f
                                val item = pageItems.getOrNull(i)
                                val isHovered = i == hoveredIndex
                                val isSelected = item != null && item == activeEmote && hoveredIndex < 0

                                if (item != null && (isHovered || isSelected)) {
                                    val washAlpha = if (isHovered) 0.16f * glowSweep.coerceAtLeast(0.6f) else 0.09f
                                    drawArc(
                                        color = Color.White.copy(alpha = washAlpha),
                                        startAngle = startDeg,
                                        sweepAngle = 45f,
                                        useCenter = true,
                                        topLeft = Offset(center.x - rOut, center.y - rOut),
                                        size = Size(rOut * 2f, rOut * 2f)
                                    )
                                    // Crisp outer arc highlight on focused slice
                                    drawArc(
                                        color = if (isHovered) Color.White.copy(alpha = 0.85f) else p.accent.copy(alpha = 0.78f),
                                        startAngle = startDeg + 2f,
                                        sweepAngle = 41f,
                                        useCenter = false,
                                        topLeft = Offset(center.x - rOut, center.y - rOut),
                                        size = Size(rOut * 2f, rOut * 2f),
                                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                }

                                // Subtle frosted spoke divider
                                val rad = (startDeg * PI / 180.0).toFloat()
                                val p0 = Offset(center.x + cos(rad) * rIn, center.y + sin(rad) * rIn)
                                val p1 = Offset(center.x + cos(rad) * rOut, center.y + sin(rad) * rOut)
                                drawLine(Color(0x1EFFFFFF), p0, p1, strokeWidth = 1.dp.toPx())
                            }

                            // Outer glass rim (matches RimBrush) & inner hub ring
                            drawCircle(
                                brush = Brush.linearGradient(
                                    listOf(Color(0x52FFFFFF), Color(0x16FFFFFF), Color(0x28FFFFFF)),
                                    start = Offset(center.x - rOut, center.y - rOut),
                                    end = Offset(center.x + rOut, center.y + rOut)
                                ),
                                radius = rOut,
                                center = center,
                                style = Stroke(width = 1.2.dp.toPx())
                            )
                            drawCircle(Color(0xE8100912), radius = rIn, center = center)
                            drawCircle(Color(0x38FFFFFF), radius = rIn, center = center, style = Stroke(width = 1.1.dp.toPx()))
                        }

                        // 8 Sector Icons & Labels (animated smoothly on page switch)
                        AnimatedContent(
                            targetState = page,
                            label = "wheelPage",
                            transitionSpec = {
                                if (reduce) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                else (fadeIn(tween(170)) + scaleIn(tween(190), initialScale = 0.92f)) togetherWith
                                    (fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.94f))
                            }
                        ) { curPage ->
                            val items = all.drop(curPage * 8).take(8)
                            val iconRadius = disk * 0.335f
                            val iconSize = (disk * 0.112f).coerceIn(20.dp, 30.dp)
                            Box(Modifier.size(disk), contentAlignment = Alignment.Center) {
                                items.forEachIndexed { index, item ->
                                    val isLit = index == hoveredIndex || (hoveredIndex < 0 && item == activeEmote)
                                    val angle = -PI / 2 + index * PI / 4
                                    val x = iconRadius * cos(angle).toFloat()
                                    val y = iconRadius * sin(angle).toFloat()
                                    Column(
                                        Modifier.offset(x = x, y = y).widthIn(min = 42.dp, max = 64.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        EmoteGlyph(
                                            emote = item,
                                            tint = if (isLit) Color.White else Color(0xDDE4E6EC),
                                            accent = if (isLit) p.accent else Color(0xAAFFFFFF),
                                            size = iconSize
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            item.label,
                                            color = if (isLit) Color.White else p.textSecondary,
                                            fontWeight = if (isLit) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = if (compact) 7.5.sp else 9.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }

                        // Center Close Medallion
                        Column(
                            Modifier.size(disk * 0.30f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            AppIcon("close", size = if (compact) 14.dp else 16.dp, tint = p.text)
                            Spacer(Modifier.height(2.dp))
                            Text("CLOSE", color = p.textSecondary, fontWeight = FontWeight.Bold, fontSize = 8.sp, letterSpacing = 0.8.sp)
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Clear Glassmorphic Prev / Next Pagination Bar
                    Row(
                        Modifier.glass(PillShape, strong = true)
                            .pointerInput(Unit) { detectTapGestures { /* consume */ } }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassButton(
                            text = "Prev",
                            onClick = { page = (page + pages - 1) % pages },
                            height = if (compact) 28.dp else 32.dp,
                            fontSize = 10.sp
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            repeat(pages) { i ->
                                val active = i == page
                                Box(
                                    Modifier.size(width = if (active) 16.dp else 6.dp, height = 6.dp)
                                        .clip(CircleShape)
                                        .background(if (active) p.accent else Color(0x45FFFFFF))
                                )
                            }
                        }

                        GlassButton(
                            text = "Next",
                            onClick = { page = (page + 1) % pages },
                            style = GlassStyle.SELECTED,
                            height = if (compact) 28.dp else 32.dp,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }

    if (LocalInspectionMode.current) body()
    else Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) { body() }
}
