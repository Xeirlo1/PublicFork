package pro.cslauncher.core

import pro.cslauncher.core.controls.*
import pro.cslauncher.core.settings.TouchSettings
import kotlin.test.*

class PojavLayoutImportTest {
    private val fixture = javaClass.getResource("/fixtures/mojo-layout-v9.json")!!.readText()
    private val phone = Geometry(2400, 1080, 2.75f)

    private fun import(text: String) = ControlLayoutCodec.decodeWithReport(text, "imp", "Imported")
    private fun el(l: ControlLayout, label: String) = l.elements("game").first { it.label == label }

    @Test fun expressionEngine() {
        val v = mapOf("screen_width" to 1000.0, "width" to 100.0, "margin" to 5.0, "preferred_scale" to 100.0)
        assertEquals(800.0, Expr.eval("0.9 * \${screen_width} - \${width}", v))
        assertEquals(-7.0, Expr.eval("-(3 + 4)", v))
        assertEquals(512.0, Expr.eval("2 ^ 3 ^ 2", v))            // right associative
        assertEquals(1.0, Expr.eval("7 % 3", v))
        assertEquals(14.0, Expr.eval("2 + 3 * 4", v))
        assertEquals(110.0, Expr.eval("px(40.0) / 100.0 * \${preferred_scale} + \${margin}", v, Expr.Functions(2.625)))
        assertEquals(3.0, Expr.eval("max(1, min(3, 9))", v))
        assertEquals(setOf("screen_width", "width"), Expr.variables("0.9 * \${screen_width} - \${width}"))
        assertFailsWith<Expr.ExprException> { Expr.eval("\${nope} + 1", v) }
        assertFailsWith<Expr.ExprException> { Expr.eval("1 +", v) }
        assertFailsWith<Expr.ExprException> { Expr.eval("foo(1)", v) }
        assertFailsWith<Expr.ExprException> { Expr.eval("1 / 0", v) }
    }

    @Test fun importsTheUsersMojoV9Layout() {
        val r = import(fixture)
        val l = r.layout
        assertEquals("Pojav/Mojo layout v9", r.sourceFormat)
        assertEquals(31, l.elements("game").size)
        assertFalse(l.autoModes)
        assertEquals(emptyList(), ControlLayoutCodec.validate(l))
        // Android key codes became GLFW keys
        assertEquals(listOf(InputAction.Key(Glfw.KEY_W)), el(l, "W").actions)
        assertEquals(listOf(InputAction.Key(Glfw.KEY_TAB)), el(l, "Tab").actions)
        assertEquals(listOf(InputAction.Key(Glfw.KEY_LEFT_SHIFT)), el(l, "◇").actions)
        assertEquals(ButtonBehavior.TOGGLE, el(l, "◇").behavior)                  // isToggle
        assertEquals(listOf(InputAction.Key(Glfw.KEY_ESCAPE)), el(l, "BACK").actions)
        assertEquals(listOf(InputAction.Key(Glfw.KEY_F4), InputAction.Key(Glfw.KEY_F3)), el(l, "GC").actions)   // keys pressed together
        assertEquals(listOf(InputAction.Key(Glfw.KEY_UP)), el(l, "⏫").actions)
        // specials
        assertEquals(listOf(InputAction.Mouse(Glfw.MOUSE_LEFT)), el(l, "HIT").actions)
        assertEquals(listOf(InputAction.Mouse(Glfw.MOUSE_RIGHT)), el(l, "RIGHT ").actions)
        assertEquals(listOf(InputAction.Mouse(Glfw.MOUSE_MIDDLE)), el(l, "COPE").actions)
        assertEquals(listOf(InputAction.ToggleOverlay), el(l, "RS").actions)
        assertEquals(listOf(InputAction.ToggleVirtualMouse), el(l, "🖱️").actions)
        assertEquals(listOf(InputAction.ShowKeyboard), el(l, "⌨️").actions)
        el(l, "New").let { assertEquals(ElementKind.FPS, it.kind); assertEquals(FpsStyle.CLASSIC, it.fpsStyle); assertTrue(it.actions.isEmpty()) }
        assertEquals(listOf(InputAction.Command("login ROHIT", true)), el(l, "login").actions)
        // look: transparent background, outline in dp, sizes in dp, displayInMenu=false → in game only
        el(l, "W").let { assertEquals(0L, it.colorArgb); assertEquals(0xFF4F0000L, it.strokeArgb); assertEquals(1.9f, it.strokeWidthDp!!, 0.001f); assertEquals(53.33f, it.widthDp, 0.01f); assertEquals(Visibility.IN_GAME, it.visibility) }
        assertEquals(Visibility.ALWAYS, el(l, "HIT").visibility)
        // survives our own format
        val again = ControlLayoutCodec.decode(ControlLayoutCodec.encode(l))
        assertEquals(l, again)
    }

