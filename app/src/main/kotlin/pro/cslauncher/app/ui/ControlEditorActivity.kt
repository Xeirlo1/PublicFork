package pro.cslauncher.app.ui

import pro.cslauncher.core.settings.withVirtualMouse
import androidx.compose.runtime.collectAsState
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import pro.cslauncher.app.R
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pro.cslauncher.app.Services
import pro.cslauncher.app.ui.screens.ChoiceRow
import pro.cslauncher.app.ui.screens.ConfirmDialog
import pro.cslauncher.app.ui.screens.SliderRow
import pro.cslauncher.app.ui.screens.SwitchRow
import pro.cslauncher.app.ui.screens.LinkButton
import pro.cslauncher.app.ui.screens.AppTextField
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.app.ui.theme.CsTheme
import pro.cslauncher.app.ui.theme.LocalPalette
import pro.cslauncher.core.controls.*
import kotlin.math.abs

/**
 * Full-screen control layout editor.
 *  - tap a control to edit it (keys, behaviour, size, colour…), drag to move, drag the corner handle to resize;
 *  - the ⚙ button opens the editor menu (add controls, undo/redo, grid, modes, layouts, import/export, save);
 *  - [ControlEditorOverlayActivity] runs the same editor translucently on top of a running game.
 */
open class ControlEditorActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LAYOUT = "layout"
        const val RESULT_LAYOUT = "layoutId"
        fun open(ctx: Context, layoutId: String) = ctx.startActivity(Intent(ctx, ControlEditorActivity::class.java).putExtra(EXTRA_LAYOUT, layoutId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    protected open val overGame = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Same CSL2 fullscreen as the game: the editor sits over a running world, so it must hide the bars the
        // same way and keep them hidden after the file picker or the keyboard returns.
        SystemBars.apply(this, noBars = true, ignoreNotch = true, edgeToEdge = true)
        val store = ControlLayoutStore(Services.controlsDir)
        val initial = runCatching { store.load(intent.getStringExtra(EXTRA_LAYOUT) ?: ControlLayoutStore.DEFAULT_ID) }.getOrElse { DefaultLayouts.defaultTouch() }
        setContent {
            val s by Services.settings.state.collectAsState()
            CsTheme(s.reduceTransparency, s.reduceMotion) {
                Editor(store, initial, onClose = { saved -> if (saved != null) setResult(Activity.RESULT_OK, Intent().putExtra(RESULT_LAYOUT, saved)); finish() })
            }
        }
    }

    override fun onPostResume() { super.onPostResume(); if (SystemBars.hasApplied(this)) SystemBars.apply(this, noBars = true, ignoreNotch = true, edgeToEdge = true) }

    private enum class Drag { NONE, MOVE, RESIZE }

    /** File name shown by the document provider (used to name imported layouts). */
    private fun displayName(uri: android.net.Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment

    @Composable
    private fun Editor(store: ControlLayoutStore, initial: ControlLayout, onClose: (savedId: String?) -> Unit) {
        val p = LocalPalette.current
        var editor by remember { mutableStateOf(LayoutEditor(initial)) }
        var version by remember { mutableIntStateOf(0) }
        val layout = remember(version, editor) { editor.current }
        var mode by remember { mutableStateOf(initial.defaultMode) }
        // Small editor-only previews for imported or newly selected embedded CS Plus images.
        val iconPreviews = remember(layout, mode) {
            layout.elements(mode).mapNotNull { el ->
                el.customIcon?.let { data -> decodeControlImagePreview(data)?.let { el.id to it } }
            }.toMap()
        }
        var selected by remember { mutableStateOf<String?>(null) }
        var editing by remember { mutableStateOf<String?>(null) }
        var grid by remember { mutableStateOf(false) }
        var menu by remember { mutableStateOf(false) }
        var layouts by remember { mutableStateOf(false) }
        var importing by remember { mutableStateOf(false) }
        var newMode by remember { mutableStateOf(false) }
        var addingButton by remember { mutableStateOf(false) }
        var confirmExit by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        var size by remember { mutableStateOf(IntSize(0, 0)) }
        var dragging by remember { mutableStateOf<String?>(null) }
        val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        val lift by androidx.compose.animation.core.animateFloatAsState(if (dragging != null) 1f else 0f, androidx.compose.animation.core.spring(0.6f, 700f), label = "lift")
        val density = LocalDensity.current.density
        val mono = remember { android.graphics.Typeface.DEFAULT_BOLD }
        val settings by Services.settings.state.collectAsState()
        val ctlScale = settings.touch.controlsScale.coerceIn(0.5f, 2f)
        val geo = Geometry(maxOf(size.width, 1), maxOf(size.height, 1), density * ctlScale, paddingPx = (settings.touch.safeAreaPaddingDp * density).toInt(), controlsScale = ctlScale)
        // Same placement as in game (position formulas, drawer children beside their drawer); the editor shows every child.
        fun rectsOf(l: ControlLayout) = LayoutResolver.resolve(l.elements(mode), geo).associate { it.first.id to it.second }
        val ready = size.width > 8 && size.height > 8
        val gridStep = 0.0125f
        val handlePx = 22 * density
        fun edit(f: () -> Unit) { f(); version++ }
        fun save(): Boolean = runCatching { store.save(editor.current); editor.markSaved() }.onFailure { message = "Cannot save: ${it.message}" }.isSuccess
        BackHandler { when { editing != null -> editing = null; menu -> menu = false; editor.dirty -> confirmExit = true; else -> onClose(null) } }

        val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) runCatching { contentResolver.openOutputStream(uri)!!.use { it.write(ControlLayoutCodec.encode(editor.current).toByteArray()) } }
                .onSuccess { message = "Layout exported" }.onFailure { message = "Export failed: ${it.message}" }
        }
        val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }.also { require(it.length < 8_000_000) { "File too large" } } }
                .mapCatching { store.importWithReport(it, displayName(uri)) }
                .onSuccess { r ->
                    val l = r.layout
                    editor = LayoutEditor(l); mode = l.defaultMode; selected = null; version++
                    message = buildString {
                        append("Imported '${l.name}'"); r.sourceFormat?.let { append(" ($it)") }
                        if (r.warnings.isNotEmpty()) append(" · " + r.warnings.take(2).joinToString(" · ") + if (r.warnings.size > 2) " · +${r.warnings.size - 2} more" else "")
                    }
                }
                .onFailure { message = "Invalid layout: ${it.message}" }
        }

        // Over the game: a light veil so the real HUD stays visible. Standalone: a mid-grey "screen" so the (usually dark,
        // translucent) controls read the same as they will over a game.
        Box(Modifier.fillMaxSize().background(if (overGame) Color(0x26000000) else Color(0xFFB2D7EA))) {
            if (!overGame) Image(painterResource(R.drawable.control_studio_scene), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize().onSizeChanged { size = it }
                // Keyed only on the geometry: restarting this block on every edit (it used to depend on the edit counter)
                // cancelled the running drag after its first step, which made moving controls stutter and stop.
                // Everything else (editor, mode, grid, selection) is snapshot state read fresh for each gesture.
                .pointerInput(ready, size, geo.density, geo.paddingPx) {
                    if (!ready) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val current = editor.current
                        val els = current.elements(mode)
                        val rects = rectsOf(current)
                        fun rectOf(e: ControlElement) = rects[e.id] ?: geo.rectOf(e)
                        val sel = els.firstOrNull { it.id == selected }
                        val selRect = sel?.let { rectOf(it) }
                        var drag = Drag.NONE; var targetId: String? = null
                        var offX = 0f; var offY = 0f
                        if (selRect != null && abs(down.position.x - selRect.right) < handlePx && abs(down.position.y - selRect.bottom) < handlePx) {
                            drag = Drag.RESIZE; targetId = sel.id
                        } else {
                            val hit = els.lastOrNull { rectOf(it).contains(down.position.x, down.position.y) }
                            if (hit != null) { targetId = hit.id; val r = rectOf(hit); offX = r.cx - down.position.x; offY = r.cy - down.position.y; drag = Drag.MOVE }
                        }
                        var moved = false; var total = Offset.Zero
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            total += c.positionChange()
                            if (!moved && total.getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                if (targetId != null) { dragging = targetId; haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
                            }
                            if (moved && targetId != null) {
                                c.consume()
                                val id = targetId
                                if (drag == Drag.MOVE) {
                                    val (nx, ny) = geo.normalised(c.position.x + offX, c.position.y + offY)
                                    editor.move(mode, id, nx, ny, if (grid) gridStep else null); selected = id
                                } else if (drag == Drag.RESIZE && selRect != null) {
                                    val w = ((c.position.x - selRect.left) / geo.density).coerceIn(16f, 320f)
                                    val h = ((c.position.y - selRect.top) / geo.density).coerceIn(16f, 320f)
                                    val snap = { v: Float -> if (grid) (Math.round(v / 4f) * 4f) else v }
                                    editor.resize(mode, id, snap(w), snap(h))
                                }
                                version++
                            }
                        }
                        dragging = null
                        editor.endGesture()
                        if (!moved) {
                            if (targetId != null) { selected = targetId; editing = targetId } else selected = null
                        }
                    }
                }) {
                if (!ready) return@Canvas
                if (grid) {
                    var g = 0f
                    while (g <= 1.0001f) {
                        val x = geo.safeLeft + g * geo.safeWidth; val y = geo.safeTop + g * geo.safeHeight
                        drawLine(Color(0x1679DCC4), Offset(x, geo.safeTop.toFloat()), Offset(x, (geo.safeTop + geo.safeHeight).toFloat()))
                        drawLine(Color(0x1679DCC4), Offset(geo.safeLeft.toFloat(), y), Offset((geo.safeLeft + geo.safeWidth).toFloat(), y))
                        g += 0.05f
                    }
                }
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0F1F5.toInt(); textSize = 11 * density; textAlign = android.graphics.Paint.Align.CENTER; typeface = mono }
                val iconPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                val rects = rectsOf(layout)
                layout.elements(mode).forEach { e ->
                    val r = rects[e.id] ?: geo.rectOf(e); val isSel = e.id == selected
                    val styled = e.strokeWidthDp != null
                    val base = Color(e.colorArgb.toInt())
                    // Styled (imported) controls keep their own colour; nearly invisible ones get a faint fill so they can be found.
                    val col = if (styled) base.copy(alpha = (base.alpha * e.opacity.coerceIn(0f, 1f)).coerceAtLeast(0.12f)) else base.copy(alpha = e.opacity.coerceIn(0.2f, 1f))
                    val radius = CornerRadius(minOf(r.width, r.height) * e.cornerRadius)
                    when (e.kind) {
                        ElementKind.JOYSTICK -> {
                            val rad = minOf(r.width, r.height) / 2f
                            drawRoundRect(col.copy(alpha = (col.alpha * 0.55f).coerceAtLeast(0.18f)), Offset(r.left + rad * 0.08f, r.top + rad * 0.08f), Size(r.width - rad * 0.16f, r.height - rad * 0.16f), CornerRadius(rad * 0.42f))
                            drawCircle(Color(0xFFD2EAF5).copy(alpha = 0.80f), rad * 0.29f, Offset(r.cx, r.cy))
                            val indicator = Color(0xDDF4FAFF)
                            for (k in 0 until 4) {
                                val angle = Math.PI * k / 2
                                val dx = kotlin.math.sin(angle).toFloat(); val dy = -kotlin.math.cos(angle).toFloat()
                                val px = r.cx + dx * rad * 0.62f; val py = r.cy + dy * rad * 0.62f
                                drawCircle(indicator, 2.5f * density, Offset(px, py))
                            }
                        }
                        else -> drawRoundRect(col, Offset(r.left, r.top), Size(r.width, r.height), radius)
                    }
                    if (e.id == dragging && lift > 0f) {
                        // Lifted while dragged: soft shadow and a glow ring that springs in.
                        val g = 10 * density * lift
                        drawRoundRect(Color.Black.copy(alpha = 0.35f * lift), Offset(r.left - g / 2, r.top + g / 2), Size(r.width + g, r.height + g), CornerRadius(radius.x + g))
                        drawRoundRect(Color(0xFF6FE3A5).copy(alpha = 0.25f * lift), Offset(r.left - g, r.top - g), Size(r.width + 2 * g, r.height + 2 * g), CornerRadius(radius.x + g))
                    }
                    // One slim selection outline; no large dark or neon rings.
                    val sw = (e.strokeWidthDp ?: 0f) * geo.density
                    val outline = when { isSel -> Color(0xFFFFFFFF); styled && sw > 0f && e.strokeArgb != null -> Color(e.strokeArgb!!.toInt()).let { it.copy(alpha = it.alpha * e.opacity.coerceIn(0.3f, 1f)) }; else -> Color(0xA0FFFFFF) }
                    if (e.kind != ElementKind.JOYSTICK || isSel) drawRoundRect(outline, Offset(r.left, r.top), Size(r.width, r.height), radius, style = Stroke(if (isSel) 2.5f * density else if (styled && sw > 0f) sw else 1.2f * density))
                    if (e.parentId != null) drawRoundRect(Color(0x66FFFFFF), Offset(r.left + 3 * density, r.top + 3 * density), Size(r.width - 6 * density, r.height - 6 * density), radius, style = Stroke(1f * density, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4 * density, 3 * density))))
                    val text = when {
                        e.kind == ElementKind.FPS -> "60 FPS"
                        e.label.isNotBlank() -> e.label
                        e.kind == ElementKind.BUTTON -> e.actions.joinToString("+") { it.describe() }
                        e.kind == ElementKind.JOYSTICK -> ""
                        else -> e.kind.name.lowercase()
                    }.let { if (e.drawer != null) "$it ▾" else it }
                    val preview = iconPreviews[e.id]
                    if (preview != null) {
                        val maxW = r.width * 0.72f; val maxH = r.height * 0.72f
                        val scale = minOf(maxW / preview.width, maxH / preview.height)
                        val w = preview.width * scale; val h = preview.height * scale
                        val dst = android.graphics.RectF(r.cx - w / 2f, r.cy - h / 2f, r.cx + w / 2f, r.cy + h / 2f)
                        iconPaint.alpha = (e.opacity.coerceIn(0f, 1f) * 255).toInt()
                        drawContext.canvas.nativeCanvas.drawBitmap(preview, null, dst, iconPaint)
                    } else {
                        paint.textSize = minOf(11 * geo.density, r.height * 0.45f).coerceAtLeast(6 * density)
                        paint.measureText(text).let { tw -> if (tw > r.width * 0.9f && tw > 0f) paint.textSize = (paint.textSize * r.width * 0.9f / tw).coerceAtLeast(6 * density) }
                        drawContext.canvas.nativeCanvas.drawText(text, r.cx, r.cy - (paint.descent() + paint.ascent()) / 2, paint)
                    }
                    if (isSel) { drawCircle(Color.White, 9 * density, Offset(r.right, r.bottom)); drawCircle(Color(0xFF328CC4), 6 * density, Offset(r.right, r.bottom)) }
                }
            }

            // CS Plus-style pull handle: keep the canvas clear and put editor actions in the side drawer.
            Column(
                Modifier.align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(top = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.width(62.dp).height(34.dp)
                        .background(Color(0xFFF2F3F5), RoundedCornerShape(20.dp))
                        .border(1.dp, Color(0xFFD5D8DE), RoundedCornerShape(20.dp))
                        .clickable { menu = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text("☰", color = Color(0xFF29313A), fontWeight = FontWeight.Bold, fontSize = 19.sp)
                }
                Text(
                    "${layout.name} · ${if (editor.dirty) "Unsaved" else "Saved"}",
                    color = Color.White, fontSize = 9.sp, maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp)
                        .background(Color(0x990D1117), RoundedCornerShape(12.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
            if (layout.elements(mode).isEmpty()) Column(Modifier.align(Alignment.Center).glass(CardShape, strong = true).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                IconChip("gamepad", Tint.VIOLET, 52.dp, Modifier.floating())
                Spacer(Modifier.height(10.dp))
                GlassTitle("This mode is empty", fontSize = 13.sp)
                Text("Open the menu to add a button, joystick or touchpad.", color = p.textSecondary, fontFamily = AppFont, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.height(10.dp))
                GlassButton("Add controls", { menu = true }, style = GlassStyle.PRIMARY, icon = "plus", height = 34.dp, fontSize = 11.sp)
            }
            var shownMsg by remember { mutableStateOf("") }
            message?.let { msg -> shownMsg = msg; LaunchedEffect(msg) { kotlinx.coroutines.delay(if (msg.length > 60) 7000 else 3000); if (message == msg) message = null } }
            androidx.compose.animation.AnimatedVisibility(message != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(0.7f, 420f)) { it * 2 } + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.slideOutVertically { it * 2 } + androidx.compose.animation.fadeOut()) {
                Row(Modifier.widthIn(max = 520.dp).glass(PillShape, strong = true, elevation = 14.dp).padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val bad = shownMsg.startsWith("Cannot") || shownMsg.startsWith("Invalid") || shownMsg.contains("failed")
                    IconChip(if (bad) "warning" else "check", if (bad) Tint.RED else Tint.MINT, 24.dp)
                    Text(shownMsg, color = p.text, fontFamily = AppFont, fontSize = 11.sp, lineHeight = 13.sp, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 8.dp))
                    GlassButton("OK", { message = null }, height = 28.dp, fontSize = 10.sp)
                }
            }
        }

        // ---------------------------------------------------------------- editor menu (two columns: fits a landscape phone)
        if (menu) Dialog(
            onDismissRequest = { menu = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier.fillMaxSize().background(Color(0x66000000)).clickable { menu = false },
                contentAlignment = Alignment.CenterEnd
            ) {
                Column(
                    Modifier.fillMaxHeight().widthIn(min = 320.dp, max = 480.dp).fillMaxWidth(0.52f)
                        .background(Color(0xFFF3F4F6), RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(16.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("CONTROL EDITOR", color = Color(0xFF20252B), fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 0.7.sp)
                            Text("Add controls and manage your layout", color = Color(0xFF69727D), fontSize = 10.sp)
                        }
                        EditorTool("×", "Close editor menu", { menu = false })
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassButton("Exit", { menu = false; if (editor.dirty) confirmExit = true else onClose(null) }, Modifier.weight(1f), height = 34.dp, fontSize = 10.sp)
                        GlassButton("Save", { if (save()) { menu = false; message = "Saved" } }, Modifier.weight(1f), icon = "check", height = 34.dp, fontSize = 10.sp)
                        GlassButton("Save & exit", { if (save()) onClose(editor.current.id) }, Modifier.weight(1f), style = GlassStyle.PRIMARY, icon = "door", height = 34.dp, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    GroupLabel("Mode")
                    Row(Modifier.horizontalScrollCompat(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassSegmented(layout.modes.keys.toList(), mode, { it }, { mode = it; selected = null }, height = 32.dp, scrollable = false)
                        GlassButton("Mode", { newMode = true }, icon = "plus", height = 32.dp, fontSize = 10.sp)
                    }
                    GroupLabel("Add")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassTile("plus", "Button", {
                            addingButton = true
                            menu = false
                        }, Modifier.weight(1f), tint = Tint.INDIGO)
                        GlassTile("gamepad", "Joystick", {
                            edit { editor.add(mode, ControlElement(id = "stick", kind = ElementKind.JOYSTICK, x = 0.18f, y = 0.65f, widthDp = 130f, heightDp = 130f, opacity = 0.5f, joystick = JoystickConfig())) }
                            menu = false }, Modifier.weight(1f), tint = Tint.VIOLET)
                        GlassTile("mouse", "Touchpad", {
                            edit { editor.add(mode, ControlElement(id = "pad", kind = ElementKind.TOUCHPAD, x = 0.5f, y = 0.5f, widthDp = 220f, heightDp = 140f, opacity = 0.2f, touchpad = TouchpadConfig())) }
                            menu = false }, Modifier.weight(1f), tint = Tint.SKY)
                    }
                    GroupLabel("Edit")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinkButton("Undo", { edit { editor.undo() } }, enabled = editor.canUndo, icon = "back")
                        LinkButton("Redo", { edit { editor.redo() } }, enabled = editor.canRedo, icon = "refresh")
                        Spacer(Modifier.width(4.dp))
                        Text("Grid", color = p.text, fontFamily = AppFont, fontSize = 11.sp)
                        GlassSwitch(grid, { grid = it })
                    }
                }
                Column(Modifier.weight(1f)) {
                    val cs by Services.settings.state.collectAsState()
                    fun cursorUp(f: (pro.cslauncher.core.settings.CursorSettings) -> pro.cslauncher.core.settings.CursorSettings) =
                        Services.settings.update { it.copy(cursor = f(it.cursor)) }
                    val virtual = cs.cursor.mode == pro.cslauncher.core.settings.CursorMode.TOUCHPAD
                    GroupLabel("Mouse & touch")
                    SwitchRow("Virtual mouse", if (virtual) "Pointer in menus: slide to move, tap to click, hold to drag" else "No pointer: touch buttons and slots directly", virtual) {
                        cursorUp { c -> c.withVirtualMouse(!virtual) } }
                    GroupLabel("Layout")
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinkButton("Layouts", { layouts = true; menu = false }, icon = "list")
                        val isDefault = cs.defaultControlLayoutId == editor.current.id
                        LinkButton(if (isDefault) "Default layout ✓" else "Make default", {
                            if (!isDefault) {
                                if (editor.dirty) save()
                                pro.cslauncher.app.ui.screens.setDefaultControlLayout(editor.current.id) { message = "'${editor.current.name}' is now the default layout" }
                            }
                            menu = false
                        }, icon = "check", enabled = !isDefault, style = if (isDefault) GlassStyle.GLASS else GlassStyle.PRIMARY)
                        LinkButton("Export", { exportLauncher.launch("${editor.current.id}.json"); menu = false }, icon = "upload")
                        LinkButton("Import", { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")); menu = false }, icon = "folder")
                        LinkButton("Copy JSON", {
                            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("CS layout", ControlLayoutCodec.encode(editor.current)))
                            message = "Layout JSON copied"; menu = false }, icon = "book")
                        LinkButton("Paste JSON", { importing = true; menu = false }, icon = "edit")
                        LinkButton("Reset", { edit { editor.resetAll(DefaultLayouts.defaultTouch()) }; mode = editor.current.defaultMode; menu = false }, icon = "warning", style = GlassStyle.DANGER)
                    }
                }
                    }
                }
            }
        }

        // ---------------------------------------------------------------- per-control properties
        editing?.let { id ->
            val e = layout.elements(mode).firstOrNull { it.id == id }
            if (e == null) editing = null
            else PropertiesDialog(e, layout, mode, onDismiss = { editing = null; editor.endGesture() },
                onChange = { coalesce, f -> edit { editor.update(mode, id, coalesce) { f(it) } } },
                onDuplicate = { edit { editor.duplicate(mode, id) }; editing = null },
                onDelete = { edit { editor.delete(mode, id) }; selected = null; editing = null })
        }

        if (addingButton) KeyPicker(layout, mode, keysOnly = true, includeMouse = true, onDismiss = { addingButton = false }) { action ->
            edit { editor.add(mode, ControlElement(id = "button", label = "", x = 0.5f, y = 0.5f, actions = listOf(action))) }
            selected = editor.current.elements(mode).lastOrNull()?.id
            addingButton = false
            message = "Added ${action.describe()} button · drag to position"
        }

        if (layouts) LayoutsDialog(store, editor.current.id, onDismiss = { layouts = false }, onOpen = { l ->
            if (editor.dirty) save(); editor = LayoutEditor(l); mode = l.defaultMode; selected = null; version++; layouts = false
        }, onMessage = { message = it })

        if (newMode) {
            var name by remember { mutableStateOf("") }
            GlassDialog({ newMode = false }, "New mode", widthFraction = 0.5f, icon = "plus", tint = Tint.MINT, buttons = {
                GlassButton("Cancel", { newMode = false }, height = 34.dp, fontSize = 11.sp)
                GlassButton("Add", { if (name.isNotBlank()) { edit { editor.addMode(name) }; mode = name }; newMode = false }, style = GlassStyle.PRIMARY,
                    enabled = name.isNotBlank(), icon = "plus", height = 34.dp, fontSize = 11.sp)
            }) {
                AppTextField(name, { name = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' || c == '-' }.take(24) }, "Name (a-z, 0-9)", placeholder = "building")
                Text("Switch modes in game with a \"Switch mode\" button.", color = p.textMuted, fontFamily = AppFont, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        if (confirmExit) ConfirmDialog("Discard changes?", "Unsaved changes to this layout will be lost.", "Discard", true, onConfirm = { onClose(null) }, onDismiss = { confirmExit = false })
        if (importing) {
            var text by remember { mutableStateOf("") }
            GlassDialog({ importing = false }, "Paste layout JSON", widthFraction = 0.7f, icon = "book", tint = Tint.SKY, buttons = {
                GlassButton("Cancel", { importing = false }, height = 34.dp, fontSize = 11.sp)
                GlassButton("Import", {
                    runCatching { store.import(text) }.onSuccess { l -> editor = LayoutEditor(l); mode = l.defaultMode; version++; message = "Imported '${l.name}'" }
                        .onFailure { message = "Invalid layout: ${it.message}" }; importing = false
                }, style = GlassStyle.PRIMARY, enabled = text.isNotBlank(), icon = "check", height = 34.dp, fontSize = 11.sp)
            }) {
                GlassTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 180.dp), placeholder = "{ \"format\": … }", singleLine = false, minLines = 4)
            }
        }
    }

    @Composable private fun EditorTool(label: String, description: String, onClick: () -> Unit, enabled: Boolean = true, primary: Boolean = false) {
        Box(Modifier.heightIn(min = 38.dp).background(if (primary) Color(0xFF398CC3) else Color(0xFFE6F2F9), RoundedCornerShape(11.dp))
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick).padding(horizontal = 11.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(label, color = if (!enabled) Color(0xFF9DAEB8) else if (primary) Color.White else Color(0xFF315B75),
                fontWeight = FontWeight.Bold, fontSize = if (label.length > 3) 9.sp else 15.sp, maxLines = 1)
        }
    }

    @Composable private fun GroupLabel(text: String) {
        Text(text.uppercase(), color = LocalPalette.current.textMuted, fontFamily = AppFont, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 9.sp, lineHeight = 11.sp,
            letterSpacing = 0.6.sp, modifier = Modifier.padding(top = 10.dp, bottom = 5.dp))
    }

    @Composable private fun Modifier.horizontalScrollCompat(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))

    // ---------------------------------------------------------------- properties dialog
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun PropertiesDialog(e: ControlElement, layout: ControlLayout, mode: String, onDismiss: () -> Unit,
                                 onChange: (Boolean, (ControlElement) -> ControlElement) -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit) {
        var pickSlot by remember { mutableStateOf<Int?>(null) }
        var pickJoy by remember { mutableStateOf<String?>(null) }
        val context = LocalContext.current
        val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching {
                val mime = context.contentResolver.getType(uri) ?: "image/png"
                require(mime in setOf("image/png", "image/jpeg", "image/webp", "image/gif", "image/svg+xml")) { "Choose a PNG, JPEG, WebP, GIF or SVG image" }
                val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 4 * 1024 * 1024) { "Image must be 4 MB or smaller" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                require(bytes.isNotEmpty()) { "Image is empty" }
                "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            }.onSuccess { data ->
                onChange(false) { it.copy(customIcon = data, iconType = 0, iconPath = null, atlasSource = null, atlasRect = null) }
            }.onFailure { Toast.makeText(context, it.message ?: "Could not load image", Toast.LENGTH_SHORT).show() }
        }
        val title = when { e.drawer != null -> "Edit drawer"; e.kind == ElementKind.BUTTON -> "Edit button"; e.kind == ElementKind.JOYSTICK -> "Edit joystick"; e.kind == ElementKind.FPS -> "Edit FPS counter"; else -> "Edit touchpad" }
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = onDismiss),
                contentAlignment = Alignment.CenterEnd
            ) {
                Column(
                    Modifier.fillMaxHeight().widthIn(min = 340.dp, max = 560.dp).fillMaxWidth(0.58f)
                        .background(Color(0xFFF3F4F6), RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(16.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title.uppercase(), color = Color(0xFF20252B), fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 0.5.sp)
                            Text("Control properties", color = Color(0xFF69727D), fontSize = 10.sp)
                        }
                        EditorTool("×", "Close properties", onDismiss)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // ---- what it does
                Column(Modifier.weight(1f)) {
                    AppTextField(e.label, { v -> onChange(true) { it.copy(label = v.take(24)) } }, "Label", placeholder = "empty = key names")
                    if (e.kind == ElementKind.FPS) {
                        ChoiceRow("Style", FpsStyle.entries, e.fpsStyle ?: FpsStyle.CLASSIC, label = { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { st -> onChange(false) { it.copy(fpsStyle = st) } }
                        SliderRow("Text size", e.fpsTextSize, 0f..48f, format = { if (it < 1f) "Auto" else "${it.toInt()} sp" }) { v -> onChange(true) { it.copy(fpsTextSize = if (v < 1f) 0f else v) } }
                        SwitchRow("Show FPS label", null, e.fpsShowUnit) { v -> onChange(false) { it.copy(fpsShowUnit = v) } }
                    }
                    if (e.drawer != null) {
                        ChoiceRow("Opens", DrawerOrientation.entries, e.drawer!!.orientation, label = { when (it) { DrawerOrientation.DOWN -> "Down"; DrawerOrientation.UP -> "Up"; DrawerOrientation.LEFT -> "Left"; DrawerOrientation.RIGHT -> "Right"; DrawerOrientation.FREE -> "Free" } }) { o ->
                            onChange(false) { it.copy(drawer = DrawerConfig(o)) } }
                    }
                    if (e.kind == ElementKind.BUTTON) {
                        GroupLabel("Keys pressed together (up to 4)")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            e.actions.forEachIndexed { i, a ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    GlassButton(a.describe(), { pickSlot = i }, height = 32.dp, fontSize = 10.sp)
                                    if (e.actions.size > 1) GlassIconButton("close", "Remove ${a.describe()}", {
                                        onChange(false) { it.copy(actions = it.actions.filterIndexed { j, _ -> j != i }) } }, size = 32.dp)
                                }
                            }
                            if (e.actions.size < 4) GlassButton("Key", { pickSlot = e.actions.size }, icon = "plus", height = 32.dp, fontSize = 10.sp)
                        }
                        ChoiceRow("Behaviour", ButtonBehavior.entries, e.behavior, label = { behaviourLabel(it) }) { b -> onChange(false) { it.copy(behavior = b) } }
                        ChoiceRow("Visible", Visibility.entries, e.visibility, label = { when (it) { Visibility.ALWAYS -> "Always"; Visibility.IN_GAME -> "In game"; Visibility.IN_MENU -> "In menus"; Visibility.HIDDEN -> "Hidden" } }) { v ->
                            onChange(false) { it.copy(visibility = v) } }
                        SwitchRow("Swipeable", "Slide a finger across to press", e.swipeable) { v -> onChange(false) { it.copy(swipeable = v) } }
                        SwitchRow("Pass-through", "The same finger also turns the camera", e.passThrough) { v -> onChange(false) { it.copy(passThrough = v) } }
                        e.actions.withIndex().filter { it.value is InputAction.Command }.forEach { (i, a) ->
                            val cmd = a as InputAction.Command
                            AppTextField(cmd.text, { v -> onChange(true) { el -> el.copy(actions = el.actions.mapIndexed { j, x -> if (j == i) cmd.copy(text = v.take(CommandScript.MAX_TEXT)) else x }) } },
                                "Chat command (one per line)", placeholder = "spawn", singleLine = false)
                            SwitchRow("Add / automatically", "\"spawn\" is sent as \"/spawn\"", cmd.autoSlash) { v ->
                                onChange(false) { el -> el.copy(actions = el.actions.mapIndexed { j, x -> if (j == i) cmd.copy(autoSlash = v) else x }) } }
                        }
                    }
                    if (e.kind == ElementKind.JOYSTICK) {
                        val j = e.joystick ?: JoystickConfig()
                        fun setJ(f: (JoystickConfig) -> JoystickConfig) = onChange(true) { it.copy(joystick = f(it.joystick ?: JoystickConfig())) }
                        ChoiceRow("Role", JoystickRole.entries, j.role, label = { if (it == JoystickRole.MOVEMENT) "Movement (WASD)" else "Camera" }) { r -> setJ { it.copy(role = r) } }
                        SliderRow("Dead zone", j.deadZone, 0f..0.6f, format = { "${(it * 100).toInt()}%" }) { v -> setJ { it.copy(deadZone = v) } }
                        SwitchRow("Forward lock", "Push up to lock running; touch again or pull back to stop", j.forwardLock) { v -> setJ { it.copy(forwardLock = v) } }
                        SliderRow("Auto-sprint at", j.sprintThreshold, 0f..1f, format = { if (it < 0.05f) "off" else "${(it * 100).toInt()}%" }) { v -> setJ { it.copy(sprintThreshold = if (v < 0.05f) 0f else v) } }
                        SwitchRow("Floating", "Centre where you touch", j.floating) { v -> setJ { it.copy(floating = v) } }
                        if (j.role == JoystickRole.MOVEMENT) {
                            GroupLabel("Direction keys")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("forward" to j.forward, "back" to j.back, "left" to j.left, "right" to j.right).forEach { (n, k) ->
                                    GlassButton("$n: ${Glfw.names[k] ?: k}", { pickJoy = n }, height = 32.dp, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                    if (e.kind == ElementKind.TOUCHPAD) {
                        val t = e.touchpad ?: TouchpadConfig()
                        SliderRow("Sensitivity", t.sensitivity, 0.2f..3f, format = { "%.1fx".format(it) }) { v -> onChange(true) { it.copy(touchpad = t.copy(sensitivity = v)) } }
                        SwitchRow("Tap to click", null, t.tapToClick) { v -> onChange(false) { it.copy(touchpad = t.copy(tapToClick = v)) } }
                    }
                }
                // ---- how it looks
                Column(Modifier.weight(1f)) {
                    if (e.kind == ElementKind.BUTTON) {
                        GroupLabel("Button image")
                        GlassButton("Choose image", { iconPicker.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/gif", "image/svg+xml")) },
                            Modifier.fillMaxWidth(), icon = "image", height = 32.dp, fontSize = 10.sp)
                        if (e.customIcon != null || e.iconType != 0) {
                            GlassButton("Remove image", { onChange(false) { it.copy(customIcon = null, iconType = 0, iconPath = null, atlasSource = null, atlasRect = null) } },
                                Modifier.fillMaxWidth(), enabled = true, icon = "trash", height = 30.dp, fontSize = 10.sp)
                        }
                    }
                    SliderRow("Width", e.widthDp, 24f..320f, format = { "${it.toInt()} dp" }) { v -> onChange(true) { it.copy(widthDp = v) } }
                    SliderRow("Height", e.heightDp, 24f..320f, format = { "${it.toInt()} dp" }) { v -> onChange(true) { it.copy(heightDp = v) } }
                    SliderRow("Opacity", e.opacity, 0f..1f, format = { "${(it * 100).toInt()}%" }) { v -> onChange(true) { it.copy(opacity = v) } }
                    if (e.kind != ElementKind.JOYSTICK) SliderRow("Outline", e.strokeWidthDp ?: 0f, 0f..8f, format = { if (it < 0.25f) "theme" else "%.1f dp".format(it) }) { v ->
                        onChange(true) { if (v < 0.25f) it.copy(strokeWidthDp = null, strokeArgb = null) else it.copy(strokeWidthDp = v, strokeArgb = it.strokeArgb ?: 0xFFFFFFFF) } }
                    SliderRow("Corner radius", e.cornerRadius, 0f..0.5f, format = { "${(it * 200).toInt()}%" }) { v -> onChange(true) { it.copy(cornerRadius = v) } }
                    GroupLabel("Colour")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SWATCHES.forEach { c ->
                            val sel = c == e.colorArgb
                            val k by androidx.compose.animation.core.animateFloatAsState(if (sel) 1f else 0f, androidx.compose.animation.core.spring(0.5f, 500f), label = "sw")
                            Box(Modifier.size(32.dp).graphicsLayer { val sc = 0.88f + 0.12f * k; scaleX = sc; scaleY = sc }
                                .border(2.5.dp, if (sel) LocalPalette.current.accent else Color.Transparent, CircleShape).padding(3.dp)
                                .glass(CircleShape, elevation = 3.dp, fill = Color(c.toInt()))
                                .pressable(scaleTo = 0.85f) { onChange(false) { it.copy(colorArgb = c) } })
                        }
                    }
                }
            }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        GlassButton("Delete", onDelete, Modifier.weight(1f), style = GlassStyle.DANGER, icon = "trash", height = 36.dp, fontSize = 10.sp)
                        GlassButton("Duplicate", onDuplicate, Modifier.weight(1f), icon = "plus", height = 36.dp, fontSize = 10.sp)
                        GlassButton("Done", onDismiss, Modifier.weight(1f), style = GlassStyle.PRIMARY, icon = "check", height = 36.dp, fontSize = 10.sp)
                    }
                }
            }
        }
                pickSlot?.let { slot ->
            KeyPicker(layout, mode, onDismiss = { pickSlot = null }) { a ->
                onChange(false) { el -> val list = el.actions.toMutableList(); if (slot < list.size) list[slot] = a else list += a; el.copy(actions = list.take(4)) }
                pickSlot = null
            }
        }
        pickJoy?.let { which ->
            KeyPicker(layout, mode, keysOnly = true, onDismiss = { pickJoy = null }) { a ->
                val k = (a as? InputAction.Key)?.key ?: return@KeyPicker
                onChange(false) { el -> val j = el.joystick ?: JoystickConfig()
                    el.copy(joystick = when (which) { "forward" -> j.copy(forward = k); "back" -> j.copy(back = k); "left" -> j.copy(left = k); else -> j.copy(right = k) }) }
                pickJoy = null
            }
        }
    }

    private fun behaviourLabel(b: ButtonBehavior) = when (b) {
        ButtonBehavior.HOLD -> "Hold"; ButtonBehavior.TOGGLE -> "Toggle"; ButtonBehavior.TAP -> "Tap"
        ButtonBehavior.DOUBLE_TAP -> "Double tap"; ButtonBehavior.REPEAT -> "Repeat"
    }

    /** Searchable key/mouse/special action picker. */
    @Composable
    private fun KeyPicker(layout: ControlLayout, mode: String, keysOnly: Boolean = false, includeMouse: Boolean = !keysOnly, onDismiss: () -> Unit, onPick: (InputAction) -> Unit) {
        var q by remember { mutableStateOf("") }
        val groups: List<Pair<String, List<InputAction>>> = remember(layout, mode, keysOnly) {
            val keys = Glfw.names.keys
            fun k(r: Iterable<Int>) = r.filter { it in keys }.map { InputAction.Key(it) as InputAction }
            buildList {
                if (includeMouse) add("Mouse" to listOf(InputAction.Mouse(Glfw.MOUSE_LEFT), InputAction.Mouse(Glfw.MOUSE_RIGHT), InputAction.Mouse(Glfw.MOUSE_MIDDLE), InputAction.Scroll(1f), InputAction.Scroll(-1f)))
                add("Common" to k(listOf(Glfw.KEY_SPACE, Glfw.KEY_LEFT_SHIFT, Glfw.KEY_LEFT_CONTROL, Glfw.KEY_ESCAPE, Glfw.KEY_E, Glfw.KEY_Q, Glfw.KEY_F, Glfw.KEY_T, Glfw.KEY_TAB, Glfw.KEY_ENTER)))
                add("Letters" to k(Glfw.KEY_A..Glfw.KEY_Z))
                add("Numbers" to k(Glfw.KEY_0..Glfw.KEY_9))
                add("Function" to k(Glfw.KEY_F1..(Glfw.KEY_F1 + 24)))
                add("Numpad" to k(Glfw.KEY_KP_0..336))
                add("System" to k(281..284))
                add("Modifiers" to k(listOf(Glfw.KEY_LEFT_SHIFT, Glfw.KEY_RIGHT_SHIFT, Glfw.KEY_LEFT_CONTROL, Glfw.KEY_RIGHT_CONTROL, Glfw.KEY_LEFT_ALT, Glfw.KEY_RIGHT_ALT, 343, 347, Glfw.KEY_CAPS_LOCK, 282)))
                add("Navigation" to k(listOf(Glfw.KEY_UP, Glfw.KEY_DOWN, Glfw.KEY_LEFT, Glfw.KEY_RIGHT, Glfw.KEY_PAGE_UP, Glfw.KEY_PAGE_DOWN, Glfw.KEY_HOME, Glfw.KEY_END, Glfw.KEY_INSERT, Glfw.KEY_DELETE, Glfw.KEY_BACKSPACE)))
                add("Symbols" to k(listOf(Glfw.KEY_APOSTROPHE, Glfw.KEY_COMMA, Glfw.KEY_MINUS, Glfw.KEY_PERIOD, Glfw.KEY_SLASH, Glfw.KEY_SEMICOLON, Glfw.KEY_EQUAL, Glfw.KEY_LEFT_BRACKET, Glfw.KEY_BACKSLASH, Glfw.KEY_RIGHT_BRACKET, Glfw.KEY_GRAVE, 330, 331, 332, 333, 334, 335, 336)))
                add("All keys" to keys.sorted().map { InputAction.Key(it) })
                if (!keysOnly) add("Launcher" to (listOf(InputAction.ShowKeyboard, InputAction.ToggleOverlay, InputAction.ToggleRecording, InputAction.LauncherMenu, InputAction.ToggleVirtualMouse, InputAction.Command("spawn", true)) +
                    layout.modes.keys.filter { it != mode }.map { InputAction.SwitchMode(it) }))
            }
        }
        val perRow = if (LocalConfiguration.current.screenWidthDp >= 600) 6 else 4
        GlassDialog(onDismiss, if (includeMouse && keysOnly) "Pick a key or mouse action" else if (keysOnly) "Pick a key" else "Pick a key or action", widthFraction = 0.8f, scroll = false, icon = "keyboard", tint = Tint.SLATE, buttons = {
            GlassButton("Cancel", onDismiss, height = 34.dp, fontSize = 11.sp)
        }) {
            GlassTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = "Search keys (e.g. shift, F5)", leadingIcon = "search")
            LazyColumn(Modifier.padding(top = 6.dp).fillMaxWidth().heightIn(max = 600.dp)) {
                groups.forEach { (title, items) ->
                    val shown = items.filter { q.isBlank() || it.describe().contains(q, ignoreCase = true) }
                    if (shown.isNotEmpty()) {
                        item(key = "h_$title") { GroupLabel(title) }
                        items(shown.chunked(perRow)) { row ->
                            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { a -> GlassButton(a.describe(), { onPick(a) }, Modifier.weight(1f), height = 34.dp, fontSize = 10.sp) }
                                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- layout manager
    @Composable
    private fun LayoutsDialog(store: ControlLayoutStore, currentId: String, onDismiss: () -> Unit, onOpen: (ControlLayout) -> Unit, onMessage: (String) -> Unit) {
        var all by remember { mutableStateOf(store.list()) }
        val st by Services.settings.state.collectAsState()
        var creating by remember { mutableStateOf(false) }
        var deleting by remember { mutableStateOf<ControlLayout?>(null) }
        GlassDialog(onDismiss, "Layouts", widthFraction = 0.62f, scroll = false, icon = "list", tint = Tint.INDIGO, buttons = {
            GlassButton("Close", onDismiss, height = 34.dp, fontSize = 11.sp)
            GlassButton("New layout", { creating = true }, style = GlassStyle.PRIMARY, icon = "plus", height = 34.dp, fontSize = 11.sp)
        }) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(all, key = { _, it -> it.id }) { i, l ->
                    val current = l.id == currentId
                    GlassCard(Modifier.fillMaxWidth().staggerIn(i), selected = current, padding = 8.dp, onClick = { onOpen(l) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconChip("gamepad", if (current) Tint.INDIGO else Tint.SLATE, 30.dp); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(l.name + if (current) "  (editing)" else "", color = LocalPalette.current.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontFamily = AppFont, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
                                Text("${l.modes.size} modes · ${l.modes.values.sumOf { it.size }} controls", color = LocalPalette.current.textMuted, fontFamily = AppFont, fontSize = 10.sp, lineHeight = 12.sp)
                            }
                            if (l.id == st.defaultControlLayoutId) { pro.cslauncher.app.ui.screens.Badge("DEFAULT", LocalPalette.current.accent, icon = "check"); Spacer(Modifier.width(6.dp)) }
                            else { GlassButton("Set default", { pro.cslauncher.app.ui.screens.setDefaultControlLayout(l.id) { onMessage("'${l.name}' is now the default layout") } }, icon = "check", height = 32.dp, fontSize = 10.sp); Spacer(Modifier.width(6.dp)) }
                            if (l.id != ControlLayoutStore.DEFAULT_ID) GlassIconButton("trash", "Delete ${l.name}", { deleting = l }, style = GlassStyle.DANGER, size = 32.dp)
                        }
                    }
                }
            }
        }
        if (creating) {
            var name by remember { mutableStateOf("") }
            var base by remember { mutableStateOf(DefaultLayouts.all().first()) }
            GlassDialog({ creating = false }, "New layout", widthFraction = 0.6f, icon = "plus", tint = Tint.MINT, buttons = {
                GlassButton("Cancel", { creating = false }, height = 34.dp, fontSize = 11.sp)
                GlassButton("Create", {
                    val id = LayoutIds.fromName(name, all.map { it.id }.toSet())
                    runCatching { base.copy(id = id, name = name.ifBlank { "Layout" }).also(store::save) }
                        .onSuccess { l -> all = store.list(); creating = false; onOpen(l) }.onFailure { onMessage("Cannot create: ${it.message}") }
                }, style = GlassStyle.PRIMARY, icon = "check", height = 34.dp, fontSize = 11.sp)
            }) {
                AppTextField(name, { name = it.take(48) }, "Name", placeholder = "My layout")
                ChoiceRow("Start from", DefaultLayouts.all(), base, label = { it.name }) { base = it }
            }
        }
        deleting?.let { l ->
            ConfirmDialog("Delete '${l.name}'?", "Profiles using it fall back to the default layout.", "Delete", true,
                onConfirm = { runCatching { store.delete(l.id) }.onFailure { onMessage(it.message ?: "Delete failed") }; all = store.list(); deleting = null },
                onDismiss = { deleting = null })
        }
    }
}

private val SWATCHES = listOf(0xFF1E1E26, 0xFF30343D, 0xFF4A4F5C, 0xFFC5CBD5, 0xFFFFFFFF, 0xFF2E7D32, 0xFF1565C0, 0xFF6A1B9A, 0xFFC62828, 0xFFEF6C00, 0xFFF9A825, 0xFF00838F)
private fun decodeControlImagePreview(data: String): android.graphics.Bitmap? = runCatching {
    val comma = data.indexOf(',')
    require(comma >= 0 && data.length <= 6 * 1024 * 1024)
    val mime = data.substringAfter("data:").substringBefore(';').lowercase()
    val bytes = Base64.decode(data.substring(comma + 1), Base64.DEFAULT)
    when (mime) {
        "image/svg+xml" -> {
            val svg = com.caverock.androidsvg.SVG.getFromInputStream(java.io.ByteArrayInputStream(bytes))
            var w = svg.documentWidth; var h = svg.documentHeight
            if (w <= 0f || h <= 0f) {
                val box = svg.documentViewBox
                if (box != null && box.width() > 0f && box.height() > 0f) { w = box.width(); h = box.height() }
                else { w = 256f; h = 256f }
            }
            val scale = minOf(256f / w, 256f / h, 1f)
            val bitmap = android.graphics.Bitmap.createBitmap((w * scale).toInt().coerceIn(1, 256), (h * scale).toInt().coerceIn(1, 256), android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            svg.documentWidth = bitmap.width.toFloat(); svg.documentHeight = bitmap.height.toFloat()
            svg.renderToCanvas(canvas)
            bitmap
        }
        "image/gif" -> {
            val movie = android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val w = movie.width().coerceAtLeast(1); val h = movie.height().coerceAtLeast(1)
            val scale = minOf(256f / w, 256f / h, 1f)
            val bitmap = android.graphics.Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap); canvas.scale(scale, scale); movie.setTime(0); movie.draw(canvas, 0f, 0f)
            bitmap
        }
        else -> {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}.getOrNull()


/** Same editor, translucent, in the game process: edits are applied to the running game when saved. */
class ControlEditorOverlayActivity : ControlEditorActivity() {
    override val overGame = true
}
