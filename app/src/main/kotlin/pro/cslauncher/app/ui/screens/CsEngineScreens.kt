package pro.cslauncher.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.cslauncher.app.Services
import pro.cslauncher.app.engine.CsEngine
import pro.cslauncher.app.engine.CsEngineInstaller
import pro.cslauncher.app.engine.CsEngineMods
import pro.cslauncher.app.engine.CsEngineReport
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.engine.CsEngineModEntry
import pro.cslauncher.core.engine.CsEngineProfileState
import pro.cslauncher.core.engine.CsEngineSpec
import pro.cslauncher.core.profile.Profile
import java.io.File

// ------------------------------------------------------------------------------------------------ create dialog

/** Left side of the create dialog for a Arclight Engine profile: what it is and the state of the shared engine install. */
@Composable
fun CsEngineCreateInfo(vm: LauncherViewModel, unsupported: String?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val snap by CsEngineInstaller.state.collectAsStateWithLifecycle()
    val jobs by vm.uiJobs.collectAsStateWithLifecycle()
    val job = jobs[CsEngineInstaller.JOB_KEY]?.takeIf { it.active }
    val label = remember { CsEngine.label(ctx) }
    Column(modifier.fillMaxHeight().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtSlot(52.dp) { ProfileGlyph(CsEngineSpec.ICON_KEY, 30.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                GlassTitle(CsEngineSpec.DISPLAY_NAME, fontSize = 15.sp)
                Text("Minecraft ${CsEngineSpec.MINECRAFT_VERSION}" + if (label.isNotBlank()) " · $label" else "", color = p.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            unsupported != null -> Badge("NOT SUPPORTED", p.danger, icon = "warning")
            snap.installed -> Badge("ENGINE READY", p.accent, icon = "check")
            job != null -> Badge("INSTALLING", p.accent)
            else -> Badge("DOWNLOADS ON CREATE", p.textMuted, icon = "download")
        }
        if (unsupported != null) Text(unsupported, color = p.danger, fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 6.dp))
        if (job != null) Column(Modifier.padding(top = 8.dp)) {
            Text(job.stage, color = p.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
            JobProgress(job, compact = true)
        }
        Spacer(Modifier.height(10.dp))
        listOf(
            "bolt" to "Native engine made for phones: no Java runtime, renderer setup or memory tuning.",
            "group" to "Arclight Friends, world hosting and Join World work inside the engine, with Arclight Launcher players too.",
            "pickaxe" to "Built-in mods, .hmod mods and resource packs from the Arclight Engine mod list.",
            "head" to "Your skin and cape, voice chat with the microphone, and these touch controls.",
            "download" to "The game resources download once (about the size of a Minecraft install) and are shared by every Arclight Engine profile.",
        ).forEach { (ic, t) ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                AppIcon(ic, size = 14.dp, tint = p.accent)
                Spacer(Modifier.width(8.dp))
                Text(t, color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp)
            }
        }
    }
}

/** Renderer and resolution of a Arclight Engine profile (create dialog and editor). */
@Composable
fun CsEngineRenderOptions(renderer: String?, onRenderer: (String?) -> Unit, scale: Int, onScale: (Int) -> Unit) {
    val p = LocalPalette.current
    var picking by remember { mutableStateOf(false) }
    Spacer(Modifier.height(6.dp))
    PickerField("Engine renderer", CsEngineSpec.rendererLabel(renderer), detail = CsEngineSpec.rendererDetail(renderer), icon = "bolt") { picking = true }
    if (picking) PickerDialog("Engine renderer", (listOf<String?>(null) + CsEngineSpec.RENDERERS).map { r ->
        PickOption(r, CsEngineSpec.rendererLabel(r), CsEngineSpec.rendererDetail(r), icon = if (r == CsEngineSpec.RENDERER_OPENGL) "layers" else "bolt", recommended = r == null)
    }, renderer, onRenderer, { picking = false }, icon = "bolt", footer = "If the game shows a black screen or closes at start, try OpenGL ES.")
    SliderRow("Resolution", scale.toFloat(), 25f..100f, steps = CsEngineSpec.SCALE_STEPS.size - 2, format = { "${it.toInt()}%" }) { v -> onScale(((v / 5).toInt() * 5).coerceIn(25, 100)) }
    Text("Lower resolution renders fewer pixels: smoother and cooler on weaker phones.", color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp)
}

// ------------------------------------------------------------------------------------------------ editor

/** Replaces Memory / Renderer / Graphics in the profile editor for Arclight Engine profiles. */
@Composable
fun CsEngineEditorSections(vm: LauncherViewModel, e: Profile, onChange: (Profile) -> Unit) {
    PanelSection("Arclight Engine", "csengine") {
        CsEngineRenderOptions(e.engineRenderer, { onChange(e.copy(engineRenderer = it)) }, e.engineRenderScale) { onChange(e.copy(engineRenderScale = it)) }
    }
    CsEngineInstallSection(vm)
}

/** State of the shared engine install with install / cancel / reinstall / uninstall. */
@Composable
fun CsEngineInstallSection(vm: LauncherViewModel) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val snap by CsEngineInstaller.state.collectAsStateWithLifecycle()
    val jobs by vm.uiJobs.collectAsStateWithLifecycle()
    val job = jobs[CsEngineInstaller.JOB_KEY]?.takeIf { it.active }
    val unsupported = remember { CsEngine.unsupportedReason(ctx) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var size by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(snap.installed) { size = if (snap.installed) withContext(Dispatchers.IO) { runCatching { CsEngine.resourcesSize(ctx) }.getOrNull() } else null }
    var confirmUninstall by remember { mutableStateOf(false) }
    var confirmReinstall by remember { mutableStateOf(false) }
    PanelSection("Engine install", "download") {
        InfoRow("Build", remember { CsEngine.label(ctx).ifBlank { "not bundled" } })
        InfoRow("State", unsupported?.let { "Not supported" } ?: snap.profileState.label)
        size?.let { InfoRow("Game resources", formatBytes(it)) }
        snap.install.error?.takeIf { snap.profileState == CsEngineProfileState.FAILED }?.let { Text(it, color = p.danger, fontSize = 10.sp, lineHeight = 13.sp) }
        if (unsupported != null) Text(unsupported, color = p.danger, fontSize = 10.sp, lineHeight = 13.sp)
        if (job != null) Column(Modifier.padding(top = 6.dp)) {
            Text(job.stage, color = p.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
            JobProgress(job, compact = true)
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                unsupported != null -> {}
                job != null -> GlassButton("Cancel", { vm.cancelCsEngineInstall() }, icon = "close", height = 34.dp, fontSize = 11.sp)
                !snap.installed -> GlassButton("Install", { vm.installCsEngine() }, style = GlassStyle.PRIMARY, icon = "download", height = 34.dp, fontSize = 11.sp)
                else -> {
                    GlassButton("Reinstall", { confirmReinstall = true }, icon = "refresh", height = 34.dp, fontSize = 11.sp, enabled = !ui.engineRunning)
                    GlassButton("Uninstall", { confirmUninstall = true }, style = GlassStyle.DANGER, icon = "trash", height = 34.dp, fontSize = 11.sp, enabled = !ui.engineRunning)
                }
            }
        }
        Text("Uninstalling removes only the shared game resources. Profiles, worlds, packs and mods stay.", color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
    if (confirmUninstall) ConfirmDialog("Uninstall Arclight Engine resources?", "Frees ${size?.let(::formatBytes) ?: "the space"} of game resources. Worlds and profiles are kept; playing again downloads the resources again.",
        "Uninstall", destructive = true, onConfirm = { confirmUninstall = false; vm.uninstallCsEngine() }, onDismiss = { confirmUninstall = false })
    if (confirmReinstall) ConfirmDialog("Reinstall Arclight Engine resources?", "The shared game resources are downloaded and unpacked again. Worlds and profiles are kept.",
        "Reinstall", onConfirm = { confirmReinstall = false; vm.reinstallCsEngine() }, onDismiss = { confirmReinstall = false })
}

// ------------------------------------------------------------------------------------------------ report

/** Launcher-side Arclight Engine report: install state, last exit, Android error and the shareable report file. */
@Composable
fun CsEngineReportScreen(vm: LauncherViewModel, profileId: String, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile = ui.profiles.profiles.firstOrNull { it.id == profileId }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    data class Info(val exit: String?, val error: String?, val log: String?, val files: List<Pair<String, Long?>>)
    val info by produceState<Info?>(null, refresh) {
        value = withContext(Dispatchers.IO) {
            val home = CsEngine.home(ctx)
            Info(CsEngineReport.tail(File(home, CsEngine.EXIT_FILE), 4096), CsEngineReport.tail(File(home, CsEngine.ERROR_FILE), 6000),
                CsEngineReport.tail(File(home, "performance/diagnostic.log"), 6000),
                CsEngineReport.parts(ctx).map { it.title to it.file.takeIf { f -> f.isFile }?.length() })
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Arclight Engine report", onBack) {
            HeaderAction("Refresh", "refresh", { refresh++ }, compact = true)
            HeaderAction("Share report", "send", {
                scope.launch {
                    val text = withContext(Dispatchers.IO) { CsEngineReport.build(ctx, listOfNotNull(profile?.let { "profile: ${it.name}" })) }
                    runCatching { CsEngineReport.share(ctx, text) }.onFailure { vm.toast("Report not created: ${it.message}") }
                }
            }, style = GlassStyle.PRIMARY)
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CsEngineInstallSection(vm)
                PanelSection("Report files", "file") {
                    info?.files?.forEach { (t, len) -> InfoRow(t, len?.let(::formatBytes) ?: "none") }
                    Text("The share file contains device and build info and the engine's logs. Account tokens are never written to them.", color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp)
                }
                Spacer(Modifier.height(8.dp))
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                info?.error?.let { LogBlock("Android error (last run)", it, p.danger) }
                info?.exit?.let { LogBlock("Exit report", it, p.textSecondary) }
                info?.log?.let { LogBlock("Engine log (end)", it, p.textSecondary) }
                if (info != null && info?.error == null && info?.exit == null && info?.log == null)
                    EmptyState("info", "No reports yet", "Reports appear here after the Arclight Engine has run once.")
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun LogBlock(title: String, text: String, color: Color) = PanelSection(title, "terminal") {
    Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).background(Color(0x33000000), RoundedCornerShape(10.dp)).padding(8.dp)) {
        Text(text.trim(), color = color, fontSize = 9.sp, lineHeight = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

// ------------------------------------------------------------------------------------------------ mods & packs

/** Content page of a Arclight Engine profile: the engine's mod list (built-in, .hmod, resource packs) and files added by hand. */
@Composable
fun CsEngineContentScreen(vm: LauncherViewModel, profile: Profile, packs: Boolean, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val gameDir = remember(profile.id, profile.gameDirMode) { profile.gameDir(Services.dirs).toFile() }
    var tab by remember { mutableIntStateOf(if (packs) 1 else 0) }   // 0 mods, 1 packs, 2 installed files
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var index by remember { mutableStateOf<CsEngineMods.Index?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var states by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var local by remember { mutableStateOf<List<File>>(emptyList()) }
    var stamp by remember { mutableIntStateOf(0) }
    val busy = remember { mutableStateMapOf<String, Long>() }
    var removing by remember { mutableStateOf<CsEngineModEntry?>(null) }
    var removingFile by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(reload) {
        loading = true; error = null
        CsEngineMods.loadIndex(ctx).onSuccess { index = it }.onFailure { error = it.message ?: "Offline" }
        loading = false
    }
    LaunchedEffect(stamp, index) {
        withContext(Dispatchers.IO) {
            states = CsEngineMods.modStates(gameDir)
            local = CsEngineMods.localFiles(gameDir, index?.entries.orEmpty())
        }
    }
    val shown = remember(index, tab, query) {
        val q = query.trim().lowercase()
        index?.entries.orEmpty().filter { e ->
            (if (tab == 1) e.kind == CsEngineModEntry.Kind.RESOURCE_PACK else e.kind != CsEngineModEntry.Kind.RESOURCE_PACK) &&
                (q.isEmpty() || "${e.name} ${e.id} ${e.summary} ${e.authors}".lowercase().contains(q))
        }
    }
    fun install(e: CsEngineModEntry) {
        if (!e.available) { vm.toast("${e.name} is not available in this engine build" + (e.unavailableReason?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")); return }
        busy[e.id] = 0
        scope.launch {
            CsEngineMods.install(gameDir, e) { d -> busy[e.id] = (busy[e.id] ?: 0) + d }
                .onSuccess { vm.toast(if (e.kind == CsEngineModEntry.Kind.RESOURCE_PACK) "${e.name} added and selected" else "${e.name} is on. Toggle it in game under Options › Mods.") }
                .onFailure { vm.toast("${e.name}: ${it.message ?: "download failed"}") }
            busy.remove(e.id); stamp++
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("${profile.name} · Mods & packs", onBack) {
            HeaderAction("Refresh", "refresh", { reload++; stamp++ }, compact = true)
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.width(190.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Mods" to "pickaxe", "Resource packs" to "painting", "Files in profile" to "folder").forEachIndexed { i, (t, ic) ->
                    GlassButton(t, { tab = i }, Modifier.fillMaxWidth(), style = if (tab == i) GlassStyle.PRIMARY else GlassStyle.GLASS, icon = ic, height = 38.dp, fontSize = 11.sp)
                }
                GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                    Text("Arclight Engine profiles use the Arclight Engine mod list. Java mods from Modrinth or CurseForge do not run on it.", color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("Built-in mods come with the engine; turning one on adds it to the in-game Mods screen. Downloads are checked against the list's checksum.",
                        color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp)
                    if (index?.cached == true) Text("Offline: showing the last saved list.", color = p.warning, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (tab != 2) GlassTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = if (tab == 1) "Search resource packs" else "Search mods", leadingIcon = "search")
                Spacer(Modifier.height(6.dp))
                AnimatedContent(tab, label = "engineTab", modifier = Modifier.weight(1f)) { t ->
                    when {
                        t == 2 -> if (local.isEmpty()) EmptyState("folder", "No other files", "Files you copy into horizon-mods/ or resourcepacks/ of this profile appear here.")
                            else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 10.dp)) {
                                items(local, key = { it.absolutePath }) { f ->
                                    GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            ArtSlot(36.dp) { AppIcon(if (f.parentFile?.name == CsEngineMods.PACKS_DIR) "painting" else "pickaxe", size = 18.dp, tint = p.textSecondary) }
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(f.name, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${f.parentFile?.name} · ${formatBytes(f.length())}", color = p.textMuted, fontSize = 10.sp)
                                            }
                                            GlassIconButton("trash", "Remove ${f.name}", { removingFile = f }, style = GlassStyle.DANGER, size = 32.dp)
                                        }
                                    }
                                }
                            }
                        loading && index == null -> EmptyState("refresh", "Loading the Arclight Engine mod list…")
                        index == null -> EmptyState("warning", "Mod list not reachable", error) { GlassButton("Retry", { reload++ }, icon = "refresh") }
                        shown.isEmpty() -> EmptyState("search", if (query.isBlank()) "Nothing here yet" else "No results", null)
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 10.dp)) {
                            items(shown, key = { it.id }) { e ->
                                val installed = CsEngineMods.isInstalled(gameDir, e, states)
                                EngineModRow(e, installed, busy[e.id], onAction = { if (installed) removing = e else install(e) })
                            }
                        }
                    }
                }
            }
        }
    }
    removing?.let { e ->
        ConfirmDialog("Remove ${e.name}?", if (e.kind == CsEngineModEntry.Kind.NATIVE) "It is turned off and leaves the in-game Mods list. It stays built into the engine." else "The file is deleted from this profile. Worlds are not touched.",
            "Remove", destructive = true, onConfirm = {
                removing = null
                scope.launch { withContext(Dispatchers.IO) { runCatching { CsEngineMods.remove(gameDir, e) } }; stamp++ }
            }, onDismiss = { removing = null })
    }
    removingFile?.let { f ->
        ConfirmDialog("Delete ${f.name}?", "The file is deleted from this profile.", "Delete", destructive = true, onConfirm = {
            removingFile = null
            scope.launch { withContext(Dispatchers.IO) { f.delete() }; stamp++ }
        }, onDismiss = { removingFile = null })
    }
}

@Composable
private fun EngineModRow(e: CsEngineModEntry, installed: Boolean, busyBytes: Long?, onAction: () -> Unit) {
    val p = LocalPalette.current
    GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(e.icon, 40.dp, fallbackIcon = if (e.kind == CsEngineModEntry.Kind.RESOURCE_PACK) "painting" else "pickaxe")
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.name, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    when {
                        e.kind == CsEngineModEntry.Kind.NATIVE -> Badge("BUILT-IN", p.textSecondary)
                        e.kind == CsEngineModEntry.Kind.HMOD -> Badge(".HMOD", p.textSecondary)
                        else -> {}
                    }
                }
                Text(listOf(e.version, e.authors).filter { it.isNotBlank() }.joinToString(" · "), color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (e.summary.isNotBlank()) Text(e.summary, color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!e.available) Text("Not available in this engine build" + (e.unavailableReason?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""), color = p.warning, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2)
            }
            Spacer(Modifier.width(8.dp))
            when {
                busyBytes != null -> GlassButton(if (busyBytes > 0) formatBytes(busyBytes) else "…", {}, enabled = false, height = 34.dp, fontSize = 10.sp)
                installed -> GlassButton("Remove", onAction, style = GlassStyle.DANGER, icon = "trash", height = 34.dp, fontSize = 10.sp)
                else -> GlassButton(if (e.kind == CsEngineModEntry.Kind.NATIVE) "Turn on" else "Install", onAction, style = GlassStyle.PRIMARY,
                    icon = if (e.kind == CsEngineModEntry.Kind.NATIVE) "check" else "download", height = 34.dp, fontSize = 10.sp, enabled = e.available)
            }
        }
    }
}
