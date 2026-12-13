package pro.cslauncher.app.game

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import pro.cslauncher.core.controls.*
import pro.cslauncher.core.settings.CursorShape

/**
 * Draws the touch controls and the dynamic cursor, and feeds multi-touch events to [TouchEngine].
 * Redraws only when the engine reports a change (no idle animation loop). Also acts as the soft-keyboard target.
 */
@SuppressLint("ViewConstructor")
class TouchOverlayView(ctx: Context, val engine: TouchEngine, private val cursor: DynamicCursor, gameDir: java.io.File) : View(ctx) {
    private val iconCache = ControlIconCache(ctx, java.io.File(gameDir, "versions"))
    /** Draws the cursor the game asks for (dynamic cursor). */
    val gameCursor by lazy { GameCursorPainter(resources.displayMetrics.density) }
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * density }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 13f * density; color = 0xFFF0F1F5.toInt(); typeface = Typeface.DEFAULT_BOLD }
    private val rect = RectF()
    var recording: Boolean = false; set(v) { field = v; invalidate() }
    var recordingPaused: Boolean = false; set(v) { field = v; invalidate() }
    /** The visible stop button belongs to the Android overlay, not clean video frames. */
    var onStopRecording: () -> Unit = {}
    /** Optional recording sink. Only the Java game's clean capture installs this. */
    var onRecordCursor: ((Boolean, Float, Float, Float, Int) -> Unit)? = null
    private var stopPointer = -1
    private val stopRect = RectF()
    private fun updateStopRect() {
        stopRect.set(width - 88f * density, 8f * density, width - 8f * density, 44f * density)
    }
    /** Global opacity multiplier for every control (in-game menu / settings). */
    var opacityScale: Float = 1f; set(v) { field = v; invalidate() }
    /** Top-edge tab that opens the in-game menu regardless of the layout. */
    var showMenuHandle: Boolean = true; set(v) { field = v; invalidate() }
    var onMenuHandle: () -> Unit = {}
    /** Java game input handlers; engine users leave these unset. */
    var physicalKeyHandler: ((KeyEvent) -> Boolean)? = null
    var physicalMouseHandler: ((MotionEvent) -> Boolean)? = null
    /** Invalidate stale absolute mouse coordinates after Android grants or revokes pointer capture. */
    var pointerCaptureChanged: (() -> Unit)? = null
    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        pointerCaptureChanged?.invoke()
    }
    /** Physical mouse cursor is drawn here, never as a second Android system pointer over the game. */
    var drawPhysicalCursor = true
    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)
    var textEditorEnabled: Boolean = false
    /** Called when a player taps the game or submits text, to close the Android IME. */
    var dismissKeyboard: () -> Unit = {}

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_KEYBOARD) && event.device?.isVirtual == false && physicalKeyHandler?.invoke(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) && event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && textEditorEnabled) dismissKeyboard()
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) && physicalMouseHandler?.invoke(event) == true) return true
        return super.onGenericMotionEvent(event)
    }

    /** Where soft-keyboard text and editing keys go (the Java game's GLFW queue by default; the CS Engine sets its own). */
    var textTarget: OverlayTextTarget = GlfwTextTarget
    /** Frame-rate / memory read-out, null when off. */
    var hud: String? = null; set(v) { if (v != field) { field = v; invalidate() } }
    /** Frames per second for FPS controls; -1 while unknown. */
    var fps: Int = -1; set(v) { if (v != field) { field = v; invalidate() } }
    private val custom = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fit = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private var handlePointer = -1
    private val hudText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * density; color = 0xFFFFFFFF.toInt(); typeface = Typeface.MONOSPACE }
    private val menuPrefs by lazy { context.getSharedPreferences("cs_in_game_menu", android.content.Context.MODE_PRIVATE) }
    private var handleX: Float = -1f
    private var handleY: Float = -1f
    private var handleDownX: Float = 0f
    private var handleDownY: Float = 0f
    private var handleIsDragging: Boolean = false
    /** Almost no travel is needed: the button starts following the finger right away, no hold/long-press. */
    private val handleDragSlop = 3f * density
    /** Visual diameter of the floating logo; changeable from the in-game menu (small / default / large). */
    var menuHandleSizeDp: Float = 38f
        set(value) { field = value.coerceIn(24f, 64f); invalidate() }
    /** Live pixel size, always derived from the setting so every draw/touch uses the same geometry. */
    private val handleSize: Float get() = menuHandleSizeDp * density
    /** A slightly larger invisible target so the logo is easy to grab in the middle of a game. */
    private val handleTouchPad = 10f * density
    private val menuLogo by lazy {
        runCatching { BitmapFactory.decodeResource(context.resources, pro.cslauncher.app.R.drawable.cs_logo) }.getOrNull()
    }
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true; isDither = true }
    private val logoSrc = android.graphics.Rect()
    private val logoDst = RectF()
    private val logoClip = Path()
    private val handleShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val menuFallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

    /**
     * Center of the button in pixels. The stored position is clamped to the current screen, so rotating the phone or
     * changing the layout can never leave the button half off-screen.
     */
    private fun handleRect(r: RectF, forTouch: Boolean = false) {
        if (handleX < 0f || handleY < 0f) {
            handleX = menuPrefs.getFloat("pos_x", -1f)
            handleY = menuPrefs.getFloat("pos_y", -1f)
        }
        if (width <= 0 || height <= 0) { r.set(0f, 0f, 0f, 0f); return }
        val margin = handleSize / 2f + 2f * density
        val maxX = maxOf(margin, width - margin)
        val maxY = maxOf(margin, height - margin)
        val cx = (if (handleX >= 0f) handleX else width / 2f).coerceIn(margin, maxX)
        val cy = (if (handleY >= 0f) handleY else handleSize / 2f + 10f * density).coerceIn(margin, maxY)
        handleX = cx; handleY = cy
        val half = if (forTouch) handleSize / 2f + handleTouchPad else handleSize / 2f
        r.set(cx - half, cy - half, cx + half, cy + half)
    }
    private val handleHit = RectF()
    private val ticker = object : Runnable {
        // Runs only while a finger is down or a tap's delayed button release is still due - never idle.
        override fun run() { engine.tick(SystemClock.uptimeMillis()); if (activePointers > 0 || engine.needsTicks) postDelayed(this, 16) else tickerOn = false }
    }
    private var tickerOn = false
    private fun startTicker() { if (!tickerOn) { tickerOn = true; postDelayed(ticker, 16) } }
    override fun onDetachedFromWindow() { removeCallbacks(ticker); tickerOn = false; super.onDetachedFromWindow() }
    private var activePointers = 0

    init {
        isFocusable = true; isFocusableInTouchMode = true
        engine.onChanged = { postInvalidateOnAnimation() }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && textEditorEnabled) dismissKeyboard()
        if (e.isFromSource(InputDevice.SOURCE_MOUSE) && physicalMouseHandler?.invoke(e) == true) return true
        if (e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) && e.actionMasked == MotionEvent.ACTION_DOWN) cursor.externalMouseActive = false
        val t = e.eventTime
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                handleRect(handleHit, forTouch = true)
                val x = e.getX(i); val y = e.getY(i)
                updateStopRect()
                if (recording && stopPointer < 0 && stopRect.contains(x, y)) {
                    stopPointer = e.getPointerId(i)
                    invalidate()
                    return true
                }
                if (showMenuHandle && handlePointer < 0 && handleHit.contains(x, y)) {
                    handlePointer = e.getPointerId(i)
                    handleDownX = x
                    handleDownY = y
                    handleIsDragging = false
                    invalidate()
                    return true
                }
                engine.onPointerDown(e.getPointerId(i), x, y, t)
                activePointers++; startTicker()
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    if (id == stopPointer) continue
                    if (id == handlePointer) {
                        val curX = e.getX(i); val curY = e.getY(i)
                        val dx = curX - handleDownX; val dy = curY - handleDownY
                        if (!handleIsDragging && (dx * dx + dy * dy) > handleDragSlop * handleDragSlop) {
                            handleIsDragging = true
                            // The finger belongs to the button now: release anything the game still thinks is held.
                            engine.cancelAll(); activePointers = 0
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        if (handleIsDragging) {
                            val margin = handleSize / 2f + 2f * density
                            handleX = curX.coerceIn(margin, maxOf(margin, width - margin))
                            handleY = curY.coerceIn(margin, maxOf(margin, height - margin))
                            invalidate()
                        }
                    } else {
                        engine.onPointerMove(id, e.getX(i), e.getY(i), t)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex; val id = e.getPointerId(i)
                if (id == stopPointer) {
                    updateStopRect()
                    val hit = recording && stopRect.contains(e.getX(i), e.getY(i))
                    stopPointer = -1
                    if (hit) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onStopRecording() }
                    invalidate()
                    return true
                }
                if (id == handlePointer) {
                    if (handleIsDragging) {
                        // Remember where the player dropped the logo.
                        menuPrefs.edit().putFloat("pos_x", handleX).putFloat("pos_y", handleY).apply()
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    } else {
                        // A simple tap opens the menu; no long-press needed.
                        engine.cancelAll(); activePointers = 0; onMenuHandle()
                    }
                    handlePointer = -1
                    handleIsDragging = false
                    invalidate()
                    return true
                }
                engine.onPointerUp(id, e.getX(i), e.getY(i), t)
                activePointers = (activePointers - 1).coerceAtLeast(0)
                if (engine.needsTicks) startTicker()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (handlePointer >= 0 && handleIsDragging) {
                    menuPrefs.edit().putFloat("pos_x", handleX).putFloat("pos_y", handleY).apply()
                }
                engine.cancelAll(); activePointers = 0; handlePointer = -1; stopPointer = -1; handleIsDragging = false
            }
        }
        invalidate()
        return true
    }

    override fun onDraw(c: Canvas) {
        run {
            // visibleElements() already leaves out hidden controls (and keeps the ones that bring the overlay back).
            for ((el, r) in engine.visibleElements()) {
                val active = engine.isElementActive(el.id)
                val alpha = (el.opacity.coerceIn(0.05f, 1f) * opacityScale * (if (active) 1f else 0.8f) * 255).toInt().coerceIn(0, 255)
                rect.set(r.left, r.top, r.right, r.bottom)
                val radius = minOf(rect.width(), rect.height()) * el.cornerRadius.coerceIn(0f, 0.5f)
                when (el.kind) {
                    ElementKind.JOYSTICK -> {
                        val v = engine.joystickVisuals[el.id]
                        val cx = v?.centerX ?: rect.centerX(); val cy = v?.centerY ?: rect.centerY(); val rad = v?.radius ?: (minOf(rect.width(), rect.height()) / 2f)
                        drawMovementPad(c, el, cx, cy, rad, v?.knobX ?: cx, v?.knobY ?: cy, v?.locked == true, active, alpha)
                    }
                    ElementKind.FPS -> drawFps(c, el, rect, radius)
                    else -> if (el.strokeWidthDp != null) drawStyled(c, el, rect, radius, active) else {
                        fill.color = if (active) 0xFF30343D.toInt() else el.colorArgb.toInt(); fill.alpha = alpha
                        c.drawRoundRect(rect, radius, radius, fill)
                        stroke.color = if (active) 0xFFC5CBD5.toInt() else 0xFF34343F.toInt(); stroke.alpha = alpha
                        c.drawRoundRect(rect, radius, radius, stroke)
                        val hasImage = iconCache.draw(c, el, rect, alpha.coerceAtLeast(160)) { postInvalidateOnAnimation() }
                        if (!hasImage) {
                            val label = el.label.ifBlank { el.actions.firstOrNull()?.describe() ?: "" }
                            if (label.isNotEmpty()) { text.alpha = alpha.coerceAtLeast(160); c.drawText(label.take(10), rect.centerX(), rect.centerY() - (text.descent() + text.ascent()) / 2, text) }
                        }
                    }
                }
            }
        }
        drawCursor(c)
        if (recording && width > 0 && height > 0) {
            onRecordCursor?.invoke(cursor.visible && !(cursor.externalMouseActive && !drawPhysicalCursor),
                cursor.x / width, cursor.y / height, cursor.settings.sizeDp * density / height,
                cursor.settings.colorArgb.toInt())
        }
        if (showMenuHandle) drawMenuHandle(c)
        hud?.let { drawHud(c, it) }
        if (recording) {
            updateStopRect()
            fill.color = 0xE6232630.toInt(); c.drawRoundRect(stopRect, 9f * density, 9f * density, fill)
            fill.color = if (recordingPaused) 0xFFA5A7B2.toInt() else 0xFFE5484D.toInt()
            c.drawCircle(stopRect.left + 14f * density, stopRect.centerY(), 5f * density, fill)
            text.color = Color.WHITE; text.alpha = 255; text.textSize = 11f * density
            c.drawText("STOP", stopRect.centerX() + 7f * density, stopRect.centerY() - (text.descent() + text.ascent()) / 2, text)
            text.textSize = 13f * density
        }
    }

    /** Soft directional pad: no heavy dark ring, with a visible auto-run lock indicator. */
    private fun drawMovementPad(c: Canvas, el: ControlElement, cx: Float, cy: Float, radius: Float,
                                knobX: Float, knobY: Float, locked: Boolean, active: Boolean, alpha: Int) {
        val background = el.colorArgb.toInt()
        fill.color = background; fill.alpha = (alpha * 0.38f).toInt()
        val r = radius * 0.92f
        c.drawRoundRect(cx - r, cy - r, cx + r, cy + r, r * 0.42f, r * 0.42f, fill)
        // Four concise chevrons remain readable over both dark and bright terrain.
        stroke.color = el.strokeArgb?.toInt() ?: 0xFFE9F4FF.toInt()
        stroke.alpha = (alpha * 0.85f).toInt().coerceAtLeast(75); stroke.strokeWidth = maxOf(1.5f * density, radius * 0.035f)
        stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeJoin = Paint.Join.ROUND
        for (angle in 0 until 4) {
            c.save(); c.rotate(angle * 90f, cx, cy)
            val y = cy - radius * 0.65f; val n = radius * 0.14f
            c.drawLine(cx - n, y + n * 0.55f, cx, y - n * 0.35f, stroke)
            c.drawLine(cx, y - n * 0.35f, cx + n, y + n * 0.55f, stroke)
            c.restore()
        }
        stroke.strokeWidth = 1.5f * density; stroke.strokeCap = Paint.Cap.BUTT
        fill.color = if (locked) 0xFF78DDCB.toInt() else if (active) 0xFFEAF7FF.toInt() else 0xFFCAE5F3.toInt()
        fill.alpha = (alpha * if (active || locked) 0.85f else 0.68f).toInt().coerceAtLeast(90)
        c.drawCircle(knobX, knobY, radius * 0.29f, fill)
        if (locked) {
            text.color = 0xFFFFFFFF.toInt(); text.alpha = 255; text.textSize = minOf(10f * density, radius * 0.22f)
            c.drawText("LOCK", cx, cy - radius * 0.82f, text)
            text.textSize = 13f * density
        }
    }

    private fun baseAlpha(el: ControlElement) = (el.opacity.coerceIn(0f, 1f) * opacityScale).coerceIn(0f, 1f)

    /** Controls with their own colours/outline (imported layouts): background alpha × opacity, like the original look. */
    private fun drawStyled(c: Canvas, el: ControlElement, r: RectF, radius: Float, active: Boolean) {
        val a = baseAlpha(el)
        val bg = el.colorArgb.toInt()
        fill.color = bg; fill.alpha = (Color.alpha(bg) * a).toInt().coerceIn(0, 255)
        if (fill.alpha > 0) c.drawRoundRect(r, radius, radius, fill)
        if (active) { fill.color = Color.WHITE; fill.alpha = (70 * a.coerceAtLeast(0.4f)).toInt(); c.drawRoundRect(r, radius, radius, fill) }
        val sw = (el.strokeWidthDp ?: 0f) * engine.geometry.density
        val sc = el.strokeArgb?.toInt()
        if (sw > 0f && sc != null) {
            custom.color = sc; custom.alpha = (Color.alpha(sc) * a).toInt().coerceIn(0, 255); custom.strokeWidth = sw
            val h = sw / 2; c.drawRoundRect(r.left + h, r.top + h, r.right - h, r.bottom - h, (radius - h).coerceAtLeast(0f), (radius - h).coerceAtLeast(0f), custom)
        }
        val hasImage = iconCache.draw(c, el, r, (255 * a.coerceAtLeast(0.55f)).toInt()) { postInvalidateOnAnimation() }
        if (!hasImage) {
            val label = el.label.ifBlank { el.actions.firstOrNull()?.describe() ?: "" }
            if (label.isNotEmpty()) drawFitted(c, label, r, 0xFFFFFFFF.toInt(), (255 * a.coerceAtLeast(0.55f)).toInt())
        }
    }

    /** Text centred in [r], shrunk to fit its width (emoji and long names included). */
    private fun drawFitted(c: Canvas, s: String, r: RectF, color: Int, alpha: Int, maxDp: Float = 14f) {
        val g = engine.geometry.density
        fit.color = color; fit.alpha = alpha.coerceIn(0, 255)
        fit.textSize = minOf(maxDp * g, r.height() * 0.5f).coerceAtLeast(6f * density)
        val w = fit.measureText(s); val room = r.width() * 0.88f
        if (w > room && w > 0f) fit.textSize = (fit.textSize * room / w).coerceAtLeast(6f * density)
        c.drawText(s, r.centerX(), r.centerY() - (fit.descent() + fit.ascent()) / 2, fit)
    }

    /** Frame-rate badge in one of five styles; colour shows how smooth the game runs. */
    private fun drawFps(c: Canvas, el: ControlElement, r: RectF, radius: Float) {
        val a = baseAlpha(el).coerceAtLeast(0.35f)
        val bg = el.colorArgb.toInt()
        fill.color = bg; fill.alpha = (Color.alpha(bg) * a).toInt().coerceIn(0, 255)
        if (fill.alpha > 0) c.drawRoundRect(r, radius, radius, fill)
        val sw = (el.strokeWidthDp ?: 0f) * engine.geometry.density; val sc = el.strokeArgb?.toInt()
        if (sw > 0f && sc != null) { custom.color = sc; custom.alpha = (Color.alpha(sc) * a).toInt(); custom.strokeWidth = sw; c.drawRoundRect(r, radius, radius, custom) }
        val f = fps
        val col = when { f < 0 -> 0xFFB8C2D1.toInt(); f >= 50 -> 0xFF4ADE80.toInt(); f >= 30 -> 0xFFFACC15.toInt(); else -> 0xFFF87171.toInt() }
        val n = if (f < 0) "--" else f.toString()
        val al = (255 * a).toInt()
        val unit = if (el.fpsShowUnit) " FPS" else ""
        val size = el.fpsTextSize.takeIf { it > 0f } ?: 14f
        when (el.fpsStyle ?: FpsStyle.CLASSIC) {
            FpsStyle.CLASSIC -> drawFitted(c, n + unit, r, col, al, size)
            FpsStyle.MINIMAL -> drawFitted(c, n, r, col, al, el.fpsTextSize.takeIf { it > 0f } ?: 18f)
            FpsStyle.STACKED -> {
                val top = RectF(r.left, r.top, r.right, r.top + r.height() * 0.62f); val bottom = RectF(r.left, r.top + r.height() * 0.55f, r.right, r.bottom - r.height() * 0.06f)
                drawFitted(c, n, top, col, al, el.fpsTextSize.takeIf { it > 0f } ?: 20f)
                if (el.fpsShowUnit) drawFitted(c, "FPS", bottom, 0xFFFFFFFF.toInt(), (al * 0.8f).toInt(), 9f)
            }
            FpsStyle.DETAILED -> {
                val ms = if (f > 0) "%.1f ms".format(1000f / f) else "-- ms"
                drawFitted(c, n + unit, RectF(r.left, r.top, r.right, r.centerY() + r.height() * 0.05f), col, al, size)
                drawFitted(c, ms, RectF(r.left, r.centerY(), r.right, r.bottom), 0xFFFFFFFF.toInt(), (al * 0.75f).toInt(), 10f)
            }
            FpsStyle.METER -> {
                drawFitted(c, n + unit, RectF(r.left, r.top, r.right, r.bottom - r.height() * 0.28f), col, al, size)
                val pad = r.width() * 0.14f; val bh = (r.height() * 0.1f).coerceAtLeast(2f * density); val by = r.bottom - r.height() * 0.2f
                fill.color = 0xFFFFFFFF.toInt(); fill.alpha = (al * 0.22f).toInt(); c.drawRoundRect(r.left + pad, by, r.right - pad, by + bh, bh / 2, bh / 2, fill)
                val frac = (if (f < 0) 0f else f / 120f).coerceIn(0f, 1f)
                fill.color = col; fill.alpha = al; c.drawRoundRect(r.left + pad, by, r.left + pad + (r.width() - 2 * pad) * frac, by + bh, bh / 2, bh / 2, fill)
            }
        }
    }

    /**
     * Floating CS Launcher X button: the launcher's own logo in a soft dark circle with a thin glass rim.
     * A normal tap opens the menu; the same touch can drag it anywhere on screen without holding first.
     * The dropped position is remembered across game launches.
     */
    private fun drawMenuHandle(c: Canvas) {
        handleRect(handleHit)
        val cx = handleHit.centerX()
        val cy = handleHit.centerY()
        val pressed = handlePointer >= 0
        val dragging = handleIsDragging
        val radius = handleSize / 2f
        val shown = radius * when { dragging -> 1.09f; pressed -> 1.04f; else -> 1f }

        // Soft drop shadow keeps the logo readable on bright game scenes.
        handleShadow.alpha = if (dragging) 120 else 80
        c.drawCircle(cx, cy + 2f * density, shown + 2f * density, handleShadow)

        // Warm accent halo only while the player is actually holding/moving it.
        if (pressed) {
            fill.color = 0xFFB7D7F2.toInt()
            fill.alpha = if (dragging) 60 else 34
            c.drawCircle(cx, cy, shown + 6f * density, fill)
        }

        // Dark circular body behind the logo (the PNG has a black field, the circle keeps it tidy).
        fill.color = 0xFF0A0C11.toInt(); fill.alpha = 244
        c.drawCircle(cx, cy, shown, fill)

        val logo = menuLogo
        if (logo != null) {
            c.save()
            logoClip.reset()
            logoClip.addCircle(cx, cy, shown - 1.5f * density, Path.Direction.CW)
            c.clipPath(logoClip)
            logoSrc.set(0, 0, logo.width, logo.height)
            logoDst.set(cx - shown, cy - shown, cx + shown, cy + shown)
            logoPaint.alpha = 255
            c.drawBitmap(logo, logoSrc, logoDst, logoPaint)
            c.restore()
        } else {
            // Defensive fallback if the drawable cannot be decoded.
            menuFallbackPaint.color = 0xFFF0F2F8.toInt(); menuFallbackPaint.alpha = 255; menuFallbackPaint.textSize = 15f * density
            c.drawText("CS", cx, cy - (menuFallbackPaint.descent() + menuFallbackPaint.ascent()) / 2f, menuFallbackPaint)
        }

        // Thin rim: white glass at rest, warm accent while interacting.
        stroke.color = if (pressed) 0xFFB7D7F2.toInt() else 0x66FFFFFF.toInt()
        stroke.strokeWidth = if (pressed) 2f * density else 1.3f * density
        c.drawCircle(cx, cy, shown, stroke)
    }

    private fun drawHud(c: Canvas, s: String) {
        val lines = s.split('\n'); val pad = 6f * density; val lh = hudText.textSize * 1.25f
        val w = lines.maxOf { hudText.measureText(it) } + 2 * pad; val h = lines.size * lh + 2 * pad - (lh - hudText.textSize)
        fill.color = 0xFF000000.toInt(); fill.alpha = 120; c.drawRect(8f * density, 8f * density, 8f * density + w, 8f * density + h, fill)
        lines.forEachIndexed { i, l -> c.drawText(l, 8f * density + pad, 8f * density + pad + hudText.textSize * 0.85f + i * lh, hudText) }
    }

    private fun drawCursor(c: Canvas) {
        if (!cursor.visible || (cursor.externalMouseActive && !drawPhysicalCursor)) return
        val s = cursor.settings; val size = s.sizeDp * density
        val x = cursor.x; val y = cursor.y
        fill.color = s.colorArgb.toInt(); fill.alpha = (s.opacity * 255).toInt()
        if (s.trail) cursor.trail.forEachIndexed { i, (tx, ty) -> fill.alpha = (s.opacity * 255 * (i + 1) / (cursor.trail.size + 1) / 3).toInt(); c.drawCircle(tx, ty, size * 0.15f, fill) }
        fill.alpha = (s.opacity * 255).toInt()
        val dyn = cursor.dynamicShape
        if (dyn != null) gameCursor.draw(c, dyn, x, y, size, s.colorArgb.toInt(), (s.opacity * 255).toInt())
        else when (s.shape) {
            CursorShape.ARROW -> gameCursor.draw(c, pro.cslauncher.core.controls.GameCursorShape.ARROW, x, y, size, s.colorArgb.toInt(), (s.opacity * 255).toInt())
            CursorShape.CIRCLE -> { c.drawCircle(x, y, size / 2, fill.apply { alpha = (alpha * 0.45f).toInt() }); stroke.color = s.colorArgb.toInt(); c.drawCircle(x, y, size / 2, stroke) }
            CursorShape.CROSSHAIR -> { stroke.color = s.colorArgb.toInt(); c.drawLine(x - size / 2, y, x + size / 2, y, stroke); c.drawLine(x, y - size / 2, x, y + size / 2, stroke) }
            CursorShape.DOT -> c.drawCircle(x, y, size * 0.18f, fill)
        }
        if (s.clickAnimation) cursor.clickAnimation(SystemClock.uptimeMillis())?.let { p ->
            stroke.color = s.colorArgb.toInt(); stroke.alpha = ((1 - p) * 200).toInt(); c.drawCircle(x, y, size * (0.3f + p * 0.7f), stroke)
            postInvalidateOnAnimation()   // only while the short ripple runs
        }
    }

    // ---- soft keyboard: committed text becomes GLFW char events, deletions become Backspace ----
    override fun onCheckIsTextEditor() = textEditorEnabled
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!textEditorEnabled) return null
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(t: CharSequence, newCursorPosition: Int): Boolean {
                // Some IMEs submit with a committed newline instead of performEditorAction/sendKeyEvent.
                val value = t.toString()
                val lineEnd = value.indexOfAny(charArrayOf('\n', '\r'))
                if (lineEnd < 0) textTarget.text(value) else {
                    if (lineEnd > 0) textTarget.text(value.substring(0, lineEnd))
                    tap(Glfw.KEY_ENTER); dismissKeyboard()
                }
                return true
            }
            override fun deleteSurroundingText(before: Int, after: Int): Boolean {
                repeat(before.coerceAtMost(64)) { tap(Glfw.KEY_BACKSPACE) }; return true
            }
            override fun performEditorAction(actionCode: Int): Boolean { tap(Glfw.KEY_ENTER); dismissKeyboard(); return true }
            override fun sendKeyEvent(event: KeyEvent): Boolean {
                val k = AndroidKeyMap.toGlfw(event.keyCode) ?: return super.sendKeyEvent(event)
                textTarget.key(k, event.action == KeyEvent.ACTION_DOWN)
                if (k == Glfw.KEY_ENTER && event.action == KeyEvent.ACTION_UP) dismissKeyboard()
                return true
            }
            private fun tap(k: Int) { textTarget.key(k, true); textTarget.key(k, false) }
        }
    }
}

/** Receives the soft keyboard's output from [TouchOverlayView]. */
interface OverlayTextTarget {
    fun text(s: String)
    fun key(glfwKey: Int, down: Boolean)
}

/** The Java game: GLFW char and key events. */
object GlfwTextTarget : OverlayTextTarget {
    override fun text(s: String) = s.codePoints().forEach { NativeBridge.sendChar(it, 0) }
    override fun key(glfwKey: Int, down: Boolean) = NativeBridge.sendKey(glfwKey, glfwKey, if (down) Glfw.PRESS else Glfw.RELEASE, 0)
}
