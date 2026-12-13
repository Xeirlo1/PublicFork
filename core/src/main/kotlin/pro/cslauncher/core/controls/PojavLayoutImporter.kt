package pro.cslauncher.core.controls

import kotlinx.serialization.json.*

/** Result of reading a layout file: the layout plus human-readable notes about anything that was adapted. */
data class ImportReport(val layout: ControlLayout, val warnings: List<String>, val sourceFormat: String?)

/**
 * Reads control layouts in the JSON format used by the Pojav launcher family (PojavLauncher, MojoLauncher, Amethyst
 * and their forks): `{"version", "scaledAt", "mControlDataList", "mDrawerDataList", "mJoystickDataList"}`.
 *
 * Written from the public file format, not from those launchers' code. Every layout version 1–9 is accepted:
 *  - v1: absolute x/y, a single GLFW key plus holdShift/holdCtrl/holdAlt, `transparency`, `isRound`
 *  - v2: x/y become screen fractions; stroke width is a percentage of the button size
 *  - v3–v5: stroke width still a percentage
 *  - v6–v7: joysticks may be non-square (height adjusted like the original converter)
 *  - v≤8: key codes are GLFW; v9: key codes are Android KeyEvent codes
 * Fork extensions are supported too: -11 FPS badge (`fpsStyle`), -12 chat command (`command`, `commandAutoSlash`).
 * Sizes are divided by `scaledAt` so a layout looks the same at our default controls size as it did when it was saved.
 */
object PojavLayoutImporter {
    const val MAX_VERSION = 9

    // Special "key codes" of the format.
    const val KEYBOARD = -1; const val TOGGLE_CONTROLS = -2; const val MOUSE_PRIMARY = -3; const val MOUSE_SECONDARY = -4
    const val VIRTUAL_MOUSE = -5; const val MOUSE_MIDDLE = -6; const val SCROLL_UP = -7; const val SCROLL_DOWN = -8
    const val MENU = -9; const val KEYBOARD_PAN = -10; const val FPS = -11; const val COMMAND = -12

    private const val DEFAULT_BG = 0x4D000000L
    private const val DEFAULT_STROKE = 0xFFFFFFFFL

    fun isPojavLayout(root: JsonObject): Boolean = root["mControlDataList"] is JsonArray

    /** A reference screen used only to derive fallback normalised positions (editor + validation); runtime uses the real one. */
    private val reference = Geometry(2400, 1080, 2.75f)

    fun import(root: JsonObject, id: String, name: String): ImportReport {
        val notes = LinkedHashSet<String>()
        val hasVersion = root.containsKey("version")
        var version = if (hasVersion) root.num("version")?.toInt() ?: 1 else 1
        if (version > MAX_VERSION) { notes += "Layout version $version is newer than 9; read as version 9"; version = MAX_VERSION }
        if (version < 1) version = 1
        val scaledAt = (root.num("scaledAt") ?: 100.0).toFloat().let { if (it in 10f..1000f) it else 100f }
        val ctx = Ctx(version, scaledAt, notes)

        val out = ArrayList<ControlElement>()
        root.arr("mControlDataList").forEachIndexed { i, el ->
            (el as? JsonObject)?.let { o -> button(o, "b${i + 1}", ctx)?.let(out::add) } ?: notes.add("Skipped a malformed button")
        }
        root.arr("mDrawerDataList").forEachIndexed { i, el ->
            val o = el as? JsonObject ?: return@forEachIndexed run { notes += "Skipped a malformed drawer" }
            val props = o["properties"] as? JsonObject ?: return@forEachIndexed run { notes += "Skipped a drawer without properties" }
            val orientation = parseOrientation(o["orientation"])
            val drawerId = "d${i + 1}"
            val drawer = button(props, drawerId, ctx, forceButton = true)?.copy(drawer = DrawerConfig(orientation)) ?: return@forEachIndexed
            out += drawer
            o.arr("buttonProperties").forEachIndexed { j, c ->
                val child = (c as? JsonObject)?.let { button(it, "${drawerId}c${j + 1}", ctx) } ?: return@forEachIndexed
                out += if (orientation == DrawerOrientation.FREE) child.copy(parentId = drawerId)
                       else child.copy(parentId = drawerId, widthDp = drawer.widthDp, heightDp = drawer.heightDp)
            }
        }
        root.arr("mJoystickDataList").forEachIndexed { i, el ->
            (el as? JsonObject)?.let { o -> joystick(o, "j${i + 1}", ctx)?.let(out::add) } ?: notes.add("Skipped a malformed joystick")
        }
        if (out.size > ControlLayoutCodec.MAX_ELEMENTS_PER_MODE) {
            notes += "Only the first ${ControlLayoutCodec.MAX_ELEMENTS_PER_MODE} of ${out.size} controls were kept"
            out.subList(ControlLayoutCodec.MAX_ELEMENTS_PER_MODE, out.size).clear()
        }
        // A drawer child whose drawer was truncated away becomes a normal control.
        val ids = out.map { it.id }.toSet()
        val fixed = out.map { if (it.parentId != null && it.parentId !in ids) it.copy(parentId = null) else it }
        val layout = ControlLayout(id = id, name = name.take(48).ifBlank { "Imported layout" }, modes = mapOf("game" to fixed), defaultMode = "game", autoModes = false)
        return ImportReport(layout, notes.toList(), "Pojav/Mojo layout v$version")
    }

