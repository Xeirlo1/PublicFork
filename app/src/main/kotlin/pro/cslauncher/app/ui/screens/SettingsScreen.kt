package pro.cslauncher.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.cslauncher.app.BuildConfig
import pro.cslauncher.app.Services
import pro.cslauncher.app.audio.MinecraftSound
import pro.cslauncher.app.ui.ControlEditorActivity
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.Overlay
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.perf.PerformanceAdvisor
import pro.cslauncher.core.settings.*
import pro.cslauncher.core.storage.StorageAnalyzer
import pro.cslauncher.core.storage.StorageEntry

private enum class Category(val title: String, val subtitle: String, val icon: String = "settings") {
    GENERAL("General", "Startup tab, snapshots & shortcuts", "settings"),
    APPEARANCE("Appearance & Audio", "Wallpaper, UI motion & Minecraft SFX", "eye"),
    PERFORMANCE("Performance & RAM", "FPS cap, refresh rate & heap memory", "bolt"),
    CONTROLS("Controls & Cursor", "Touch layout, gyro aim & virtual mouse", "gamepad"),
    RENDERING("Rendering & Launch", "GPU backend, Vulkan & default launch options", "sun"),
    RECORDING("Recording", "Video resolution, FPS & audio source", "record"),
    STORAGE("Storage & Runtimes", "Cache cleanup & Java runtimes", "chest"),
    DOWNLOADS("Downloads", "Retry count & parallel connections", "download"),
    SOCIAL("Discord & Privacy", "Rich Presence & activity history", "shield"),
    ABOUT("About & Engine", "Version, device ABI & CS Engine licenses", "info")
}

