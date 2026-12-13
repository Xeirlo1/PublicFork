package pro.cslauncher.app.game
import pro.cslauncher.core.controls.InputAction
import pro.cslauncher.core.activity.ActivityKind
import kotlin.math.roundToInt
import pro.cslauncher.core.activity.ActivityItem

import pro.cslauncher.core.launch.AndroidRuntimeEnv
import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pro.cslauncher.app.BuildConfig
import pro.cslauncher.app.Services
import pro.cslauncher.app.ui.SystemBars
import pro.cslauncher.app.record.RecorderService
import pro.cslauncher.core.controls.*
import pro.cslauncher.core.launch.JvmOptionNormalizer
import pro.cslauncher.core.launch.LaunchPlan
import pro.cslauncher.core.settings.AudioSourceChoice
import pro.cslauncher.core.settings.LauncherSettings
import pro.cslauncher.core.settings.Resolutions
import pro.cslauncher.core.settings.withVirtualMouse
import pro.cslauncher.core.util.CsJson
import java.io.File
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import kotlin.concurrent.thread

/**
 * Hosts the game VM in the ":game" process: a SurfaceView for the GLFW/EGL window plus the touch overlay.
 * The launcher process prepares and verifies everything and writes plan.json; this activity only executes it.
 */
class GameActivity : ComponentActivity(), SurfaceHolder.Callback, NativeBridge.Listener, GameMenuHost, GameLogHost {
    companion object {
        const val EXTRA_SESSION_DIR = "sessionDir"; const val EXTRA_ACCOUNT_ID = "accountId"
        const val EXTRA_FINGERPRINT = "fingerprint"; const val EXTRA_RENDER_SCALE = "renderScale"
        const val EXTRA_RES_WIDTH = "resolutionWidth"; const val EXTRA_RES_HEIGHT = "resolutionHeight"
        /** Discord presence: the playing account's name and skin source (https URL or file path). */
        const val EXTRA_PLAYER_NAME = "playerName"; const val EXTRA_PLAYER_SKIN = "playerSkin"
        @Volatile private var started = false   // one game per process
    }