    @Test fun csPlusPresetProvidesTheOriginalDefaultControlSet() {
        val layout = DefaultLayouts.csPlus()
        assertEquals("CS Plus", layout.name)
        assertEquals(17, layout.elements("game").size)
        assertEquals(listOf(InputAction.ShowKeyboard), el(layout, "Keyboard").actions)
        assertEquals(listOf(InputAction.ToggleOverlay), el(layout, "GUI").actions)
        assertEquals(listOf(InputAction.ToggleVirtualMouse), el(layout, "Mouse").actions)
        assertEquals(listOf(InputAction.Key(Glfw.KEY_W)), el(layout, "W").actions)
        assertEquals(listOf(InputAction.Key(Glfw.KEY_SPACE)), el(layout, "JUMP").actions)
        assertEquals(ButtonBehavior.TOGGLE, el(layout, "SHIFT").behavior)
        assertTrue(ControlLayoutCodec.validate(layout).isEmpty(), ControlLayoutCodec.validate(layout).toString())
        assertEquals(layout, ControlLayoutCodec.decode(ControlLayoutCodec.encode(layout)))
        val geometry = Geometry(2400, 1080, 2.75f)
        for (element in layout.elements("game")) {
            val rect = geometry.rectOf(element)
            assertTrue(rect.left >= 0f && rect.top >= 0f && rect.right <= 2400f && rect.bottom <= 1080f, element.label)
        }
    }

    @Test fun importsCsPlusButtonImagesAndFpsAppearance() {
        val json = """{"version":9,"mControlDataList":[
            {"name":"PNG","keycodes":[87],"dynamicX":"100","dynamicY":"100","width":50,"height":50,
             "customIcon":"data:image/png;base64,AAAA"},
            {"name":"FILE","keycodes":[69],"dynamicX":"200","dynamicY":"100","width":50,"height":50,
             "iconType":1,"iconPath":"/storage/emulated/0/controls/icon.webp","iconTint":-1},
            {"name":"ATLAS","keycodes":[70],"dynamicX":"300","dynamicY":"100","width":50,"height":50,
             "iconType":2,"atlasSource":"widgets.png","atlasRect":[0,0,16,16]},
            {"name":"FPS","keycodes":[-11],"dynamicX":"400","dynamicY":"100","width":50,"height":50,
             "fpsTextSize":18,"fpsShowUnit":false}
        ]}"""
        val layout = import(json).layout
        val png = el(layout, "PNG")
        assertEquals("data:image/png;base64,AAAA", png.customIcon)
        val file = el(layout, "FILE")
        assertEquals(1, file.iconType)
        assertEquals("/storage/emulated/0/controls/icon.webp", file.iconPath)
        assertEquals(0xFFFFFFFFL, file.iconTint)
        val atlas = el(layout, "ATLAS")
        assertEquals(2, atlas.iconType)
        assertEquals("widgets.png", atlas.atlasSource)
        assertEquals(listOf(0, 0, 16, 16), atlas.atlasRect)
        val fps = el(layout, "FPS")
        assertEquals(18f, fps.fpsTextSize)
        assertFalse(fps.fpsShowUnit)
        assertEquals(layout, ControlLayoutCodec.decode(ControlLayoutCodec.encode(layout)))
    }

