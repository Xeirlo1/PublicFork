package pro.cslauncher.core.controls

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import pro.cslauncher.core.util.*

@Serializable sealed class InputAction {
    @Serializable @SerialName("key") data class Key(val key: Int) : InputAction()
    @Serializable @SerialName("mouse") data class Mouse(val button: Int) : InputAction()
    @Serializable @SerialName("scroll") data class Scroll(val dy: Float) : InputAction()
    @Serializable @SerialName("mode") data class SwitchMode(val mode: String) : InputAction()
    @Serializable @SerialName("keyboard") data object ShowKeyboard : InputAction()
    @Serializable @SerialName("toggle_overlay") data object ToggleOverlay : InputAction()
    @Serializable @SerialName("record") data object ToggleRecording : InputAction()
    @Serializable @SerialName("menu") data object LauncherMenu : InputAction()
    /** Switches menus between direct touch and the virtual mouse (touchpad-style pointer). */
    @Serializable @SerialName("virtual_mouse") data object ToggleVirtualMouse : InputAction()
    /**
     * Types chat commands: each non-blank line (lines starting with '#' are comments) is sent as
     * T → text → Enter. With [autoSlash] a leading "/" is added when missing.
     */
    @Serializable @SerialName("command") data class Command(val text: String, val autoSlash: Boolean = true) : InputAction()

    fun describe(): String = when (this) {
        is Key -> Glfw.names[key] ?: "Key $key"
        is Mouse -> when (button) { 0 -> "Left click"; 1 -> "Right click"; 2 -> "Middle click"; else -> "Mouse $button" }
        is Scroll -> if (dy > 0) "Scroll up" else "Scroll down"
        is SwitchMode -> "Mode: $mode"
        ShowKeyboard -> "Keyboard"; ToggleOverlay -> "Hide controls"; ToggleRecording -> "Record"; LauncherMenu -> "Menu"; ToggleVirtualMouse -> "Virtual mouse"
        is Command -> CommandScript.lines(text, autoSlash).firstOrNull()?.let { if (it.length > 18) it.take(17) + "…" else it } ?: "Command"
    }
}

/** FPS is a read-only frame-rate badge (touches pass through it). */
@Serializable enum class ElementKind { BUTTON, JOYSTICK, TOUCHPAD, FPS }
@Serializable enum class ButtonBehavior { HOLD, TOGGLE, TAP, DOUBLE_TAP, REPEAT }
/** HIDDEN: kept in the layout but never shown (imported controls with both "show in game" and "show in menu" off). */
@Serializable enum class Visibility { ALWAYS, IN_GAME, IN_MENU, HIDDEN }
@Serializable enum class JoystickRole { MOVEMENT, LOOK }

@Serializable data class JoystickConfig(
    val role: JoystickRole = JoystickRole.MOVEMENT,
    val deadZone: Float = 0.18f, val sensitivity: Float = 1f, val floating: Boolean = false,
    val sprintThreshold: Float = 0.94f,   // 0 disables auto-sprint at full deflection
    /** Push forward to latch W + sprint after release; touch the stick again or pull back to stop. */
    val forwardLock: Boolean = false,
    val showIndicator: Boolean = true,
    val forward: Int = Glfw.KEY_W, val back: Int = Glfw.KEY_S, val left: Int = Glfw.KEY_A, val right: Int = Glfw.KEY_D,
    val sprintKey: Int = Glfw.KEY_LEFT_CONTROL,
)

@Serializable data class TouchpadConfig(val sensitivity: Float = 1f, val tapToClick: Boolean = true)

/** Where a drawer lays out its children: next to it in one direction, or FREE (children keep their own positions). */
@Serializable enum class DrawerOrientation { DOWN, LEFT, UP, RIGHT, FREE }
@Serializable data class DrawerConfig(val orientation: DrawerOrientation = DrawerOrientation.DOWN)

/** Frame-rate badge styles (same five looks as the Pojav-family "FPS" button). */
@Serializable enum class FpsStyle { CLASSIC, STACKED, MINIMAL, DETAILED, METER }