@Composable
fun SettingsScreen(vm: LauncherViewModel, onOpen: (Overlay) -> Unit) {
    val p = LocalPalette.current
    val reduce = LocalReduceMotion.current
    var selectedCategory by rememberSaveableCategory()
    val s by vm.settings.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val filteredCategories = remember(searchQuery) {
        if (searchQuery.isBlank()) Category.entries
        else Category.entries.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
            it.subtitle.contains(searchQuery, ignoreCase = true)
        }
    }

    Column(
        Modifier.fillMaxSize()
            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
    ) {
        // ==================== 1. TOP GLASS CATEGORY NAVIGATION ====================
        Row(
            Modifier.fillMaxWidth()
                .padding(bottom = 6.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x350A0D14))
                .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                filteredCategories.forEach { c ->
                    val isSelected = c == selectedCategory
                    val animScale by animateFloatAsState(
                        if (isSelected) 1.02f else 1.0f,
                        spring(0.7f, 400f),
                        label = "pillScale"
                    )

                    Row(
                        Modifier.graphicsLayer {
                            scaleX = animScale
                            scaleY = animScale
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (isSelected) Modifier.background(
                                Brush.horizontalGradient(
                                    listOf(p.accent.copy(alpha = 0.28f), p.accent.copy(alpha = 0.12f))
                                )
                            ) else Modifier.background(Color(0x12FFFFFF))
                        )
                        .border(
                            1.dp,
                            if (isSelected) p.accent.copy(alpha = 0.75f) else Color(0x18FFFFFF),
                            RoundedCornerShape(10.dp)
                        )
                        .pressable(scaleTo = 0.94f) {
                            when (c) {
                                Category.ABOUT -> onOpen(Overlay.About)
                                else -> selectedCategory = c
                            }
                            if (c != Category.ABOUT) voiceFor(c)?.let { pro.cslauncher.app.audio.VoiceGuide.play(pro.cslauncher.app.Services.app, it) }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcon(
                            c.icon,
                            size = 14.dp,
                            tint = if (isSelected) p.accent else p.textSecondary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            c.title,
                            color = if (isSelected) Color.White else p.textSecondary,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            Box(Modifier.width(130.dp)) {
                GlassTextField(
                    searchQuery,
                    { searchQuery = it },
                    placeholder = "Filter…",
                    leadingIcon = "search"
                )
            }
        }

        // ==================== 2. MAIN ANIMATED CONTENT CARD ====================
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                selectedCategory,
                label = "settingsTransition",
                transitionSpec = {
                    if (reduce) EnterTransition.None togetherWith ExitTransition.None
                    else (
                        fadeIn(tween(240)) +
                        slideInVertically(spring(0.75f, 450f)) { it / 14 } +
                        scaleIn(tween(240), initialScale = 0.97f)
                    ) togetherWith (
                        fadeOut(tween(160)) +
                        slideOutVertically(tween(160)) { -it / 20 }
                    )
                }
            ) { cat ->
                GlassCard(
                    Modifier.fillMaxSize(),
                    padding = 12.dp,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                AppIcon(cat.icon, size = 16.dp, tint = p.accent)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    cat.title,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    cat.subtitle,
                                    color = p.textMuted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        when (cat) {
                            Category.GENERAL -> {
                                ChoiceRow(
                                    "Startup screen",
                                    listOf("HOME", "PROFILES", "BROWSE", "SERVERS", "PARTNERS", "SETTINGS"),
                                    s.startupScreen.takeIf { it != "DOWNLOADS" } ?: "HOME",
                                    label = { if (it == "PROFILES") "Instances" else it.lowercase().replaceFirstChar(Char::uppercase) }
                                ) { v -> vm.updateSettings { it.copy(startupScreen = v) } }
                                SwitchRow("Show snapshots", "Include snapshots in version list", s.showSnapshots) { v -> vm.updateSettings { it.copy(showSnapshots = v) } }
                                SwitchRow("Historical versions", "Metadata only; validates launch support", s.showHistorical) { v -> vm.updateSettings { it.copy(showHistorical = v) } }
                                SwitchRow("Show game log while starting", "Live console until Minecraft window opens", s.showLogWhileStarting) { v -> vm.updateSettings { it.copy(showLogWhileStarting = v) } }
                                ChoiceRow(
                                    "Spoken voice guide",
                                    VoiceGuideMode.entries,
                                    s.voiceGuide,
                                    label = { when (it) { VoiceGuideMode.OFF -> "Off"; VoiceGuideMode.FIRST_TIME -> "First time only"; VoiceGuideMode.EVERY_TAP -> "Every time" } }
                                ) { v ->
                                    vm.updateSettings { it.copy(voiceGuide = v) }
                                    if (v == VoiceGuideMode.OFF) pro.cslauncher.app.audio.VoiceGuide.stop(pro.cslauncher.app.Services.app)
                                    if (v == VoiceGuideMode.FIRST_TIME) pro.cslauncher.app.audio.VoiceGuide.resetHeard(pro.cslauncher.app.Services.app)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassButton("Refresh versions", { vm.refreshManifest(true) }, icon = "refresh", height = 34.dp, fontSize = 10.sp)
                                    GlassButton("Shortcuts", { onOpen(Overlay.AdvancedShortcuts) }, icon = "bolt", height = 34.dp, fontSize = 10.sp)
                                }
                            }

                            Category.APPEARANCE -> {
                                SectionTitle("Launcher Look & Motion")
                                SwitchRow("Full screen launcher", "Hide status and navigation bars", s.fullscreenLauncher) { v -> vm.updateSettings { it.copy(fullscreenLauncher = v) } }
                                SwitchRow("Ignore camera notch", "Render edge-to-edge under camera cutout", s.ignoreNotch) { v -> vm.updateSettings { it.copy(ignoreNotch = v) } }
                                SwitchRow("Animated GIF background", "Play live animated wallpaper across the launcher", s.animatedBackground) { v -> vm.updateSettings { it.copy(animatedBackground = v) } }
                                SwitchRow("Reduce transparency", "Solid surfaces instead of frosted translucent glass", s.reduceTransparency) { v -> vm.updateSettings { it.copy(reduceTransparency = v) } }
                                SwitchRow("Reduce motion", "Disable non-essential spring animations", s.reduceMotion) { v -> vm.updateSettings { it.copy(reduceMotion = v) } }
                                SectionTitle("In-Game Look & SFX")
                                SwitchRow("CS Custom Game Home Screen", "Panorama background, cyber buttons & dark loading", s.minecraftBranding) { v -> vm.updateSettings { it.copy(minecraftBranding = v) } }
                                SwitchRow("Minecraft button click sound", "Wooden click sound effect across the launcher", MinecraftSound.enabled) { v -> MinecraftSound.enabled = v }
                            }

                            Category.PERFORMANCE -> {
                                SectionTitle("Memory Allocation")
                                SwitchRow("Automatic memory", "Recommended ${vm.recommendedHeapMb()} MB", s.defaultMemoryMb == null) { v -> vm.updateSettings { it.copy(defaultMemoryMb = if (v) null else vm.recommendedHeapMb()) } }
                                s.defaultMemoryMb?.let { mb ->
                                    SliderRow("Default allocation", mb.toFloat().coerceIn(512f, vm.userMaxHeapMb().toFloat()), 512f..vm.userMaxHeapMb().toFloat(), format = { memoryLabel(it.toInt()) }) { v -> vm.updateSettings { it.copy(defaultMemoryMb = v.toInt() / 64 * 64) } }
                                }
                                MemoryHint(s.defaultMemoryMb, vm.maxHeapMb(), vm.userMaxHeapMb())

                                SectionTitle("Runtime Performance")
                                SwitchRow("Keep game running when minimized", "Retain game session in background", s.keepGameInBackground) { v -> vm.updateSettings { it.copy(keepGameInBackground = v) } }
                                ChoiceRow("Performance preset", PerformancePreset.entries, s.performancePreset, label = { it.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase) }) { v -> vm.updateSettings { it.copy(performancePreset = v) } }
                                SwitchRow("High refresh rate (90/120 Hz)", "Smooth display refresh while gaming", s.highRefreshRate) { v -> vm.updateSettings { it.copy(highRefreshRate = v) } }
                                SwitchRow("Optimized Java memory flags", "Short GC pauses instead of lag spikes", s.optimizedJvmFlags) { v -> vm.updateSettings { it.copy(optimizedJvmFlags = v) } }
                                SliderRow("Frame-rate limit", s.frameRateLimit.toFloat(), 0f..120f, steps = 7, format = { if (it < 1) "Preset / uncapped" else "${it.toInt()} FPS" }) { v -> vm.updateSettings { it.copy(frameRateLimit = (v / 15).toInt() * 15) } }
                            }

                            Category.CONTROLS -> {
                                val t = s.touch
                                fun upT(f: (TouchSettings) -> TouchSettings) = vm.updateSettings { it.copy(touch = f(it.touch)) }
                                val c = s.cursor
                                fun upC(f: (CursorSettings) -> CursorSettings) = vm.updateSettings { it.copy(cursor = f(it.cursor)) }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassButton("Manage Layouts", { onOpen(Overlay.Controls) }, icon = "gamepad", height = 34.dp, fontSize = 10.sp)
                                    GlassButton("Browse Packs", { onOpen(Overlay.ControlsBrowser) }, icon = "download", height = 34.dp, fontSize = 10.sp)
                                    GlassButton("Open Layout Editor", { ControlEditorActivity.open(vm.getApplication(), s.defaultControlLayoutId) }, style = GlassStyle.PRIMARY, icon = "edit", height = 34.dp, fontSize = 10.sp)
                                }
                                pro.cslauncher.app.game.GyroSettingsUi(s.gyro) { g -> vm.updateSettings { it.copy(gyro = g) } }
                                SliderRow("Look sensitivity (X)", t.lookSensitivityX, 0.2f..3f, format = { "%.1f×".format(it) }) { v -> upT { it.copy(lookSensitivityX = v) } }
                                SliderRow("Look sensitivity (Y)", t.lookSensitivityY, 0.2f..3f, format = { "%.1f×".format(it) }) { v -> upT { it.copy(lookSensitivityY = v) } }
                                SwitchRow("Invert vertical look", null, t.invertY) { v -> upT { it.copy(invertY = v) } }
                                SliderRow("Camera smoothing", t.smoothing, 0f..0.8f, format = { "${(it * 100).toInt()}%" }) { v -> upT { it.copy(smoothing = v) } }
                                ChoiceRow("Tap on game view", TapAction.entries, t.tapAction, label = { when (it) { TapAction.NONE -> "Nothing"; TapAction.MOUSE_LEFT -> "Attack"; TapAction.MOUSE_RIGHT -> "Use / place" } }) { v -> upT { it.copy(tapAction = v) } }
                                SwitchRow("Long press to break", null, t.longPressBreak) { v -> upT { it.copy(longPressBreak = v) } }
                                SliderRow("Controls opacity", t.controlsOpacity, 0.1f..1.5f, format = { "${(it * 100).toInt()}%" }) { v -> upT { it.copy(controlsOpacity = v) } }
                                SliderRow("Controls size", t.controlsScale, 0.6f..1.6f, format = { "${(it * 100).toInt()}%" }) { v -> upT { it.copy(controlsScale = v) } }
                                SwitchRow("Vibrate on button press", null, t.vibrateOnPress) { v -> upT { it.copy(vibrateOnPress = v) } }
                                SwitchRow("FPS and memory HUD", null, t.showFpsHud) { v -> upT { it.copy(showFpsHud = v) } }

                                SectionTitle("Cursor & Virtual Mouse")
                                SwitchRow("Virtual mouse", "Touchpad mouse emulation", c.mode == CursorMode.TOUCHPAD) { v -> upC { it.withVirtualMouse(v) } }
                                ChoiceRow("Cursor shape", CursorShape.entries, c.shape, label = { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { v -> upC { it.copy(shape = v) } }
                                SliderRow("Cursor size", c.sizeDp, 12f..40f, format = { "${it.toInt()} dp" }) { v -> upC { it.copy(sizeDp = v) } }
                                SliderRow("Cursor opacity", c.opacity, 0.3f..1f, format = { "${(it * 100).toInt()}%" }) { v -> upC { it.copy(opacity = v) } }
                                SliderRow("Cursor sensitivity", c.sensitivity, 0.3f..3f, format = { "%.1f×".format(it) }) { v -> upC { it.copy(sensitivity = v) } }
                                SwitchRow("Pointer trail", null, c.trail) { v -> upC { it.copy(trail = v) } }
                                SwitchRow("Dynamic cursor", "Adaptive shape based on game context", c.followGameCursor) { v -> upC { it.copy(followGameCursor = v) } }
                            }

                            Category.RENDERING -> {
                                ChoiceRow("Default Renderer (new instances)", listOf("auto") + Services.renderers.backends.map { it.id }, s.defaultRenderer, label = { id ->
                                    Services.renderers.byId(id)?.displayName ?: if (id == "auto") "Automatic" else id
                                }) { v -> vm.updateSettings { it.copy(defaultRenderer = v) } }
                                Text("This default is used when creating new instances. Existing instances keep their own renderer choice.",
                                    color = p.textSecondary, fontSize = 10.5.sp, lineHeight = 14.sp)
                                ui.selected?.let { active ->
                                    if (!active.isNativeEngine && active.rendererId != s.defaultRenderer) {
                                        GlassButton("Apply to active instance: " + active.name, {
                                            vm.saveProfile(active.copy(rendererId = s.defaultRenderer, rendererMemo = null))
                                        }, style = GlassStyle.PRIMARY, icon = "check", height = 36.dp, fontSize = 10.sp)
                                    }
                                }
                                Text("Vulkan drivers & GPU backends available on this device:", color = p.textSecondary, fontSize = 11.sp)
                                val vkState = rememberVulkanState()
                                VulkanDriverLines(vkState.value, pro.cslauncher.core.renderer.VulkanUse.MINECRAFT, "26.3")

                                SectionTitle("Launch Defaults")
                                SwitchRow("Default fullscreen", "For new profiles", s.defaultFullscreen) { v -> vm.updateSettings { it.copy(defaultFullscreen = v) } }
                                var args by remember(s.defaultJvmArgs) { mutableStateOf(s.defaultJvmArgs) }
                                GlassTextField(args, { args = it }, label = "Default JVM arguments", singleLine = false)
                                GlassButton("Save JVM Defaults", { vm.updateSettings { it.copy(defaultJvmArgs = args) } }, style = GlassStyle.PRIMARY, icon = "check", height = 34.dp, fontSize = 10.sp)
                            }

                            Category.RECORDING -> RecordingSettingsSection(vm, s.recording)

                            Category.STORAGE -> {
                                StorageSection(vm)
                                SectionTitle("Java Runtimes")
                                RuntimesSection(vm)
                                SectionTitle("Execute a JAR (headless)")
                                ExecuteJarSection()
                            }

                            Category.DOWNLOADS -> {
                                ChoiceRow("Attempts per file", (1..6).toList(), s.downloadAttempts, label = { "$it" }) { v -> vm.updateSettings { it.copy(downloadAttempts = v) } }
                                SliderRow("Parallel downloads", s.downloadConcurrency.toFloat(), 1f..12f, steps = 10, format = { it.toInt().toString() }) { v -> vm.updateSettings { it.copy(downloadConcurrency = v.toInt()) } }
                            }

                            Category.SOCIAL -> {
                                DiscordSection(vm, s)
                                SectionTitle("Privacy & History")
                                SwitchRow("Recent activity", "Track launches and game sessions", s.recentActivityEnabled) { v -> vm.updateSettings { it.copy(recentActivityEnabled = v) } }
                                GlassButton("Clear activity history", { vm.clearActivity() }, style = GlassStyle.DANGER, icon = "trash", height = 34.dp, fontSize = 10.sp)
                            }

                            Category.ABOUT -> {
                                InfoRow("Version", BuildConfig.VERSION_NAME)
                                InfoRow("Device ABI", Services.abi)
                                InfoRow("Android API", android.os.Build.VERSION.SDK_INT.toString())
                                InfoRow("Edition", "CS Launcher X · No activation needed")
                                CsEngineLicences()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Spoken explanation for a settings section. */
private fun voiceFor(c: Category): pro.cslauncher.app.audio.VoiceGuide.Clip? = when (c) {
    Category.APPEARANCE -> pro.cslauncher.app.audio.VoiceGuide.Clip.APPEARANCE
    Category.CONTROLS -> pro.cslauncher.app.audio.VoiceGuide.Clip.CONTROLS
    Category.RENDERING, Category.PERFORMANCE -> pro.cslauncher.app.audio.VoiceGuide.Clip.GRAPHICS
    Category.RECORDING -> pro.cslauncher.app.audio.VoiceGuide.Clip.RECORDER
    Category.DOWNLOADS -> pro.cslauncher.app.audio.VoiceGuide.Clip.DOWNLOADS
    Category.STORAGE -> pro.cslauncher.app.audio.VoiceGuide.Clip.STORAGE
    Category.SOCIAL -> pro.cslauncher.app.audio.VoiceGuide.Clip.DISCORD
    Category.ABOUT -> pro.cslauncher.app.audio.VoiceGuide.Clip.ABOUT
    else -> null
}

@Composable private fun rememberSaveableCategory(): MutableState<Category> = rememberSaveable { mutableStateOf(Category.GENERAL) }

@Composable
private fun RecordingSettingsSection(vm: LauncherViewModel, r: RecordingSettings) {
    val p = LocalPalette.current
    fun up(f: (RecordingSettings) -> RecordingSettings) = vm.updateSettings { it.copy(recording = f(it.recording)) }
    val encoders = remember { runCatching { Services.device.videoEncoders() }.getOrDefault(emptyList()) }
    SwitchRow("Clean video (hide controls)", "Records only the game picture", r.hideControls) { v -> up { it.copy(hideControls = v) } }
    ChoiceRow("Resolution", RecordingResolution.entries, r.resolution, label = { it.name }) { v -> up { it.copy(resolution = v) } }
    ChoiceRow("Frame rate", listOf(24, 30, 60), r.fps, label = { "$it FPS" }) { v -> up { it.copy(fps = v) } }
    ChoiceRow("Quality", RecordingQuality.entries, r.quality, label = { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { v -> up { it.copy(quality = v) } }
    val hevc = encoders.any { it.mime == "video/hevc" && it.hardware }
    SwitchRow("Prefer HEVC", if (hevc) "Hardware HEVC encoder available" else "No hardware HEVC encoder", r.preferHevc && hevc, enabled = hevc) { v -> up { it.copy(preferHevc = v) } }
    ChoiceRow("Audio Source", AudioSourceChoice.entries, r.audio, label = { it.name }) { v -> up { it.copy(audio = v) } }
    SwitchRow("Save to gallery (Movies)", null, r.saveToGallery) { v -> up { it.copy(saveToGallery = v) } }
}

@Composable
private fun RuntimesSection(vm: LauncherViewModel) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val runtimes = remember(refresh) { runCatching { Services.runtimes.list() }.getOrDefault(emptyList()) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    ChoiceRow("Default Java for new instances", listOf<String?>(null) + runtimes.map { it.id }, settings.defaultRuntimeId, label = { it ?: "Automatic" }) { v -> vm.updateSettings { it.copy(defaultRuntimeId = v) } }
    val components = remember(refresh) { runCatching { Services.components.list() }.getOrDefault(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    fun work(block: () -> Unit) { busy = true; scope.launch { withContext(Dispatchers.IO) { runCatching(block).onFailure { vm.toast(it.message) } }; busy = false; refresh++ } }
    val pickRuntime = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) work {
            val f = copyToCache(ctx, u)
            try {
                val r = Services.runtimes.install(f.toPath(), "runtime-${System.currentTimeMillis()}", null, "imported:${f.name}", true, Services.nativeLibraryDir)
                vm.toast("Installed Java ${r.major}")
            } finally { f.delete() }
        }
    }
    val pickComponent = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) work { val f = copyToCache(ctx, u); try { val c = Services.components.import(f.toPath(), Services.abi); vm.toast("Installed ${c.manifest.name}") } finally { f.delete() } }
    }
    if (busy) AppProgress()
    SectionTitle("Installed Java Runtimes (${runtimes.size})")
    runtimes.forEach { r ->
        GlassCard(Modifier.fillMaxWidth().padding(bottom = 6.dp), padding = 8.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${r.id} · Java ${r.major}", color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text(r.version, color = p.textMuted, fontSize = 10.sp)
                }
                GlassButton("Remove", { work { Services.runtimes.remove(r.id, emptyList()) } }, style = GlassStyle.DANGER, height = 28.dp, fontSize = 10.sp)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassButton("Import Runtime (.tar.gz / .zip)", { pickRuntime.launch(arrayOf("*/*")) }, icon = "folder", height = 34.dp, fontSize = 10.sp)
        GlassButton("Import Component Pack", { pickComponent.launch(arrayOf("*/*")) }, icon = "cube", height = 34.dp, fontSize = 10.sp)
    }
}

/** CLI/headless JARs only: a separate process is not a security sandbox. */
@Composable
private fun ExecuteJarSection() {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val state by pro.cslauncher.app.jar.JarExecutor.state.collectAsStateWithLifecycle()
    var arguments by remember { mutableStateOf("") }
    var javaChoice by remember { mutableStateOf<Int?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pro.cslauncher.app.jar.JarExecutor.select(ctx, uri)
    }
    Text("Runs compatible command-line Java installers. GUI/AWT installers are not supported yet. A normal mod JAR should be imported in Mods instead.",
        color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
    Text("Only run trusted files: JAR code has this app's permissions and can read or change launcher data and access the network.",
        color = p.warning, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(vertical = 5.dp))
    InfoRow("Working directory", Services.dirs.root.toString())
    state.info?.let { info ->
        InfoRow("Selected", state.name)
        InfoRow("Main class", info.mainClass)
        InfoRow("Main class needs", "Java ${info.minimumJava}+ (other classes may need newer Java)")
        ChoiceRow("Java runtime", listOf<Int?>(null, 8, 17, 21, 25), javaChoice, label = { it?.let { v -> "Java $v" } ?: "Auto" }) { javaChoice = it }
        GlassTextField(arguments, { arguments = it.take(4096) }, Modifier.fillMaxWidth(),
            label = "Program arguments (optional)", placeholder = "e.g. --help")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        GlassButton("Choose .jar", { picker.launch(arrayOf("application/java-archive", "application/octet-stream", "*/*")) },
            enabled = !state.busy, icon = "folder", height = 34.dp, fontSize = 10.sp)
        GlassButton("Run JAR", { confirm = true }, enabled = !state.busy && state.info != null,
            style = GlassStyle.PRIMARY, icon = "play", height = 34.dp, fontSize = 10.sp)
    }
    if (state.busy) AppProgress()
    Text(state.status, color = if (state.exitCode != null && state.exitCode != 0) p.danger else p.textSecondary,
        fontSize = 10.sp, lineHeight = 14.sp)
    if (state.output.isNotBlank()) Text(state.output, color = p.textMuted, fontSize = 9.sp, lineHeight = 12.sp,
        modifier = Modifier.fillMaxWidth().padding(top = 5.dp))
    if (confirm) GlassDialog({ confirm = false }, "Run this JAR?", icon = "shield", buttons = {
        GlassButton("Cancel", { confirm = false })
        GlassButton("I trust it · Run", { confirm = false; pro.cslauncher.app.jar.JarExecutor.run(arguments, javaChoice) }, style = GlassStyle.PRIMARY)
    }) {
        Text("${state.name} runs with CS Launcher X permissions, not in a security sandbox. It can read or modify app data and use the internet. Only continue if you trust its source.",
            color = p.warning, fontSize = 12.sp, lineHeight = 17.sp)
        Text("This runner is headless: desktop installer windows will not appear. Avoid passwords in arguments because task output may be logged.",
            color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun StorageSection(vm: LauncherViewModel) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<StorageEntry>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        entries = withContext(Dispatchers.IO) { runCatching { StorageAnalyzer(Services.dirs).analyze(Services.profiles.load().profiles.mapNotNull { pr -> runCatching { pr.gameDir(Services.dirs) }.getOrNull() }) }.getOrDefault(emptyList()) }
    }
    val free = remember(refresh) { pro.cslauncher.core.util.FsUtil.usableSpace(Services.dirs.root) }
    val ctx = LocalContext.current
    InfoRow("Free space", formatBytes(free))
    InfoRow("Storage Root", Services.dirs.root.toString())
    InfoRow("Instances Folder", Services.dirs.instances.toString())
    InfoRow("Shared Game Folder", Services.dirs.sharedGameDir.toString())
    Spacer(Modifier.height(4.dp))
    Text("Custom folder structure: You can choose Separate, Shared, or any Custom Directory when creating or editing an instance.", color = p.textMuted, fontSize = 10.sp)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassButton("Quick Clean Cache", { scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { pro.cslauncher.core.storage.StorageJanitor(Services.dirs, keepSessions = 3, staleAfterMs = 10 * 60_000L).run() }.getOrNull() }
            vm.toast(if (r == null) "Cleanup complete" else "Freed ${formatBytes(r.bytesFreed)}"); refresh++
        } }, icon = "check", style = GlassStyle.PRIMARY, height = 34.dp, fontSize = 10.sp)
        GlassButton("Open in Files", {
            if (!pro.cslauncher.app.files.CsDocumentsProvider.openInFiles(ctx)) vm.toast("Look for CS Launcher X in Files app")
        }, icon = "chest", height = 34.dp, fontSize = 10.sp)
    }
}

@Composable
private fun DiscordSection(vm: LauncherViewModel, s: LauncherSettings) {
    val p = LocalPalette.current
    SwitchRow("Discord Rich Presence", "Show current game and world on Discord profile", s.discordRpc) { v ->
        vm.updateSettings { it.copy(discordRpc = v) }
        pro.cslauncher.app.discord.DiscordPresence.refresh()
    }
    SwitchRow("Show player name and skin", null, s.discordShowPlayer) { v ->
        vm.updateSettings { it.copy(discordShowPlayer = v) }
        pro.cslauncher.app.discord.DiscordPresence.refresh()
    }
}

@Composable
private fun CsEngineLicences() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    if (!remember { pro.cslauncher.app.engine.CsEngine.isBundled(ctx) }) return
    GlassButton("CS Engine Licences", { open = true }, icon = "csengine", height = 32.dp, fontSize = 10.sp)
    if (open) {
        val text = remember {
            listOfNotNull(
                pro.cslauncher.app.engine.CsEngine.readAsset(ctx, pro.cslauncher.app.engine.CsEngine.ASSET_LICENSE),
                pro.cslauncher.app.engine.CsEngine.readAsset(ctx, pro.cslauncher.app.engine.CsEngine.ASSET_NOTICES)
            ).joinToString("\n\n")
        }
        GlassDialog({ open = false }, "CS Engine Licences", icon = "csengine", buttons = { GlassButton("Close", { open = false }) }) {
            Text(text, color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp)
        }
    }
}