    private class Ctx(val version: Int, val scaledAt: Float, val notes: MutableSet<String>)

    private fun button(o: JsonObject, id: String, c: Ctx, forceButton: Boolean = false): ControlElement? {
        val name = o.str("name").orEmpty()
        val keys = keycodes(o, c)
        val dims = size(o, c, id)
        var (dx, dy) = position(o, c)
        val opacity = if (c.version == 1 && o.containsKey("transparency")) ((100.0 - (o.num("transparency") ?: 0.0)) / 100.0).toFloat()
                      else (o.num("opacity") ?: 1.0).toFloat()
        val bg = if (c.version == 1) DEFAULT_BG else argb(o["bgColor"]) ?: DEFAULT_BG
        val strokeColor = if (c.version == 1) DEFAULT_STROKE else argb(o["strokeColor"]) ?: DEFAULT_STROKE
        var strokeW = if (c.version == 1) 0f else (o.num("strokeWidth") ?: 0.0).toFloat()
        if (c.version in 2..5) strokeW = maxOf(dims.first, dims.second) / 2f * (strokeW / 100f)   // % of size → dp
        else strokeW *= c.scaledAt / 100f
        val cornerPct = if (c.version == 1) (if (o.bool("isRound") == true) 35f else 0f) else (o.num("cornerRadius") ?: 0.0).toFloat()
        val inGame = o.bool("displayInGame") ?: true; val inMenu = o.bool("displayInMenu") ?: true
        o.str("bitmapTag")?.takeIf { it.isNotBlank() }?.let { c.notes += "Legacy bitmapTag images are not supported; use CS Plus customIcon or iconType assets" }
        val customIcon = o.str("customIcon")?.takeIf { it.startsWith("data:image/") && it.length <= 6 * 1024 * 1024 }
        if (o.str("customIcon") != null && customIcon == null) c.notes += "A custom image was skipped because it was invalid or too large"
        val iconType = (o.num("iconType") ?: 0.0).toInt().coerceIn(0, 2)
        val iconPath = o.str("iconPath")?.takeIf { it.length <= 2048 }
        val atlasSource = o.str("atlasSource")?.takeIf { Regex("^[A-Za-z0-9_.-]{1,64}$").matches(it) }
        val atlasRect = o.arr("atlasRect").mapNotNull { (it as? JsonPrimitive)?.intOrNull }.takeIf { it.size == 4 }
        if (iconType == 1 && iconPath == null) c.notes += "An external button image has no usable file path"
        if (iconType == 2 && (atlasSource == null || atlasRect == null)) c.notes += "A Minecraft atlas image is missing its source or rectangle"

        val actions = ArrayList<InputAction>()
        var kind = ElementKind.BUTTON
        var fps: FpsStyle? = null
        var oneShot = false
        for (k in keys) when (k) {
            KEYBOARD, KEYBOARD_PAN -> { actions += InputAction.ShowKeyboard; oneShot = true }
            TOGGLE_CONTROLS -> { actions += InputAction.ToggleOverlay; oneShot = true }
            MOUSE_PRIMARY -> actions += InputAction.Mouse(Glfw.MOUSE_LEFT)
            MOUSE_SECONDARY -> actions += InputAction.Mouse(Glfw.MOUSE_RIGHT)
            MOUSE_MIDDLE -> actions += InputAction.Mouse(Glfw.MOUSE_MIDDLE)
            VIRTUAL_MOUSE -> { actions += InputAction.ToggleVirtualMouse; oneShot = true }
            SCROLL_UP -> { actions += InputAction.Scroll(-1f); oneShot = true }      // the format's "scroll up" sends -1
            SCROLL_DOWN -> { actions += InputAction.Scroll(1f); oneShot = true }
            MENU -> { actions += InputAction.LauncherMenu; oneShot = true }
            FPS -> if (!forceButton) { kind = ElementKind.FPS; fps = FpsStyle.entries[((o.num("fpsStyle") ?: 0.0).toInt()).coerceIn(0, FpsStyle.entries.size - 1)] }
            COMMAND -> {
                val text = o.str("command").orEmpty().take(CommandScript.MAX_TEXT)
                if (CommandScript.lines(text, true).isEmpty()) c.notes += "A command button has no command text"
                actions += InputAction.Command(text, o.bool("commandAutoSlash") ?: true); oneShot = true
            }
            else -> if (k > 0) actions += InputAction.Key(k) else c.notes += "Unknown special button code $k was ignored"
        }
        if (kind == ElementKind.FPS) actions.clear()
        val label = name.let { if (it.length > 24) { c.notes += "Long button names were shortened to 24 characters"; it.take(24) } else it }
        val toggle = o.bool("isToggle") == true
        val behavior = when {
            toggle && actions.any { it is InputAction.Key || it is InputAction.Mouse } -> ButtonBehavior.TOGGLE
            oneShot && actions.none { it is InputAction.Key || it is InputAction.Mouse } -> ButtonBehavior.TAP
            else -> ButtonBehavior.HOLD
        }
        val el = ControlElement(
            id = id, kind = kind, label = label, x = 0.5f, y = 0.5f,
            widthDp = dims.first, heightDp = dims.second,
            opacity = opacity.coerceIn(0f, 1f),
            cornerRadius = (cornerPct / 200f).coerceIn(0f, 0.5f),
            colorArgb = bg, actions = actions, behavior = behavior,
            visibility = when { inGame && inMenu -> Visibility.ALWAYS; inGame -> Visibility.IN_GAME; inMenu -> Visibility.IN_MENU; else -> Visibility.HIDDEN },
            swipeable = o.bool("isSwipeable") == true,
            dynamicX = dx, dynamicY = dy,
            strokeArgb = if (strokeW > 0f) strokeColor else null, strokeWidthDp = strokeW.coerceIn(0f, 32f),
            passThrough = o.bool("passThruEnabled") == true,
            fpsStyle = fps,
            customIcon = customIcon,
            iconType = iconType,
            iconPath = iconPath,
            atlasSource = atlasSource,
            atlasRect = atlasRect,
            iconTint = argb(o["iconTint"]),
            fpsTextSize = (o.num("fpsTextSize") ?: 0.0).toFloat().coerceIn(0f, 96f),
            fpsShowUnit = o.bool("fpsShowUnit") ?: true,
        )
        return withFallbackCentre(el, c)
    }