@Serializable data class ControlElement(
    val id: String,
    val kind: ElementKind = ElementKind.BUTTON,
    val label: String = "",
    val icon: String? = null,
    val x: Float, val y: Float,                    // centre, normalised to the safe area (0..1)
    val widthDp: Float = 56f, val heightDp: Float = 56f,
    val opacity: Float = 0.55f,
    val cornerRadius: Float = 0.3f,                // fraction of the smaller side
    val colorArgb: Long = 0xFF1E1E26,
    val actions: List<InputAction> = emptyList(),
    val behavior: ButtonBehavior = ButtonBehavior.HOLD,
    val repeatDelayMs: Int = 350, val repeatIntervalMs: Int = 70, val doubleTapMs: Int = 300,
    val visibility: Visibility = Visibility.ALWAYS,
    val swipeable: Boolean = false,
    val requiresModifier: Int? = null,
    val joystick: JoystickConfig? = null,
    val touchpad: TouchpadConfig? = null,
    // ---- format 2 (all optional; format-1 layouts decode unchanged) ----
    /** Top-left position as an expression in pixels (see [Expr]); overrides [x]/[y] when both are set. */
    val dynamicX: String? = null, val dynamicY: String? = null,
    /** Outline colour/width; null keeps the theme outline. */
    val strokeArgb: Long? = null, val strokeWidthDp: Float? = null,
    /** Touches also drive the camera (drag to look while holding the button). */
    val passThrough: Boolean = false,
    /** This button is a drawer: tapping it shows/hides the controls whose [parentId] is this id. */
    val drawer: DrawerConfig? = null,
    /** Child of the drawer with this id; hidden until the drawer is opened. */
    val parentId: String? = null,
    val fpsStyle: FpsStyle? = null,
    /** CS Plus foreground image: a data URI, external file, or Minecraft GUI atlas sprite. */
    val customIcon: String? = null,
    val iconType: Int = 0,
    val iconPath: String? = null,
    val atlasSource: String? = null,
    val atlasRect: List<Int>? = null,
    val iconTint: Long? = null,
    val fpsTextSize: Float = 0f,
    val fpsShowUnit: Boolean = true,
) {
    val isDynamic get() = !dynamicX.isNullOrBlank() && !dynamicY.isNullOrBlank()
    /** Controls that stay on screen while the overlay is hidden, so it can always be brought back. */
    val survivesHide get() = actions.any { it == InputAction.ToggleOverlay || it == InputAction.ToggleVirtualMouse }
}

@Serializable data class ControlLayout(
    val formatVersion: Int = ControlLayoutCodec.FORMAT,
    val id: String,
    val name: String,
    val modes: Map<String, List<ControlElement>>,
    val defaultMode: String = "game",
    val autoModes: Boolean = true,                 // switch to "inventory" mode while the game shows a cursor
) {
    fun elements(mode: String) = modes[mode] ?: modes[defaultMode].orEmpty()
}

class LayoutValidationException(val problems: List<String>) : Exception(problems.joinToString("; "))

/** Versioned, documented layout format (see docs/CONTROL_LAYOUT_FORMAT.md). Imports are validated before use. */
object ControlLayoutCodec {
    const val FORMAT = 2
    const val MAX_ELEMENTS_PER_MODE = 200
    const val MIN_SIZE_DP = 8f
    const val MAX_SIZE_DP = 640f

    fun encode(l: ControlLayout): String = CsJson.encodeToString(ControlLayout.serializer(), l)

    fun decode(text: String): ControlLayout = decodeWithReport(text).layout

    /** Our own format, or a Pojav-family layout (detected by its `mControlDataList`), converted with import notes. */
    fun decodeWithReport(text: String, idForImport: String = "imported", nameForImport: String = "Imported layout"): ImportReport {
        val root = parseJsonObject(text, "Control layout")
        if (PojavLayoutImporter.isPojavLayout(root)) {
            val r = PojavLayoutImporter.import(root, idForImport, nameForImport)
            val p = validate(r.layout)
            if (p.isNotEmpty()) throw LayoutValidationException(p)
            return r
        }
        return ImportReport(decodeOwn(root), emptyList(), null)
    }

