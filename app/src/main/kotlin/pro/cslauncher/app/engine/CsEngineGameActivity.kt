package pro.cslauncher.app.engine

import android.Manifest
import android.app.NativeActivity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.craftstudio.cslauncher.engine.horizon.HorizonNative
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pro.cslauncher.app.R
import pro.cslauncher.app.Services
import pro.cslauncher.app.discord.DiscordPresence
import pro.cslauncher.app.ui.SystemBars
import pro.cslauncher.app.friends.FriendsNotifier
import pro.cslauncher.core.controls.AndroidKeyMap
import pro.cslauncher.app.game.TouchOverlayView
import pro.cslauncher.app.game.PhysicalMouse
import pro.cslauncher.app.ui.ControlEditorActivity
import pro.cslauncher.app.ui.theme.CsTheme
import pro.cslauncher.core.controls.ControlLayoutStore
import pro.cslauncher.core.controls.DefaultLayouts
import pro.cslauncher.core.controls.DynamicCursor
import pro.cslauncher.core.controls.GamepadEngine
import pro.cslauncher.core.controls.GamepadMapping
import pro.cslauncher.core.controls.Geometry
import pro.cslauncher.core.controls.Glfw
import pro.cslauncher.core.controls.HotbarTouch
import pro.cslauncher.core.controls.InputAction
import pro.cslauncher.core.controls.PhysicalInput
import pro.cslauncher.core.controls.PhysicalPointerMotion
import pro.cslauncher.core.controls.TouchEngine
import pro.cslauncher.core.engine.CsEngineCommands
import pro.cslauncher.core.engine.CsEngineKeys
import pro.cslauncher.core.engine.CsEngineNotice
import pro.cslauncher.core.engine.CsEnginePoll
import pro.cslauncher.core.engine.CsEngineSpec
import pro.cslauncher.core.engine.CsEngineStatus
import pro.cslauncher.core.presence.PresenceInfo
import pro.cslauncher.core.profile.Profile
import pro.cslauncher.core.settings.CursorMode
import pro.cslauncher.core.settings.LauncherSettings
import pro.cslauncher.core.settings.withVirtualMouse
import pro.cslauncher.core.util.CsLog
import java.io.File
import java.io.RandomAccessFile

/**
 * Runs a CS Engine profile: the engine (`libcs_engine.so`, `android_main`) reads the `cs_launch` request, renders into
 * this NativeActivity's window and ends the process when the player leaves. Lives in its own process (`:horizon`), so
 * neither the launcher nor the Java game process is affected.
 *
 * Input: NativeActivity takes the window's input queue for the native glue; this activity gives it back
 * (`takeInputQueue(null)`) and puts the CS control system — the same layouts, joystick, touch camera, virtual mouse,
 * gamepad and keyboard handling as Java profiles — in its own translucent panel window above the engine surface
 * (a NativeActivity's own view hierarchy is never drawn: the engine owns the surface). Everything goes to the engine's
 * host-input queue through [CsEngineInputSink]; the engine draws no touch controls of its own in host mode.
 */
