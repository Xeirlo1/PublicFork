package pro.cslauncher.app.ui.theme

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.*
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import kotlin.math.*

// ====================================================================== colours

/**
 * Kept for API compatibility. The Round 9 design is monochrome: chips are neutral smoky glass with white glyphs; only
 * [RED] (danger) and [GRASS]/[MINT] (the accent) colour the glyph.
 */
enum class Tint(val a: Color, val b: Color) {
    INDIGO(Color.White, Color.White), SKY(Color.White, Color.White), MINT(Color(0xFF6FE3A5), Color(0xFF4CC98A)),
    PEACH(Color.White, Color.White), PINK(Color.White, Color.White), AMBER(Color.White, Color.White),
    TEAL(Color.White, Color.White), VIOLET(Color.White, Color.White), RED(Color(0xFFFF7A7A), Color(0xFFE85A5A)),
    SLATE(Color.White, Color.White), GRASS(Color(0xFF6FE3A5), Color(0xFF4CC98A));

    val brush: Brush get() = SolidColor(a)
}

enum class GlassStyle { GLASS, PRIMARY, SUCCESS, DANGER, SELECTED }

val PillShape = RoundedCornerShape(11.dp)

/**
 * iOS-style continuous corner ("squircle"): the curve leaves each straight edge gradually and turns with a single
 * continuous bend, instead of the tangent break a plain rounded rectangle has. It is a plain [Path] with four cubics, so
 * it costs nothing at draw time and works with every modifier that accepts a [Shape] (clip, border, background).
 */
class SquircleShape(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }.coerceIn(0f, min(size.width, size.height) / 2f)
        if (r <= 0f) return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        val e = r * 0.36f   // how far the bend reaches into the straight edge
        val k = r * 0.45f   // control-point pull; smaller than a circle's 0.552 gives the softer superellipse turn
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(r + e, 0f)
            lineTo(w - r - e, 0f)
            cubicTo(w - k, 0f, w, k, w, r + e)
            lineTo(w, h - r - e)
            cubicTo(w, h - k, w - k, h, w - r - e, h)
            lineTo(r + e, h)
            cubicTo(k, h, 0f, h - k, 0f, h - r - e)
            lineTo(0f, r + e)
            cubicTo(0f, k, k, 0f, r + e, 0f)
            close()
        }
        return Outline.Generic(path)
    }

    override fun equals(other: Any?): Boolean = other is SquircleShape && other.radius == radius
    override fun hashCode(): Int = radius.hashCode()
}

val CardShape: Shape = RoundedCornerShape(14.dp)

// ====================================================================== modifiers

/**
 * Smoky glass surface: translucent fill and a 1 dp rim that is brighter at the top, like light on a glass edge.
 * Deliberately cheap: no blur, and no shadow unless [elevation] is large (popups only) — many shadows were the main
 * cause of lag on phones.
 */
fun Modifier.glass(shape: Shape = CardShape, strong: Boolean = false, fill: Color? = null, elevation: Dp = 0.dp, rim: Boolean = true): Modifier = composed {
    val p = LocalPalette.current
    val f = fill ?: if (strong) p.glassStrong else p.glass
    this.then(if (elevation >= 12.dp) Modifier.shadow(elevation, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
        .background(f, shape)
        // Border before the clip so the 1 dp rim keeps its full width; the clip then trims the specular and any child.
        .then(if (rim) Modifier.border(1.dp, RimBrush, shape) else Modifier)
        .clip(shape)
        // A cached specular: light falling from the top-left, a faint rim catch and a darker bottom edge.
        // All static (no blur, no per-frame redraw) so a screen full of cards stays cheap on a phone.
        .then(if (!p.reduceTransparency) Modifier.drawWithCache {
            onDrawBehind {
                drawRect(Brush.linearGradient(
                    listOf(if (strong) Color(0x06FFFFFF) else Color(0x05FFFFFF), Color.Transparent, Color.Transparent),
                    Offset.Zero, Offset(size.width * 0.95f, size.height * 1.15f)))
                drawRect(Brush.radialGradient(listOf(Color(0x04FFFFFF), Color.Transparent),
                    Offset(size.width * 0.13f, size.height * 0.02f), max(size.width, size.height) * 0.72f))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x0D000000)),
                    startY = size.height * 0.6f, endY = size.height))
                drawLine(Color(0x0FFFFFFF), Offset(1.dp.toPx(), 1.dp.toPx()),
                    Offset((size.width - 1.dp.toPx()).coerceAtLeast(1f), 1.dp.toPx()), 1.dp.toPx())
            }
        } else Modifier)
}

private val RimBrush = Brush.verticalGradient(listOf(Color(0x55FFFFFF), Color(0x22FFFFFF), Color(0x10FFFFFF)))
private val GlassSheen = Brush.verticalGradient(listOf(Color(0x18FFFFFF), Color(0x05FFFFFF), Color(0x09000000)))
private val StrongGlassSheen = Brush.verticalGradient(listOf(Color(0x12FFFFFF), Color.Transparent, Color(0x12000000)))