    private fun decodeOwn(root: JsonObject): ControlLayout {
        val v = root.int("formatVersion") ?: throw LayoutValidationException(listOf("Missing formatVersion (not a CS Launcher X or Pojav/Mojo layout)"))
        if (v > FORMAT) throw LayoutValidationException(listOf("Layout format $v is newer than supported ($FORMAT)"))
        val layout = try { CsJson.decodeFromJsonElement(ControlLayout.serializer(), root) }
                     catch (e: Exception) { throw LayoutValidationException(listOf("Malformed layout: ${e.message?.take(200)}")) }
        val p = validate(layout)
        if (p.isNotEmpty()) throw LayoutValidationException(p)
        return layout
    }

    fun validate(l: ControlLayout): List<String> = buildList {
        if (l.name.isBlank() || l.name.length > 48) add("Layout name must be 1-48 characters")
        if (l.modes.isEmpty()) add("Layout has no modes")
        if (l.defaultMode !in l.modes) add("Default mode '${l.defaultMode}' does not exist")
        for ((mode, els) in l.modes) {
            if (!Regex("^[a-z0-9_-]{1,24}$").matches(mode)) add("Invalid mode name '$mode'")
            if (els.size > MAX_ELEMENTS_PER_MODE) add("Mode '$mode' has more than $MAX_ELEMENTS_PER_MODE controls")
            els.groupBy { it.id }.filter { it.value.size > 1 }.keys.forEach { add("Duplicate control id '$it' in '$mode'") }
            val byId = els.associateBy { it.id }
            for (e in els) {
                if (e.x !in 0f..1f || e.y !in 0f..1f) add("${e.id}: position outside the screen")
                if (e.widthDp !in MIN_SIZE_DP..MAX_SIZE_DP || e.heightDp !in MIN_SIZE_DP..MAX_SIZE_DP) add("${e.id}: size out of range")
                for (d in listOfNotNull(e.dynamicX, e.dynamicY)) {
                    try { (Expr.variables(d) - LayoutResolver.VARIABLES).forEach { add("${e.id}: unknown variable \${$it} in position") } }
                    catch (ex: Expr.ExprException) { add("${e.id}: bad position expression (${ex.message})") }
                }
                e.strokeWidthDp?.let { if (it !in 0f..32f) add("${e.id}: outline width out of range") }
                e.parentId?.let { pid -> if (byId[pid]?.drawer == null) add("${e.id}: parent drawer '$pid' not found") }
                if (e.drawer != null && e.parentId != null) add("${e.id}: a drawer cannot be inside another drawer")
                if (e.opacity !in 0f..1f) add("${e.id}: opacity out of range")
                if (e.label.length > 24) add("${e.id}: label too long")
                if (e.customIcon != null && (!e.customIcon.startsWith("data:image/") || e.customIcon.length > 6 * 1024 * 1024)) add("${e.id}: invalid or oversized custom image")
                if (e.iconType !in 0..2) add("${e.id}: unsupported icon type")
                if (e.iconPath != null && e.iconPath.length > 2048) add("${e.id}: icon path too long")
                if (e.atlasSource != null && !Regex("^[A-Za-z0-9_.-]{1,64}$").matches(e.atlasSource)) add("${e.id}: invalid atlas source")
                if (e.atlasRect != null && (e.atlasRect.size != 4 || e.atlasRect[0] < 0 || e.atlasRect[1] < 0 || e.atlasRect[2] <= 0 || e.atlasRect[3] <= 0)) add("${e.id}: invalid atlas rectangle")
                if (e.fpsTextSize !in 0f..96f) add("${e.id}: FPS text size out of range")
                if (e.kind == ElementKind.JOYSTICK && e.joystick == null) add("${e.id}: joystick without configuration")
                e.joystick?.let { j -> if (j.deadZone !in 0f..0.9f) add("${e.id}: dead zone out of range"); listOf(j.forward, j.back, j.left, j.right).filterNot(Glfw::isValidKey).forEach { add("${e.id}: invalid key $it") } }
                e.requiresModifier?.let { if (!Glfw.isValidKey(it)) add("${e.id}: invalid modifier key") }
                for (a in e.actions) when (a) {
                    is InputAction.Key -> if (!Glfw.isValidKey(a.key)) add("${e.id}: invalid key code ${a.key}")
                    is InputAction.Mouse -> if (!Glfw.isValidMouse(a.button)) add("${e.id}: invalid mouse button ${a.button}")
                    is InputAction.SwitchMode -> if (a.mode !in l.modes) add("${e.id}: switches to unknown mode '${a.mode}'")
                    is InputAction.Scroll -> if (a.dy == 0f || a.dy !in -10f..10f) add("${e.id}: invalid scroll amount")
                    is InputAction.Command -> if (a.text.length > CommandScript.MAX_TEXT) add("${e.id}: command text too long")
                    else -> {}
                }
            }
        }
    }
}

