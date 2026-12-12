package pro.cslauncher.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import kotlin.math.roundToInt
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pro.cslauncher.app.Services
import pro.cslauncher.app.ui.screens.*
import pro.cslauncher.app.ui.theme.*

enum class Tab(val label: String, val icon: String) {
    HOME("Home", "home"), PROFILES("Instances", "list"), MANAGER("Manager", "folder"), BROWSE("Browse", "search"), SERVERS("Servers", "world"), PARTNERS("Partners", "star"), FRIENDS("Friends", "group"), SETTINGS("Settings", "settings")
}

sealed class Overlay {
    data object Accounts : Overlay()
    /** Dedicated create/sign-in page for one account type; Back returns to [Accounts]. */
    data class AddAccount(val kind: AccountKind) : Overlay()
    data object Logs : Overlay()
    data class EditProfile(val id: String) : Overlay()
    data class Content(val section: ContentSection) : Overlay()
    data class OptiFine(val profileId: String?, val versionHint: String? = null) : Overlay()
    /** CS Engine install state, last exit and shareable problem report for an engine profile. */
    data class EngineReport(val profileId: String) : Overlay()
    /** Control layouts: the controlmap folder, the default layout, edit/import/export. */
    data object Controls : Overlay()
    /** CS Controls Browser: the control-pack marketplace (https://control.craftstudios.site). */
    data object ControlsBrowser : Overlay()
    /** About: the app, device info, credits and licences (Horizon first). */
    data object About : Overlay()
    /** World management: worlds, datapacks, backups, settings, and the world/datapack browser. */
    data object Worlds : Overlay()
    /** Skin and cape page of one offline account, opened straight from Home (Back returns to Home). */
    data class Skin(val accountId: String) : Overlay()
    /** Advanced Android shortcuts: tiles, widgets, links, Tasker - what works outside this window and why. */
    data object AdvancedShortcuts : Overlay()
}

class MainActivity : ComponentActivity() {
    companion object {
        /** Used by the install notification so a tap opens the live download popup. */
        const val EXTRA_OPEN_DOWNLOADS = "cs.openDownloads"
    }
    private val vm: LauncherViewModel by viewModels()
    private var downloadsSignal by mutableIntStateOf(0)
    /** CS Friends notification taps: (sequence, chat to open or null). */
    private var friendsSignal by mutableStateOf<Pair<Int, String?>?>(null)
    /** Decided once, before the window is composed: "open on the last instance" or the normal Home screen. */
    private var startTab: Tab = Tab.HOME