/** Clickable with a quick press squeeze, a light haptic tick and a one-shot accent ripple that expands once from the finger. */
fun Modifier.pressable(enabled: Boolean = true, role: Role? = Role.Button, scaleTo: Float = 0.96f, haptic: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val reduce = LocalReduceMotion.current || LocalInspectionMode.current
    val s = animateFloatAsState(if (pressed && !reduce) scaleTo else 1f, if (reduce) snap() else if (pressed) tween(70) else spring(0.55f, 520f), label = "press")
    val hf = LocalHapticFeedback.current
    val dim = animateFloatAsState(if (pressed) 0.9f else 1f, if (reduce) snap() else if (pressed) tween(80) else tween(200), label = "dim")
    val glow by animateFloatAsState(if (pressed && enabled) 1f else 0f, if (reduce) snap() else tween(160), label = "pressGlow")
    val accent = LocalPalette.current.accent
    val indication = if (reduce) null else LocalIndication.current
    // One expanding ring per tap. It runs 380 ms and then draws nothing; tab rails skip it (role Tab) to stay quiet.
    val scope = rememberCoroutineScope()
    val ripple = remember { Animatable(0f) }
    val rings = role == Role.Button
    this.drawBehind {
        if (glow > 0.01f) drawCircle(accent.copy(alpha = 0.10f * glow), max(size.width, size.height) * 0.62f,
            Offset(size.width / 2f, size.height / 2f))
        val rv = ripple.value
        if (rings && rv > 0.01f && rv < 0.99f) {
            val rad = max(size.width, size.height) * (0.34f + 0.5f * rv)
            drawCircle(accent.copy(alpha = 0.26f * (1f - rv)), rad, Offset(size.width / 2f, size.height / 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke((2f * (1f - rv) + 0.6f).dp.toPx()))
        }
    }
        .graphicsLayer { val v = s.value; scaleX = v; scaleY = v; alpha = dim.value }
        .then(if (focused) Modifier.border(1.dp, LocalPalette.current.accent.copy(alpha = 0.85f), RoundedCornerShape(14.dp)) else Modifier)
        .clickable(src, indication, enabled, role = role) {
            when (role) {
                Role.Tab -> pro.cslauncher.app.audio.MinecraftSound.playSelect()
                Role.Switch, Role.Checkbox -> pro.cslauncher.app.audio.MinecraftSound.playPop()
                else -> pro.cslauncher.app.audio.MinecraftSound.playClick()
            }
            if (haptic) hf.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (rings && !reduce) {
                scope.launch { ripple.snapTo(0f); ripple.animateTo(1f, tween(380, easing = FastOutLinearInEasing)) }
            }
            onClick()
        }
}

/**
 * Entrance for the first items of a list/grid: fade in, rise and settle from 97 % scale on a soft spring, one after
 * another (30 ms apart). Items further down appear instantly so scrolling never replays a cascade. Runs once per item
 * on the render thread (graphicsLayer only); off with reduced motion.
 */
fun Modifier.staggerIn(index: Int): Modifier = composed {
    if (index > 11 || LocalReduceMotion.current || LocalInspectionMode.current) return@composed this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(index * 30L); a.animateTo(1f, spring(0.85f, 350f)) }
    this.graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f); translationY = (1f - v) * 10.dp.toPx()
        val sc = 0.97f + 0.03f * v; scaleX = sc; scaleY = sc
    }
}

/** One spring "pop" (scale 1 → [peak] → 1) when [key] changes to a non-null, non-false value, e.g. a dock icon when its tab gets selected. */
fun Modifier.popOnChange(key: Any?, peak: Float = 1.22f): Modifier = composed {
    val a = remember { Animatable(1f) }
    val reduce = LocalReduceMotion.current || LocalInspectionMode.current
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(key) {
        if (first) { first = false; return@LaunchedEffect }
        if (!reduce && key != false && key != null) { a.snapTo(peak); a.animateTo(1f, spring(0.42f, 420f)) }
    }
    this.graphicsLayer { scaleX = a.value; scaleY = a.value }
}

/**
 * A one-shot light sweep across a surface when [key] changes (selection, completion, a new state). It runs once,
 * lasts ~0.5 s and then costs nothing — deliberately not a looping shimmer, which would keep the GPU busy forever.
 */