/** Built-in layouts. Positions are normalised; sizes in dp so they scale with density. */
object DefaultLayouts {
    private fun key(id: String, label: String, x: Float, y: Float, k: Int, w: Float = 52f, h: Float = 52f, b: ButtonBehavior = ButtonBehavior.HOLD, vis: Visibility = Visibility.ALWAYS, swipe: Boolean = false) =
        ControlElement(id, ElementKind.BUTTON, label, null, x, y, w, h, actions = listOf(InputAction.Key(k)), behavior = b, visibility = vis, swipeable = swipe)
    private fun mouse(id: String, label: String, x: Float, y: Float, btn: Int, w: Float = 56f) =
        ControlElement(id, ElementKind.BUTTON, label, null, x, y, w, w, actions = listOf(InputAction.Mouse(btn)), visibility = Visibility.IN_GAME)
    private fun hotbar(y: Float = 0.955f): List<ControlElement> = (1..9).map { i ->
        ControlElement("hotbar$i", ElementKind.BUTTON, "", null, 0.5f + (i - 5) * 0.046f, y, 40f, 40f, opacity = 0.0f,
            actions = listOf(InputAction.Key(Glfw.KEY_0 + i)), behavior = ButtonBehavior.TAP, visibility = Visibility.IN_GAME, swipeable = true)
    }
    private fun joystick(x: Float = 0.14f, y: Float = 0.72f, floating: Boolean = false, size: Float = 150f) =
        ControlElement("move", ElementKind.JOYSTICK, "", null, x, y, size, size, opacity = 0.5f, visibility = Visibility.IN_GAME,
            joystick = JoystickConfig(floating = floating))
    private val menuRow = listOf(
        key("esc", "Esc", 0.04f, 0.07f, Glfw.KEY_ESCAPE, 46f, 36f, ButtonBehavior.TAP),
        key("chat", "T", 0.10f, 0.07f, Glfw.KEY_T, 40f, 36f, ButtonBehavior.TAP, Visibility.IN_GAME),
        key("perspective", "F5", 0.16f, 0.07f, Glfw.KEY_F5, 40f, 36f, ButtonBehavior.TAP, Visibility.IN_GAME),
        key("debug", "F3", 0.22f, 0.07f, Glfw.KEY_F3, 40f, 36f, ButtonBehavior.TAP, Visibility.IN_GAME),
        ControlElement("keyboard", ElementKind.BUTTON, "⌨", null, 0.96f, 0.07f, 40f, 36f, actions = listOf(InputAction.ShowKeyboard), behavior = ButtonBehavior.TAP),
        ControlElement("menu", ElementKind.BUTTON, "☰", null, 0.90f, 0.07f, 40f, 36f, actions = listOf(InputAction.LauncherMenu), behavior = ButtonBehavior.TAP),
    )
    private val gameButtons = listOf(
        key("jump", "Jump", 0.89f, 0.72f, Glfw.KEY_SPACE, 64f, 64f, vis = Visibility.IN_GAME),
        key("sneak", "Sneak", 0.14f, 0.40f, Glfw.KEY_LEFT_SHIFT, 52f, 44f, ButtonBehavior.TOGGLE, Visibility.IN_GAME),
        key("inventory", "Inv", 0.79f, 0.88f, Glfw.KEY_E, 46f, 40f, ButtonBehavior.TAP, Visibility.IN_GAME),
        key("drop", "Q", 0.72f, 0.88f, Glfw.KEY_Q, 40f, 40f, ButtonBehavior.TAP, Visibility.IN_GAME),
        key("swap", "F", 0.86f, 0.88f, Glfw.KEY_F, 40f, 40f, ButtonBehavior.TAP, Visibility.IN_GAME),
        mouse("attack", "⚔", 0.80f, 0.60f, Glfw.MOUSE_LEFT), mouse("use", "✋", 0.80f, 0.42f, Glfw.MOUSE_RIGHT),
    )
    private val inventoryMode = listOf(
        key("inv_close", "Close", 0.92f, 0.10f, Glfw.KEY_E, 56f, 40f, ButtonBehavior.TAP),
        key("inv_shift", "Shift", 0.06f, 0.75f, Glfw.KEY_LEFT_SHIFT, 56f, 44f, ButtonBehavior.HOLD),
        key("inv_esc", "Esc", 0.06f, 0.10f, Glfw.KEY_ESCAPE, 46f, 36f, ButtonBehavior.TAP),
        ControlElement("inv_keyboard", ElementKind.BUTTON, "⌨", null, 0.06f, 0.30f, 44f, 40f, actions = listOf(InputAction.ShowKeyboard), behavior = ButtonBehavior.TAP),
        ControlElement("inv_scroll_up", ElementKind.BUTTON, "▲", null, 0.94f, 0.45f, 44f, 40f, actions = listOf(InputAction.Scroll(1f)), behavior = ButtonBehavior.REPEAT),
        ControlElement("inv_scroll_down", ElementKind.BUTTON, "▼", null, 0.94f, 0.60f, 44f, 40f, actions = listOf(InputAction.Scroll(-1f)), behavior = ButtonBehavior.REPEAT),
        ControlElement("inv_mouse", ElementKind.BUTTON, "Mouse", null, 0.06f, 0.52f, 56f, 40f, actions = listOf(InputAction.ToggleVirtualMouse), behavior = ButtonBehavior.TAP),
        ControlElement("inv_menu", ElementKind.BUTTON, "☰", null, 0.80f, 0.10f, 40f, 36f, actions = listOf(InputAction.LauncherMenu), behavior = ButtonBehavior.TAP),
    )
    private val chatMode = listOf(
        ControlElement("chat_keyboard", ElementKind.BUTTON, "⌨ Type", null, 0.5f, 0.12f, 96f, 40f, actions = listOf(InputAction.ShowKeyboard), behavior = ButtonBehavior.TAP),
        key("chat_send", "Send", 0.90f, 0.12f, Glfw.KEY_ENTER, 64f, 40f, ButtonBehavior.TAP),
        key("chat_esc", "Esc", 0.06f, 0.12f, Glfw.KEY_ESCAPE, 46f, 40f, ButtonBehavior.TAP),
        key("chat_up", "↑", 0.80f, 0.12f, Glfw.KEY_UP, 40f, 40f, ButtonBehavior.REPEAT),
        key("chat_tab", "Tab", 0.70f, 0.12f, Glfw.KEY_TAB, 46f, 40f, ButtonBehavior.TAP),
        ControlElement("chat_menu", ElementKind.BUTTON, "☰", null, 0.30f, 0.12f, 40f, 40f, actions = listOf(InputAction.LauncherMenu), behavior = ButtonBehavior.TAP),
    )