    @Test fun dynamicPositionsMatchTheFormulas() {
        val l = import(fixture).layout
        val w = el(l, "HIT")
        // 0.90142393 * screen_width - width ; 0.29814819 * screen_height
        val r = phone.rectOf(w)
        val wPx = 150.33334f * 2.75f
        assertEquals(0.90142393f * 2400 - wPx, r.left, 0.5f)
        assertEquals(0.29814819f * 1080, r.top, 0.5f)
        assertEquals(wPx, r.width, 0.5f)
        // margin = int(2dp px) = 5 at 2.75; F5 at y = px(40)+margin-height-margin = 0 → top edge
        val f5 = phone.rectOf(el(l, "F5"))
        assertEquals(0.015853658f * 2400, f5.left, 0.5f)
        assertEquals(0f, f5.top, 0.5f)
        // the controls-size setting scales sizes and preferred_scale together, like the original
        val big = Geometry(2400, 1080, 2.75f * 1.5f, controlsScale = 1.5f)
        val f4 = big.rectOf(el(l, "F4"))
        assertEquals(40f * 2.75f * 1.5f, f4.width, 0.5f)
        assertEquals(0.015853658f * 2400 + 3 * (40f * 2.75f * 1.5f + 5f), f4.left, 1f)
        // every control lands on screen
        for (e in l.elements("game")) { val rr = phone.rectOf(e); assertTrue(rr.left >= 0 && rr.right <= 2400.5f && rr.top >= 0 && rr.bottom <= 1080.5f, e.label) }
    }

    @Test fun importedLayoutDrivesTheEngine() {
        val l = import(fixture).layout
        val s = RecordingSink()
        val e = TouchEngine(l, phone, TouchSettings(), s)
        fun tap(label: String, id: Int = 1) { val r = e.visibleElements().first { it.first.label == label }.second; e.onPointerDown(id, r.cx, r.cy, 0); e.onPointerUp(id, r.cx, r.cy, 50) }
        tap("W"); assertEquals(listOf("key:87:down", "key:87:up"), s.events); s.clear()
        tap("login"); assertEquals(listOf("cmd:/login ROHIT"), s.events); s.clear()
        // FPS badge does not take touches: the finger turns the camera instead
        val fps = e.visibleElements().first { it.first.label == "New" }.second
        e.onPointerDown(3, fps.cx, fps.cy, 0); e.onPointerMove(3, fps.cx + 60, fps.cy, 16); e.onPointerUp(3, fps.cx + 60, fps.cy, 32)
        assertTrue(s.events.isEmpty()); assertTrue(s.dx > 0f); s.clear()
        // "RS" hides the controls but stays visible itself (and the virtual-mouse button), like the original
        tap("RS"); assertEquals(listOf("cmd:Hide controls"), s.events)
        e.overlayHidden = true
        assertEquals(setOf("RS", "🖱️"), e.visibleElements().map { it.first.label }.toSet())
        e.overlayHidden = false
        assertEquals(31, e.visibleElements().size)
    }

    @Test fun glfwKeyCatalogIncludesExtendedKeyboardKeys() {
        assertEquals("Z", Glfw.names[Glfw.KEY_Z])
        assertEquals("F9", Glfw.names[Glfw.KEY_F1 + 8])
        assertEquals("F25", Glfw.names[Glfw.KEY_F1 + 24])
        assertEquals("Num 9", Glfw.names[Glfw.KEY_KP_0 + 9])
        assertEquals("Print", Glfw.names[283])
        assertEquals("Pause", Glfw.names[284])
        assertEquals("L-Super", Glfw.names[343])
        assertEquals("Menu", Glfw.names[348])
        assertTrue(Glfw.names.keys.all(Glfw::isValidKey))
    }