    private fun handleFriendsIntent(intent: android.content.Intent?) {
        intent ?: return
        val F = pro.cslauncher.app.friends.FriendsNotifier
        if (intent.action == F.ACTION_JOIN) {
            val address = intent.getStringExtra(F.EXTRA_JOIN_ADDRESS)
            intent.action = android.content.Intent.ACTION_MAIN   // a rotation must not join again
            if (!address.isNullOrBlank()) {
                friendsSignal = (friendsSignal?.first ?: 0) + 1 to null
                vm.joinWorld(address, intent.getStringExtra(F.EXTRA_JOIN_ENGINE), intent.getStringExtra(F.EXTRA_JOIN_VERSION), intent.getStringExtra(F.EXTRA_JOIN_HOST))
            }
        } else if (intent.hasExtra(F.EXTRA_CHAT)) {
            friendsSignal = (friendsSignal?.first ?: 0) + 1 to intent.getStringExtra(F.EXTRA_CHAT)
            intent.removeExtra(F.EXTRA_CHAT)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applySystemBars()
        if (intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true) downloadsSignal++
        pro.cslauncher.app.audio.MinecraftSound.init(this)
        if (savedInstanceState == null) handleFriendsIntent(intent)
        // A long-press shortcut, a pinned shortcut, a widget button or a cslauncher:// link that needs this window.
        pro.cslauncher.app.shortcut.ShortcutRouter.accept(intent)
        pro.cslauncher.app.shortcut.LauncherNotice.ensureChannel(this)
        pro.cslauncher.app.shortcut.WidgetRefresh.all(this, force = true)
        pro.cslauncher.app.shortcut.Shortcuts.publish()
        startTab = if (pro.cslauncher.app.Services.shortcuts.state.value.openOnHomeTap &&
            intent?.dataString == null && intent?.getStringExtra(pro.cslauncher.app.shortcut.ShortcutIntents.EXTRA_REQUEST) == null) Tab.PROFILES else Tab.HOME
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            LaunchedEffect(settings.fullscreenLauncher, settings.ignoreNotch) { applySystemBars() }
            // Discord Rich Presence of the launcher: Home screen with the selected profile, or "Launching …".
            val ui by vm.ui.collectAsStateWithLifecycle()
            val selected = ui.selected
            // The long-press list holds the instances that exist now, so it follows the list: a new instance, a
            // rename or a switch republishes it. Cheap - the manager is only touched when the ids really changed.
            LaunchedEffect(selected?.id, ui.profiles.profiles.size) { pro.cslauncher.app.shortcut.Shortcuts.publish() }
            LaunchedEffect(selected, ui.launching, settings.discordRpc) {
                if (ui.launching && selected != null) {
                    pro.cslauncher.app.discord.DiscordPresence.launching(this@MainActivity, selected)
                } else {
                    pro.cslauncher.app.discord.DiscordPresence.launcherIdle(this@MainActivity, selected)
                }
            }
            CsTheme(settings.reduceTransparency, settings.reduceMotion) {
                LauncherApp(vm, settings.animatedBackground, initialTab = startTab, openDownloadsSignal = downloadsSignal, openFriendsSignal = friendsSignal)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) downloadsSignal++
        handleFriendsIntent(intent)
        pro.cslauncher.app.shortcut.ShortcutRouter.accept(intent)
    }

    /**
     * Keyboard and remote-control shortcuts (a phone with a case keyboard, a tablet, an Android TV-ish remote):
     * Ctrl+P plays, Ctrl+Shift+P records, Ctrl+M the pointer, Ctrl+I the FPS overlay, Ctrl+B boost, F5 the world
     * list. They go through the same catalog and policy as a tile, so a chord can only do what is switched on.
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        // The view tree (and so a focused text field) gets the key first, which is what we want: a chord must not
        // fire while someone is typing an instance name. ComponentActivity's own dispatchKeyEvent is a restricted
        // androidx API, so this is the supported place to look.
        if (pro.cslauncher.app.shortcut.KeyboardShortcuts.handle(this, event)) return true
        return super.onKeyDown(keyCode, event)
    }

    /**
     * CSL2-style fullscreen: edge to edge, bars hidden as immersive-sticky, content allowed under the camera
     * cutout. The launcher respects the "ignore notch" setting as well as fullscreen. [SystemBars] re-applies it after dialogs, keyboards and split screen.
     */
    private fun applySystemBars() {
        SystemBars.apply(this, Services.settings.state.value.fullscreenLauncher, ignoreNotch = Services.settings.state.value.ignoreNotch, edgeToEdge = true)
    }

    override fun onPostResume() { super.onPostResume(); if (SystemBars.hasApplied(this)) applySystemBars() }
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig); applySystemBars()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) applySystemBars() }

    override fun onResume() {
        super.onResume(); Services.settings.reload(); vm.reload()   // picks up results and settings written by the game process
        pro.cslauncher.app.discord.DiscordPresence.launcherIdle(this, vm.ui.value.selected)
    }

    /** The game process (or another app) owns Discord now: the launcher clears and drops its presence client. */
    override fun onStop() { super.onStop(); pro.cslauncher.app.discord.DiscordPresence.releaseLauncher(); pro.cslauncher.app.audio.VoiceGuide.stop(this) }
}

private sealed interface Screen { data class T(val tab: Tab) : Screen; data class O(val overlay: Overlay) : Screen }

/** Height reserved at the bottom of tab screens for the floating dock. */
val DockSpace = 66.dp

/**
 * App shell (Round 9): full-width content with a floating glass dock at the bottom centre, the account bubble at the
 * bottom-left and the live download widget at the bottom-right (both under the thumbs in landscape). Downloads have
 * no page: the widget opens a popup that stays live while things download.
 */