    // CS Touch: a thumb-friendly, clear-centre layout. Keep the default ID and control IDs so
    // profiles and editor reset still work; saved user overrides are deliberately never migrated.
    private fun csStyle(e: ControlElement, primary: Boolean = false): ControlElement = e.copy(
        colorArgb = if (primary) 0xFF527FA2 else 0xFF617E91,
        opacity = if (primary) 0.55f else 0.42f,
        cornerRadius = if (e.kind == ElementKind.JOYSTICK) 0.5f else 0.30f,
        strokeArgb = if (primary) 0xFFEBF9FF else 0xFFD9ECF5,
        strokeWidthDp = 1.4f,
    )
    private val csGameControls = listOf(
        csStyle(joystick(x = 0.11f, y = 0.72f, size = 112f), true),
        csStyle(key("sneak", "SNEAK", 0.08f, 0.43f, Glfw.KEY_LEFT_SHIFT, 48f, 38f, ButtonBehavior.TOGGLE, Visibility.IN_GAME)),
        csStyle(key("sprint", "SPRINT", 0.18f, 0.43f, Glfw.KEY_LEFT_CONTROL, 52f, 38f, ButtonBehavior.TOGGLE, Visibility.IN_GAME)),
        csStyle(mouse("attack", "HIT", 0.82f, 0.51f, Glfw.MOUSE_LEFT, 56f), true),
        csStyle(mouse("use", "USE", 0.94f, 0.48f, Glfw.MOUSE_RIGHT, 54f)),
        csStyle(key("jump", "JUMP", 0.94f, 0.76f, Glfw.KEY_SPACE, 62f, 62f, vis = Visibility.IN_GAME), true),
        csStyle(key("drop", "DROP", 0.76f, 0.69f, Glfw.KEY_Q, 46f, 38f, ButtonBehavior.TAP, Visibility.IN_GAME)),
        csStyle(key("inventory", "BAG", 0.76f, 0.90f, Glfw.KEY_E, 48f, 40f, ButtonBehavior.TAP, Visibility.IN_GAME)),
        csStyle(key("swap", "SWAP", 0.89f, 0.92f, Glfw.KEY_F, 46f, 36f, ButtonBehavior.TAP, Visibility.IN_GAME)),
    )
    private val csMenuRow = listOf(
        csStyle(key("esc", "ESC", 0.04f, 0.07f, Glfw.KEY_ESCAPE, 38f, 34f, ButtonBehavior.TAP)),
        csStyle(key("chat", "CHAT", 0.12f, 0.07f, Glfw.KEY_T, 44f, 34f, ButtonBehavior.TAP, Visibility.IN_GAME)),
        csStyle(key("perspective", "F5", 0.19f, 0.07f, Glfw.KEY_F5, 36f, 34f, ButtonBehavior.TAP, Visibility.IN_GAME)),
        csStyle(key("debug", "F3", 0.25f, 0.07f, Glfw.KEY_F3, 36f, 34f, ButtonBehavior.TAP, Visibility.IN_GAME)),
        csStyle(ControlElement("keyboard", ElementKind.BUTTON, "⌨", null, 0.96f, 0.07f, 38f, 34f, actions = listOf(InputAction.ShowKeyboard), behavior = ButtonBehavior.TAP)),
        csStyle(ControlElement("menu", ElementKind.BUTTON, "☰", null, 0.89f, 0.07f, 38f, 34f, actions = listOf(InputAction.LauncherMenu), behavior = ButtonBehavior.TAP), true),
    )
    fun defaultTouch() = ControlLayout(id = "default-touch", name = "CS Touch",
        modes = mapOf("game" to (csGameControls + csMenuRow + hotbar()),
            "inventory" to inventoryMode.map { csStyle(it) }, "chat" to chatMode.map { csStyle(it) }))
    fun compact() = ControlLayout(id = "compact", name = "Compact",
        modes = mapOf("game" to (listOf(joystick(size = 120f)) + gameButtons.filter { it.id in setOf("jump", "sneak", "inventory") }.map { it.copy(widthDp = it.widthDp * 0.85f, heightDp = it.heightDp * 0.85f) } + menuRow.take(2) + menuRow.takeLast(2) + hotbar()), "inventory" to inventoryMode, "chat" to chatMode))
    fun pvp() = ControlLayout(id = "pvp", name = "PvP",
        modes = mapOf("game" to (listOf(joystick(floating = true)) + gameButtons.map { if (it.id == "attack") it.copy(widthDp = 72f, heightDp = 72f) else it } +
            key("sprint", "Sprint", 0.14f, 0.52f, Glfw.KEY_LEFT_CONTROL, 52f, 44f, ButtonBehavior.TOGGLE, Visibility.IN_GAME) + menuRow + hotbar()), "inventory" to inventoryMode, "chat" to chatMode))
    fun creative() = ControlLayout(id = "creative", name = "Creative",
        modes = mapOf("game" to (listOf(joystick()) + gameButtons + key("fly_down", "▼", 0.89f, 0.88f, Glfw.KEY_LEFT_SHIFT, 52f, 44f, vis = Visibility.IN_GAME) +
            mouse("pick", "Pick", 0.70f, 0.42f, Glfw.MOUSE_MIDDLE, 48f) + menuRow + hotbar()), "inventory" to inventoryMode, "chat" to chatMode))
    fun controllerHybrid() = ControlLayout(id = "controller-hybrid", name = "Controller Hybrid",
        modes = mapOf("game" to (menuRow + hotbar()), "inventory" to inventoryMode, "chat" to chatMode))