fun Modifier.shineOnChange(key: Any?, shape: Shape = CardShape): Modifier = composed {
    val reduce = LocalReduceMotion.current || LocalInspectionMode.current
    val a = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(key) {
        if (first) { first = false; return@LaunchedEffect }
        if (reduce || key == null || key == false) return@LaunchedEffect
        a.snapTo(0f)
        a.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    this.clip(shape).drawWithCache {
        val w = size.width
        val h = size.height
        onDrawWithContent {
            drawContent()
            val v = a.value
            if (v > 0.01f && v < 0.99f && w > 0f) {
                val x = -w * 0.55f + (w * 1.7f) * v
                drawRect(Brush.linearGradient(
                    listOf(Color.Transparent, Color(0x24FFFFFF), Color.Transparent),
                    Offset(x - w * 0.22f, 0f), Offset(x + w * 0.22f, h)))
            }
        }
    }
}

/** Short horizontal shake (wrong input), triggered whenever [trigger] increases. */
fun Modifier.shakeOn(trigger: Int): Modifier = composed {
    val a = remember { Animatable(0f) }
    val reduce = LocalReduceMotion.current || LocalInspectionMode.current
    LaunchedEffect(trigger) {
        if (trigger == 0 || reduce) return@LaunchedEffect
        for (x in listOf(10f, -9f, 7f, -5f, 3f, 0f)) a.animateTo(x, tween(45))
    }
    this.graphicsLayer { translationX = a.value * density }
}

/** No-op since Round 9 (endless motion was removed for performance). Kept so call sites compile. */
@Suppress("UNUSED_PARAMETER")
fun Modifier.floating(amplitude: Dp = 4.dp, periodMs: Int = 2600): Modifier = this

// ====================================================================== background

/**
 * Static near-black field with two very soft light pools. Drawn once and cached (no per-frame work at all).
 * [animated] is ignored: the moving background was removed because it redrew the whole screen every frame.
 */
@Composable
fun GlassBackdrop(modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") animated: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val p = LocalPalette.current
    Box(modifier.fillMaxSize().drawWithCache {
        val base = Brush.verticalGradient(listOf(Color(0xFF14151A), p.background, Color(0xFF09090B)))
        val m = max(size.width, size.height)
        val pool1 = Brush.radialGradient(listOf(Color(0x1AFFFFFF), Color.Transparent), Offset(size.width * 0.18f, size.height * 0.05f), m * 0.55f)
        val pool2 = Brush.radialGradient(listOf(Color(0x106FE3A5), Color.Transparent), Offset(size.width * 0.92f, size.height * 1.05f), m * 0.5f)
        // A quiet top light and a vignette give the flat field depth without drawing anything every frame.
        val top = Brush.verticalGradient(listOf(Color(0x0AFFFFFF), Color.Transparent), startY = 0f, endY = size.height * 0.35f)
        val vignette = Brush.radialGradient(listOf(Color.Transparent, Color(0x7A000000)),
            Offset(size.width / 2f, size.height / 2f), m * 0.78f)
        onDrawBehind { drawRect(base); drawRect(pool1); drawRect(pool2); drawRect(top); drawRect(vignette) }
    }, content = content)
}

// ====================================================================== text

@Composable
fun GlassTitle(text: String, modifier: Modifier = Modifier, fontSize: TextUnit = 15.sp, color: Color = LocalPalette.current.text, maxLines: Int = 1) =
    Text(text, modifier, color = color, fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = fontSize, lineHeight = (fontSize.value + 4).sp,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)

/** Big title. Monochrome since Round 9 ([colors] is ignored). */
@Composable
fun GradientText(text: String, modifier: Modifier = Modifier, fontSize: TextUnit = 22.sp, @Suppress("UNUSED_PARAMETER") colors: List<Color> = emptyList()) =
    GlassTitle(text, modifier, fontSize = fontSize)

// ====================================================================== surfaces

/** Glass card. Clickable cards squeeze on press; [selected] shows an accent rim and a faint accent wash. */
@Composable
fun GlassCard(modifier: Modifier = Modifier, selected: Boolean = false, padding: Dp = 12.dp, strong: Boolean = false, shape: Shape = CardShape,
              onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val k = animateFloatAsState(if (selected) 1f else 0f, if (LocalReduceMotion.current) snap() else tween(240, easing = FastOutSlowInEasing), label = "cardSel")
    Column(modifier
        .then(if (onClick != null) Modifier.pressable(scaleTo = 0.97f, onClick = onClick) else Modifier)
        .glass(shape, strong = strong, rim = true)
        .shineOnChange(selected, shape)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
            onDrawWithContent {
                val v = k.value
                if (v > 0.01f) {
                    drawOutline(outline, p.accent.copy(alpha = 0.07f * v))
                    drawOutline(outline, p.accent.copy(alpha = 0.85f * v), style = stroke)
                }
                drawContent()
            }
        }
        .padding(padding), content = content)
}