@Composable
fun LauncherApp(vm: LauncherViewModel, animatedBackground: Boolean = true, initialTab: Tab = Tab.HOME, initialOverlay: Overlay? = null,
                openDownloadsSignal: Int = 0, initialDownloadsOpen: Boolean = false, openFriendsSignal: Pair<Int, String?>? = null) {
    var tab by rememberSaveable { mutableStateOf(if (initialTab == Tab.HOME) runCatching { Tab.valueOf(vm.settings.value.startupScreen) }.getOrDefault(Tab.HOME) else initialTab) }
    var overlay by remember { mutableStateOf(initialOverlay) }
    var downloadsOpen by remember { mutableStateOf(initialDownloadsOpen) }
    var activeFinaleAck by remember { mutableStateOf<kotlinx.coroutines.CompletableDeferred<Unit>?>(null) }
    var soundInitDone by remember { mutableStateOf(false) }
    LaunchedEffect(overlay) {
        if (!soundInitDone) return@LaunchedEffect
        if (overlay != null) pro.cslauncher.app.audio.MinecraftSound.playOpen()
        else pro.cslauncher.app.audio.MinecraftSound.playClose()
    }
    LaunchedEffect(downloadsOpen) {
        if (!soundInitDone) return@LaunchedEffect
        pro.cslauncher.app.audio.MinecraftSound.playDrawer(downloadsOpen)
    }
    LaunchedEffect(Unit) { soundInitDone = true }
    LaunchedEffect(vm) {
        vm.launchFinale.collect { ack ->
            activeFinaleAck?.complete(Unit)
            activeFinaleAck = ack
        }
    }
    LaunchedEffect(openDownloadsSignal) { if (openDownloadsSignal > 0) downloadsOpen = true }
    var friendsChat by remember { mutableStateOf<String?>(null) }
    // Home's "My skin" card for a non-offline account opens Browse straight on its Skins list.
    var browseSkins by remember { mutableStateOf(false) }
    LaunchedEffect(openFriendsSignal) { openFriendsSignal?.let { overlay = null; downloadsOpen = false; tab = Tab.FRIENDS; friendsChat = it.second } }
    // Requests from outside the window (shortcut, tile, widget, deep link) that had to wait for this screen.
    val shortcutPending by pro.cslauncher.app.shortcut.ShortcutRouter.pending.collectAsStateWithLifecycle()
    LaunchedEffect(shortcutPending) {
        val req = pro.cslauncher.app.shortcut.ShortcutRouter.consume() ?: return@LaunchedEffect
        pro.cslauncher.app.shortcut.ShortcutRouter.applyTo(vm, req, go = { t, o -> if (t != null) tab = t; overlay = o }, openDownloads = { downloadsOpen = true })
    }
    val friends by pro.cslauncher.app.friends.FriendsClient.state.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reduce = LocalReduceMotion.current
    val launcherSettings by vm.settings.collectAsStateWithLifecycle()
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    BackHandler(downloadsOpen) { downloadsOpen = false }
    BackHandler(!downloadsOpen && overlay != null) { overlay = if (overlay is Overlay.AddAccount) Overlay.Accounts else null }
    BackHandler(!downloadsOpen && overlay == null && tab != Tab.HOME) { tab = Tab.HOME }

    // Epic cyber-glass opening animation on launch (skipped in inspection/tests)
    val inspection = androidx.compose.ui.platform.LocalInspectionMode.current
    var intro by rememberSaveable { mutableStateOf(!inspection) }
    val screenCtx = androidx.compose.ui.platform.LocalContext.current
    var reveal by remember { mutableFloatStateOf(if (intro) 0f else 1f) }
    // Voice guide for pages opened by the user (the page shown at start-up stays silent).
    val voiceStart = remember { mutableStateOf(true) }
    LaunchedEffect(overlay, downloadsOpen) {
        if (voiceStart.value) { voiceStart.value = false; return@LaunchedEffect }
        val clip = if (downloadsOpen) pro.cslauncher.app.audio.VoiceGuide.Clip.DOWNLOADS else when (val o = overlay) {
            Overlay.Accounts -> pro.cslauncher.app.audio.VoiceGuide.Clip.ACCOUNTS
            is Overlay.AddAccount -> when (o.kind) {
                pro.cslauncher.app.ui.screens.AccountKind.MICROSOFT -> pro.cslauncher.app.audio.VoiceGuide.Clip.MICROSOFT
                pro.cslauncher.app.ui.screens.AccountKind.ELY -> pro.cslauncher.app.audio.VoiceGuide.Clip.ELYBY
                pro.cslauncher.app.ui.screens.AccountKind.OFFLINE -> pro.cslauncher.app.audio.VoiceGuide.Clip.OFFLINE
                else -> null
            }
            Overlay.Logs -> pro.cslauncher.app.audio.VoiceGuide.Clip.LOGS
            is Overlay.EditProfile -> pro.cslauncher.app.audio.VoiceGuide.Clip.EDIT_PROFILE
            is Overlay.Content -> pro.cslauncher.app.audio.VoiceGuide.Clip.MODS_PACKS
            is Overlay.OptiFine -> pro.cslauncher.app.audio.VoiceGuide.Clip.OPTIFINE
            Overlay.Controls -> pro.cslauncher.app.audio.VoiceGuide.Clip.CONTROLS
            Overlay.About -> pro.cslauncher.app.audio.VoiceGuide.Clip.ABOUT
            is Overlay.Skin -> pro.cslauncher.app.audio.VoiceGuide.Clip.SKIN
            else -> null
        }
        clip?.let { pro.cslauncher.app.audio.VoiceGuide.play(screenCtx, it) }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
    GlassBackdrop(Modifier.graphicsLayer { val k = reveal; alpha = k; val sc = 0.98f + 0.02f * k; scaleX = sc; scaleY = sc }, animated = animatedBackground && !intro) {
        // Dynamic profile background image across the entire launcher with frosted dark cinematic glass overlay
        val activeBg = ui.selected?.backgroundImage
        pro.cslauncher.app.ui.media.ProfileBackdrop(activeBg, Modifier.fillMaxSize(), maxPx = 1920)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x660B0D12), Color(0x9408090C)))))
        val screen: Screen = overlay?.let { Screen.O(it) } ?: Screen.T(tab)
        // CSL2-style: the launcher runs under the camera cutout too, so only the bars (when they are shown) and the
        // keyboard are avoided. This is what makes fullscreen really fill the phone's screen.
        val insets = (if (launcherSettings.ignoreNotch) WindowInsets.systemBars else WindowInsets.safeDrawing).union(WindowInsets.ime)
        AnimatedContent(screen, Modifier.fillMaxSize().windowInsetsPadding(insets).padding(start = if (overlay == null) 64.dp else 0.dp, top = if (overlay == null) 52.dp else 0.dp), label = "screen", transitionSpec = {
            if (reduce) EnterTransition.None togetherWith ExitTransition.None
            else when {
                targetState is Screen.O && initialState is Screen.T ->
                    // MJ Launcher style: cross-fade with a small lift, no full-screen slide.
                    (slideInVertically(spring(0.82f, 460f)) { -it / 14 } + fadeIn(tween(220)) + scaleIn(animationSpec = spring(0.82f, 460f), initialScale = 0.97f)) togetherWith
                        (slideOutVertically(tween(170)) { it / 12 } + fadeOut(tween(140)))
                targetState is Screen.O && initialState is Screen.O -> {
                    // Accounts <-> add-account page: subtle rise from below, pop back down.
                    val forward = (targetState as Screen.O).overlay is Overlay.AddAccount
                    val d = if (forward) 1 else -1
                    (slideInVertically(spring(0.82f, 460f)) { d * it / 14 } + fadeIn(tween(200)) + scaleIn(animationSpec = spring(0.82f, 460f), initialScale = 0.975f)) togetherWith
                        (slideOutVertically(tween(170)) { -d * it / 12 } + fadeOut(tween(130)))
                }
                targetState is Screen.T && initialState is Screen.O ->
                    (fadeIn(tween(220)) + scaleIn(animationSpec = tween(220), initialScale = 0.985f)) togetherWith
                        (slideOutVertically(tween(170)) { -it / 12 } + fadeOut(tween(140)))
                else -> {
                    val to = (targetState as? Screen.T)?.tab?.ordinal ?: 0
                    val from = (initialState as? Screen.T)?.tab?.ordinal ?: 0
                    val dir = if (to >= from) 1 else -1
                    (slideInVertically(spring(0.82f, 460f)) { dir * it / 14 } + fadeIn(tween(200)) + scaleIn(animationSpec = spring(0.82f, 460f), initialScale = 0.975f)) togetherWith
                        (slideOutVertically(tween(170)) { -dir * it / 12 } + fadeOut(tween(120)))
                }
            }.using(SizeTransform(clip = false))
        }) { s ->
            when (s) {
                is Screen.T -> Box(Modifier.fillMaxSize()) {
                    when (s.tab) {
                        Tab.HOME -> HomeScreen(vm, onOpen = { overlay = it }, onTab = { tab = it }, onSkins = { browseSkins = true; tab = Tab.BROWSE })
                        Tab.PROFILES -> ProfilesScreen(vm, onEdit = { overlay = Overlay.EditProfile(it) }, onOpen = { overlay = it })
                        Tab.MANAGER -> ManagerScreen(vm, open = { overlay = Overlay.Content(it) }, browse = { tab = Tab.BROWSE })
                        Tab.BROWSE -> BrowseScreen(vm, onOpen = { overlay = it }, openSkins = browseSkins, onSkinsOpened = { browseSkins = false })
                        Tab.FRIENDS -> pro.cslauncher.app.friends.FriendsPanel(inGame = false, toast = { vm.toast(it) }, onJoin = { a, e, v, h -> pro.cslauncher.app.audio.VoiceGuide.play(screenCtx, pro.cslauncher.app.audio.VoiceGuide.Clip.JOIN_WORLD); vm.joinWorld(a, e, v, h) },
                            openChatSignal = friendsChat, myHead = { size -> AccountFace(vm, ui.activeAccount, size) })
                        Tab.SERVERS -> ServersScreen(vm)
                        Tab.PARTNERS -> PartnersScreen()
                        Tab.SETTINGS -> SettingsScreen(vm, onOpen = { overlay = it })
                    }
                }
                is Screen.O -> when (val o = s.overlay) {
                    Overlay.Accounts -> AccountsScreen(vm, onBack = { overlay = null }, onAdd = { overlay = Overlay.AddAccount(it) })
                    is Overlay.AddAccount -> AddAccountScreen(vm, o.kind, onBack = { overlay = Overlay.Accounts })
                    Overlay.Logs -> LogsScreen(vm, onBack = { overlay = null })
                    is Overlay.EditProfile -> ProfileEditorScreen(vm, o.id, onBack = { overlay = null })
                    is Overlay.Content -> ContentScreen(vm, o.section, onBack = { overlay = null })
                    is Overlay.OptiFine -> OptiFineScreen(vm, o.profileId, o.versionHint, onBack = { overlay = null })
                    is Overlay.EngineReport -> pro.cslauncher.app.ui.screens.CsEngineReportScreen(vm, o.profileId, onBack = { overlay = null })
                    Overlay.Controls -> pro.cslauncher.app.ui.screens.ControlsScreen(vm, onBack = { overlay = null }, onBrowse = { overlay = Overlay.ControlsBrowser })
                    Overlay.ControlsBrowser -> pro.cslauncher.app.ui.screens.ControlsBrowserScreen(vm, onBack = { overlay = null }, onOpenControls = { overlay = Overlay.Controls })
                    Overlay.About -> pro.cslauncher.app.ui.screens.AboutScreen(vm, onBack = { overlay = null })
                    Overlay.Worlds -> pro.cslauncher.app.ui.screens.WorldsScreen(vm, onBack = { overlay = null })
                    is Overlay.Skin -> AccountsScreen(vm, onBack = { overlay = null }, onAdd = { overlay = Overlay.AddAccount(it) }, openSkin = o.accountId)
                    Overlay.AdvancedShortcuts -> pro.cslauncher.app.ui.screens.AdvancedShortcutsScreen(vm, onBack = { overlay = null })
                }
            }
        }

        // Compact glass launcher rail and top account bar: desktop hierarchy, sized for landscape touch targets.
        if (overlay == null) {
            Column(Modifier.align(Alignment.CenterStart).windowInsetsPadding(insets)
                .fillMaxHeight().width(60.dp).padding(start = 4.dp, end = 4.dp, top = 5.dp, bottom = 7.dp)
                .background(Color(0x3B140D17), RoundedCornerShape(16.dp)).border(1.dp, Color(0x30FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(pro.cslauncher.app.R.drawable.arclight_logo),
                    contentDescription = "Arclight Launcher", modifier = Modifier.size(36.dp).clip(RoundedCornerShape(7.dp)))
                Spacer(Modifier.height(5.dp))
                Column(Modifier.weight(1f).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Tab.entries.filter { it != Tab.PARTNERS && it != Tab.MANAGER }.forEach { t ->
                        val selected = t == tab
                        val color by androidx.compose.animation.animateColorAsState(if (selected) LocalPalette.current.accent else LocalPalette.current.textSecondary,
                            if (reduce) snap() else tween(180), label = "railColor")
                        Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Color(0x40FF4FD8) else Color.Transparent)
                            .semantics { contentDescription = t.label; this.selected = selected }
                            .pressable(role = Role.Tab) { overlay = null; tab = t; if (t != Tab.FRIENDS) friendsChat = null }, contentAlignment = Alignment.Center) {
                            if (selected) Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(27.dp).background(LocalPalette.current.accent, RoundedCornerShape(4.dp)))
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Box {
                                    AppIcon(t.icon, size = 18.dp, tint = color)
                                    if (t == Tab.FRIENDS && friends.inbox.unread + friends.snapshot.incomingRequests > 0)
                                        Box(Modifier.align(Alignment.TopEnd).size(6.dp).background(LocalPalette.current.accent, CircleShape))
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(if (t == Tab.HOME) "PLAY" else if (t == Tab.PROFILES) "PROFILES" else t.label.uppercase(),
                                    fontSize = 7.sp, maxLines = 1, color = if (selected) LocalPalette.current.text else LocalPalette.current.textMuted)
                            }
                        }
                    }
                }
            }
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().windowInsetsPadding(insets)
                .padding(start = 68.dp, end = 8.dp).height(50.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ARCLIGHT", color = LocalPalette.current.accent, fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = .3.sp)
                    Spacer(Modifier.width(4.dp))
                    Text("LAUNCHER", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, letterSpacing = .5.sp, maxLines = 1)
                    Spacer(Modifier.width(10.dp))
                    Text(when (tab) { Tab.HOME -> "HOME"; Tab.PROFILES -> "PROFILES"; Tab.MANAGER -> "MANAGER"; Tab.BROWSE -> "DISCOVER"; Tab.FRIENDS -> "FRIENDS"; Tab.SERVERS -> "SERVERS"; Tab.PARTNERS -> "PARTNERS"; Tab.SETTINGS -> "SETTINGS" },
                        color = LocalPalette.current.accent, fontWeight = FontWeight.Bold, fontSize = 8.sp, maxLines = 1,
                        modifier = Modifier.background(Color(0x33FFFFFF), RoundedCornerShape(6.dp)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 4.dp))
                }
                Spacer(Modifier.weight(1f))
                DownloadWidget(vm, Modifier, maxWidth = 48.dp, compact = false) { downloadsOpen = !downloadsOpen }
                Spacer(Modifier.width(6.dp))
                // Compact Partners icon between downloads and the player account.
                val partnersSelected = tab == Tab.PARTNERS
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (partnersSelected) Color(0x40FF4FD8) else Color(0x33100912))
                    .border(1.dp, if (partnersSelected) LocalPalette.current.accent.copy(alpha = .6f) else Color(0x30FFFFFF), RoundedCornerShape(12.dp))
                    .semantics { contentDescription = "Partners"; this.selected = partnersSelected }
                    .pressable(role = Role.Tab) { overlay = null; downloadsOpen = false; friendsChat = null; tab = Tab.PARTNERS },
                    contentAlignment = Alignment.Center) {
                    AppIcon("star", size = 17.dp, tint = LocalPalette.current.accent)
                }
                Spacer(Modifier.width(6.dp))
                AccountBubble(vm, ui.activeAccount, maxWidth = 150.dp) { overlay = Overlay.Accounts }
            }
        } else {
            DownloadWidget(vm, Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp), maxWidth = 180.dp, compact = true) { downloadsOpen = !downloadsOpen }
        }

        DownloadPopup(vm, downloadsOpen, bottomGap = 8.dp) { downloadsOpen = false }
        pro.cslauncher.app.friends.FriendsBanner(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 8.dp), inGame = false,
            onOpen = { n -> overlay = null; tab = Tab.FRIENDS; friendsChat = if (n.kind == pro.cslauncher.core.friends.FriendNote.Kind.MESSAGE) n.fromId else null },
            onJoin = vm::joinWorld)
        ui.preflight?.let { pro.cslauncher.app.ui.screens.PreflightDialog(vm, it) }
        GlassToast(ui.message) { vm.toast(null) }
    }
    activeFinaleAck?.let { ack ->
        pro.cslauncher.app.ui.screens.FireworkLaunchOverlay(
            onFinished = {
                if (activeFinaleAck === ack) activeFinaleAck = null
                ack.complete(Unit)
            }
        )
    }
    if (intro) IntroSplash(reduce, onReveal = { reveal = it }) { reveal = 1f; intro = false }
    }
}