    /**
     * The classic CS Launcher Plus default touch layout, mapped from its public CustomControls defaults.
     * Dynamic positions keep the original edge/spacing behaviour across phone aspect ratios.
     */
    fun csPlus(): ControlLayout {
        val m = "\$" + "{margin}"
        val w = "\$" + "{width}"
        val h = "\$" + "{height}"
        val b = "\$" + "{bottom}"
        val sh = "\$" + "{screen_height}"
        val right = "\$" + "{right}"
        fun button(id: String, label: String, width: Float, height: Float, x: String, y: String,
                   actions: List<InputAction>, behavior: ButtonBehavior = ButtonBehavior.HOLD) =
            ControlElement(
                id = id, label = label, x = 0.5f, y = 0.5f, widthDp = width, heightDp = height,
                opacity = 1f, cornerRadius = 0f, colorArgb = 0x4D000000L,
                actions = actions, behavior = behavior, dynamicX = x, dynamicY = y,
            )
        val elements = listOf(
            button("keyboard", "Keyboard", 80f, 30f, "$m * 3 + $w * 2", m,
                listOf(InputAction.ShowKeyboard), ButtonBehavior.TAP),
            button("gui", "GUI", 50f, 50f, m, "$b - $m",
                listOf(InputAction.ToggleOverlay), ButtonBehavior.TAP),
            button("primary", "PRI", 50f, 50f, m, "$sh - $m * 3 - $h * 3",
                listOf(InputAction.Mouse(Glfw.MOUSE_LEFT))),
            button("secondary", "SEC", 50f, 50f, "$m * 3 + $w * 2", "$sh - $m * 3 - $h * 3",
                listOf(InputAction.Mouse(Glfw.MOUSE_RIGHT))),
            button("virtual-mouse", "Mouse", 80f, 30f, right, m,
                listOf(InputAction.ToggleVirtualMouse), ButtonBehavior.TAP),
            button("menu", "Menu", 50f, 30f, "$right - $m * 2 - $w", m,
                listOf(InputAction.LauncherMenu), ButtonBehavior.TAP),
            button("debug", "F3", 80f, 30f, m, m, listOf(InputAction.Key(Glfw.KEY_F3)), ButtonBehavior.TAP),
            button("chat", "T", 80f, 30f, "$m * 2 + $w", m, listOf(InputAction.Key(Glfw.KEY_T)), ButtonBehavior.TAP),
            button("players", "TAB", 80f, 30f, "$m * 4 + $w * 3", m, listOf(InputAction.Key(Glfw.KEY_TAB)), ButtonBehavior.TAP),
            button("perspective", "F5", 80f, 30f, m, "$h + $m", listOf(InputAction.Key(Glfw.KEY_F5)), ButtonBehavior.TAP),
            button("forward", "W", 50f, 50f, "$m * 2 + $w", "$b - $m * 3 - $h * 2", listOf(InputAction.Key(Glfw.KEY_W))),
            button("left", "A", 50f, 50f, m, "$b - $m * 2 - $h", listOf(InputAction.Key(Glfw.KEY_A))),
            button("back", "S", 50f, 50f, "$m * 2 + $w", "$b - $m", listOf(InputAction.Key(Glfw.KEY_S))),
            button("right", "D", 50f, 50f, "$m * 3 + $w * 2", "$b - $m * 2 - $h", listOf(InputAction.Key(Glfw.KEY_D))),
            button("inventory", "E", 50f, 50f, "$m * 3 + $w * 2", "$b - $m", listOf(InputAction.Key(Glfw.KEY_E)), ButtonBehavior.TAP),
            button("sneak", "SHIFT", 50f, 50f, "$m * 2 + $w", "$sh - $m * 2 - $h * 2",
                listOf(InputAction.Key(Glfw.KEY_LEFT_SHIFT)), ButtonBehavior.TOGGLE),
            button("jump", "JUMP", 50f, 50f, "$right - $m * 2 - $w", "$b - $m * 2 - $h",
                listOf(InputAction.Key(Glfw.KEY_SPACE))),
        )
        return ControlLayout(id = "cs-plus", name = "CS Plus", modes = mapOf("game" to elements), autoModes = false)
    }

    // Make the CS Plus preset the first/default starting point for newly created layouts.
    fun all() = listOf(csPlus(), defaultTouch(), compact(), pvp(), creative(), controllerHybrid())
}