    private fun joystick(o: JsonObject, id: String, c: Ctx): ControlElement? {
        var o2 = o
        // v6/v7 joysticks could be taller than wide: make them square and keep the visual position (original converter rule).
        if (c.version in 6..7) {
            val w = (o.num("width") ?: 50.0); val h = (o.num("height") ?: 50.0)
            if (h > w && w > 0) {
                val ratio = h / w
                val dx = o.str("dynamicX")?.replace("\${height}", "($ratio * \${height})")
                val dy = o.str("dynamicY")?.let { it.replace("\${height}", "($ratio * \${height})") + " + (${ratio - 1} * \${height})" }
                o2 = JsonObject(o + mapOf("height" to JsonPrimitive(w)) + listOfNotNull(dx?.let { "dynamicX" to JsonPrimitive(it) }, dy?.let { "dynamicY" to JsonPrimitive(it) }))
            }
        }
        val base = button(JsonObject(o2 + ("keycodes" to JsonArray(emptyList()))), id, c) ?: return null
        val absolute = o.bool("absolute") == true
        val forwardLock = o.bool("forwardLock") == true
        val side = maxOf(base.widthDp, base.heightDp)
        return base.copy(
            kind = ElementKind.JOYSTICK, actions = emptyList(), behavior = ButtonBehavior.HOLD, label = "",
            widthDp = side, heightDp = side,
            joystick = JoystickConfig(floating = !absolute, sprintThreshold = if (forwardLock) 0.94f else 0f, forwardLock = forwardLock),
        )
    }