    @Test fun commandScript() {
        assertEquals(listOf("/login ROHIT", "/spawn", "/say hi"), CommandScript.lines("login ROHIT\n\n# comment\n/spawn\n  say hi  ", true))
        assertEquals(listOf("hello"), CommandScript.lines("hello", false))
        assertEquals(16, CommandScript.lines((1..40).joinToString("\n") { "c$it" }, true).size)
        val st = CommandScript.steps("a", true)
        assertEquals(CommandScript.Step.Tap(Glfw.KEY_T), st.first()); assertEquals(CommandScript.Step.Type("/a"), st[2]); assertEquals(CommandScript.Step.Tap(Glfw.KEY_ENTER), st[4])
    }

    @Test fun olderVersionsDrawersAndJoysticks() {
        // v1: absolute px, GLFW key with held modifiers, transparency, isRound
        val v1 = """{"scaledAt":100,"mControlDataList":[{"name":"Sprint","x":100,"y":200,"width":50,"height":50,"keycode":87,"holdShift":false,"holdCtrl":true,"holdAlt":false,
            "transparency":40,"isRound":true,"isToggle":false,"passThruEnabled":true,"dynamicX":"","dynamicY":""}]}"""
        val b = import(v1).layout.elements("game").single()
        assertEquals(listOf(InputAction.Key(Glfw.KEY_LEFT_CONTROL), InputAction.Key(Glfw.KEY_W)), b.actions)
        assertEquals(0.6f, b.opacity, 0.001f); assertEquals(35f / 200f, b.cornerRadius, 0.001f); assertTrue(b.passThrough)
        assertEquals(Rect(100f, 200f, 100f + 50 * 2.75f, 200f + 50 * 2.75f), phone.rectOf(b))
        // v6: GLFW codes, drawer + children, non-square joystick, scaledAt
        val v6 = """{"version":6,"scaledAt":50,"mControlDataList":[{"name":"E","keycodes":[69,0,0,0],"dynamicX":"10","dynamicY":"10","width":25,"height":25}],
            "mDrawerDataList":[{"orientation":"RIGHT","properties":{"name":"More","keycodes":[0,0,0,0],"dynamicX":"${'$'}{margin}","dynamicY":"300","width":20,"height":20},
              "buttonProperties":[{"name":"F","keycodes":[70,0,0,0],"width":10,"height":10},{"name":"G","keycodes":[71],"width":10,"height":10}]}],
            "mJoystickDataList":[{"name":"","dynamicX":"0","dynamicY":"${'$'}{bottom}","width":60,"height":90,"absolute":true,"forwardLock":true}]}"""
        val r = import(v6)
        val l = r.layout
        assertEquals(listOf(InputAction.Key(Glfw.KEY_E)), el(l, "E").actions)
        assertEquals(50f, el(l, "E").widthDp, 0.01f)                                     // 25 at scaledAt 50
        val drawer = el(l, "More"); assertEquals(DrawerOrientation.RIGHT, drawer.drawer?.orientation)
        val f = el(l, "F"); assertEquals(drawer.id, f.parentId); assertEquals(drawer.widthDp, f.widthDp)
        val joy = l.elements("game").single { it.kind == ElementKind.JOYSTICK }
        assertEquals(120f, joy.widthDp, 0.01f); assertEquals(joy.widthDp, joy.heightDp)  // squared, scaled
        assertEquals(false, joy.joystick?.floating); assertTrue(joy.joystick!!.sprintThreshold > 0f)
        assertTrue(joy.joystick!!.forwardLock, "Pojav forwardLock maps to a real latch flag")
        // engine: drawer closed → children hidden; tap opens them beside the drawer
        val s = RecordingSink()
        val e = TouchEngine(l, phone, TouchSettings(), s)
        assertNull(e.visibleElements().firstOrNull { it.first.label == "F" })
        val dr = e.visibleElements().first { it.first.label == "More" }.second
        e.onPointerDown(1, dr.cx, dr.cy, 0); e.onPointerUp(1, dr.cx, dr.cy, 30)
        val fr = e.visibleElements().first { it.first.label == "F" }.second
        val gr = e.visibleElements().first { it.first.label == "G" }.second
        val m = LayoutResolver.margin(phone)
        assertEquals(dr.left + dr.width + m, fr.left, 0.5f); assertEquals(dr.top, fr.top, 0.5f)
        assertEquals(dr.left + 2 * (dr.width + m), gr.left, 0.5f)
        e.onPointerDown(2, fr.cx, fr.cy, 40); e.onPointerUp(2, fr.cx, fr.cy, 60)
        assertEquals(listOf("key:70:down", "key:70:up"), s.events)
        e.onPointerDown(1, dr.cx, dr.cy, 100); e.onPointerUp(1, dr.cx, dr.cy, 130)
        assertNull(e.visibleElements().firstOrNull { it.first.label == "F" })
    }