/** Neutral glass chip with a glyph (white; red for [Tint.RED], accent for [Tint.GRASS]/[Tint.MINT]). [art] shows the pixel art. */
@Composable
fun IconChip(icon: String, tint: Tint = Tint.SLATE, size: Dp = 40.dp, modifier: Modifier = Modifier, art: Boolean = false) {
    val p = LocalPalette.current
    val shape = SquircleShape(size * 0.3f)
    val glyph = when (tint) { Tint.RED -> p.danger; Tint.GRASS, Tint.MINT -> p.accent; else -> p.text }
    Box(modifier.size(size).glass(shape, fill = if (tint == Tint.RED) { if (p.reduceTransparency) p.danger.copy(alpha = 0.12f).compositeOver(p.glass) else p.danger.copy(alpha = 0.12f) } else if (p.reduceTransparency) p.glass else Color(0x1AFFFFFF)),
        contentAlignment = Alignment.Center) {
        if (art) ArtIcon(icon, size = size * 0.62f) else AppIcon(icon, size = size * 0.5f, tint = glyph)
    }
}

/** Glass slot holding colour pixel art (profiles, mods, worlds). */
@Composable
fun ArtSlot(size: Dp = 44.dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(size * 0.28f)
    Box(modifier.size(size).glass(shape, fill = if (LocalPalette.current.reduceTransparency) LocalPalette.current.glass else Color(0x14FFFFFF)), contentAlignment = Alignment.Center, content = content)
}

// ====================================================================== buttons

@Composable
private fun styleOf(style: GlassStyle, shape: Shape): Pair<Modifier, Color> {
    val p = LocalPalette.current
    return when (style) {
        GlassStyle.PRIMARY, GlassStyle.SUCCESS -> Modifier.background(
            if (p.reduceTransparency) Brush.verticalGradient(listOf(Color(0xFF32152D), Color(0xFF1D101B)))
            else Brush.verticalGradient(listOf(p.accent.copy(alpha = .28f), p.accent.copy(alpha = .14f), p.accent2.copy(alpha = .12f))), shape)
            .border(1.dp, Brush.verticalGradient(listOf(p.accent.copy(alpha = .7f), p.accent.copy(alpha = .2f))), shape) to p.text
        GlassStyle.DANGER -> Modifier.background(if (p.reduceTransparency) p.danger.copy(alpha = 0.14f).compositeOver(p.glass) else p.danger.copy(alpha = 0.20f), shape).border(1.dp, p.danger.copy(alpha = 0.45f), shape) to p.danger
        GlassStyle.SELECTED -> Modifier.background(if (p.reduceTransparency) Color(0xFF32152D) else Color(0x44FF4FD8), shape).border(1.dp, p.accent.copy(alpha = 0.70f), shape) to p.text
        GlassStyle.GLASS -> Modifier.glass(shape, fill = if (p.reduceTransparency) p.glass else Color(0x22FFFFFF)) to p.text
    }
}