/** Account avatar at the bottom-left; shows the name when there is room and marks offline accounts. */
@Composable
private fun AccountBubble(vm: LauncherViewModel, account: pro.cslauncher.core.account.Account?, maxWidth: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val p = LocalPalette.current
    val wide = maxWidth >= 150.dp
    Row(Modifier.height(48.dp).widthIn(max = maxWidth.coerceAtLeast(48.dp)).semantics { contentDescription = "Account: ${account?.username ?: "none"}" }
        .pressable(scaleTo = 0.94f, onClick = onClick).glass(PillShape, strong = true, elevation = 16.dp).padding(5.dp).then(if (wide) Modifier.padding(end = 10.dp) else Modifier),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).background(if (p.reduceTransparency) p.glassStrong else Color(0x1AFFFFFF), CircleShape)
            .border(1.dp, Color(0x24FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
            if (account == null) AppIcon("user_add", size = 18.dp, tint = p.text) else pro.cslauncher.app.ui.screens.AccountFace(vm, account, 24.dp)
        }
        if (wide) {
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(account?.username ?: "Add account", color = p.text, fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when (account?.type) { null -> "Sign in to play"; pro.cslauncher.core.account.AccountType.OFFLINE -> "Offline"; pro.cslauncher.core.account.AccountType.CUSTOM -> account.authServerName ?: "Custom server"; else -> account.type.name.lowercase().replaceFirstChar(Char::uppercase) },
                    color = if (account?.type == pro.cslauncher.core.account.AccountType.OFFLINE) p.accent else p.textMuted, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1)
            }
        }
    }
}

/** Glass toast that rises above the dock; tap to dismiss. */
@Composable
private fun BoxScope.GlassToast(message: String?, onShown: () -> Unit) {
    val p = LocalPalette.current
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message != null) {
            pro.cslauncher.app.audio.MinecraftSound.playToast()
            shown = message; onShown(); delay(3200L + message.length * 25L); if (shown == message) shown = null
        }
    }
    AnimatedVisibility(shown != null, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = DockSpace + 6.dp, start = 24.dp, end = 24.dp),
        enter = slideInVertically(spring(0.7f, 500f)) { it } + fadeIn(tween(160)) + scaleIn(spring(0.7f, 500f), 0.9f),
        exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(160))) {
        var last by remember { mutableStateOf("") }
        shown?.let { last = it }
        Row(Modifier.widthIn(max = 520.dp).glass(PillShape, strong = true, elevation = 16.dp).pressable(scaleTo = 0.97f) { shown = null }
            .padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconChip("info", Tint.SLATE, 26.dp); Spacer(Modifier.width(10.dp))
            Text(last, color = p.text, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