    @Test fun badInputIsReportedNotCrashing() {
        val r = import("""{"version":9,"mControlDataList":[{"name":"x","keycodes":[9999],"dynamicX":"${'$'}{nope} * 2","dynamicY":"1"},{"name":"y","keycodes":[-77],"width":4000}]}""")
        assertTrue(r.warnings.any { it.contains("9999") })
        assertTrue(r.warnings.any { it.contains("position formula") })
        assertTrue(r.warnings.any { it.contains("-77") })
        assertTrue(r.warnings.any { it.contains("resized") })
        assertEquals(emptyList(), ControlLayoutCodec.validate(r.layout))
        assertFailsWith<LayoutValidationException> { import("""{"version":9}""") }   // not Pojav, not ours
    }

    @Test fun formatOneLayoutsStillDecode() {
        val old = ControlLayoutCodec.encode(DefaultLayouts.defaultTouch()).replace("\"formatVersion\": 2", "\"formatVersion\": 1").replace("\"formatVersion\":2", "\"formatVersion\":1")
        assertEquals(DefaultLayouts.defaultTouch().modes, ControlLayoutCodec.decode(old).modes)
    }

    @Test fun editingImportedLayouts() {
        val l = import(fixture).layout
        val dyn = l.elements("game").first { it.isDynamic && it.drawer == null && it.parentId == null }
        val ed = LayoutEditor(l)
        ed.move("game", dyn.id, 0.25f, 0.75f); ed.endGesture()
        val moved = ed.current.elements("game").first { it.id == dyn.id }
        assertNull(moved.dynamicX); assertNull(moved.dynamicY)
        assertEquals(0.25f, moved.x, 0.0001f); assertEquals(0.75f, moved.y, 0.0001f)
        ed.resize("game", dyn.id, 4f, 2000f)
        val resized = ed.current.elements("game").first { it.id == dyn.id }
        assertEquals(ControlLayoutCodec.MIN_SIZE_DP, resized.widthDp); assertEquals(ControlLayoutCodec.MAX_SIZE_DP, resized.heightDp)
        assertTrue(ControlLayoutCodec.validate(ed.current).isEmpty(), ControlLayoutCodec.validate(ed.current).toString())
        // a drawer from an older-format file: deleting it also deletes its children, and the result still validates
        val v6 = """{"version":6,"mControlDataList":[],"mDrawerDataList":[{"orientation":"RIGHT","properties":{"name":"More","keycodes":[0,0,0,0],"dynamicX":"10","dynamicY":"10","width":20,"height":20},
            "buttonProperties":[{"name":"F","keycodes":[70,0,0,0],"width":10,"height":10}]}]}"""
        val withDrawer = import(v6).layout
        val drawer = withDrawer.elements("game").first { it.drawer != null }
        assertTrue(withDrawer.elements("game").any { it.parentId == drawer.id })
        val ed2 = LayoutEditor(withDrawer)
        ed2.delete("game", drawer.id)
        assertTrue(ed2.current.elements("game").none { it.id == drawer.id || it.parentId == drawer.id })
        assertTrue(ControlLayoutCodec.validate(ed2.current).isEmpty())
        // round trip keeps every format-2 field
        assertEquals(l, ControlLayoutCodec.decode(ControlLayoutCodec.encode(l)))
    }
}