/** Pill button: glass, accent (primary/success), danger or selected. Icon-only when [text] is null. */
@Composable
fun GlassButton(text: String?, onClick: () -> Unit, modifier: Modifier = Modifier, style: GlassStyle = GlassStyle.GLASS, enabled: Boolean = true, icon: String? = null,
                height: Dp = 40.dp, fontSize: TextUnit = 12.sp, contentDescription: String? = null,
                /** Slide/fade the label when it changes (status buttons such as Install → Preparing… → Play). */
                animateLabel: Boolean = false) {
    val (bg, fg) = styleOf(style, PillShape)
    val reduceMotion = LocalReduceMotion.current || LocalInspectionMode.current
    Row(modifier
        .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
        .height(height).widthIn(min = height)
        .alpha(animateFloatAsState(if (enabled) 1f else 0.4f, if (reduceMotion) snap() else tween(180), label = "btnEn").value)
        .pressable(enabled) { onClick() }
        .then(bg)
        .padding(horizontal = if (text == null) 0.dp else (height.value * 0.36f).coerceIn(10f, 18f).dp)
        .then(if (LocalReduceMotion.current || LocalInspectionMode.current) Modifier else Modifier.animateContentSize(spring(0.8f, 500f))),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) AppIcon(icon, size = (height.value * 0.4f).coerceIn(12f, 22f).dp, tint = fg)
        if (text != null) {
            if (icon != null) Spacer(Modifier.width(6.dp))
            val weight = if (style == GlassStyle.PRIMARY || style == GlassStyle.SUCCESS) FontWeight.Bold else FontWeight.Normal
            if (animateLabel && !reduceMotion) androidx.compose.animation.AnimatedContent(text, label = "btnLabel", transitionSpec = {
                (androidx.compose.animation.slideInVertically(spring(0.8f, 600f)) { it / 2 } + androidx.compose.animation.fadeIn(tween(160))) togetherWith
                    (androidx.compose.animation.slideOutVertically(tween(120)) { -it / 2 } + androidx.compose.animation.fadeOut(tween(100)))
            }) { t -> Text(t, color = fg, fontFamily = AppFont, fontWeight = weight, fontSize = fontSize, lineHeight = (fontSize.value + 3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            else Text(text, color = fg, fontFamily = AppFont, fontWeight = weight, fontSize = fontSize, lineHeight = (fontSize.value + 3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Round glass icon button. */
@Composable
fun GlassIconButton(icon: String, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, style: GlassStyle = GlassStyle.GLASS,
                    enabled: Boolean = true, size: Dp = 38.dp) {
    val (bg, fg) = styleOf(style, CircleShape)
    Box(modifier.size(size).semantics { this.contentDescription = contentDescription }.alpha(if (enabled) 1f else 0.4f)
        .pressable(enabled, scaleTo = 0.9f) { onClick() }.then(bg), contentAlignment = Alignment.Center) {
        AppIcon(icon, size = size * 0.44f, tint = fg)
    }
}

/** Action tile: glyph over a label in a glass card; [active] uses the accent. The label shrinks to fit narrow tiles. */
@Composable
fun GlassTile(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") tint: Tint = Tint.SLATE,
              active: Boolean = false, chip: Dp = 36.dp) {
    val p = LocalPalette.current
    GlassCard(modifier, selected = active, padding = 6.dp, shape = SquircleShape(16.dp), onClick = onClick) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(chip).popOnChange(active, 1.16f), contentAlignment = Alignment.Center) { AppIcon(icon, size = chip * 0.58f, tint = if (active) p.accent else p.text) }
            Spacer(Modifier.height(3.dp))
            FitText(label, if (active) p.accent else p.textSecondary, 9f)
        }
    }
}

/** Single-line label that steps its size down (to 6 sp) until it fits instead of being cut off. */
@Composable
fun FitText(label: String, color: Color, maxSp: Float, bold: Boolean = false) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val avail = with(density) { maxWidth.toPx() }
        val fit = remember(label, avail, maxSp) {
            var size = maxSp
            while (size > 6f && measurer.measure(label, TextStyle(fontFamily = AppFont, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
                    maxLines = 1, softWrap = false).size.width > avail) size -= 0.5f
            size
        }
        Text(label, color = color, fontFamily = AppFont, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = fit.sp, lineHeight = (fit + 3).sp,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

/** Segmented control: the selected segment is a lighter glass pill with bold text. */
@Composable
fun <T> GlassSegmented(options: List<T>, selected: T, label: (T) -> String?, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
                       enabled: (T) -> Boolean = { true }, icon: ((T) -> String?)? = null, height: Dp = 34.dp,
                       /** False when already inside a horizontally scrolling row (nested same-direction scroll is illegal). */
                       scrollable: Boolean = true) {
    val p = LocalPalette.current
    val reduce = LocalReduceMotion.current || LocalInspectionMode.current
    // Sliding selection pill: every segment reports its x/width; the pill springs to the selected one.
    val bounds = remember(options.size) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val target = bounds[options.indexOf(selected)]
    val px = remember { Animatable(0f) }; val pw = remember { Animatable(0f) }
    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        if (pw.value == 0f || reduce) { px.snapTo(t.first); pw.snapTo(t.second) }
        else coroutineScope {
            launch { px.animateTo(t.first, spring(0.82f, 520f)) }
            launch { pw.animateTo(t.second, spring(0.82f, 520f)) }
        }
    }
    Row(modifier.height(height).background(Color(0x33000000), PillShape).border(1.dp, Color(0x1AFFFFFF), PillShape).padding(3.dp)
        .then(if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.fillMaxHeight()) {
            if (target != null) {
                // Until the spring has a start value (first frame / previews) draw the pill straight at the target.
                val fresh = pw.value == 0f
                Box(Modifier.fillMaxHeight().graphicsLayer { translationX = if (pw.value == 0f) target.first else px.value }
                    .width(with(LocalDensity.current) { (if (fresh) target.second else pw.value).toDp() }).background(p.accent.copy(alpha = 0.24f), PillShape))
            }
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEachIndexed { i, o ->
                    val sel = o == selected
                    val en = enabled(o)
                    val ic = icon?.invoke(o)
                    val text = label(o)
                    val col by animateColorAsState(if (sel) p.text else p.textMuted, if (reduce) snap() else tween(200), label = "segCol")
                    Row(Modifier.fillMaxHeight().widthIn(min = height - 6.dp)
                        .onPlaced { c -> bounds[i] = c.positionInParent().x to c.size.width.toFloat() }
                        .then(if (sel && target == null) Modifier.background(p.accent.copy(alpha = 0.24f), PillShape) else Modifier)
                        .alpha(if (en) 1f else 0.4f)
                        .pressable(en, Role.Tab, scaleTo = 0.94f) { onSelect(o) }
                        .padding(horizontal = if (text == null) 6.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        if (ic != null) AppIcon(ic, size = 14.dp, tint = col)
                        if (ic != null && text != null) Spacer(Modifier.width(5.dp))
                        if (text != null) Text(text, color = col, fontFamily = AppFont, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Switch: accent track when on, white thumb that slides across. */
@Composable
fun GlassSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalPalette.current
    val reduce = LocalReduceMotion.current || LocalInspectionMode.current
    val t = animateFloatAsState(if (checked) 1f else 0f, if (reduce) snap() else spring(0.72f, 620f), label = "sw")
    val hf = LocalHapticFeedback.current
    Canvas(modifier.size(44.dp, 26.dp).alpha(if (enabled) 1f else 0.4f)
        .toggleable(checked, remember { MutableInteractionSource() }, null, enabled, Role.Switch) { hf.performHapticFeedback(HapticFeedbackType.TextHandleMove); onChange(it) }) {
        val v = t.value
        val h = size.height; val pad = 3.dp.toPx(); val d = h - 2 * pad
        val x = pad + (size.width - 2 * pad - d) * v.coerceIn(-0.05f, 1.05f)
        val track = lerp(if (p.reduceTransparency) Color(0xFF50535A) else Color(0x35FFFFFF), p.accent, v.coerceIn(0f, 1f))
        drawRoundRect(track, cornerRadius = CornerRadius(h / 2))
        if (!p.reduceTransparency) drawRoundRect(GlassSheen, cornerRadius = CornerRadius(h / 2))
        // A soft accent halo and a small specular spot make the thumb read as a glass bead, not a flat dot.
        if (v > 0.02f) drawCircle(p.accent.copy(alpha = 0.22f * v), d * 0.82f, Offset(x + d / 2, h / 2))
        // While travelling the thumb stretches sideways and flattens a little, the way iOS switches feel physical.
        val motion = (v.coerceIn(0f, 1f) * (1f - v.coerceIn(0f, 1f))) * 4f
        val knobW = d * (1f + 0.24f * motion)
        val knobH = d * (1f - 0.06f * motion)
        val kx = x + d / 2 - knobW / 2
        val ky = h / 2 - knobH / 2
        val knob = lerp(Color(0xFFD9DBE0), Color.White, v.coerceIn(0f, 1f))
        drawRoundRect(Color.Black.copy(alpha = 0.18f), Offset(kx, ky + 1.dp.toPx()), Size(knobW, knobH), CornerRadius(knobH / 2))
        drawRoundRect(knob, Offset(kx, ky), Size(knobW, knobH), CornerRadius(knobH / 2))
        drawCircle(Color.White.copy(alpha = 0.55f), d / 5, Offset(kx + knobW * 0.35f, ky + knobH * 0.33f))
    }
}

/** Slider: thin track, accent fill and a white thumb; tap or drag anywhere on it. */
@Composable
fun GlassSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, steps: Int = 0, enabled: Boolean = true) {
    val p = LocalPalette.current
    val still = LocalReduceMotion.current || LocalInspectionMode.current
    val safeRange = if (range.start.isFinite() && range.endInclusive.isFinite() && range.endInclusive > range.start) range else 0f..1f
    val safeSteps = steps.coerceIn(0, 9999)
    val current = SliderValues.fromValue(value, safeRange, 0)
    val frac = ((current - safeRange.start) / (safeRange.endInclusive - safeRange.start)).coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    val fill by animateFloatAsState(frac, if (still) snap() else spring(0.58f, 460f), label = "sliderFill")
    val thumbScale by animateFloatAsState(if (dragging && !still) 1.16f else 1f, if (still) snap() else spring(0.6f, 480f), label = "sliderThumb")
    val change by rememberUpdatedState(onChange)
    val r by rememberUpdatedState(safeRange)
    var widthPx by remember { mutableFloatStateOf(1f) }
    val thumbPx = with(LocalDensity.current) { 20.dp.toPx() }
    fun emit(x: Float) {
        val fraction = (x - thumbPx / 2) / (widthPx - thumbPx).coerceAtLeast(1f)
        change(SliderValues.fromFraction(fraction, r, safeSteps))
    }
    Canvas(modifier.fillMaxWidth().height(30.dp).alpha(if (enabled) 1f else 0.4f).onSizeChanged { widthPx = it.width.toFloat() }
        .semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(current, safeRange, safeSteps)
            if (enabled) setProgress { target -> change(SliderValues.fromValue(target, safeRange, safeSteps)); true } else disabled()
        }
        .onKeyEvent { e ->
            if (!enabled || e.type != KeyEventType.KeyDown) false else when (e.key) {
                Key.DirectionLeft, Key.DirectionDown -> { change(SliderValues.nudge(current, -1, safeRange, safeSteps)); true }
                Key.DirectionRight, Key.DirectionUp -> { change(SliderValues.nudge(current, 1, safeRange, safeSteps)); true }
                Key.MoveHome -> { change(safeRange.start); true }
                Key.MoveEnd -> { change(safeRange.endInclusive); true }
                else -> false
            }
        }.focusable(enabled)
        .pointerInput(enabled, safeSteps, thumbPx) { if (enabled) detectTapGestures { emit(it.x) } }
        .pointerInput(enabled, safeSteps, thumbPx) { if (enabled) detectHorizontalDragGestures(onDragStart = { dragging = true; emit(it.x) }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false }) { ch, _ -> ch.consume(); emit(ch.position.x) } }) {
        val th = 6.dp.toPx(); val cy = size.height / 2
        val v = if (dragging) frac else fill
        val cx = thumbPx / 2 + (size.width - thumbPx) * v
        val track = CornerRadius(th / 2)
        drawRoundRect(Color(0x26FFFFFF), Offset(0f, cy - th / 2), Size(size.width, th), track)
        if (cx > th / 2) drawRoundRect(
            Brush.horizontalGradient(listOf(p.accent2, p.accent, Color(0xFFFFB5EE)), 0f, size.width.coerceAtLeast(1f)),
            Offset(0f, cy - th / 2), Size(cx, th), track)
        // Stop marks at every selectable value: small dots that light up once the fill passes them.
        if (steps in 1..12) for (i in 0..steps + 1) {
            val x = thumbPx / 2 + (size.width - thumbPx) * i / (steps + 1)
            drawCircle(if (x <= cx) Color(0xDDFFFFFF) else Color(0x40FFFFFF), 1.5.dp.toPx(), Offset(x, cy))
        }
        // Glass bead: accent halo, drop shadow, white body and a small specular dot — the same material as the switches.
        drawCircle(p.accent.copy(alpha = 0.16f + 0.16f * (thumbScale - 1f) * 5f), thumbPx * 0.78f * thumbScale, Offset(cx, cy))
        drawCircle(Color.Black.copy(alpha = 0.22f), thumbPx / 2 * thumbScale, Offset(cx, cy + 1.dp.toPx()))
        drawCircle(Color.White, thumbPx / 2 * thumbScale, Offset(cx, cy))
        drawCircle(p.accent.copy(alpha = 0.85f), thumbPx / 6f * thumbScale, Offset(cx, cy))
        drawCircle(Color.White.copy(alpha = 0.6f), thumbPx / 9f, Offset(cx - thumbPx * 0.13f, cy - thumbPx * 0.15f))
    }
}

/** Text field on a recessed glass well; the rim turns accent when focused. */
@Composable
fun GlassTextField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "", singleLine: Boolean = true, label: String? = null,
                   minLines: Int = 1, onDone: (() -> Unit)? = null, leadingIcon: String? = null, secret: Boolean = false) {
    val p = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    val still = LocalReduceMotion.current || LocalInspectionMode.current
    val focusRim by animateColorAsState(if (focused) p.accent.copy(alpha = 0.85f) else Color(0x26FFFFFF), if (still) snap() else tween(160), label = "fieldFocus")
    val shape = RoundedCornerShape(14.dp)
    Column(modifier) {
        if (label != null) Text(label, color = p.textSecondary, fontFamily = AppFont, fontSize = 10.sp, lineHeight = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        BasicTextField(value, onChange, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }, singleLine = singleLine, minLines = if (singleLine) 1 else minLines,
            visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            textStyle = TextStyle(color = p.text, fontFamily = AppFont, fontSize = 12.sp, lineHeight = 16.sp), cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Search else ImeAction.Default),
            keyboardActions = KeyboardActions(onSearch = { onDone?.invoke() }, onDone = { onDone?.invoke() }),
            decorationBox = { inner ->
                Row(Modifier.heightIn(min = 40.dp).background(p.inset, shape)
                    .border(1.dp, focusRim, shape)
                    .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top) {
                    if (leadingIcon != null) { AppIcon(leadingIcon, size = 14.dp, tint = if (focused) p.accent else p.textMuted); Spacer(Modifier.width(8.dp)) }
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = p.textMuted, fontFamily = AppFont, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        inner()
                    }
                }
            })
    }
}

/**
 * Capsule progress bar. Determinate: accent fill that glides to the new value. Indeterminate (null): a short segment
 * sweeps across (the only looping animation, and it exists only while something is actually working).
 */
@Composable
fun GlassProgress(fraction: Float?, modifier: Modifier = Modifier, height: Dp = 6.dp, brush: Brush? = null) {
    val p = LocalPalette.current
    val still = LocalReduceMotion.current || LocalInspectionMode.current
    val f = animateFloatAsState((fraction ?: 0f).coerceIn(0f, 1f), if (still) snap() else tween(400, easing = FastOutSlowInEasing), label = "prog")
    val sweep: State<Float> = if (fraction == null && !still) rememberInfiniteTransition(label = "prog").animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "sw")
        else remember { mutableFloatStateOf(0.45f) }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2)
        val accent = Brush.horizontalGradient(listOf(p.accent2, p.accent, Color(0xFFB9F7D4)), 0f, size.width.coerceAtLeast(1f))
        drawRoundRect(Color(0x1FFFFFFF), cornerRadius = r)
        if (fraction == null) {
            val seg = size.width * 0.3f
            val x = -seg + (size.width + seg) * sweep.value
            val l = max(0f, x); val rr = min(size.width, x + seg)
            if (rr > l) {
                val segment = brush ?: Brush.horizontalGradient(listOf(p.accent2, p.accent, Color(0xFFB9F7D4)), x, x + seg)
                drawRoundRect(segment, Offset(l, 0f), Size(rr - l, size.height), r)
            }
        } else {
            val w = min(size.width, max(size.width * f.value, size.height))
            if (w > 0.5f) {
                drawRoundRect(brush ?: accent, Offset.Zero, Size(w, size.height), r)
                // Bright leading cap: the fill looks like a moving highlight instead of a flat rectangle.
                val cap = min(5.dp.toPx(), w)
                drawRoundRect(Color(0x59FFFFFF), Offset(w - cap, 0f), Size(cap, size.height), r)
            }
        }
    }
}

/** Small rounded label (e.g. READY, LOCAL). */
@Composable
fun GlassBadge(text: String, color: Color = LocalPalette.current.success, icon: String? = null) {
    Row(Modifier.height(19.dp).background(color.copy(alpha = 0.12f), PillShape).border(1.dp, color.copy(alpha = 0.30f), PillShape)
        .shineOnChange(text, PillShape).padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { AppIcon(icon, size = 10.dp, tint = color); Spacer(Modifier.width(4.dp)) }
        Text(text, color = color, fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1)
    }
}

// ====================================================================== dialog

/**
 * Popup sheet that fades/scales in over a dark scrim. On Android 12+ the window behind is blurred by the compositor
 * (no per-frame cost in the app) unless reduced transparency is on. In previews/screenshot tests it is drawn inline
 * because dialog windows do not render there.
 */
@Composable
fun GlassDialog(onDismiss: () -> Unit, title: String, modifier: Modifier = Modifier, widthFraction: Float = 0.7f, scroll: Boolean = true, icon: String? = null,
                tint: Tint = Tint.SLATE, dismissible: Boolean = true, buttons: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val inspection = LocalInspectionMode.current
    val reduce = LocalReduceMotion.current
    val p = LocalPalette.current
    val appear = remember { Animatable(if (inspection || reduce) 1f else 0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(0.68f, 380f)) }
    // Close with a short fade/scale-out (back, scrim tap, ✕) instead of vanishing; buttons inside close instantly.
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    val currentDismissible by rememberUpdatedState(dismissible)
    // The caller may refuse to close (e.g. while a job runs and its state stays non-null). The sheet must then come
    // back: a faded-out dialog that is still composed is an invisible full-screen window that swallows every touch
    // and would freeze the whole launcher (build 78 "Fix hangs everything" bug).
    val dismiss: () -> Unit = {
        if (!closing && currentDismissible) {
            closing = true
            scope.launch {
                try {
                    if (!reduce && !inspection) appear.animateTo(0f, tween(140, easing = FastOutLinearInEasing))
                    currentDismiss()
                    delay(250)   // a dialog that really closed leaves composition here, which cancels this scope
                } finally {
                    if (isActive) {   // still composed: the caller kept it open, so show it again and accept input
                        closing = false
                        appear.snapTo(1f)
                    }
                }
            }
        }
    }
    val body: @Composable () -> Unit = {
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value }.background(Color(0x99000000))
            .clickable(remember { MutableInteractionSource() }, null) { dismiss() }
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp), contentAlignment = Alignment.Center) {
            val w = (maxWidth * widthFraction).coerceIn(min(300.dp.value, maxWidth.value).dp, 720.dp)
            Column(modifier.width(w).heightIn(max = maxHeight)
                .graphicsLayer { val v = appear.value; val s = 0.90f + 0.10f * v; scaleX = s; scaleY = s; translationY = (1f - v) * 18.dp.toPx(); alpha = v.coerceIn(0f, 1f) }
                .glass(SquircleShape(26.dp), strong = true, elevation = 24.dp)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
                // A thin light seam across the top edge: the sheet reads as a separate glass pane.
                Box(Modifier.fillMaxWidth().height(2.dp).background(
                    Brush.horizontalGradient(listOf(Color.Transparent, p.accent.copy(alpha = 0.75f), Color.Transparent))))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) { IconChip(icon, tint, 30.dp); Spacer(Modifier.width(10.dp)) }
                    GlassTitle(title, Modifier.weight(1f), fontSize = 15.sp, maxLines = 2)
                    Spacer(Modifier.width(8.dp))
                    if (dismissible) GlassIconButton("close", "Close", dismiss, size = 32.dp)
                }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.weight(1f, fill = false).then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier), content = content)
                if (buttons != null) {
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
                    }
                }
            }
        }
    }
    if (inspection) body()
    else Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)   // the sheet draws its own scrim
                if (Build.VERSION.SDK_INT >= 31 && !p.reduceTransparency && w.windowManager.isCrossWindowBlurEnabled) {
                    w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    w.attributes = w.attributes.apply { blurBehindRadius = 28 }
                }
            }
            onDispose {}
        }
        body()
    }
}