    private lateinit var plan: LaunchPlan
    private lateinit var launcherSettings: LauncherSettings
    private lateinit var engine: TouchEngine
    private lateinit var cursor: DynamicCursor
    private lateinit var surfaceView: SurfaceView
    private lateinit var overlay: TouchOverlayView
    private lateinit var gamepad: GamepadEngine
    private lateinit var sink: GameInputSink
    @Volatile private var session: GameSession? = null
    private val main = Handler(Looper.getMainLooper())
    private val cleanedUp = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var coordMapper = CursorCoordMapper.IDENTITY
    private var lastSurfaceW = 0; private var lastSurfaceH = 0
    private var lastRenderW = 0; private var lastRenderH = 0
    private var userScale = 1f
    private var customResW: Int? = null
    private var customResH: Int? = null
    private var grabbed = false
    private lateinit var gyro: GyroController
    private lateinit var backgroundLease: BackgroundGameLease
    private var gameResumed = false
    private var childFlow = false
    private var wasBackgrounded = false
    private var imeSeen = false
    private val pointerMotion = PhysicalPointerMotion()
    private val physical = PhysicalInput(
        { key, action, mods -> NativeBridge.sendKey(key, Glfw.scancodeFor(key), action, mods) },
        { button, down, mods -> NativeBridge.sendMouseButton(button, if (down) Glfw.PRESS else Glfw.RELEASE, mods) },
    )
    private val inputDevices = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) { refreshPhysicalMouse() }
        override fun onInputDeviceChanged(deviceId: Int) { refreshPhysicalMouse() }
        override fun onInputDeviceRemoved(deviceId: Int) { physical.releaseDevice(deviceId); pointerMotion.removeDevice(deviceId); refreshPhysicalMouse() }
    }
    private var hotbarOptions = JavaHotbarOptions()
    private var padActive = false
    private var lastPadTick = 0L
    // ---- in-game menu, live settings, FPS read-out
    private val live = androidx.compose.runtime.mutableStateOf(LauncherSettings())
    override val settings: androidx.compose.runtime.State<LauncherSettings> get() = live
    private val menuOpen = androidx.compose.runtime.mutableStateOf(false)
    private val menuTab = androidx.compose.runtime.mutableStateOf(GameMenuTab.QUICK)
    private lateinit var menuView: androidx.compose.ui.platform.ComposeView
    // Full-screen game log (GameLogConsole). Opened automatically while the game starts unless turned off in Settings;
    // that automatic console closes itself once the game renders, unless the user interacted with it.
    private val logOpen = androidx.compose.runtime.mutableStateOf(false)
    private lateinit var logView: androidx.compose.ui.platform.ComposeView
    @Volatile private var logAuto = false
    @Volatile private var firstFrames = false
    override val starting: Boolean get() = !firstFrames
    private val vulkan get() = plan.vulkan || plan.vulkanMods.isNotEmpty()
    // Stall watchdog: while starting, if the game writes nothing for STALL_MS, its Java threads are dumped into the log
    // once, so a report shows where it waits (a big modpack can also just be slow, so nothing is stopped).
    private var lastLogLen = -1L
    private var lastLogChange = 0L
    private var stallDumped = false
    private val STALL_MS = 120_000L
    private val startupWatch = object : Runnable {
        override fun run() {
            val len = runCatching { gameLog.length() }.getOrDefault(0L)
            val now = android.os.SystemClock.uptimeMillis()
            if (len != lastLogLen) { lastLogLen = len; lastLogChange = now }
            else if (!stallDumped && now - lastLogChange > STALL_MS) { stallDumped = true; dumpThreads { } }
            // A few presented frames = the game window is up and rendering (Vulkan renderers count in glfwPollEvents).
            if (runCatching { NativeBridge.frameCount() }.getOrDefault(0L) >= 12) {
                firstFrames = true
                if (logAuto) closeLog()
                return
            }
            main.postDelayed(this, 400)
        }
    }
    private var hudFrames = -1L; private var hudAt = 0L; @Volatile private var fps = 0
    private var surfaceSize = "?"
    private val saveSettings = Runnable { val s = live.value; Services.settings.update { it.copy(touch = s.touch, cursor = s.cursor, gyro = s.gyro) } }

    /**
     * Saves an in-game render-scale change to the instance after the slider settles. Debounced through the main handler so
     * dragging the slider never writes the profile file dozens of times, and off the main thread so it cannot stutter a frame.
     */
    private val saveRenderScale = Runnable {
        val profileId = plan.profileId
        val scale = userScale
        Thread {
            runCatching {
                Services.profiles.load().profiles.firstOrNull { it.id == profileId }?.let { prof ->
                    Services.profiles.upsert(prof.copy(renderScale = scale, resolutionWidth = null, resolutionHeight = null))
                }
            }.onFailure { android.util.Log.w("CSGame", "saving render scale: ${it.message}") }
        }.apply { isDaemon = true; name = "cs-save-render-scale" }.start()
    }

    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        childFlow = false
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) startRecorder(r.resultCode, data)
        else Toast.makeText(this, "Screen capture permission was not granted", Toast.LENGTH_SHORT).show()
    }
    private val controlEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        childFlow = false
        // Reload whatever was saved (the same layout, or another one the user opened and saved) and apply it live.
        val id = r.data?.getStringExtra(pro.cslauncher.app.ui.ControlEditorActivity.RESULT_LAYOUT) ?: engine.layout.id
        runCatching { ControlLayoutStore(Services.controlsDir).load(id) }.onSuccess { engine.setLayout(it); overlay.invalidate(); updateHud() }
        immersive()
    }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(this, "Audio permission denied: recording without game or microphone audio", Toast.LENGTH_LONG).show()
        requestProjection()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = intent.getStringExtra(EXTRA_SESSION_DIR)
        val loaded = dir?.let { runCatching { CsJson.decodeFromString(LaunchPlan.serializer(), File(it, "plan.json").readText()) }.getOrNull() }
        if (loaded == null) { fatal("The launch plan is missing or unreadable. Start the game from the launcher again."); return }
        plan = loaded
        launcherSettings = Services.settings.state.value
        userScale = intent.getFloatExtra(EXTRA_RENDER_SCALE, 1f).coerceIn(0.25f, 1f)
        customResW = intent.getIntExtra(EXTRA_RES_WIDTH, 0).takeIf { it > 0 }
        customResH = intent.getIntExtra(EXTRA_RES_HEIGHT, 0).takeIf { it > 0 }
        backgroundLease = BackgroundGameLease(this)
        gyro = GyroController(this) { dx, dy -> NativeBridge.sendCursorDelta(dx.toDouble(), dy.toDouble()) }
        val density = resources.displayMetrics.density

        cursor = DynamicCursor(launcherSettings.cursor)
        sink = GameInputSink({ currentMapper() }, ::onCommand)
        val layout = ControlLayoutStore(Services.controlsDir).load(plan.controlLayoutId)
        engine = TouchEngine(layout, Geometry(1, 1, density), launcherSettings.touch, sink, cursor = cursor)
        refreshHotbarOptions()
        engine.hotbarTouch = object : HotbarTouch {
            override fun slotAt(x: Float, y: Float): Int? = JavaHotbarGeometry.slotAt(
                currentMapper(), hotbarOptions.guiScale, hotbarOptions.forceUnicode, x, y)
            override fun select(slot: Int) {
                when (val binding = hotbarOptions.bindings.getOrNull(slot)) {
                    is InputAction.Key -> engine.tracker.tapKey(binding.key)
                    is InputAction.Mouse -> engine.tracker.clickButton(binding.button)
                    else -> Unit
                }
            }
        }
        gamepad = GamepadEngine(GamepadMapping(), engine.tracker, sink, density, cursor)

        // The game window starts with a free pointer (title screen); native code confirms it when the window exists.
        engine.setCursorGrabbed(false); gamepad.cursorGrabbed = false

        val surface = SurfaceView(this).apply { holder.addCallback(this@GameActivity) }
        surfaceView = surface
        // On Android 14+ keep the rendering surface while the view remains attached, even when hidden.
        // This helps avoid surface loss on background/return; the OS may still detach it or kill the process.
        if (Build.VERSION.SDK_INT >= 34) SurfaceLifecycle34.keep(surface)
        overlay = TouchOverlayView(this, engine, cursor, File(plan.workingDir))
        overlay.textEditorEnabled = false
        overlay.dismissKeyboard = { hideGameKeyboard() }
        overlay.pointerCaptureChanged = { pointerMotion.reset() }
        overlay.physicalKeyHandler = { event -> if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) handleKey(event) else false }
        overlay.physicalMouseHandler = { event -> handleMouse(event, relative = false) }
        surface.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refreshCoordMapper() }
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refreshCoordMapper() }
        overlay.setOnCapturedPointerListener { _, e -> onCapturedPointer(e) }
        overlay.onMenuHandle = { openMenu() }
        overlay.onStopRecording = { if (RecorderService.state.value.recording) toggleRecording() }
        overlay.onRecordCursor = { visible, x, y, size, color ->
            runCatching { NativeBridge.setRecordCursor(visible, x, y, size, color) }
        }
        // INVISIBLE (not GONE) while closed: the menu stays composed and laid out, so opening it only has to draw it
        // (composing the whole panel on the first tap made the menu button feel laggy while the game was rendering).
        menuView = androidx.compose.ui.platform.ComposeView(this).apply {
            visibility = View.INVISIBLE
            setContent {
                val s = live.value
                pro.cslauncher.app.ui.theme.CsTheme(s.reduceTransparency, s.reduceMotion) {
                    GameMenu(this@GameActivity, menuOpen.value, menuTab.value)
                }
            }
        }
        val root = FrameLayout(this)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1)); root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.addView(menuView, FrameLayout.LayoutParams(-1, -1))
        // CS Friends: new invites/requests/messages slide in at the top; tapping opens the menu's Friends tab.
        val friendsBanner = androidx.compose.ui.platform.ComposeView(this).apply {
            setContent {
                val s = live.value
                pro.cslauncher.app.ui.theme.CsTheme(s.reduceTransparency, s.reduceMotion) {
                    pro.cslauncher.app.friends.FriendsBanner(androidx.compose.ui.Modifier.padding(top = 8.dp), inGame = true, onOpen = { openMenu(GameMenuTab.FRIENDS) }, onJoin = null)
                }
            }
        }
        root.addView(friendsBanner, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL))
        // LAN discovery prompts once, but never publishes a tunnel without a tap and address choice.
        val hostBanner = androidx.compose.ui.platform.ComposeView(this).apply {
            setContent {
                val s = live.value
                pro.cslauncher.app.ui.theme.CsTheme(s.reduceTransparency, s.reduceMotion) {
                    HostReadyBanner(menuOpen.value || logOpen.value) {
                        openMenu(GameMenuTab.HOSTING)
                        pro.cslauncher.app.hosting.WorldHost.requestHostChoice()
                    }
                }
            }
        }
        root.addView(hostBanner, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL))
        logView = androidx.compose.ui.platform.ComposeView(this).apply {
            visibility = View.GONE
            setContent {
                if (logOpen.value) {
                    val s = live.value
                    pro.cslauncher.app.ui.theme.CsTheme(s.reduceTransparency, s.reduceMotion) {
                        GameLogConsole(
                            this@GameActivity,
                            onClose = { closeLog() },
                            onUserAction = { logAuto = false },
                            useDialog = false
                        )
                    }
                }
            }
        }
        root.addView(logView, FrameLayout.LayoutParams(-1, -1))
        if (launcherSettings.showLogWhileStarting) setLogOpen(open = true, auto = true)
        main.postDelayed(startupWatch, 400)
        setContentView(root)
        getSystemService(InputManager::class.java).registerInputDeviceListener(inputDevices, main)
        overlay.post { refreshPhysicalMouse(); focusGameInput() }
        applyLive(launcherSettings)
        lifecycleScope.launch { Services.settings.state.collect { s -> if (s.touch != live.value.touch || s.cursor != live.value.cursor || s.gyro != live.value.gyro || s.keepGameInBackground != live.value.keepGameInBackground || s.ignoreNotch != live.value.ignoreNotch || s.fullscreenLauncher != live.value.fullscreenLauncher) applyLive(s) } }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val visible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (visible) imeSeen = true else if (imeSeen) {
                imeSeen = false; overlay.textEditorEnabled = false; updatePointerCapture(); syncGyro()
                // Android 10 keeps the navigation bar on screen after an IME session (CSL2 works around it the same
                // way): hide it again a moment later, when the keyboard animation has finished.
                main.postDelayed({ if (!imeSeen) immersive() }, 150)
            }
            updateGeometry(insets); insets
        }
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateGeometry(ViewCompat.getRootWindowInsets(root)) }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyRefreshRate()
        immersive()
        startPresence()
        startRunningNotice()
        pro.cslauncher.app.hosting.WorldHost.prepare(plan.presence?.minecraftVersion ?: plan.versionId)
        pro.cslauncher.app.friends.FriendsClient.setBackground(true)   // in-game banners for invites and messages
        lifecycleScope.launch {
            pro.cslauncher.app.hosting.WorldHost.events.collect { e ->
                val msg = when (e) {
                    is pro.cslauncher.app.hosting.WorldHost.Event.GuestJoined -> "${e.name} joined your world"
                    is pro.cslauncher.app.hosting.WorldHost.Event.GuestLeft -> "${e.name} left your world"
                    is pro.cslauncher.app.hosting.WorldHost.Event.Refused -> "${e.name} was refused: ${e.reason}"
                    else -> null
                }
                msg?.let { Toast.makeText(this@GameActivity, it, Toast.LENGTH_SHORT).show() }
            }
        }
        NativeBridge.listener = this
        onBackPressedDispatcher.addCallback(this) { if (logOpen.value) closeLog() else if (menuOpen.value) closeMenu() else tapKey(Glfw.KEY_ESCAPE) }
        lifecycleScope.launch {
            var shownNotice: String? = null
            RecorderService.state.collect { s ->
                overlay.recording = s.recording; overlay.recordingPaused = s.paused
                s.error?.let { Toast.makeText(this@GameActivity, it, Toast.LENGTH_LONG).show() }
                if (s.notice != null && s.notice != shownNotice) Toast.makeText(this@GameActivity, s.notice, Toast.LENGTH_LONG).show()
                shownNotice = s.notice
            }
        }
    }

    /** The game's options are saved when the player leaves its settings screen. Refresh on returning to gameplay,
     * rather than reading from disk for every motion event. Supports changes made during this session. */
    private fun refreshHotbarOptions() {
        hotbarOptions = runCatching {
            JavaHotbarOptions.fromOptions(pro.cslauncher.core.content.OptionsFile(File(plan.workingDir, "options.txt").toPath()).read())
        }.getOrElse { JavaHotbarOptions() }
    }

    private fun updateGeometry(insets: WindowInsetsCompat?) {
        if (overlay.width == 0) return
        // "Ignore notch": the game draws beside the camera too, and the controls may use that strip as well.
        val cut = if (live.value.ignoreNotch) null else insets?.getInsets(WindowInsetsCompat.Type.displayCutout())
        val scale = live.value.touch.controlsScale.coerceIn(0.5f, 2f)
        val d = resources.displayMetrics.density * scale
        engine.setGeometry(Geometry(overlay.width, overlay.height, d, cut?.left ?: 0, cut?.top ?: 0, cut?.right ?: 0, cut?.bottom ?: 0,
            (launcherSettings.touch.safeAreaPaddingDp * resources.displayMetrics.density).toInt(), controlsScale = scale))
    }

    /**
     * Fullscreen for the game, through the same CSL2-style helper the launcher uses: bars hidden as
     * immersive-sticky, window extended into the cutout when "ignore notch" is on, bars shown again instantly
     * when the player switches fullscreen off in the in-game menu. The game surface is inset (not drawn under
     * the bars) while they are shown.
     */
    private fun immersive() {
        SystemBars.apply(this, live.value.fullscreenLauncher, live.value.ignoreNotch, edgeToEdge = live.value.fullscreenLauncher)
    }

    // ---------------------------------------------------------------- surface lifecycle
    override fun surfaceCreated(holder: SurfaceHolder) {}
    /** Display refresh rate chosen for the game (0 = system default). */
    private var targetHz = 0f

    /**
     * Many phones run apps at 60 Hz unless they ask for more. Pick the screen's fastest mode at the current resolution
     * (90/120/144 Hz) so frames above 60 FPS can be shown; with an FPS cap of 60 or less pick the slowest mode that
     * still fits the cap (saves battery). The game's own maxFps (options.txt) decides.
     */
    private fun applyRefreshRate() {
        if (!launcherSettings.highRefreshRate) return
        runCatching {
            val cap = pro.cslauncher.core.perf.GameTuning.gameFrameCap(File(plan.workingDir).toPath())
            @Suppress("DEPRECATION") val d = (if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay) ?: return
            val cur = d.mode
            val modes = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            val pick = (if (cap in 1..60) modes.filter { it.refreshRate >= cap - 0.5f }.minByOrNull { it.refreshRate } else modes.maxByOrNull { it.refreshRate }) ?: return
            targetHz = pick.refreshRate
            if (pick.modeId != cur.modeId || cap in 1..60) window.attributes = window.attributes.apply { preferredDisplayModeId = pick.modeId }
            android.util.Log.i("CSGame", "Display mode ${pick.refreshRate} Hz (game FPS cap ${if (cap == 0) "unlimited" else cap})")
        }
    }

    private fun refreshCoordMapper(): CursorCoordMapper {
        val sw = (if (::surfaceView.isInitialized && surfaceView.width > 0) surfaceView.width else lastSurfaceW).coerceAtLeast(1)
        val sh = (if (::surfaceView.isInitialized && surfaceView.height > 0) surfaceView.height else lastSurfaceH).coerceAtLeast(1)
        val rw = lastRenderW.takeIf { it > 0 } ?: sw
        val rh = lastRenderH.takeIf { it > 0 } ?: sh
        val ox = if (::surfaceView.isInitialized && ::overlay.isInitialized) surfaceView.left - overlay.left else 0
        val oy = if (::surfaceView.isInitialized && ::overlay.isInitialized) surfaceView.top - overlay.top else 0
        return CursorCoordMapper(sw, sh, rw, rh, ox, oy).also { coordMapper = it }
    }

    private fun currentMapper(): CursorCoordMapper {
        val cur = coordMapper
        if (!::surfaceView.isInitialized || !::overlay.isInitialized) return cur
        val ox = surfaceView.left - overlay.left; val oy = surfaceView.top - overlay.top
        return if (ox == cur.offsetX && oy == cur.offsetY) cur else refreshCoordMapper()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (Build.VERSION.SDK_INT >= 30 && targetHz > 0f) runCatching { holder.surface.setFrameRate(targetHz, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
        val (rw, rh) = CursorCoordMapper.renderSize(width, height, userScale, customResW, customResH)
        lastSurfaceW = width; lastSurfaceH = height; lastRenderW = rw; lastRenderH = rh
        refreshCoordMapper()
        surfaceSize = "${rw}×${rh}"
        NativeBridge.setSurface(holder.surface, width, height, rw, rh)
        if (!started) { started = true; startGame() }
        else if (!grabbed && ::cursor.isInitialized && ::sink.isInitialized) sink.cursorAbsolute(cursor.x, cursor.y)
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // Bounded wait so the game thread stops rendering into a surface that is about to disappear.
        if (!NativeBridge.releaseSurface(2000)) android.util.Log.w("CSGame", "Game thread did not release the surface within 2s")
    }

    // ---------------------------------------------------------------- VM start
    private fun startGame() = thread(name = "cs-game-start") {
        // The game's threads (render thread included) are created from this one and inherit its priority: ahead of
        // ordinary background work, still behind the UI thread so touch input stays responsive.
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) }
        try {
            val libjvm = plan.libjvm?.takeIf { File(it).isFile } ?: error("The selected Java runtime has no libjvm.so for ${Services.abi}. Re-import an Android build of the runtime.")
            var exec = plan
            if (plan.gameArgs.any { LaunchPlan.TOKEN_PLACEHOLDER in it }) {
                val id = intent.getStringExtra(EXTRA_ACCOUNT_ID) ?: error("No account selected")
                val token = Services.secrets.get("$id.mc") ?: error("The stored account session is unavailable. Sign in again in Accounts.")
                exec = plan.withSecret(token)
            }
            val s = GameSession(plan, intent.getStringExtra(EXTRA_FINGERPRINT)); session = s
            File(plan.sessionDir, "tmp").mkdirs()
            if (!NativeBridge.redirectStdio(plan.logFile)) error("Cannot create the game log file")
            // The offline skin is optional: if this runtime cannot load Java agents, play with the default skin instead of failing.
            if (exec.needsSkinServer && !AndroidRuntimeEnv.agentLibraries(libjvm, plan.javaMajor).all { it.isFile }) {
                println("[CSLauncher] This Java runtime has no java.lang.instrument libraries; playing with the default skin")
                exec = exec.withoutSkinServer()
            }
            if (exec.needsSkinServer) exec = try {
                val address = startSkinServer()
                println("[CSLauncher] Offline skin server listening on $address")
                exec.withSkinServer(address)
            } catch (e: Exception) {
                println("[CSLauncher] Offline skin server could not start (${e.message}); playing with the default skin")
                exec.withoutSkinServer()
            }
            exec = withHostAgent(exec, libjvm)
            val tmp = File(plan.sessionDir, "tmp").absolutePath
            val resolv = File(plan.sessionDir, "resolv.conf").apply { writeText(AndroidRuntimeEnv.resolvConf(systemDnsServers())) }
            val rt = AndroidRuntimeEnv.build(libjvm, plan.javaMajor, plan.nativeDirs, plan.rendererLibraries, tmp, plan.workingDir,
                resolv.absolutePath, java.util.TimeZone.getDefault().id, android.os.Build.VERSION.RELEASE, exec.jvmArgs,
                cxxShared = File(applicationInfo.nativeLibraryDir, "libc++_shared.so").takeIf { it.isFile }?.absolutePath)
            NativeBridge.updateLinkerPath(rt.linkerPath)
            NativeBridge.preloadLibraries(rt.preload.map { it.first }.toTypedArray(), rt.preload.map { it.second }.toBooleanArray())
                ?.let { error("The Java runtime could not be loaded: $it") }
            // LWJGL's dlopen is a tail call, so on Android 8 - 10 its libraries land in the "(anonymous)" linker
            // namespace: a second, window-less copy of libcsglfw and "not accessible" renderer libraries. Load
            // liblwjgl.so first (LWJGL searches org.lwjgl.librarypath in this order) and route its dlopen through us.
            plan.nativeDirs.map { File(it, "liblwjgl.so") }.firstOrNull { it.isFile }?.let {
                println("[CSLauncher] LWJGL linker fix: " + NativeBridge.fixLwjglLinker(it.absolutePath))
            }
            val env = LinkedHashMap<String, String>(rt.env)
            // MobileGlues and CSGE (MobileGlues 2.0 based) each keep config.json, shader cache and latest.log in their
            // own MG_DIR_PATH so switching between them never reuses the other's translated shaders.
            env["MG_DIR_PATH"] = File(plan.sessionDir, "../../renderer/${mgDirName(plan.rendererId)}").canonicalPath.also { File(it).mkdirs() }
            if (plan.rendererId == "csge") env["CS_LAUNCHER_PLUS_VERSION_CODE"] = BuildConfig.VERSION_CODE.toString()
            // Zink (Mesa): keep its shader cache with the other renderer data instead of HOME (= the game folder).
            if (plan.rendererId == "zink") env["MESA_SHADER_CACHE_DIR"] = File(plan.sessionDir, "../../renderer/zink").canonicalPath.also { File(it).mkdirs() }
            // MobileGlues settings (error filtering is required for 26.3+); it reads config.json from MG_DIR_PATH.
            plan.env[pro.cslauncher.core.renderer.MobileGluesConfig.ENV]?.let { cfg ->
                runCatching { File(env.getValue("MG_DIR_PATH"), "config.json").writeText(cfg) }
                    .onFailure { println("[CSLauncher] Could not write the MobileGlues config: ${it.message}") }
                println("[CSLauncher] MobileGlues config: " + cfg.replace(Regex("\\s+"), " "))
            }
            env["CS_CONTEXT"] = plan.rendererContext
            plan.rendererLibraries["gl"]?.let { env["CS_GL_LIB"] = it }
            plan.rendererLibraries["egl"]?.let { env["CS_EGL_LIB"] = it }
            plan.rendererLibraries["osmesa"]?.let { env["CS_OSMESA_LIB"] = it }
            env.putAll(plan.env - pro.cslauncher.core.renderer.MobileGluesConfig.ENV)
            env.forEach { (k, v) -> NativeBridge.setEnv(k, v) }
            File(plan.workingDir).mkdirs(); NativeBridge.chdir(plan.workingDir)
            val opts = JvmOptionNormalizer.normalize(rt.withAgentPaths(exec.jvmArgs) + rt.jvmOptions).options
            if (vulkan) println("[CSLauncher] Vulkan: ${plan.vulkanMods.joinToString().ifEmpty { "Minecraft's Vulkan renderer" }} on the ${plan.vulkanDriver ?: "system"} driver")
            println("[CSLauncher] Starting ${plan.versionId} with renderer ${plan.rendererId} (${plan.rendererContext}), Java ${plan.javaMajor}")
            val rc = NativeBridge.launchJvm(libjvm, opts.toTypedArray(), exec.mainClass, exec.gameArgs.toTypedArray(), 16)
            if (rc != 0) error("Could not start the game thread (error $rc)")
            s.monitor.markJvmStarted()
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            session?.failed(msg) ?: GameSession(plan, null).failed(msg)
            main.post { fatal(msg) }
        }
    }

    @Volatile private var skinServer: pro.cslauncher.core.account.LocalSkinServer? = null
    /**
     * Starts the loopback session server described by local-skins.json (offline accounts): the player's own skin,
     * other CS players' published skins, and guest checks for a world this player hosts. Textures are signed with the
     * key every CS launcher shares, so friends on CS Launcher Plus see the same skins.
     */
    private fun startSkinServer(): String {
        val cfg = CsJson.decodeFromString(pro.cslauncher.core.account.LocalSkinLaunch.serializer(), File(plan.sessionDir, pro.cslauncher.core.account.LocalSkinLaunch.FILE).readText())
        val skin = cfg.skinPath?.let { File(it) }?.takeIf { it.isFile }?.readBytes()
        val cape = cfg.capePath?.let { File(it) }?.takeIf { it.isFile }?.readBytes()
        val srv = pro.cslauncher.core.account.LocalSkinServer(cfg.name, cfg.uuid, skin, cfg.slim, cape, pro.cslauncher.core.account.CsSkinKey.keys,
            remote = if (cfg.remoteSkins) Services.remoteSkins else null, publishedSkinHash = cfg.publishedSkinHash, publishedCapeHash = cfg.publishedCapeHash)
        srv.start(); skinServer = srv
        return srv.address
    }

    /**
     * The CS host agent: worlds opened to LAN take the hosting player limit, and 26.x prints the lines the hosting
     * reader needs. Optional — skipped (vanilla limit of 8) when this runtime cannot load Java agents.
     */
    private fun withHostAgent(p: LaunchPlan, libjvm: String): LaunchPlan {
        if (!AndroidRuntimeEnv.agentLibraries(libjvm, plan.javaMajor).all { it.isFile }) {
            println("[CSLauncher] This Java runtime cannot load Java agents; hosted worlds keep the default player limit and VulkanMod swapchain compatibility fix is unavailable")
            return p
        }
        val jar = try { pro.cslauncher.app.hosting.HostAgentJar.ensure(this) } catch (e: Exception) {
            println("[CSLauncher] Host agent unavailable (${e.message}); hosted worlds keep the default player limit and VulkanMod swapchain compatibility fix is unavailable"); return p
        }
        val max = runCatching { Services.friendsStore.hostSettings().xMaxPlayers }.getOrDefault(pro.cslauncher.core.friends.HostSettings.JAVA_DEFAULT_MAX)
        println("[CSLauncher] Host agent on: LAN worlds take up to $max players")
        return p.copy(jvmArgs = p.jvmArgs + listOf("-javaagent:${jar.absolutePath}", "-D${pro.cslauncher.core.friends.HostSettings.JAVA_PROPERTY}=$max"))
    }

    private fun systemDnsServers(): List<String> = try {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList()
    } catch (e: Exception) { emptyList() }

    private fun fatal(message: String) {
        if (isFinishing) return
        AlertDialog.Builder(this).setTitle("Game could not start").setMessage(message).setCancelable(false)
            .setPositiveButton("Back to launcher") { _, _ -> finishAndRemoveTask(); main.postDelayed({ Process.killProcess(Process.myPid()) }, 300) }.show()
    }

    // ---------------------------------------------------------------- callbacks from the game (native threads)
    private val xml = pro.cslauncher.core.launch.Log4jXml()
    override fun onLogLine(line: String) {
        val s = session ?: return
        synchronized(xml) { xml.feed(line).forEach { l -> s.onLine(l); pro.cslauncher.app.discord.DiscordPresence.onLogLine(l); pro.cslauncher.app.hosting.WorldHost.onLogLine(l) } }
    }

    /** Discord Rich Presence: the game process takes over from the launcher (Loading…, then the game log decides). */
    private fun startPresence() {
        val info = plan.presence ?: return
        val player = info.copy(playerName = intent.getStringExtra(EXTRA_PLAYER_NAME).orEmpty(), playerSkin = intent.getStringExtra(EXTRA_PLAYER_SKIN))
        pro.cslauncher.app.discord.DiscordPresence.gameStarted(this, player, File(plan.workingDir))
    }

    /** "Game running" notification with Close (save and quit) and Terminate, see [RunningGameServiceBase]. */
    private fun startRunningNotice() {
        RunningGame.register(GameActivity::class.java, object : RunningGame.Controls {
            override fun close() = quitGame()
            override fun terminate() = forceStop()
        })
        val mc = plan.presence?.minecraftVersion?.takeIf { it.isNotBlank() } ?: plan.versionId
        val gfx = if (vulkan) "Vulkan" else plan.rendererId
        RunningGameServiceBase.start(this, RunningGameService::class.java, "${plan.profileName} is running", "Minecraft $mc · $gfx · Java ${plan.javaMajor}")
        setGameState(true)
    }
    /** Tells Android 13+ that a game is in play (game dashboards, performance modes, notification muting). */
    private fun setGameState(playing: Boolean) {
        if (Build.VERSION.SDK_INT < 33) return
        runCatching {
            getSystemService(android.app.GameManager::class.java)?.setGameState(
                android.app.GameState(false, if (playing) android.app.GameState.MODE_GAMEPLAY_UNINTERRUPTIBLE else android.app.GameState.MODE_NONE))
        }
    }

    /**
     * Marks the game session ended and stops every game-process service/beacon synchronously (idempotent: safe to call
     * from [onJvmExit], [forceStop], [RunningGameServiceBase.onTaskRemoved] and [onDestroy]).
     */
    private fun cleanupSession(code: Int, stoppedByUser: Boolean = false) {
        if (!cleanedUp.compareAndSet(false, true)) return
        // Persist the terminal state before stopping services or waiting for native shutdown.
        session?.exited(code, stoppedByUser)
        runCatching { shortcutLink?.onFinish() }
        RunningGame.clear()
        runCatching { setGameState(false) }
        runCatching { RunningGameServiceBase.stop(this, RunningGameService::class.java) }
        runCatching { pro.cslauncher.app.discord.DiscordPresence.gameExiting() }
        // Friends must not keep seeing a world that is gone: end the tunnel and clear the hosting presence now.
        runCatching { pro.cslauncher.app.hosting.WorldHost.shutdownForProcessExit() }
        runCatching {
            if (RecorderService.state.value.recording) startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
        }
    }

    override fun onJvmExit(code: Int) {
        cleanupSession(code)
        main.post { finishAndRemoveTask(); main.postDelayed({ Process.killProcess(Process.myPid()) }, 300) }
    }
    override fun onCursorMode(grabbed: Boolean) = main.post {
        this.grabbed = grabbed
        if (grabbed) refreshHotbarOptions()
        engine.setCursorGrabbed(grabbed); gamepad.cursorGrabbed = grabbed
        pointerMotion.reset()
        updatePointerCapture(); syncGyro()
        overlay.invalidate()
    }.let {}
    override fun onCursorShape(shape: Int, argb: IntArray?, w: Int, h: Int, hx: Int, hy: Int) = main.post {
        cursor.gameShape = GameCursorShape.fromNative(shape); cursor.gameCustomImage = argb != null
        overlay.gameCursor.setCustom(argb, w, h, hx, hy)
        overlay.invalidate()
    }.let {}
    override fun onCursorPos(x: Double, y: Double) = main.post {
        val m = currentMapper()
        cursor.syncFromGame(m.toOverlayX(x), m.toOverlayY(y))
        overlay.invalidate()
    }.let {}
    override fun onSetClipboard(text: String) = main.post { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Minecraft", text)) }.let {}
    override fun onGetClipboard(): String? {
        val task = FutureTask { getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() }
        main.post(task)
        return runCatching { task.get(500, TimeUnit.MILLISECONDS) }.getOrNull()
    }
    /** Links the game opens (e.g. from chat or the menu). Only web links are passed on to the system browser. */
    override fun onOpenUrl(url: String): Boolean {
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return false
        main.post { runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        return true
    }

    // ---------------------------------------------------------------- commands from controls
    private fun hideGameKeyboard() {
        if (!::overlay.isInitialized) return
        overlay.textEditorEnabled = false
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(overlay.windowToken, 0)
        updatePointerCapture(); syncGyro()
    }
    private fun onCommand(a: InputAction) {
        when (a) {
            InputAction.ShowKeyboard -> {
                if (overlay.textEditorEnabled) hideGameKeyboard() else {
                    overlay.textEditorEnabled = true; updatePointerCapture(); syncGyro()
                    overlay.requestFocus()
                    getSystemService(InputMethodManager::class.java).apply { restartInput(overlay); showSoftInput(overlay, 0) }
                }
            }
            InputAction.ToggleOverlay -> { engine.overlayHidden = !engine.overlayHidden; overlay.invalidate() }
            InputAction.ToggleRecording -> toggleRecording()
            InputAction.LauncherMenu -> openMenu()
            InputAction.ToggleVirtualMouse -> {
                val on = !cursor.virtualMouse
                applySettings(live.value.copy(cursor = live.value.cursor.withVirtualMouse(on)))
                if (on && !grabbed) sink.cursorAbsolute(cursor.x, cursor.y)
                Toast.makeText(this, if (on) "Virtual mouse ON: drag to move the pointer, tap to click" else "Virtual mouse OFF: touch directly", Toast.LENGTH_SHORT).show()
            }
            is InputAction.Command -> runCommand(a)
            else -> {}
        }
    }

    /** Types chat commands for a command button: T, wait, text, wait, Enter, wait — one line after another. */
    private var commandRunning = false
    private fun runCommand(a: InputAction.Command) {
        if (commandRunning) { Toast.makeText(this, "A command is still being typed", Toast.LENGTH_SHORT).show(); return }
        val steps = CommandScript.steps(a.text, a.autoSlash)
        if (steps.isEmpty()) { Toast.makeText(this, "This command button has no command", Toast.LENGTH_SHORT).show(); return }
        commandRunning = true
        var at = 0L
        for (st in steps) when (st) {
            is CommandScript.Step.Wait -> at += st.ms
            is CommandScript.Step.Tap -> main.postDelayed({ sendTap(st.key) }, at)
            is CommandScript.Step.Type -> main.postDelayed({ st.text.codePoints().forEach { NativeBridge.sendChar(it, 0) } }, at)
        }
        main.postDelayed({ commandRunning = false }, at)
    }

    // ---------------------------------------------------------------- in-game menu (GameMenuHost)
    private fun openMenu(tab: GameMenuTab = GameMenuTab.QUICK) {
        physical.releaseAll(); engine.cancelAll(); gamepad.releaseAll(); overlay.invalidate()
        menuTab.value = tab; menuView.visibility = View.VISIBLE; menuOpen.value = true
        updatePointerCapture(); syncGyro()
    }
    override fun closeMenu() {
        if (!menuOpen.value) return
        menuOpen.value = false
        syncGyro()
        main.postDelayed({ if (!menuOpen.value) { menuView.visibility = View.INVISIBLE; immersive(); focusGameInput(); updatePointerCapture() } }, 200)   // after the fade-out
    }
    override fun applySettings(s: LauncherSettings) { applyLive(s); main.removeCallbacks(saveSettings); main.postDelayed(saveSettings, 600) }
    private fun applyLive(s: LauncherSettings) {
        val scaleChanged = s.touch.controlsScale != live.value.touch.controlsScale || s.ignoreNotch != live.value.ignoreNotch
        val barsChanged = s.fullscreenLauncher != live.value.fullscreenLauncher
        val notchChanged = s.ignoreNotch != live.value.ignoreNotch
        live.value = s
        // One helper for both: "full screen" and "ignore notch" are the same window state in CSL2.
        if (barsChanged || notchChanged) immersive()
        cursor.settings = s.cursor; engine.settings = s.touch; launcherSettings = s; syncGyro()
        overlay.opacityScale = s.touch.controlsOpacity.coerceIn(0.05f, 2f)
        overlay.showMenuHandle = s.touch.showMenuHandle
        overlay.menuHandleSizeDp = s.touch.menuHandleSizeDp
        if (scaleChanged) updateGeometry(ViewCompat.getRootWindowInsets(overlay))
        updateHud()
        overlay.invalidate()
    }
    private val hudTicker = object : Runnable { override fun run() { updateHud() } }
    /** True while the HUD or an FPS control from the layout needs the frame rate. */
    private val needsFps get() = live.value.touch.showFpsHud || engine.layout.modes.values.any { m -> m.any { it.kind == ElementKind.FPS } }
    private fun sampleFps() {
        val now = SystemClock.uptimeMillis(); val f = runCatching { NativeBridge.frameCount() }.getOrDefault(0L)
        if (hudFrames >= 0 && now > hudAt) fps = ((f - hudFrames) * 1000 / (now - hudAt)).toInt()
        hudFrames = f; hudAt = now
    }
    private fun updateHud() {
        main.removeCallbacks(hudTicker)
        if (!needsFps) { overlay.hud = null; overlay.fps = -1; return }
        sampleFps()
        overlay.fps = if (hudFrames > 0) fps else -1
        overlay.hud = if (live.value.touch.showFpsHud) "$fps FPS\n${processRssMb()} MB" else null
        main.postDelayed(hudTicker, 1000)
    }
    override fun controlsHidden() = engine.overlayHidden
    override fun toggleControls() = onCommand(InputAction.ToggleOverlay)
    override fun showKeyboard() = onCommand(InputAction.ShowKeyboard)
    override fun editControls() {
        childFlow = true
        controlEditor.launch(Intent(this, pro.cslauncher.app.ui.ControlEditorOverlayActivity::class.java)
            .putExtra(pro.cslauncher.app.ui.ControlEditorActivity.EXTRA_LAYOUT, engine.layout.id))
    }
    /** Taps from the menu are sent once the panel has started closing, so the game gets focus back first. */
    override fun tapKey(key: Int) { if (menuView.visibility == View.VISIBLE) main.postDelayed({ sendTap(key) }, 150) else sendTap(key) }
    override fun recording() = RecorderService.state.value.recording
    override fun recordingPaused() = RecorderService.state.value.paused
    override fun togglePause() {
        startService(Intent(this, RecorderService::class.java).setAction(if (recordingPaused()) RecorderService.ACTION_RESUME else RecorderService.ACTION_PAUSE))
    }
    override fun playerName(): String? = intent.getStringExtra(EXTRA_PLAYER_NAME)?.takeIf { it.isNotBlank() }
    override fun contentContext(): pro.cslauncher.core.content.GameContentContext? {
        if (!::plan.isInitialized) return null
        val info = plan.presence ?: return null
        if (info.minecraftVersion.isBlank()) return null
        return pro.cslauncher.core.content.GameContentContext.detect(File(plan.workingDir).toPath(), info.minecraftVersion, info.loader)
    }
    override fun layouts() = ControlLayoutStore(Services.controlsDir).list()
    override fun currentLayoutId() = engine.layout.id
    override fun switchLayout(id: String) {
        runCatching { ControlLayoutStore(Services.controlsDir).load(id) }.onSuccess { engine.setLayout(it); engine.setCursorGrabbed(grabbed); overlay.invalidate() }
    }
    override fun defaultLayoutId(): String =
        runCatching { Services.profiles.load().profiles.firstOrNull { it.id == plan.profileId }?.controlLayoutId }.getOrNull() ?: plan.controlLayoutId
    override fun setDefaultLayout(id: String) {
        Thread {
            runCatching {
                val pr = Services.profiles.load().profiles.firstOrNull { it.id == plan.profileId }
                if (pr != null && pr.controlLayoutId != id) Services.profiles.upsert(pr.copy(controlLayoutId = id))
                Services.settings.reload(); Services.settings.update { it.copy(defaultControlLayoutId = id) }
            }.onFailure { e -> main.post { Toast.makeText(this, "Could not save the default layout: ${e.message}", Toast.LENGTH_LONG).show() } }
        }.start()
        Toast.makeText(this, "Default layout saved", Toast.LENGTH_SHORT).show()
    }
    override fun quitGame() { closeMenu(); NativeBridge.requestClose() }
    @Volatile private var dumping = false
    /** Writes every Java thread's stack into the game log (background thread); [onDone] gets the thread count or < 0. */
    override fun dumpThreads(onDone: (Int) -> Unit) {
        if (dumping) return
        dumping = true
        Thread({
            val n = runCatching { NativeBridge.dumpJavaThreads() }.getOrDefault(-2)
            dumping = false
            main.post { onDone(n) }
        }, "cs-thread-dump").start()
    }
    override fun forceStop() {
        cleanupSession(137, stoppedByUser = true)
        // Dump the threads first so the report says where the game was stuck; never wait more than 5 s for it.
        var done = false
        val stop = Runnable {
            if (!done) {
                done = true
                finishAndRemoveTask()
                Process.killProcess(Process.myPid())
            }
        }
        dumpThreads { main.postDelayed(stop, 700) }   // give the log pump time to write the dump
        main.postDelayed(stop, 5000)
    }
    override val gameLog: File get() = File(plan.logFile)
    override val rendererLog: File? get() = if (plan.rendererId == "mobileglues" || plan.rendererId == "csge")
        File(plan.sessionDir, "../../renderer/${mgDirName(plan.rendererId)}/latest.log") else null
    private fun mgDirName(rendererId: String) = if (rendererId == "csge") "csge" else "mobileglues"
    override fun infoLines(): List<Pair<String, String>> {
        sampleFps()
        val am = getSystemService(android.app.ActivityManager::class.java); val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val temp = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return listOfNotNull(
            "Frame rate" to "$fps FPS",
            "Game process memory" to "${processRssMb()} MB",
            "Device memory free" to "${mi.availMem / (1024 * 1024)} / ${mi.totalMem / (1024 * 1024)} MB",
            if (temp > 0) "Battery temperature" to "%.1f °C".format(temp / 10f) else null,
            "Minecraft" to plan.versionId,
            "Renderer" to "${plan.rendererId} (${plan.rendererContext.lowercase()})",
            "Java" to plan.javaMajor.toString(),
            "Render resolution" to surfaceSize,
            "Pointer" to when { grabbed -> "captured (camera)"; cursor.virtualMouse -> "virtual mouse"; else -> "direct touch" },
            "Controls layout" to engine.layout.name,
        )
    }

    private fun setLogOpen(open: Boolean, auto: Boolean) {
        logAuto = auto
        logOpen.value = open
        if (::logView.isInitialized) logView.visibility = if (open) View.VISIBLE else View.GONE
        if (open) {
            physical.releaseAll()
            updatePointerCapture()
            syncGyro()
        } else {
            focusGameInput()
            updatePointerCapture()
            syncGyro()
        }
    }

    private fun closeLog() = setLogOpen(open = false, auto = false)

    override fun openLog() { closeMenu(); setLogOpen(open = true, auto = false) }
    override fun toggleRecording() {
        if (RecorderService.state.value.recording) { startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP)); return }
        if (vulkan) { Toast.makeText(this, "Recording is not available while the game renders with Vulkan (${plan.vulkanMods.firstOrNull() ?: "Minecraft's Vulkan renderer"})", Toast.LENGTH_LONG).show(); return }
        // Android requires RECORD_AUDIO for playback capture as well as microphone capture.
        val source = launcherSettings.recording.audio
        val wantsAudioPermission = source == AudioSourceChoice.MICROPHONE || source == AudioSourceChoice.GAME_AND_MICROPHONE ||
            (source == AudioSourceChoice.GAME_AUDIO && Build.VERSION.SDK_INT >= 29)
        if (wantsAudioPermission && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) micPermission.launch(Manifest.permission.RECORD_AUDIO)
        else requestProjection()
    }
    private fun requestProjection() { childFlow = true; projection.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) }
    private fun startRecorder(code: Int, data: Intent) {
        val dm = resources.displayMetrics
        val i = Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_START)
            .putExtra(RecorderService.EXTRA_CODE, code).putExtra(RecorderService.EXTRA_DATA, data)
            .putExtra(RecorderService.EXTRA_WIDTH, maxOf(overlay.width, 2)).putExtra(RecorderService.EXTRA_HEIGHT, maxOf(overlay.height, 2)).putExtra(RecorderService.EXTRA_DPI, dm.densityDpi)
            .putExtra(RecorderService.EXTRA_PROFILE, plan.profileName)
        ContextCompat.startForegroundService(this, i)
    }

    // ---------------------------------------------------------------- physical keyboard / mouse / controller
    private fun sendTap(k: Int) { NativeBridge.sendKey(k, k, Glfw.PRESS, 0); NativeBridge.sendKey(k, k, Glfw.RELEASE, 0) }
    private fun physicalInput() { if (launcherSettings.touch.hideOverlayWithPhysicalInput && !engine.overlayHidden) { engine.overlayHidden = true; overlay.invalidate() } }

    private fun refreshPhysicalMouse() {
        if (!::overlay.isInitialized) return
        val connected = PhysicalMouse.connected()
        if (connected) cursor.externalMouseActive = true
        else { cursor.externalMouseActive = false; pointerMotion.reset() }
        overlay.invalidate(); updatePointerCapture()
    }

    private fun focusGameInput() {
        if (::overlay.isInitialized && !menuOpen.value && !logOpen.value && overlay.hasWindowFocus()) overlay.requestFocus()
    }

    private fun updatePointerCapture() {
        if (!::overlay.isInitialized) return
        if (cursor.externalMouseActive && !menuOpen.value && !logOpen.value && !overlay.textEditorEnabled && overlay.hasWindowFocus()) {
            focusGameInput()
            if (!overlay.hasPointerCapture()) overlay.requestPointerCapture()
        } else if (overlay.hasPointerCapture()) overlay.releasePointerCapture()
    }

    /** Hardware key down/up, repeat, modifiers and Unicode are forwarded once, including OTG keyboards. */
    private fun handleKey(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN && e.action != KeyEvent.ACTION_UP) return false
        val down = e.action == KeyEvent.ACTION_DOWN
        if (e.isFromSource(InputDevice.SOURCE_GAMEPAD) || e.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            if (e.repeatCount == 0 && gamepad.onButton(e.keyCode, down)) { physicalInput(); return true }
        }
        if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || e.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) return false
        if (e.keyCode == AndroidKeyMap.KEYCODE_BACK && !e.isFromSource(InputDevice.SOURCE_KEYBOARD)) return false
        val k = (if (e.keyCode == AndroidKeyMap.KEYCODE_BACK) Glfw.KEY_ESCAPE else AndroidKeyMap.toGlfw(e.keyCode)) ?: return false
        val mods = AndroidKeyMap.modsFromMetaState(e.metaState)
        physical.key(e.deviceId, k, down, e.repeatCount > 0, mods)
        if (down && e.repeatCount == 0 && mods and (Glfw.MOD_CONTROL or Glfw.MOD_ALT or Glfw.MOD_SUPER) == 0)
            e.unicodeChar.takeIf { it > 0 && !Character.isISOControl(it) }?.let { NativeBridge.sendChar(it, mods) }
        if (e.isFromSource(InputDevice.SOURCE_KEYBOARD) && e.device?.isVirtual == false) {
            physicalInput()
            if (overlay.textEditorEnabled) {
                hideGameKeyboard()
            }
        }
        return true
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!menuOpen.value && !logOpen.value && event.isFromSource(InputDevice.SOURCE_KEYBOARD) && event.device?.isVirtual == false && handleKey(event)) return true
        return super.dispatchKeyEvent(event)
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyUp(keyCode, event)
    @Suppress("DEPRECATION")
    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        val chars = event.characters ?: return super.onKeyMultiple(keyCode, repeatCount, event)
        chars.codePoints().forEach { if (!Character.isISOControl(it)) NativeBridge.sendChar(it, 0) }
        return true
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(InputDevice.SOURCE_JOYSTICK) && e.actionMasked == MotionEvent.ACTION_MOVE) {
            val rx = e.getAxisValue(MotionEvent.AXIS_Z); val ry = e.getAxisValue(MotionEvent.AXIS_RZ)
            gamepad.onAxes(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y), rx, ry,
                maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)), maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)))
            val active = kotlin.math.abs(rx) > 0.1f || kotlin.math.abs(ry) > 0.1f
            if (active && !padActive) { padActive = true; lastPadTick = SystemClock.uptimeMillis(); main.post(padTicker) } else if (!active) padActive = false
            physicalInput(); return true
        }
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) return handleMouse(e, relative = false)
        return super.onGenericMotionEvent(e)
    }
    private val padTicker = object : Runnable {
        private var lastDraw = 0L
        override fun run() {
            if (!padActive) return
            val now = SystemClock.uptimeMillis()
            gamepad.tick(now - lastPadTick); lastPadTick = now
            if (now - lastDraw >= 33) { lastDraw = now; overlay.invalidate() }   // 30 Hz overlay redraw, input still polled at 60
            main.postDelayed(this, 16)
        }
    }

    private fun onCapturedPointer(e: MotionEvent): Boolean = handleMouse(e, relative = true)

    private fun handleMouse(e: MotionEvent, relative: Boolean): Boolean {
        if (menuOpen.value || logOpen.value) return false
        cursor.externalMouseActive = true; physicalInput()
        val mods = AndroidKeyMap.modsFromMetaState(e.metaState)
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE -> {
                val delta = if (relative) {
                    val dx = if (e.isFromSource(InputDevice.SOURCE_TOUCHPAD)) e.getAxisValue(MotionEvent.AXIS_RELATIVE_X) else e.x
                    val dy = if (e.isFromSource(InputDevice.SOURCE_TOUCHPAD)) e.getAxisValue(MotionEvent.AXIS_RELATIVE_Y) else e.y
                    pointerMotion.captured(e.deviceId, dx, dy)
                } else pointerMotion.absolute(e.deviceId, e.x, e.y)
                if (delta != null) {
                    val (dx, dy) = delta
                    if (grabbed) NativeBridge.sendCursorDelta(dx.toDouble(), dy.toDouble())
                    else {
                        cursor.moveAbsolute(cursor.x + dx, cursor.y + dy)
                        sink.cursorAbsolute(cursor.x, cursor.y); overlay.invalidate()
                    }
                }
                if (!relative) updatePointerCapture()
            }
            MotionEvent.ACTION_SCROLL -> NativeBridge.sendScroll(e.getAxisValue(MotionEvent.AXIS_HSCROLL).toDouble(), e.getAxisValue(MotionEvent.AXIS_VSCROLL).toDouble())
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                if (!relative) {
                    val d = pointerMotion.absolute(e.deviceId, e.x, e.y)
                    if (!grabbed && d != null) cursor.moveAbsolute(cursor.x + d.first, cursor.y + d.second)
                }
                // Position must precede the button event, including a click immediately after a GUI opens.
                if (!grabbed) { sink.cursorAbsolute(cursor.x, cursor.y); overlay.invalidate() }
                if (!relative) updatePointerCapture()
            }
        }
        PhysicalMouse.updateButtons(physical, e, mods)
        return true
    }

    // ---------------------------------------------------------------- shortcuts (tiles, widgets, Tasker)
    /**
     * The game's half of the shortcut system: publishes the beacon that Quick Settings tiles and widgets read, and
     * runs the commands they enqueue. Commands go through [onCommand], the same funnel a control button on the HUD
     * uses, so "record" from a tile and "record" from an on-screen button cannot behave differently.
     */
    private var shortcutLink: pro.cslauncher.app.shortcut.GameShortcutLink? = null

    /** Public funnel for outside requests; returns false when the game is not up yet. */
    fun shortcutCommand(a: InputAction): Boolean {
        if (!::plan.isInitialized) return false
        main.post { runCatching { onCommand(a) }.onFailure { android.util.Log.w("CSShortcut", "command $a: ${it.message}") } }
        return true
    }

    fun fpsNow(): Int = fps

    /** Live render scale of this session (changes made in the in-game menu are reflected here immediately). */
    override fun renderScalePercent(): Int = (userScale * 100f).roundToInt().coerceIn(25, 100)

    /** Pixels the running game is drawing at, for the in-game resolution control. */
    override fun renderSizeLabel(): String? = if (lastRenderW > 0) "${lastRenderW}×${lastRenderH}" else null

    /**
     * Changes the render scale of the running game without restarting it: the new buffer size is handed to the native
     * surface immediately, the touch mapper is rebuilt for the new size and the choice is saved to the instance so the
     * next launch starts at the same scale. An exact profile resolution is dropped, because it would override the scale.
     */
    override fun setRenderScale(percent: Int) {
        val p = Resolutions.scaleOf(percent)
        userScale = p
        customResW = null
        customResH = null
        applyRenderSurface()
        main.removeCallbacks(saveRenderScale)
        main.postDelayed(saveRenderScale, 700)
    }

    /** Re-applies the current scale to the live surface (also used after a rotation or a surface resize). */
    private fun applyRenderSurface() {
        if (!::surfaceView.isInitialized) return
        val w = surfaceView.width
        val h = surfaceView.height
        if (w <= 0 || h <= 0) return
        val (rw, rh) = CursorCoordMapper.renderSize(w, h, userScale, customResW, customResH)
        lastSurfaceW = w; lastSurfaceH = h; lastRenderW = rw; lastRenderH = rh
        surfaceSize = "${rw}×${rh}"
        refreshCoordMapper()
        if (surfaceView.holder.surface.isValid) {
            runCatching { NativeBridge.setSurface(surfaceView.holder.surface, w, h, rw, rh) }
                .onFailure { android.util.Log.w("CSGame", "render resize to ${rw}×${rh} failed: ${it.message}") }
        }
        if (::overlay.isInitialized) overlay.invalidate()
        updateHud()
    }

    /** "Save Clip" from a tile, a widget or a notification: stop the recorder and say where the file went. */
    fun saveClipFromShortcut() {
        if (RecorderService.state.value.recording) startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
        val dir = Services.dirs.recordings.toFile()
        val n = dir.list()?.size ?: 0
        Toast.makeText(this, "Recording stopped - $n clip" + (if (n == 1) "" else "s") + " in ${dir.name}", Toast.LENGTH_LONG).show()
        runCatching { Services.activity.add(ActivityItem(ActivityKind.RECORDING, "Clip saved from a shortcut", "$n in the recordings folder", profileId = plan.profileId), Services.settings.state.value.recentActivityEnabled) }
    }

    /** Friend sharing of the open world: starts or stops the relay tunnel for this session. */
    fun toggleWorldShareFromShortcut() {
        val st = pro.cslauncher.app.hosting.WorldHost.state.value
        if (!pro.cslauncher.app.hosting.WorldHost.supported) { Toast.makeText(this, "World hosting needs a 64-bit ARM phone", Toast.LENGTH_LONG).show(); return }
        if (st.published || st.phase == pro.cslauncher.app.hosting.WorldHost.Phase.STARTING) {
            pro.cslauncher.app.hosting.WorldHost.stop()
            Toast.makeText(this, "World sharing stopped", Toast.LENGTH_SHORT).show()
        } else {
            openMenu(GameMenuTab.HOSTING)
            if (!pro.cslauncher.app.hosting.WorldHost.requestHostChoice()) {
                Toast.makeText(this, "Open your world to LAN first", Toast.LENGTH_LONG).show()
            }
        }
        main.postDelayed({ shortcutLink?.publishNow() }, 1_500)
    }

    /** A tile or a Tasker action asking for the numbers: the launcher menu's own info page (FPS, memory, renderer). */
    fun showPerformanceMenu() { main.post { runCatching { openMenu(GameMenuTab.INFO) } } }

    /** The singleplayer world being played is not named in the launch plan, so nothing is claimed about it. */
    fun openWorldFolder(): String? = null

    // ---------------------------------------------------------------- lifecycle
    private fun syncGyro() {
        if (::gyro.isInitialized) gyro.update(gameResumed && grabbed && !menuOpen.value && !logOpen.value && ::overlay.isInitialized && !overlay.textEditorEnabled && window.decorView.hasWindowFocus(), live.value.gyro)
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) { immersive(); focusGameInput(); updatePointerCapture() }
        else if (::overlay.isInitialized) { physical.releaseAll(); pointerMotion.reset() }
        syncGyro()
    }
    override fun onPause() {
        gameResumed = false; if (::gyro.isInitialized) gyro.stop()
        super.onPause()
        if (::engine.isInitialized) { physical.releaseAll(); engine.cancelAll(); gamepad.releaseAll(); padActive = false; overlay.releasePointerCapture() }
        NativeBridge.sendFocus(false)
        shortcutLink?.onStop()
    }
    override fun onResume() {
        super.onResume()
        if (wasBackgrounded && ::launcherSettings.isInitialized && ::overlay.isInitialized) {
            Services.settings.reload(); applyLive(Services.settings.state.value); wasBackgrounded = false
        }
        gameResumed = true; syncGyro(); NativeBridge.sendFocus(true); startShortcutLink()
    }

    private fun startShortcutLink() {
        if (!::plan.isInitialized) return
        val link = shortcutLink ?: pro.cslauncher.app.shortcut.GameShortcutLink(this, plan).also { shortcutLink = it }
        link.onStart()
    }
    // Discord shows "Away" only while the game is really in the background (not for in-game overlays like the editor).
    override fun onStart() { super.onStart(); if (::backgroundLease.isInitialized) backgroundLease.release(); pro.cslauncher.app.discord.DiscordPresence.setAway(false) }
    override fun onStop() {
        super.onStop()
        if (!isFinishing && !isChangingConfigurations) {
            if (!childFlow) wasBackgrounded = true
            pro.cslauncher.app.discord.DiscordPresence.setAway(true)
            if (::launcherSettings.isInitialized) when (pro.cslauncher.core.settings.backgroundAction(isFinishing, isChangingConfigurations, childFlow, launcherSettings.keepGameInBackground)) {
                pro.cslauncher.core.settings.BackgroundAction.KEEP -> if (::backgroundLease.isInitialized) backgroundLease.acquire()
                pro.cslauncher.core.settings.BackgroundAction.CLOSE -> RunningGameServiceBase.requestClose(this, RunningGameService::class.java)
                pro.cslauncher.core.settings.BackgroundAction.NONE -> Unit
            }
        }
    }
    override fun onDestroy() {
        if (::gyro.isInitialized) gyro.stop()
        if (::backgroundLease.isInitialized) backgroundLease.release()
        if (::overlay.isInitialized) getSystemService(InputManager::class.java).unregisterInputDeviceListener(inputDevices)
        main.removeCallbacks(startupWatch); main.removeCallbacks(hudTicker); main.removeCallbacks(padTicker)
        val ending = !isChangingConfigurations && ::plan.isInitialized
        if (ending) cleanupSession(0)
        super.onDestroy()
        // Never leave a headless ":game" process running after the game activity is destroyed (e.g. swiped from Recents).
        if (ending) main.postDelayed({ Process.killProcess(Process.myPid()) }, 250)
    }
}

/** Android 14: keep the SurfaceView's surface while the activity is attached (Vulkan swapchains survive backgrounding). */
@androidx.annotation.RequiresApi(34)
private object SurfaceLifecycle34 {
    fun keep(v: SurfaceView) { v.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT) }
}