class CsEngineGameActivity : NativeActivity(), CsEngineMenuHost {
    companion object {
        private const val TAG = "CsEngineGame"
        private const val REQUEST_SKIN = 0x5C1
        private const val REQUEST_CAPE = 0x5C2
        private const val REQUEST_EDITOR = 0x5C3
        private const val REQUEST_MIC = 7102
        private const val REQUEST_NOTIFY = 7101
        private const val NOTICE_INTERVAL_MS = 2500L
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var settings: LauncherSettings
    private lateinit var cursor: DynamicCursor
    private lateinit var sink: CsEngineInputSink
    private lateinit var touch: TouchEngine
    private lateinit var gamepad: GamepadEngine
    private lateinit var overlay: TouchOverlayView
    private var overlayRoot: OverlayRoot? = null
    private var overlayAttached = false
    private val owner = OverlayOwner()
    private val mic = CsEngineMic()
    private var micAsked = false
    private var micWanted = false
    private var grabbed = false
    private lateinit var gyro: pro.cslauncher.app.game.GyroController
    private lateinit var backgroundLease: pro.cslauncher.app.game.BackgroundGameLease
    private var childFlow = false
    private var wasBackgrounded = false
    private val pointerMotion = PhysicalPointerMotion()
    private val physical = PhysicalInput(
        { key, action, _ -> if (action != Glfw.REPEAT) CsEngineKeys.token(key)?.let { HorizonNative.nativeHostKey(it, action == Glfw.PRESS); counters[0]++ } },
        { button, down, _ -> HorizonNative.nativeHostButton(button, down); counters[2]++ },
    )
    private val inputDevices = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) { refreshPhysicalMouse() }
        override fun onInputDeviceChanged(deviceId: Int) { refreshPhysicalMouse() }
        override fun onInputDeviceRemoved(deviceId: Int) { physical.releaseDevice(deviceId); pointerMotion.removeDevice(deviceId); refreshPhysicalMouse() }
    }
    /** The engine has a text field open (chat, sign, world name): from the per-frame poll. */
    private var keyboardOpen = false
    /** The player opened the keyboard with the keyboard button; it stays until they close it (or tap the button again). */
    private var userKeyboard = false
    /** The soft keyboard is on screen (from the window insets). */
    private var imeVisible = false
    private var imeSeen = false
    private var polling = false
    private var profile: Profile? = null
    private var gameDir: File? = null
    private var skins: CsEngineSkins? = null
    private var noticeId = 7300
    private var lastStatus = ""
    private var padActive = false
    private var lastPadTick = 0L
    private val counters = IntArray(4)   // key, pointer, button, text: forwarded counts for the diagnostics file

    // Compose state of the overlay layer
    override val menuOpen = mutableStateOf(false)
    override val skinOpen = mutableStateOf(false)
    override val skinVersion = mutableStateOf(0)
    override val virtualMouse = mutableStateOf(false)
    override val controlsHidden = mutableStateOf(false)
    override val gyroSettings = mutableStateOf(pro.cslauncher.core.settings.GyroSettings())
    override val showMenuHandle = mutableStateOf(true)
    override val menuHandleSizeDp = mutableStateOf(38f)
    /** Applies the floating-button settings live and persists them for the next launch. */
    override fun updateMenuHandle(show: Boolean, sizeDp: Float) {
        showMenuHandle.value = show
        menuHandleSizeDp.value = sizeDp
        if (::overlay.isInitialized) {
            overlay.showMenuHandle = show
            overlay.menuHandleSizeDp = sizeDp
        }
        settings = settings.copy(touch = settings.touch.copy(showMenuHandle = show, menuHandleSizeDp = sizeDp))
        Services.settings.update { it.copy(touch = it.touch.copy(showMenuHandle = show, menuHandleSizeDp = sizeDp)) }
    }
    override fun updateGyro(value: pro.cslauncher.core.settings.GyroSettings) {
        gyroSettings.value = value; settings = settings.copy(gyro = value); syncGyro()
        Services.settings.update { it.copy(gyro = value) }
    }
    private fun syncGyro() {
        if (::gyro.isInitialized && ::settings.isInitialized)
            gyro.update(polling && grabbed && !keyboardOpen && !imeVisible && ::overlay.isInitialized && !overlay.textEditorEnabled && !menuOpen.value && !skinOpen.value && overlayRoot?.hasWindowFocus() == true, settings.gyro)
    }

    // ------------------------------------------------------------------------------------------------ creation
    override fun onCreate(savedInstanceState: Bundle?) {
        val request = intent?.getStringExtra(CsEngineLaunch.EXTRA_LAUNCH)
        if (request == null || !HorizonNative.load()) {
            CsLog.e(TAG, if (request == null) "started without a cs_launch request" else "libcs_engine.so is not available in this build")
            super.onCreate(savedInstanceState)
            finish()
            return
        }
        super.onCreate(savedInstanceState)
        // Input goes to our windows, not to the native glue.
        window.takeInputQueue(null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        // The engine window and the control window must cover the same pixels: both edge to edge, into the cutout.
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        immersive()

        settings = Services.settings.state.value
        backgroundLease = pro.cslauncher.app.game.BackgroundGameLease(this)
        gyroSettings.value = settings.gyro
        gyro = pro.cslauncher.app.game.GyroController(this) { dx, dy -> HorizonNative.nativeHostLook(dx.toDouble(), dy.toDouble()) }
        val profileId = intent.getStringExtra(CsEngineLaunch.EXTRA_PROFILE)
        profile = runCatching { Services.profiles.load().profiles.firstOrNull { it.id == profileId } }.getOrNull()
        gameDir = profile?.gameDir(Services.dirs)?.toFile()
        skins = gameDir?.let { CsEngineSkins(it, intent.getStringExtra(CsEngineLaunch.EXTRA_ACCOUNT_ID), runCatching { pro.cslauncher.core.account.OfflineSkinStore(Services.dirs.config.resolve("offline-skins")) }.getOrNull()) }

        cursor = DynamicCursor(settings.cursor)
        virtualMouse.value = settings.cursor.mode == CursorMode.TOUCHPAD
        sink = CsEngineInputSink(::onCommand)
        val layout = runCatching { ControlLayoutStore(Services.controlsDir).load(intent.getStringExtra(CsEngineLaunch.EXTRA_CONTROLS) ?: ControlLayoutStore.DEFAULT_ID) }
            .getOrElse { DefaultLayouts.defaultTouch() }
        touch = TouchEngine(layout, Geometry(1, 1, resources.displayMetrics.density), settings.touch, sink, cursor = cursor)
        // The native engine hit-test also selects a slot. Keep the finger owned while sliding across the HUD.
        touch.hotbarTouch = object : HotbarTouch {
            override fun slotAt(x: Float, y: Float): Int? = runCatching {
                HorizonNative.nativeHostHotbarTap(x.toDouble(), y.toDouble()).takeIf { it >= 0 }
            }.getOrNull()
            override fun select(slot: Int) = Unit // nativeHostHotbarTap has already selected it
        }
        gamepad = GamepadEngine(GamepadMapping(), touch.tracker, sink, resources.displayMetrics.density, cursor)
        touch.setCursorGrabbed(false); gamepad.cursorGrabbed = false

        overlay = TouchOverlayView(this, touch, cursor, gameDir ?: filesDir)
        overlay.textTarget = sink
        overlay.textEditorEnabled = false
        overlay.dismissKeyboard = { userKeyboard = false; sink.manualKeyboard = false; setKeyboard(false) }
        overlay.pointerCaptureChanged = { pointerMotion.reset() }
        overlay.physicalMouseHandler = { event -> handleMouse(event, relative = false) }
        overlay.onMenuHandle = { openMenu() }
        overlay.showMenuHandle = settings.touch.showMenuHandle
        overlay.menuHandleSizeDp = settings.touch.menuHandleSizeDp
        showMenuHandle.value = settings.touch.showMenuHandle
        menuHandleSizeDp.value = settings.touch.menuHandleSizeDp
        overlay.opacityScale = settings.touch.controlsOpacity
        overlay.setOnCapturedPointerListener { _, e -> handleMouse(e, relative = true) }
        val root = OverlayRoot()
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        val ui = ComposeView(this).apply {
            setContent {
                CsTheme(settings.reduceTransparency, settings.reduceMotion) { CsEngineOverlayUi(this@CsEngineGameActivity) }
            }
        }
        root.addView(ui, FrameLayout.LayoutParams(-1, -1))
        root.setViewTreeLifecycleOwner(owner); root.setViewTreeSavedStateRegistryOwner(owner); root.setViewTreeViewModelStoreOwner(owner)
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateGeometry() }
        // Follows the soft keyboard: when the player closes it (back / hide key), forget the manual request.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val vis = ins.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())
            if (vis != imeVisible) {
                imeVisible = vis
                if (vis) imeSeen = true
                else if (imeSeen) { imeSeen = false; overlay.textEditorEnabled = false; if (userKeyboard) { userKeyboard = false; sink.manualKeyboard = false }; updatePointerCapture() }
                syncGyro()
            }
            ins
        }
        overlayRoot = root
        getSystemService(InputManager::class.java).registerInputDeviceListener(inputDevices, main)
        owner.move(Lifecycle.Event.ON_CREATE)

        // Discord presence and play time follow this process from now on (the launcher released it).
        profile?.let { p ->
            val info = PresenceInfo.of(p).copy(playerName = intent.getStringExtra(CsEngineLaunch.EXTRA_ACCOUNT_NAME).orEmpty(),
                playerSkin = intent.getStringExtra(CsEngineLaunch.EXTRA_PLAYER_SKIN))
            runCatching { DiscordPresence.gameStarted(this, info, gameDir ?: CsEngine.home(this)) }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            runCatching { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFY) }
        main.postDelayed(noticePoll, 4000)
        // "Game running" notification: Close = the menu's save-and-exit, Terminate = end the engine process now.
        pro.cslauncher.app.game.RunningGame.register(CsEngineGameActivity::class.java, object : pro.cslauncher.app.game.RunningGame.Controls {
            override fun close() = exitGame()
            override fun terminate() {
                CsLog.w(TAG, "terminated from the notification")
                markEngineEnded(stoppedByUser = true)
                runCatching { DiscordPresence.gameExiting() }
                finishAndRemoveTask(); Process.killProcess(Process.myPid())
            }
        })
        pro.cslauncher.app.game.RunningGameServiceBase.start(this, pro.cslauncher.app.game.RunningEngineService::class.java,
            "${profileName()} is running", "CS Engine · ${CsEngine.label(this)}")
        if (Build.VERSION.SDK_INT >= 33) runCatching {
            getSystemService(android.app.GameManager::class.java)?.setGameState(android.app.GameState(false, android.app.GameState.MODE_GAMEPLAY_UNINTERRUPTIBLE))
        }
        CsLog.i(TAG, "engine ${CsEngine.label(this)} · profile ${profile?.name ?: profileId}")
    }

    private fun updateGeometry() {
        val v = overlay
        if (v.width == 0) return
        val scale = settings.touch.controlsScale.coerceIn(0.5f, 2f)
        val d = resources.displayMetrics.density * scale
        touch.setGeometry(Geometry(v.width, v.height, d, 0, 0, 0, 0, (settings.touch.safeAreaPaddingDp * resources.displayMetrics.density).toInt(), controlsScale = scale))
    }

    // ------------------------------------------------------------------------------------------------ overlay window
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachOverlay()
    }

    /** The control window is a sub-window of the activity window (it needs the activity's window token). */
    private fun attachOverlay() {
        val root = overlayRoot ?: return
        if (overlayAttached || isFinishing) return
        val token = window.decorView.windowToken ?: return
        val lp = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT).apply {
            this.token = token
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            title = "CS controls"
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try { windowManager.addView(root, lp) } catch (e: RuntimeException) {
            CsLog.e(TAG, "control window not added; using the activity window", e)
            addContentView(root, FrameLayout.LayoutParams(-1, -1))
        }
        overlayAttached = true
        owner.move(if (polling) Lifecycle.Event.ON_RESUME else Lifecycle.Event.ON_START)
        immersive(root)
        overlay.post { refreshPhysicalMouse(); focusGameInput() }
    }

    private fun detachOverlay() {
        val root = overlayRoot ?: return
        if (!overlayAttached) return
        overlayAttached = false
        runCatching { if (root.parent != null && root.windowToken != null) windowManager.removeViewImmediate(root) }
    }

    /** Root of the control window. Keys arrive here (this window has focus) and go through the activity's handling. */
    private inner class OverlayRoot : FrameLayout(this@CsEngineGameActivity) {
        init { setBackgroundColor(0); fitsSystemWindows = false; isFocusable = true; isFocusableInTouchMode = true }
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (menuOpen.value || skinOpen.value) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) { if (event.action == KeyEvent.ACTION_UP) closeOverlays(); return true }
                return super.dispatchKeyEvent(event)
            }
            return handleKey(event) || super.dispatchKeyEvent(event)
        }
        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean = genericMotion(event) || super.dispatchGenericMotionEvent(event)
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) { immersive(this); focusGameInput(); updatePointerCapture() }
            else { physical.releaseAll(); pointerMotion.reset() }
            syncGyro()
        }
    }

    /**
     * The CS engine is always fullscreen (there is no bars toggle for it). CSL2's helper keeps the window edge to
     * edge, hides the bars as immersive-sticky, fills the cutout strip and re-hides after dialogs/keyboard; the
     * overlay window gets the legacy flags as well so both windows cover the same pixels.
     */
    private fun immersive(view: View? = null) {
        SystemBars.apply(this, noBars = true, ignoreNotch = true, edgeToEdge = true)
        @Suppress("DEPRECATION")
        view?.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    // ------------------------------------------------------------------------------------------------ engine poll (per frame)
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!polling) return
            val flags = runCatching { HorizonNative.nativeHostPoll() }.getOrDefault(0)
            val g = flags and CsEnginePoll.GRABBED != 0
            if (g != grabbed) {
                grabbed = g
                touch.setCursorGrabbed(g); gamepad.cursorGrabbed = g
                pointerMotion.reset()
                updatePointerCapture(); syncGyro()
                overlay.invalidate()
            }
            val kb = flags and CsEnginePoll.KEYBOARD != 0
            if (kb != keyboardOpen) {
                // Only the engine's own changes move the keyboard: a text field opening shows it, closing hides it.
                // A keyboard the player opened by hand is left alone until a text field opens and closes again.
                keyboardOpen = kb; sink.keyboardOpen = kb; syncGyro()
                if (kb) { userKeyboard = false; sink.manualKeyboard = false; if (!hasPhysicalKeyboard()) setKeyboard(true) }
                else if (!userKeyboard) setKeyboard(false)
            }
            if (flags and CsEnginePoll.SKIN_DIALOG != 0 && !skinOpen.value) openSkin()
            if (flags and CsEnginePoll.MIC_PERMISSION != 0) requestMic()
            val wanted = flags and CsEnginePoll.MIC_WANTED != 0
            if (wanted != micWanted) {
                micWanted = wanted
                when {
                    !wanted -> mic.stop()
                    checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> { HorizonNative.nativeHostMicState(CsEngineMic.STATE_FAILED); requestMic() }
                    else -> mic.start()
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun startPolling() { if (!polling) { polling = true; Choreographer.getInstance().postFrameCallback(frame) } }
    private fun stopPolling() { polling = false; Choreographer.getInstance().removeFrameCallback(frame) }

    private fun requestMic() {
        if (isFinishing || micAsked || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return
        micAsked = true
        runCatching { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MIC && micWanted && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) mic.start()
    }

    /**
     * Shows or hides the soft keyboard. The control window is focused first and the input connection restarted, so the
     * keyboard opens every time (not only the first time), and the request is repeated once if Android ignored it.
     */
    private fun hasPhysicalKeyboard(): Boolean = InputDevice.getDeviceIds().any { id ->
        val d = InputDevice.getDevice(id)
        d != null && !d.isVirtual && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
    }
    private fun setKeyboard(show: Boolean) {
        val imm = getSystemService(InputMethodManager::class.java) ?: return
        if (show) {
            overlay.textEditorEnabled = true; updatePointerCapture(); syncGyro()
            overlay.isFocusable = true; overlay.isFocusableInTouchMode = true
            overlay.requestFocus()
            runCatching { imm.restartInput(overlay) }
            if (!imm.showSoftInput(overlay, 0)) main.postDelayed({ if (overlay.textEditorEnabled) { overlay.requestFocus(); imm.showSoftInput(overlay, 0) } }, 80)
            overlayRoot?.let { r -> runCatching { androidx.core.view.WindowInsetsControllerCompat(window, r).show(androidx.core.view.WindowInsetsCompat.Type.ime()) } }
        } else {
            overlay.textEditorEnabled = false
            imm.hideSoftInputFromWindow(overlay.windowToken, 0)
            imeSeen = false; updatePointerCapture(); syncGyro()
        }
    }

    // ------------------------------------------------------------------------------------------------ friends notices + status
    private val noticePoll = object : Runnable {
        override fun run() {
            repeat(8) {
                val n = CsEngineNotice.parse(runCatching { HorizonNative.nativeHostNotice() }.getOrNull()) ?: return@repeat
                showNotice(n)
            }
            pollStatus()
            main.postDelayed(this, NOTICE_INTERVAL_MS)
        }
    }

    private fun pollStatus() {
        val line = runCatching { HorizonNative.nativeHostStatus() }.getOrNull() ?: return
        if (line.isEmpty() || line == lastStatus) return
        lastStatus = line
        val s = CsEngineStatus.parse(line) ?: return
        runCatching { DiscordPresence.onEngineScene(s.scene, s.world, s.serverHost, s.serverPort.takeIf { it > 0 } ?: 25565) }
    }

    /** A friends event from the engine as a system notification (the engine shows it in game too); tapping returns here. */
    private fun showNotice(n: CsEngineNotice) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            FriendsNotifier.ensureChannel()
            val open = Intent(this, CsEngineGameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            val pi = PendingIntent.getActivity(this, noticeId, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val b = NotificationCompat.Builder(this, FriendsNotifier.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_friends).setContentTitle(n.title).setContentText(n.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(n.text)).setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH).setContentIntent(pi)
            getSystemService(NotificationManager::class.java)?.notify(noticeId++, b.build())
        } catch (t: Throwable) { CsLog.w(TAG, "friends notice not shown: ${t.message}") }
    }

    // ------------------------------------------------------------------------------------------------ commands & menu
    private fun onCommand(a: InputAction) {
        when (a) {
            InputAction.ShowKeyboard -> showKeyboard()
            InputAction.ToggleOverlay -> toggleControls()
            InputAction.LauncherMenu -> openMenu()
            InputAction.ToggleVirtualMouse -> toggleVirtualMouse()
            InputAction.ToggleRecording -> main.post { Toast.makeText(this, "Recording is not available in the CS Engine yet", Toast.LENGTH_SHORT).show() }
            is InputAction.SwitchMode -> touch.switchMode(a.mode)
            is InputAction.Command -> typeCommands(a)
            else -> {}
        }
        overlay.invalidate()
    }

    /** Chat commands: T, the text, Enter — as on a keyboard. */
    private fun typeCommands(a: InputAction.Command) {
        val lines = pro.cslauncher.core.controls.CommandScript.lines(a.text, a.autoSlash)
        var delay = 0L
        for (line in lines) {
            main.postDelayed({ tapKey(Glfw.KEY_T) }, delay)
            main.postDelayed({ HorizonNative.nativeHostText(line) }, delay + 150)
            main.postDelayed({ tapKey(Glfw.KEY_ENTER) }, delay + 250)
            delay += 400
        }
    }

    private fun tapKey(k: Int) { CsEngineKeys.token(k)?.let { HorizonNative.nativeHostKey(it, true); HorizonNative.nativeHostKey(it, false) } }

    fun openMenu() { physical.releaseAll(); touch.cancelAll(); sink.releaseAll(); menuOpen.value = true; updatePointerCapture(); syncGyro() }
    override fun closeOverlays() { menuOpen.value = false; skinOpen.value = false; syncGyro(); overlay.post { focusGameInput(); updatePointerCapture() } }
    /** Keyboard button / menu: opens the keyboard (or closes it when it is already open). */
    override fun showKeyboard() {
        closeOverlays()
        main.postDelayed({
            if (imeVisible && (userKeyboard || keyboardOpen)) { userKeyboard = false; sink.manualKeyboard = false; setKeyboard(false) }
            else { userKeyboard = true; sink.manualKeyboard = !keyboardOpen; setKeyboard(true) }
        }, 120)
    }
    override fun toggleControls() { touch.overlayHidden = !touch.overlayHidden; controlsHidden.value = touch.overlayHidden; overlay.invalidate() }
    override fun toggleVirtualMouse() {
        val on = !virtualMouse.value
        val s = settings.copy(cursor = settings.cursor.withVirtualMouse(on))
        settings = s; cursor.settings = s.cursor; virtualMouse.value = on
        if (on && !grabbed) sink.cursorAbsolute(cursor.x, cursor.y)
        overlay.invalidate()
        Services.settings.update { it.copy(cursor = s.cursor) }
    }
    override fun editControls() {
        closeOverlays()
        childFlow = true
        startActivityForResult(Intent(this, ControlEditorEngineActivity::class.java).putExtra(ControlEditorActivity.EXTRA_LAYOUT, touch.layout.id), REQUEST_EDITOR)
    }
    override fun hudEditor() { closeOverlays(); main.postDelayed({ sink.hostCommand(CsEngineCommands.HUD_EDIT) }, 150) }
    override fun openSkin() { physical.releaseAll(); menuOpen.value = false; skinVersion.value++; skinOpen.value = true; updatePointerCapture(); syncGyro() }
    override fun exitGame() { closeOverlays(); main.postDelayed({ sink.hostCommand(CsEngineCommands.EXIT) }, 150) }
    override fun report() { closeOverlays(); shareReport() }
    override fun engineLabel(): String = CsEngine.label(this)
    override fun profileName(): String = profile?.name ?: CsEngineSpec.DISPLAY_NAME

    // ------------------------------------------------------------------------------------------------ skin & cape
    override fun skinSelection(): CsEngineSkins.Selection? = skins?.resolve()
    override fun pickSkin(cape: Boolean) {
        val pick = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png")
        childFlow = true
        try { startActivityForResult(Intent.createChooser(pick, null), if (cape) REQUEST_CAPE else REQUEST_SKIN) }
        catch (e: android.content.ActivityNotFoundException) { childFlow = false; Toast.makeText(this, "No file picker is available", Toast.LENGTH_LONG).show() }
    }
    override fun editSkin(action: (CsEngineSkins) -> Unit) {
        val s = skins ?: return
        Thread {
            val error = runCatching { action(s); pushSkin() }.exceptionOrNull()?.message
            main.post { skinVersion.value++; if (error != null) Toast.makeText(this, error, Toast.LENGTH_LONG).show() }
        }.start()
    }
    /** Hot-switches the running engine to the profile's current choice (also used by the next launch). */
    private fun pushSkin() {
        val sel = skins?.resolve() ?: return
        HorizonNative.nativeHostSkin(sel.skinPath, sel.model, sel.capePath)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EDITOR || requestCode == REQUEST_SKIN || requestCode == REQUEST_CAPE) childFlow = false
        when (requestCode) {
            REQUEST_EDITOR -> {
                val id = data?.getStringExtra(ControlEditorActivity.RESULT_LAYOUT) ?: touch.layout.id
                runCatching { ControlLayoutStore(Services.controlsDir).load(id) }.onSuccess {
                    touch.setLayout(it); touch.setCursorGrabbed(grabbed); overlay.invalidate()
                }
                sink.hostCommand(CsEngineCommands.BLUR)
            }
            REQUEST_SKIN, REQUEST_CAPE -> {
                val uri: Uri = data?.data?.takeIf { resultCode == RESULT_OK } ?: return
                val cape = requestCode == REQUEST_CAPE
                editSkin { s ->
                    val bytes = contentResolver.openInputStream(uri)?.use { readLimited(it, 2 * 1024 * 1024) }
                        ?: throw IllegalArgumentException("The file could not be read")
                    if (cape) s.setCape(bytes) else s.setSkin(bytes, s.resolve().let { it.ownSkin && it.slim })
                }
            }
        }
    }

    private fun readLimited(input: java.io.InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n); if (out.size() > limit) throw IllegalArgumentException("The file is too large")
        }
        return out.toByteArray()
    }

    // ------------------------------------------------------------------------------------------------ report
    /** One text file: the engine's own (redacted) diagnostics log, exit report, input diagnostics and device info. */
    private fun shareReport() {
        writeInputDiagnostics("report")
        val home = CsEngine.home(this)
        val text = CsEngineReport.build(this, listOf(
            "engine: " + runCatching { HorizonNative.nativeVersion() }.getOrDefault("?"),
            "profile: ${profile?.name}",
            "grabbed: $grabbed · virtual mouse: ${virtualMouse.value} · controls hidden: ${touch.overlayHidden}",
        ), runCatching { HorizonNative.nativeDiagnosticsSummary(home.absolutePath) }.getOrNull())
        try { CsEngineReport.share(this, text) } catch (t: Throwable) { Toast.makeText(this, "Report not created: ${t.message}", Toast.LENGTH_LONG).show() }
    }

    /** Small JSON next to the engine's exit report: device, both windows, control state and forwarded-event counters. */
    private fun writeInputDiagnostics(reason: String) {
        runCatching {
            val dm = resources.displayMetrics
            val o = buildJsonObject {
                put("reason", reason); put("time", System.currentTimeMillis())
                put("device", "${Build.MANUFACTURER} ${Build.MODEL}"); put("android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                put("display", "${dm.widthPixels}x${dm.heightPixels} @${dm.densityDpi}dpi")
                put("engine_window", "${window.decorView.width}x${window.decorView.height}")
                put("control_window", "${overlayRoot?.width}x${overlayRoot?.height}")
                put("overlay_attached", overlayAttached); put("overlay_focus", overlayRoot?.hasWindowFocus() == true)
                put("grabbing", grabbed); put("virtual_mouse", virtualMouse.value); put("controls_hidden", touch.overlayHidden)
                put("controls", touch.layout.id)
                put("sent_keys", counters[0]); put("sent_pointer", counters[1]); put("sent_buttons", counters[2]); put("sent_text", counters[3])
            }
            pro.cslauncher.core.util.FsUtil.writeAtomic(File(CsEngine.home(this), CsEngine.INPUT_DIAGNOSTICS).toPath(), o.toString())
        }.onFailure { CsLog.w(TAG, "input diagnostics not written: ${it.message}") }
    }

    // ------------------------------------------------------------------------------------------------ physical keyboard / mouse / gamepad
    private fun physicalInput() {
        if (settings.touch.hideOverlayWithPhysicalInput && !touch.overlayHidden) { touch.overlayHidden = true; controlsHidden.value = true; overlay.invalidate() }
    }

    private fun handleKey(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        if (e.isFromSource(InputDevice.SOURCE_GAMEPAD) || e.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            if (e.repeatCount == 0 && gamepad.onButton(e.keyCode, down)) { physicalInput(); return true }
        }
        if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || e.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) return false
        if (e.keyCode == AndroidKeyMap.KEYCODE_BACK && e.source and InputDevice.SOURCE_KEYBOARD == 0) {
            // Touch-device back: Escape (pause / close screens), sent once on release.
            if (!down) { tapKey(Glfw.KEY_ESCAPE); counters[0]++ }
            return true
        }
        if (e.action == KeyEvent.ACTION_MULTIPLE) {
            @Suppress("DEPRECATION") e.characters?.let { HorizonNative.nativeHostText(it); counters[3]++; return true }
        }
        val k = (if (e.keyCode == AndroidKeyMap.KEYCODE_BACK) Glfw.KEY_ESCAPE else AndroidKeyMap.toGlfw(e.keyCode)) ?: return false
        val mods = AndroidKeyMap.modsFromMetaState(e.metaState)
        physical.key(e.deviceId, k, down, e.repeatCount > 0, mods)
        // Printable characters go to an open text field as text (only while the engine asked for the keyboard).
        if (down && keyboardOpen && mods and Glfw.MOD_CONTROL == 0) e.unicodeChar.takeIf { it >= ' '.code && it != 127 }?.let {
            HorizonNative.nativeHostText(String(Character.toChars(it))); counters[3]++
        }
        if (e.isFromSource(InputDevice.SOURCE_KEYBOARD) && e.device?.isVirtual == false) {
            physicalInput()
            if (overlay.textEditorEnabled) { userKeyboard = false; sink.manualKeyboard = false; setKeyboard(false) }
        }
        return true
    }

    private fun genericMotion(e: MotionEvent): Boolean {
        if (menuOpen.value || skinOpen.value) return false
        if (e.isFromSource(InputDevice.SOURCE_JOYSTICK) && e.actionMasked == MotionEvent.ACTION_MOVE) {
            val rx = e.getAxisValue(MotionEvent.AXIS_Z); val ry = e.getAxisValue(MotionEvent.AXIS_RZ)
            gamepad.onAxes(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y), rx, ry,
                maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)), maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)))
            val active = kotlin.math.abs(rx) > 0.1f || kotlin.math.abs(ry) > 0.1f
            if (active && !padActive) { padActive = true; lastPadTick = SystemClock.uptimeMillis(); main.post(padTicker) } else if (!active) padActive = false
            physicalInput(); return true
        }
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) return handleMouse(e, relative = false)
        return false
    }
    private val padTicker = object : Runnable {
        override fun run() { if (!padActive) return; val now = SystemClock.uptimeMillis(); gamepad.tick(now - lastPadTick); lastPadTick = now; overlay.invalidate(); main.postDelayed(this, 16) }
    }

    private fun refreshPhysicalMouse() {
        if (!::overlay.isInitialized) return
        val connected = PhysicalMouse.connected()
        if (connected) cursor.externalMouseActive = true
        else { cursor.externalMouseActive = false; pointerMotion.reset() }
        overlay.invalidate(); updatePointerCapture()
    }
    private fun focusGameInput() {
        if (::overlay.isInitialized && !menuOpen.value && !skinOpen.value && overlay.hasWindowFocus()) overlay.requestFocus()
    }
    private fun updatePointerCapture() {
        if (!::overlay.isInitialized) return
        if (cursor.externalMouseActive && !menuOpen.value && !skinOpen.value && !overlay.textEditorEnabled && overlay.hasWindowFocus()) {
            focusGameInput()
            if (!overlay.hasPointerCapture()) overlay.requestPointerCapture()
        } else if (overlay.hasPointerCapture()) overlay.releasePointerCapture()
    }
    private fun handleMouse(e: MotionEvent, relative: Boolean): Boolean {
        if (menuOpen.value || skinOpen.value) return false
        cursor.externalMouseActive = true; physicalInput()
        val mods = AndroidKeyMap.modsFromMetaState(e.metaState)
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE -> {
                counters[1]++
                val delta = if (relative) {
                    val dx = if (e.isFromSource(InputDevice.SOURCE_TOUCHPAD)) e.getAxisValue(MotionEvent.AXIS_RELATIVE_X) else e.x
                    val dy = if (e.isFromSource(InputDevice.SOURCE_TOUCHPAD)) e.getAxisValue(MotionEvent.AXIS_RELATIVE_Y) else e.y
                    pointerMotion.captured(e.deviceId, dx, dy)
                } else pointerMotion.absolute(e.deviceId, e.x, e.y)
                if (delta != null) {
                    val (dx, dy) = delta
                    if (grabbed) HorizonNative.nativeHostLook(dx.toDouble(), dy.toDouble())
                    else { cursor.moveAbsolute(cursor.x + dx, cursor.y + dy); sink.cursorAbsolute(cursor.x, cursor.y); overlay.invalidate() }
                }
                if (!relative) updatePointerCapture()
            }
            MotionEvent.ACTION_SCROLL -> HorizonNative.nativeHostScroll(e.getAxisValue(MotionEvent.AXIS_HSCROLL), e.getAxisValue(MotionEvent.AXIS_VSCROLL))
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                if (!relative) {
                    val d = pointerMotion.absolute(e.deviceId, e.x, e.y)
                    if (!grabbed && d != null) cursor.moveAbsolute(cursor.x + d.first, cursor.y + d.second)
                }
                if (!grabbed) { sink.cursorAbsolute(cursor.x, cursor.y); overlay.invalidate() }
                if (!relative) updatePointerCapture()
            }
        }
        PhysicalMouse.updateButtons(physical, e, mods)
        return true
    }

    // ------------------------------------------------------------------------------------------------ lifecycle
    /*
     * ANR defence: these NativeActivity callbacks park the UI thread until the engine thread answers a glue command.
     * The engine keeps no Java saved state and renders continuously, so they are answered here immediately.
     */
    override fun onSaveInstanceState(outState: Bundle) {}
    override fun surfaceRedrawNeeded(holder: SurfaceHolder) {}
    override fun surfaceRedrawNeededAsync(holder: SurfaceHolder, drawingFinished: Runnable) { drawingFinished.run() }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    override fun onResume() {
        super.onResume()
        if (overlayRoot == null) return
        if (wasBackgrounded) {
            Services.settings.reload(); settings = Services.settings.state.value; gyroSettings.value = settings.gyro
            showMenuHandle.value = settings.touch.showMenuHandle
            menuHandleSizeDp.value = settings.touch.menuHandleSizeDp
            if (::overlay.isInitialized) {
                overlay.showMenuHandle = settings.touch.showMenuHandle
                overlay.menuHandleSizeDp = settings.touch.menuHandleSizeDp
            }
            wasBackgrounded = false
        }
        startPolling(); owner.move(Lifecycle.Event.ON_RESUME); syncGyro()
    }
    override fun onPause() {
        if (overlayRoot != null) {
            stopPolling(); if (::gyro.isInitialized) gyro.stop()
            physical.releaseAll(); touch.cancelAll(); gamepad.releaseAll(); padActive = false; overlay.releasePointerCapture()
            runCatching { sink.releaseAll() }
            owner.move(Lifecycle.Event.ON_PAUSE)
            writeInputDiagnostics("pause")
        }
        super.onPause()
    }
    override fun onStart() { super.onStart(); if (::backgroundLease.isInitialized) backgroundLease.release(); runCatching { DiscordPresence.setAway(false) } }
    override fun onStop() {
        super.onStop()
        if (!isFinishing && !isChangingConfigurations) {
            if (!childFlow) wasBackgrounded = true
            runCatching { DiscordPresence.setAway(true) }
            if (::settings.isInitialized) when (pro.cslauncher.core.settings.backgroundAction(isFinishing, isChangingConfigurations, childFlow, settings.keepGameInBackground)) {
                pro.cslauncher.core.settings.BackgroundAction.KEEP -> if (::backgroundLease.isInitialized) backgroundLease.acquire()
                pro.cslauncher.core.settings.BackgroundAction.CLOSE -> pro.cslauncher.app.game.RunningGameServiceBase.requestClose(this, pro.cslauncher.app.game.RunningEngineService::class.java)
                pro.cslauncher.core.settings.BackgroundAction.NONE -> Unit
            }
        }
    }

    private fun markEngineEnded(stoppedByUser: Boolean = false) {
        runCatching { pro.cslauncher.core.launch.SessionTracker.markEngineEnded(File(filesDir, "cs-engine-playing").toPath(), stoppedByUser = stoppedByUser) }
    }

    override fun forceCloseGame() {
        closeOverlays()
        markEngineEnded(stoppedByUser = true)
        runCatching { DiscordPresence.gameExiting() }
        finishAndRemoveTask()
        Process.killProcess(Process.myPid())
    }

    override fun onDestroy() {
        markEngineEnded()
        if (::gyro.isInitialized) gyro.stop()
        if (::backgroundLease.isInitialized) backgroundLease.release()
        mic.stop()
        main.removeCallbacks(noticePoll); main.removeCallbacks(padTicker)
        if (overlayRoot != null) {
            getSystemService(InputManager::class.java).unregisterInputDeviceListener(inputDevices)
            runCatching { DiscordPresence.gameExiting() }
            writeInputDiagnostics("destroy")
            owner.move(Lifecycle.Event.ON_DESTROY)
            detachOverlay()
        }
        pro.cslauncher.app.game.RunningGame.clear()
        pro.cslauncher.app.game.RunningGameServiceBase.stop(this, pro.cslauncher.app.game.RunningEngineService::class.java)
        super.onDestroy()
        // The engine exits itself after saving; make sure no cached process lingers if it did not.
        CsLog.i(TAG, "engine activity destroyed, exit report ${if (File(CsEngine.home(this), CsEngine.EXIT_FILE).isFile) "present" else "missing"}")
        if (!isChangingConfigurations) Process.killProcess(Process.myPid())
    }

    /** Lifecycle + saved state for the Compose layer in the control window (NativeActivity is a plain Activity). */
    private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val registry = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
        override val viewModelStore = ViewModelStore()
        init { controller.performAttach(); controller.performRestore(null) }
        fun move(e: Lifecycle.Event) {
            val current = registry.currentState
            if (current == Lifecycle.State.DESTROYED) return
            val down = e == Lifecycle.Event.ON_PAUSE || e == Lifecycle.Event.ON_STOP || e == Lifecycle.Event.ON_DESTROY
            if (down && e.targetState >= current) return
            if (!down && e.targetState <= current) return
            registry.handleLifecycleEvent(e)
            if (e == Lifecycle.Event.ON_DESTROY) viewModelStore.clear()
        }
    }
}

/** The control editor over the running engine (engine process). */
class ControlEditorEngineActivity : ControlEditorActivity()