    /** Raw key codes → GLFW keys or the format's negative specials. */
    private fun keycodes(o: JsonObject, c: Ctx): List<Int> {
        if (c.version == 1) {
            val out = ArrayList<Int>()
            if (o.bool("holdShift") == true) out += Glfw.KEY_LEFT_SHIFT
            if (o.bool("holdCtrl") == true) out += Glfw.KEY_LEFT_CONTROL
            if (o.bool("holdAlt") == true) out += Glfw.KEY_LEFT_ALT
            o.num("keycode")?.toInt()?.let { if (it != 0) out += it }
            return out.map { glfwOrSpecial(it, android = false, c) }.filter { it != 0 }
        }
        val raw = (o["keycodes"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toInt() }.orEmpty()
        if (raw.size > 4) c.notes += "Only the first four keys of a button are used"
        return raw.take(4).filter { it != 0 }.map { glfwOrSpecial(it, android = c.version >= 9, c) }.filter { it != 0 }.distinct()
    }

    private fun glfwOrSpecial(k: Int, android: Boolean, c: Ctx): Int = when {
        k < 0 -> k
        !android -> if (Glfw.isValidKey(k)) k else { c.notes += "Unsupported key code $k was ignored"; 0 }
        else -> AndroidKeyMap.toGlfw(k) ?: run { c.notes += "Android key code $k has no PC equivalent and was ignored"; 0 }
    }

    private fun size(o: JsonObject, c: Ctx, id: String): Pair<Float, Float> {
        val f = 100f / c.scaledAt
        fun one(v: Double?): Float {
            val dp = ((v ?: 50.0).toFloat()) * f
            val clamped = dp.coerceIn(ControlLayoutCodec.MIN_SIZE_DP, ControlLayoutCodec.MAX_SIZE_DP)
            if (clamped != dp) c.notes += "Some controls were resized into the supported ${ControlLayoutCodec.MIN_SIZE_DP.toInt()}–${ControlLayoutCodec.MAX_SIZE_DP.toInt()} dp range"
            return clamped
        }
        return one(o.num("width")) to one(o.num("height"))
    }

    /** Dynamic position strings; v1/v2 absolute x/y pixels become constant expressions (same result as the original). */
    private fun position(o: JsonObject, c: Ctx): Pair<String?, String?> {
        var dx = o.str("dynamicX")?.takeIf { it.isNotBlank() }
        var dy = o.str("dynamicY")?.takeIf { it.isNotBlank() }
        if (dx == null) dx = o.num("x")?.let { trimNum(it) }
        if (dy == null) dy = o.num("y")?.let { trimNum(it) }
        if (dx == null) dx = "100"; if (dy == null) dy = "100"   // the format's defaults
        return dx to dy
    }

    /** Fills normalised x/y from the expressions on a reference screen; drops expressions that cannot be evaluated. */
    private fun withFallbackCentre(e: ControlElement, c: Ctx): ControlElement {
        val good = try {
            listOf(e.dynamicX!!, e.dynamicY!!).all { (Expr.variables(it) - LayoutResolver.VARIABLES).isEmpty() }
        } catch (_: Exception) { false }
        if (!good) { c.notes += "A control had an invalid position formula and was centred"; return e.copy(dynamicX = null, dynamicY = null) }
        val r = LayoutResolver.dynamicRect(e, reference) ?: run { c.notes += "A control had an invalid position formula and was centred"; return e.copy(dynamicX = null, dynamicY = null) }
        val (nx, ny) = reference.normalised(r.cx, r.cy)
        return e.copy(x = nx, y = ny)
    }

    private fun parseOrientation(e: JsonElement?): DrawerOrientation {
        val p = e as? JsonPrimitive ?: return DrawerOrientation.DOWN
        p.intOrNull?.let { return when (it) { 0 -> DrawerOrientation.DOWN; 1 -> DrawerOrientation.LEFT; 2 -> DrawerOrientation.UP; 3 -> DrawerOrientation.RIGHT; else -> DrawerOrientation.FREE } }
        return DrawerOrientation.entries.firstOrNull { it.name.equals(p.content, ignoreCase = true) } ?: DrawerOrientation.DOWN
    }

    /** Colours are stored as signed 32-bit ARGB ints (Java). */
    private fun argb(e: JsonElement?): Long? = (e as? JsonPrimitive)?.let { p -> p.longOrNull ?: p.doubleOrNull?.toLong() }?.let { it and 0xFFFFFFFFL }

    private fun trimNum(d: Double): String = if (d == Math.floor(d) && kotlin.math.abs(d) < 1e9) d.toLong().toString() else d.toString()

    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()
}
