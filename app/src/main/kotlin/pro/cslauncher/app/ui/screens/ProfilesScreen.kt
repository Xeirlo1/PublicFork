package pro.cslauncher.app.ui.screens

import pro.cslauncher.core.engine.CsEngineSpec

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import pro.cslauncher.core.profile.RunOutcome
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.cslauncher.app.Services
import pro.cslauncher.app.ui.ControlEditorActivity
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.Overlay
import pro.cslauncher.app.ui.isOptiFine
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.controls.ControlLayoutStore
import pro.cslauncher.core.meta.VersionType
import pro.cslauncher.core.profile.*
import pro.cslauncher.core.renderer.RendererState
import androidx.compose.ui.platform.LocalInspectionMode
import pro.cslauncher.core.renderer.OptionType

@Composable
fun ProfilesScreen(vm: LauncherViewModel, onEdit: (String) -> Unit, onOpen: (Overlay) -> Unit) {
    val p = LocalPalette.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val mrpackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val f = withContext(Dispatchers.IO) { runCatching { copyToCache(ctx, uri) } }
            f.onSuccess { vm.installModpack(it) }.onFailure { vm.toast(it.message) }
        }
    }

    val profiles = ui.profiles.profiles
    var focusId by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = profiles.firstOrNull { it.id == focusId }
    val jobs by vm.uiJobs.collectAsStateWithLifecycle()

    androidx.activity.compose.BackHandler(focus != null) { focusId = null }
    Column(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (focus != null) GlassIconButton("back", "Back to profiles", { focusId = null }, size = 36.dp)
            GlassTitle(if (focus == null) "PROFILES" else focus.name, Modifier.weight(1f, fill = false), fontSize = 16.sp)
            if (focus == null && profiles.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier.clip(PillShape).background(Color(0x24FFFFFF)).border(1.dp, Color(0x1EFFFFFF), PillShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("${profiles.size}", color = p.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.weight(1f))
            if (focus == null) {
                GlassIconButton("upload", "Import instance JSON", { importing = true }, size = 36.dp)
                GlassButton("Modpack", { mrpackPicker.launch(arrayOf("*/*")) }, icon = "chest", height = 36.dp, fontSize = 10.sp)
                GlassButton("New profile", { creating = true; pro.cslauncher.app.audio.VoiceGuide.play(pro.cslauncher.app.Services.app, pro.cslauncher.app.audio.VoiceGuide.Clip.CREATE_INSTANCE) },
                    style = GlassStyle.PRIMARY, icon = "plus", height = 36.dp, fontSize = 10.sp)
            }
        }
        if (focus == null) {
            if (profiles.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState("grass", "No profiles yet", "Create a Minecraft setup to get started.") {
                        GlassButton("New profile", { creating = true }, style = GlassStyle.PRIMARY, icon = "plus")
                    }
                }
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(192.dp),
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    itemsIndexed(profiles, key = { _, it -> it.id }) { i, pr ->
                        val installed = profileReady(pr, ui)
                        val repair = !pr.isStarlingEngine && pr.effectiveVersionId in ui.needsRepair
                        val job = profileJob(jobs, pr)
                        val busy = job != null || ui.launching || ui.gameRunning || ui.engineRunning
                        val isSelected = pr.id == ui.selected?.id

                        Column(
                            Modifier.fillMaxWidth()
                                .animateItem(fadeInSpec = tween(220), placementSpec = spring(0.8f, 440f))
                                .staggerIn(i)
                                .glass(
                                    RoundedCornerShape(16.dp),
                                    elevation = if (isSelected) 6.dp else 2.dp,
                                    fill = if (isSelected) Color(0xD8121722) else Color(0xC20D111A)
                                )
                                .border(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) p.accent.copy(alpha = 0.78f) else Color(0x22FFFFFF),
                                    RoundedCornerShape(16.dp)
                                )
                        ) {
                            Box(
                                Modifier.fillMaxWidth().height(78.dp)
                                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                                    .pressable { focusId = pr.id }
                            ) {
                                pro.cslauncher.app.ui.media.ProfileBackdrop(pr.backgroundImage, Modifier.fillMaxSize(), maxPx = 500)
                                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x18000000), Color(0xBD090C13)))))
                                ProfileArt(pr, 38.dp, 24.dp, modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 6.dp))
                                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                                    when {
                                        pr.isStarlingEngine -> Badge("NOT READY", p.warning)
                                        repair -> Badge("REPAIR", p.danger)
                                        job != null -> Badge("LOADING", p.accent)
                                        isSelected -> Badge("ACTIVE", p.accent, icon = "check")
                                        installed -> Badge("READY", p.success)
                                        else -> Badge("SETUP", p.textMuted)
                                    }
                                }
                            }
                            Column(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp)) {
                                Text(pr.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(profileSubtitle(pr), color = p.textSecondary, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (job != null) FlowProgress(job.fraction, job.phase(), Modifier.padding(top = 5.dp), height = 4.dp)
                                Spacer(Modifier.height(7.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    GlassButton(
                                        if (pr.isStarlingEngine) "Not ready" else if (repair) "Repair" else if (installed) "Play" else "Install",
                                        { vm.select(pr.id); if (repair) vm.repair(pr.effectiveVersionId) else vm.playProfile(pr.id) },
                                        Modifier.weight(1f),
                                        style = if (repair) GlassStyle.DANGER else GlassStyle.PRIMARY,
                                        enabled = !busy,
                                        icon = if (repair) "refresh" else if (installed) "play" else "download",
                                        height = 32.dp,
                                        fontSize = 10.sp
                                    )
                                    GlassIconButton("edit", "Edit ${pr.name}", { onEdit(pr.id) }, size = 32.dp)
                                    GlassIconButton("settings", "Manage ${pr.name}", { focusId = pr.id }, size = 32.dp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val reduceMotion = LocalReduceMotion.current
            AnimatedContent(focus.id, Modifier.fillMaxSize(), label = "detail", transitionSpec = {
                if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn(tween(200)) + slideInVertically(spring(0.85f, 420f)) { it / 14 }) togetherWith fadeOut(tween(110))
            }) { id ->
                val f = profiles.firstOrNull { it.id == id } ?: focus
                InstanceDetail(vm, f, ui, profileJob(jobs, f), onEdit, onOpen, onDelete = { deleting = f.id })
            }
        }
    }

    if (creating) CreateProfileDialog(vm, onDismiss = { creating = false }, onOptiFine = { v -> creating = false; onOpen(Overlay.OptiFine(null, v)) })

    deleting?.let { id ->
        val plan = remember(id) { runCatching { vm.deletionPlan(id) }.getOrNull() }
        var alsoFiles by remember { mutableStateOf(false) }
        GlassDialog({ deleting = null }, "Delete profile?", widthFraction = 0.6f, icon = "trash", tint = Tint.RED, buttons = {
            GlassButton("Cancel", { deleting = null })
            GlassButton(if (alsoFiles) "Delete profile + files" else "Delete profile", { vm.delete(id, alsoFiles); deleting = null }, style = GlassStyle.DANGER)
        }) {
            Text("The profile configuration is removed. Worlds, mods and settings are kept unless you choose otherwise.", color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
            if (plan?.gameDir != null && !plan.sharedWithOthers) {
                Spacer(Modifier.height(8.dp))
                SwitchRow("Also delete game folder", "${formatBytes(plan.gameDirBytes)} · includes worlds", alsoFiles) { alsoFiles = it }
            } else if (plan?.sharedWithOthers == true) Text("The game folder is shared with other profiles and will be kept.", color = p.textMuted, fontSize = 12.sp)
        }
    }
    if (importing) {
        var text by remember { mutableStateOf("") }
        GlassDialog({ importing = false }, "Import profile", icon = "upload", tint = Tint.SLATE, buttons = {
            GlassButton("Cancel", { importing = false })
            GlassButton("Import", { vm.importProfile(text); importing = false }, style = GlassStyle.PRIMARY, enabled = text.isNotBlank())
        }) { GlassTextField(text, { text = it }, placeholder = "Paste profile JSON", singleLine = false, minLines = 5) }
    }
}

/** Redesigned instance detail view: glass hero strip + clean split Actions & Specs panels. */
@Composable
private fun InstanceDetail(
    vm: LauncherViewModel,
    pr: Profile,
    ui: pro.cslauncher.app.ui.UiState,
    job: pro.cslauncher.app.install.InstallJob?,
    onEdit: (String) -> Unit,
    onOpen: (Overlay) -> Unit,
    onDelete: () -> Unit
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val installed = profileReady(pr, ui)
    val repair = !pr.isStarlingEngine && pr.effectiveVersionId in ui.needsRepair
    val busy = job != null || ui.launching || ui.gameRunning || ui.engineRunning

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 1. Hero Header Card with Live Backdrop & Primary Actions
        Box(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, Color(0x2AFFFFFF), RoundedCornerShape(18.dp))
        ) {
            pro.cslauncher.app.ui.media.ProfileBackdrop(pr.backgroundImage, Modifier.matchParentSize(), maxPx = 900)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xDE080B12), Color(0x9E0B0F1A)))))
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProfileArt(pr, 52.dp, 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        GlassTitle(pr.name, fontSize = 16.sp)
                        Text(profileSubtitle(pr), color = p.textSecondary, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            when {
                                pr.isStarlingEngine -> Badge("IN DEVELOPMENT", p.warning)
                                repair -> Badge("REPAIR", p.danger, icon = "warning")
                                job != null -> Badge("INSTALLING", p.accent)
                                pr.installationState in listOf("pending", "installing", "incomplete") -> Badge(pr.installationState.uppercase(), p.warning)
                                installed -> Badge("READY", p.success, icon = "check")
                                else -> Badge("NOT INSTALLED", p.textMuted, icon = "download")
                            }
                            if (pr.lastRun?.outcome == RunOutcome.CRASHED) Badge("CRASHED", p.danger)
                            if (pr.id == ui.selected?.id) Badge("SELECTED", p.accent)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassButton("Edit", { onEdit(pr.id) }, icon = "edit", height = 38.dp, fontSize = 11.sp)
                    Spacer(Modifier.width(6.dp))
                    GlassButton(
                        if (pr.isStarlingEngine) "Not ready" else if (repair) "Repair" else if (installed) "Play" else "Install",
                        {
                            vm.select(pr.id)
                            if (repair) vm.repair(pr.effectiveVersionId)
                            else {
                                if (installed) pro.cslauncher.app.audio.VoiceGuide.play(pro.cslauncher.app.Services.app, pro.cslauncher.app.audio.VoiceGuide.Clip.PLAY)
                                vm.playProfile(pr.id)
                            }
                        },
                        style = if (repair) GlassStyle.DANGER else GlassStyle.PRIMARY,
                        enabled = !busy,
                        icon = if (repair) "refresh" else if (installed) "play" else "download",
                        height = 38.dp,
                        fontSize = 12.sp,
                        animateLabel = true
                    )
                }
                if (job != null) Column(Modifier.padding(top = 8.dp)) {
                    Text(job.stage, color = p.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 3.dp))
                    JobProgress(job, compact = true)
                }
            }
        }

        // 2. Two Balanced Frosted Columns: Quick Actions & Technical Specs
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassCard(Modifier.weight(0.54f).fillMaxHeight(), padding = 10.dp, shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    SectionTitle("Quick Actions", Modifier.padding(top = 0.dp, bottom = 2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassButton("Mods & content", { vm.select(pr.id); onOpen(Overlay.Content(ContentSection.MODS)) }, Modifier.weight(1f), style = GlassStyle.SELECTED, icon = "pickaxe", height = 36.dp, fontSize = 10.5.sp)
                        GlassButton("Controls", { ControlEditorActivity.open(vm.getApplication(), pr.controlLayoutId ?: "default-touch") }, Modifier.weight(1f), icon = "gamepad", height = 36.dp, fontSize = 10.5.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassButton("Copy JSON", {
                            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("CS profile", vm.exportProfile(pr.id)))
                            vm.toast("Instance JSON copied to clipboard")
                        }, Modifier.weight(1f), icon = "copy", height = 36.dp, fontSize = 10.5.sp)
                        GlassButton("Duplicate", { vm.duplicate(pr.id, pr.name + " copy") }, Modifier.weight(1f), icon = "plus", height = 36.dp, fontSize = 10.5.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (pr.isCsEngine) {
                            GlassButton("Engine Report", { onOpen(Overlay.EngineReport(pr.id)) }, Modifier.weight(1f), icon = "info", height = 34.dp, fontSize = 10.sp)
                        } else if (!pr.isNativeEngine) {
                            GlassButton("Repair files", { vm.repair(pr.effectiveVersionId) }, Modifier.weight(1f), icon = "refresh", height = 34.dp, fontSize = 10.sp, enabled = job == null)
                        }
                        if (!installed && !pr.isNativeEngine && job == null) {
                            GlassButton("Retry install", { vm.installProfile(pr.id) }, Modifier.weight(1f), icon = "download", height = 34.dp, fontSize = 10.sp)
                        }
                        GlassButton("Delete", onDelete, Modifier.weight(1f), style = GlassStyle.DANGER, icon = "trash", height = 34.dp, fontSize = 10.sp)
                    }
                }
            }

            GlassCard(Modifier.weight(0.46f).fillMaxHeight(), padding = 10.dp, shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle("Instance Specs", Modifier.padding(top = 0.dp, bottom = 2.dp))
                    if (pr.isStarlingEngine) {
                        InfoRow("Minecraft", "26.3")
                        InfoRow("Engine", "Starling Preview · not ready")
                        InfoRow("Storage", "Separate profile")
                    } else if (pr.isCsEngine) {
                        InfoRow("Minecraft", CsEngineSpec.MINECRAFT_VERSION)
                        InfoRow("Engine", pro.cslauncher.app.engine.CsEngine.label(ctx))
                        InfoRow("Renderer", pr.engineRenderer ?: "Engine default")
                        InfoRow("Resolution", "${pr.engineRenderScale}%")
                    } else {
                        InfoRow("Minecraft", pr.versionId)
                        InfoRow("Loader", pr.loader?.let { "${it.type.name.lowercase().replaceFirstChar(Char::uppercase)} ${it.version}" } ?: if (pr.isOptiFine) "OptiFine" else "Vanilla")
                        InfoRow("Renderer", pr.rendererMemo?.rendererId?.let { "$it (active)" } ?: pr.rendererId)
                        InfoRow("Memory", pr.memoryMb?.let { "$it MB" } ?: "Auto (${vm.recommendedHeapMb()} MB)")
                        InfoRow("Render scale", "${(pr.renderScale * 100).toInt()}%")
                    }
                    InfoRow("Last played", pr.lastPlayedAtMs?.let { relativeTime(it) } ?: "Never")
                    pr.lastRun?.let { r -> InfoRow("Last session", r.outcome.name.lowercase().replace('_', ' ') + (r.stage?.let { " at $it" } ?: "")) }
                }
            }
        }
    }
}

private enum class NewKind(val label: String, val logo: String, val loader: LoaderType?) {
    VANILLA("Vanilla", "grass", LoaderType.VANILLA),
    FABRIC("Fabric", "fabric", LoaderType.FABRIC),
    QUILT("Quilt", "quilt", LoaderType.QUILT),
    FORGE("Forge", "forge", LoaderType.FORGE),
    NEOFORGE("NeoForge", "neoforge", LoaderType.NEOFORGE),
    OPTIFINE("OptiFine", "optifine", null),
    CSENGINE("Arclight Engine", "csengine", null),
    STARLING("Starling Preview", "csengine", null),
}

/** Minecraft versions each loader publishes builds for (fetched once per dialog; null = loading). */
private suspend fun supportedVersions(kind: NewKind): Set<String>? = withContext(Dispatchers.IO) {
    when (kind) {
        NewKind.VANILLA, NewKind.CSENGINE, NewKind.STARLING -> null
        NewKind.OPTIFINE -> pro.cslauncher.core.content.OptiFineDownloads(Services.http).listBuilds().map { it.minecraftVersion }.toSet()
        // Minecraft 1.12.2 and older use LWJGL 2, which this launcher does not run, so older Forge builds are not offered.
        NewKind.FORGE -> Services.loaders.gameVersions(LoaderType.FORGE).filter { pro.cslauncher.core.content.LoaderInstaller.atLeast(it, "1.13") }.toSet()
        else -> Services.loaders.gameVersions(kind.loader!!).toSet()
    }
}

@Composable
private fun LoaderTile(kind: NewKind, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val k by animateFloatAsState(if (selected) 1f else 0f, spring(0.55f, 420f), label = "tile")
    Column(modifier.graphicsLayer { val sc = 0.94f + 0.06f * k; scaleX = sc; scaleY = sc }
        .glass(RoundedCornerShape(14.dp), elevation = (1 + 4 * k).dp, fill = lerp(p.glass, p.accent.copy(alpha = 0.20f), k))
        .border(1.5.dp, p.accent.copy(alpha = 0.9f * k), RoundedCornerShape(14.dp))
        .pressable(scaleTo = 0.9f, onClick = onClick).padding(vertical = 6.dp).semantics { contentDescription = kind.label },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(26.dp).graphicsLayer { rotationZ = -6f * (1f - k) + 0f; translationY = -2f * k }, contentAlignment = Alignment.Center) { ProfileGlyph(kind.logo, 24.dp) }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.padding(horizontal = 2.dp)) { FitText(kind.label, lerp(p.textSecondary, p.text, k), 9f, bold = selected) }
    }
}

/** What the loader-build card shows; a value snapshot so its exit animation never reads a list that was just cleared. */
private data class LoaderPick(val label: String, val minecraft: String, val builds: List<pro.cslauncher.core.content.LoaderVersion>, val selected: String?)

@Composable
internal fun CreateProfileDialog(vm: LauncherViewModel, onDismiss: () -> Unit, onOptiFine: (String) -> Unit) {
    val p = LocalPalette.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var snapshots by remember { mutableStateOf(settings.showSnapshots) }
    var version by remember { mutableStateOf(ui.manifest?.latestRelease ?: "") }
    var kind by remember { mutableStateOf(NewKind.VANILLA) }
    var memory by remember { mutableStateOf(settings.defaultMemoryMb) }
    var runtime by remember { mutableStateOf(settings.defaultRuntimeId) }
    var renderer by remember { mutableStateOf(settings.defaultRenderer) }
    var pickedIcon by remember { mutableStateOf<String?>(null) }
    val icon = pickedIcon ?: if (kind == NewKind.CSENGINE || kind == NewKind.STARLING) CsEngineSpec.ICON_KEY else defaultIconFor(kind.loader, kind == NewKind.OPTIFINE)
    var engineRenderer by remember { mutableStateOf<String?>(null) }
    var engineScale by remember { mutableStateOf(100) }
    var jvm by remember { mutableStateOf(settings.defaultJvmArgs) }
    var directory by remember { mutableStateOf(GameDirMode.ISOLATED) }
    var customGameDir by remember { mutableStateOf("") }
    val pickCustomFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            pro.cslauncher.app.game.branding.GameBrandingManager.resolvePathFromTreeUri(uri)?.let {
                customGameDir = it
            }
        }
    }
    var advanced by remember { mutableStateOf(false) }
    var loaderVersions by remember { mutableStateOf<List<pro.cslauncher.core.content.LoaderVersion>>(emptyList()) }
    var selectedLoader by remember { mutableStateOf<String?>(null) }
    var loaderLoading by remember { mutableStateOf(false) }
    var loaderError by remember { mutableStateOf<String?>(null) }
    var loaderPicker by remember { mutableStateOf(false) }
    var runtimes by remember { mutableStateOf<List<String>>(emptyList()) }
    // Which Minecraft versions the chosen loader supports (cached per type for the life of the dialog).
    val supportCache = remember { mutableStateMapOf<NewKind, Set<String>>() }
    var supportError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { runtimes = withContext(Dispatchers.IO) { Services.runtimes.list().map { it.id } } }
    LaunchedEffect(kind) {
        supportError = null
        if (kind != NewKind.VANILLA && kind != NewKind.CSENGINE && kind != NewKind.STARLING && kind !in supportCache) {
            try { supportedVersions(kind)?.let { supportCache[kind] = it } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { supportError = "Could not load the ${kind.label} version list: ${e.message ?: "network error"}" }
        }
    }
    val supported: Set<String>? = if (kind == NewKind.VANILLA || kind == NewKind.CSENGINE || kind == NewKind.STARLING) null else supportCache[kind]
    val supportLoading = kind != NewKind.VANILLA && kind != NewKind.CSENGINE && kind != NewKind.STARLING && supported == null && supportError == null
    val types = buildSet { add(VersionType.RELEASE); if (snapshots) add(VersionType.SNAPSHOT); if (settings.showHistorical) { add(VersionType.OLD_BETA); add(VersionType.OLD_ALPHA) } }
    val versions = remember(ui.manifest, query, snapshots, kind, supported) {
        val all = ui.manifest?.filter(types, query).orEmpty()
        when {
            kind == NewKind.VANILLA -> all
            supported == null -> emptyList()
            else -> all.filter { it.id in supported }
        }
    }
    // Keep the selection valid for the chosen loader: jump to its newest supported version.
    LaunchedEffect(kind, versions) {
        if (versions.isNotEmpty() && versions.none { it.id == version }) version = versions.first().id
    }
    LaunchedEffect(version, kind, supported) {
        loaderVersions = emptyList(); selectedLoader = null; loaderError = null
        val type = kind.loader
        if (type != null && type != LoaderType.VANILLA && supported != null && version in supported) {
            loaderLoading = true
            try {
                val list = withContext(Dispatchers.IO) { Services.loaders.versions(type, version) }
                loaderVersions = list.take(40)
                selectedLoader = (list.firstOrNull { it.recommended } ?: list.firstOrNull { it.stable } ?: list.firstOrNull())?.version
                if (list.isEmpty()) loaderError = "No ${kind.label} build for $version"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { loaderError = e.message ?: "Loader metadata unavailable" }
            finally { loaderLoading = false }
        } else loaderLoading = false
    }
    val versionOk = version.isNotBlank() && (kind == NewKind.VANILLA || (supported != null && version in supported))
    if (loaderPicker && loaderVersions.isNotEmpty()) {
        PickerDialog("${kind.label} for Minecraft $version", loaderVersions.map { lv ->
            PickOption(lv.version, lv.display(version), subtitle = when { lv.recommended -> "Recommended for $version"; !lv.stable -> "Beta: newer, may be less stable"; else -> null },
                icon = "layers", recommended = lv.recommended, badge = if (!lv.stable) "BETA" else null, badgeColor = p.warning)
        }, selectedLoader ?: loaderVersions.first().version, onPick = { selectedLoader = it }, onDismiss = { loaderPicker = false }, icon = "layers",
            footer = "Newest builds first. The recommended build is the safest choice.")
    }
    val displayName = name.trim().ifBlank { when (kind) { NewKind.CSENGINE -> CsEngineSpec.DISPLAY_NAME; NewKind.STARLING -> "Starling Preview"; else -> "$version ${kind.label}".trim() } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val engineUnsupported = remember { pro.cslauncher.app.engine.CsEngine.unsupportedReason(ctx) }
    val duplicateName = ui.profiles.profiles.any { it.name.equals(displayName, ignoreCase = true) }
    val canCreate = if (kind == NewKind.STARLING) !duplicateName
    else if (kind == NewKind.CSENGINE) engineUnsupported == null && !duplicateName
    else versionOk && !loaderLoading && loaderError == null && !duplicateName && (kind == NewKind.VANILLA || kind == NewKind.OPTIFINE || selectedLoader != null)

    fun createNow() {
        when (kind) {
            NewKind.OPTIFINE -> onOptiFine(version)
            NewKind.CSENGINE -> { vm.createCsEngineProfile(name, engineRenderer, engineScale, pickedIcon?.let(::storedIconKey) ?: icon); onDismiss() }
            NewKind.STARLING -> { vm.createStarlingProfile(name, pickedIcon?.let(::storedIconKey) ?: icon); onDismiss() }
            else -> { vm.createProfile(name, version, kind.loader!!, memory, runtime, renderer, pickedIcon?.let(::storedIconKey) ?: icon, jvm, directory, selectedLoader, customGameDir = if (directory == GameDirMode.CUSTOM) customGameDir else null); onDismiss() }
        }
    }

    var step by remember { mutableIntStateOf(0) }
    val reduce = LocalReduceMotion.current
    val studioBody: @Composable () -> Unit = {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color(0xC808090C)),
            contentAlignment = Alignment.Center
        ) {
            val compact = maxHeight < 370.dp || maxWidth < 760.dp
            val dialogW = (maxWidth * (if (compact) 0.96f else 0.88f)).coerceAtMost(840.dp)
            val dialogH = (maxHeight * (if (compact) 0.94f else 0.88f)).coerceAtMost(540.dp)
            GlassCard(
                Modifier.size(width = dialogW, height = dialogH),
                strong = true,
                padding = if (compact) 10.dp else 14.dp,
                shape = RoundedCornerShape(24.dp)
            ) {
                // ==================== TOP INSTANCE STUDIO HEADER ====================
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ArtSlot(if (compact) 38.dp else 44.dp) { ProfileGlyph(icon, if (compact) 24.dp else 28.dp) }
                    Column(Modifier.weight(1f)) {
                        Text(
                            displayName.ifBlank { "New instance" },
                            color = p.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 13.sp else 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (kind == NewKind.CSENGINE) "${CsEngineSpec.DISPLAY_NAME} · ${CsEngineSpec.MINECRAFT_VERSION}"
                            else if (kind == NewKind.STARLING) "Starling Preview · not playable yet"
                            else listOfNotNull(version.takeIf { it.isNotBlank() }, kind.label, selectedLoader?.let { "build ${it.take(12)}" }).joinToString(" · "),
                            color = p.accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Animated 2-step studio switcher
                    Row(
                        Modifier.glass(PillShape, fill = Color(0x28000000)).padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("1 · Core", "2 · Setup").forEachIndexed { idx, label ->
                            GlassButton(
                                text = label,
                                onClick = { step = idx },
                                style = if (step == idx) GlassStyle.SELECTED else GlassStyle.GLASS,
                                height = if (compact) 28.dp else 32.dp,
                                fontSize = 10.sp
                            )
                        }
                    }
                    GlassIconButton("close", "Close", onDismiss, size = if (compact) 30.dp else 34.dp)
                }

                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))

                // ==================== ANIMATED STEP CONTENT ====================
                AnimatedContent(
                    targetState = step,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "instanceStudioStep",
                    transitionSpec = {
                        if (reduce) EnterTransition.None togetherWith ExitTransition.None
                        else {
                            val dir = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(spring(0.84f, 440f)) { dir * it / 5 } + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(tween(140)) { -dir * it / 7 } + fadeOut(tween(110)))
                        }
                    }
                ) { curStep ->
                    if (curStep == 0) {
                        // STEP 1: LOADER / ENGINE + MINECRAFT VERSION
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                                Text("MOD LOADER OR ENGINE", color = p.textSecondary, fontWeight = FontWeight.Bold, fontSize = 9.5.sp, letterSpacing = 0.8.sp)
                                Spacer(Modifier.height(6.dp))
                                val kinds = NewKind.entries
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (rowIdx in kinds.indices step 4) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            for (col in 0..3) {
                                                val k = kinds.getOrNull(rowIdx + col)
                                                if (k != null) LoaderTile(k, k == kind, Modifier.weight(1f)) { kind = k }
                                                else Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                GlassCard(Modifier.fillMaxWidth(), padding = 10.dp, shape = RoundedCornerShape(14.dp)) {
                                    AnimatedContent(kind, label = "kindDesc") { kd ->
                                        Text(
                                            when (kd) {
                                                NewKind.VANILLA -> "Plain Minecraft $version without extra loaders."
                                                NewKind.FABRIC -> "Lightweight, fast loader for $version. Browse matches mods automatically."
                                                NewKind.QUILT -> "Modern Fabric-compatible loader for $version."
                                                NewKind.FORGE -> "Official Forge installer patched locally (~1–3 min first run)."
                                                NewKind.NEOFORGE -> "Modern NeoForge loader patched locally for $version."
                                                NewKind.OPTIFINE -> "Lists OptiFine-compatible versions; patches locally inside the app."
                                                NewKind.CSENGINE -> "Native phone engine (${CsEngineSpec.MINECRAFT_VERSION}): fast performance, .hmod mods & voice chat."
                                                NewKind.STARLING -> "Separate profile and storage. Starling installation and Play are not ready yet."
                                            },
                                            color = p.textSecondary,
                                            fontSize = 10.5.sp,
                                            lineHeight = 14.sp
                                        )
                                    }
                                }
                                if (loaderLoading) FlowProgress(null, DlPhase.ACTIVE, Modifier.padding(top = 8.dp), height = 5.dp)
                                loaderError?.let { Text(it, color = p.danger, fontSize = 10.5.sp, modifier = Modifier.padding(top = 6.dp)) }
                                val loaderPick = if (loaderVersions.isNotEmpty()) LoaderPick(kind.label, version, loaderVersions, selectedLoader) else null
                                AnimatedContent(loaderPick, contentKey = { it != null }, label = "loaderPick") { lp ->
                                    if (lp != null) {
                                        val sel = lp.builds.firstOrNull { it.version == lp.selected } ?: lp.builds.first()
                                        PickerField(
                                            "${lp.label} build for ${lp.minecraft}",
                                            sel.display(lp.minecraft),
                                            Modifier.padding(top = 8.dp),
                                            detail = when {
                                                sel.recommended -> "Recommended · tap to switch"
                                                !sel.stable -> "Beta build · tap to switch"
                                                else -> "${lp.builds.size} builds · tap to switch"
                                            },
                                            icon = "layers",
                                            badge = if (sel.recommended) "★" else if (!sel.stable) "β" else null,
                                            badgeColor = if (sel.recommended) p.accent else p.warning
                                        ) { loaderPicker = true }
                                    }
                                }
                                if (kind == NewKind.CSENGINE) {
                                    Spacer(Modifier.height(6.dp))
                                    CsEngineRenderOptions(engineRenderer, { engineRenderer = it }, engineScale, { engineScale = it })
                                }
                            }

                            if (kind == NewKind.CSENGINE) {
                                CsEngineCreateInfo(vm, engineUnsupported, Modifier.weight(1f).fillMaxHeight())
                            } else if (kind == NewKind.STARLING) {
                                Column(Modifier.weight(1f).fillMaxHeight().padding(12.dp)) {
                                    Text("Starling Preview", color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text("A separate profile can be created now. The installer, Play and native mod support are still under development.", color = p.textSecondary, fontSize = 10.5.sp, lineHeight = 14.sp)
                                }
                            } else {
                                Column(Modifier.weight(1f).fillMaxHeight()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        GlassTextField(query, { query = it }, Modifier.weight(1f), placeholder = "Search version (e.g. 1.21.4)", leadingIcon = "search")
                                        Spacer(Modifier.width(8.dp))
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Snapshots", color = p.textSecondary, fontSize = 9.sp, lineHeight = 10.sp)
                                            GlassSwitch(snapshots, { snapshots = it })
                                        }
                                    }
                                    val status = when {
                                        ui.manifest == null -> ui.manifestError ?: "Loading version list…"
                                        supportError != null -> supportError
                                        supportLoading -> "Checking ${kind.label} versions…"
                                        kind != NewKind.VANILLA && versions.isEmpty() -> "No ${kind.label} build matches" + if (query.isNotBlank()) " “$query”" else if (!snapshots) " (try Snapshots)" else ""
                                        kind != NewKind.VANILLA -> "${versions.size} versions support ${kind.label}"
                                        else -> "${versions.size} versions available"
                                    }
                                    AnimatedContent(status, label = "verStatus") { st ->
                                        if (st != null) Text(st, color = if (st == supportError) p.danger else p.textMuted, fontSize = 9.5.sp, modifier = Modifier.padding(top = 4.dp))
                                    }
                                    if (supportLoading) FlowProgress(null, DlPhase.ACTIVE, Modifier.padding(vertical = 4.dp), height = 4.dp)
                                    Spacer(Modifier.height(6.dp))
                                    LazyColumn(
                                        Modifier.fillMaxWidth().weight(1f)
                                            .glass(RoundedCornerShape(16.dp), elevation = 0.dp, fill = Color(0x28000000))
                                            .padding(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        items(versions, key = { it.id }) { v ->
                                            val sel = v.id == version
                                            val k by animateFloatAsState(if (sel) 1f else 0f, tween(180), label = "ver")
                                            Row(
                                                Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(11.dp))
                                                    .background(if (sel) p.accent.copy(alpha = 0.16f) else Color(0x14FFFFFF).copy(alpha = 0.08f * k))
                                                    .border(1.dp, if (sel) p.accent.copy(alpha = 0.65f) else Color.Transparent, RoundedCornerShape(11.dp))
                                                    .pressable(scaleTo = 0.98f, haptic = false) { version = v.id }
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(v.id, color = lerp(p.textSecondary, p.text, k), fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                                Text(v.type.id.uppercase(), color = lerp(p.textMuted, p.accent, k), fontWeight = FontWeight.SemiBold, fontSize = 8.5.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // STEP 2: IDENTITY, ICON, MEMORY & STORAGE
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                                GlassTextField(
                                    name,
                                    { name = it },
                                    placeholder = if (kind == NewKind.CSENGINE) CsEngineSpec.DISPLAY_NAME else if (kind == NewKind.STARLING) "Starling Preview" else "$version ${kind.label}".trim().ifBlank { "Profile name" },
                                    label = "Instance name"
                                )
                                AnimatedContent(duplicateName, label = "dupName") { dup ->
                                    if (dup) Text("An instance named '$displayName' already exists.", color = p.danger, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                                    else Text("You can rename this instance anytime later.", color = p.textMuted, fontSize = 9.5.sp, modifier = Modifier.padding(top = 3.dp))
                                }
                                Spacer(Modifier.height(10.dp))
                                Text("INSTANCE ICON", color = p.textSecondary, fontWeight = FontWeight.Bold, fontSize = 9.5.sp, letterSpacing = 0.8.sp, modifier = Modifier.padding(bottom = 6.dp))
                                FlowRowCompat {
                                    (if (kind == NewKind.CSENGINE || kind == NewKind.STARLING) listOf(CsEngineSpec.ICON_KEY) + PROFILE_ICON_CHOICES else PROFILE_ICON_CHOICES).forEach { ic ->
                                        val k by animateFloatAsState(if (icon == ic) 1f else 0f, spring(0.5f, 500f), label = "ic")
                                        Box(
                                            Modifier.size(38.dp).graphicsLayer { val sc = 0.92f + 0.08f * k; scaleX = sc; scaleY = sc }
                                                .glass(RoundedCornerShape(12.dp), elevation = (2 + 4 * k).dp, fill = lerp(p.glass, p.accent.copy(alpha = 0.22f), k))
                                                .border(1.5.dp, p.accent.copy(alpha = k), RoundedCornerShape(12.dp))
                                                .pressable(scaleTo = 0.88f) { pickedIcon = ic }.semantics { contentDescription = ic },
                                            contentAlignment = Alignment.Center
                                        ) { ProfileGlyph(ic, 22.dp) }
                                    }
                                }
                                if (kind != NewKind.CSENGINE && kind != NewKind.STARLING) {
                                    Spacer(Modifier.height(8.dp))
                                    ChoiceRow("Game directory", GameDirMode.entries, directory, label = {
                                        when (it) {
                                            GameDirMode.ISOLATED -> "Separate"
                                            GameDirMode.SHARED -> "Shared"
                                            GameDirMode.CUSTOM -> "Custom folder"
                                        }
                                    }) { directory = it }
                                    if (directory == GameDirMode.CUSTOM) {
                                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.weight(1f)) {
                                                GlassTextField(customGameDir, { customGameDir = it }, placeholder = "/storage/emulated/0/...", label = "Custom folder path")
                                            }
                                            GlassButton("Browse", { pickCustomFolder.launch(null) }, icon = "folder", height = 36.dp, fontSize = 10.sp)
                                        }
                                    } else {
                                        Text(
                                            if (directory == GameDirMode.ISOLATED) "Own folder in ${Services.dirs.instances}" else Services.dirs.sharedGameDir.toString(),
                                            color = p.textMuted,
                                            fontSize = 9.5.sp,
                                            maxLines = 2
                                        )
                                    }
                                }
                            }

                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                                if (kind == NewKind.STARLING) {
                                    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                                        Text("Separate Starling profile", color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Worlds, mods and settings stay separate from Arclight Engine. Starling is not playable yet.", color = p.textSecondary, fontSize = 10.5.sp)
                                    }
                                } else if (kind == NewKind.CSENGINE) {
                                    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                                        Text("Arclight Engine Setup", color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Spacer(Modifier.height(4.dp))
                                        Text("Each Arclight Engine profile keeps its own worlds, packs, and mods, while the native engine itself is shared across profiles.", color = p.textSecondary, fontSize = 10.5.sp, lineHeight = 14.sp)
                                    }
                                } else {
                                    SwitchRow("Automatic memory", "Recommended ${vm.recommendedHeapMb()} MB", memory == null) { memory = if (it) null else vm.recommendedHeapMb() }
                                    memory?.let { m ->
                                        SliderRow("RAM", m.toFloat().coerceIn(512f, vm.userMaxHeapMb().toFloat()), 512f..vm.userMaxHeapMb().toFloat(), format = { memoryLabel(it.toInt()) }) { memory = (it.toInt() / 64) * 64 }
                                        MemoryHint(m, vm.maxHeapMb(), vm.userMaxHeapMb())
                                        FlowRowCompat {
                                            listOf(1024, 2048, 3072, 4096, 6144, 8192).filter { it <= vm.userMaxHeapMb() }.forEach { mb ->
                                                GlassButton("$mb MB", { memory = mb }, style = if (memory == mb) GlassStyle.SELECTED else GlassStyle.GLASS, height = 28.dp, fontSize = 9.5.sp)
                                            }
                                        }
                                    }
                                    ChoiceRow("Java", listOf<String?>(null) + runtimes, runtime, label = { it ?: "Auto (version matched)" }) { runtime = it }
                                    ChoiceRow("Renderer", listOf("auto") + Services.renderers.backends.map { it.id }, renderer, label = { it }) { renderer = it }
                                    LinkButton(if (advanced) "Hide advanced JVM args" else "Advanced JVM args", { advanced = !advanced }, icon = "terminal")
                                    AnimatedVisibility(advanced, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                        GlassTextField(jvm, { jvm = it }, label = "JVM arguments", singleLine = false)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))

                // ==================== STUDIO ACTION FOOTER ====================
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (duplicateName) "Choose a unique instance name"
                        else if (step == 0) "Step 1 of 2 · Pick Minecraft version & loader"
                        else "Step 2 of 2 · Customize & launch install",
                        color = if (duplicateName) p.danger else p.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (step == 0) {
                        GlassButton("Cancel", onDismiss, height = if (compact) 34.dp else 38.dp, fontSize = 11.sp)
                        GlassButton("Customize", { step = 1 }, height = if (compact) 34.dp else 38.dp, fontSize = 11.sp)
                        GlassButton(
                            if (kind == NewKind.OPTIFINE) "Continue" else "Create",
                            { createNow() },
                            style = GlassStyle.PRIMARY,
                            enabled = canCreate,
                            icon = "check",
                            height = if (compact) 34.dp else 38.dp,
                            fontSize = 11.sp
                        )
                    } else {
                        GlassButton("Back", { step = 0 }, icon = "back", height = if (compact) 34.dp else 38.dp, fontSize = 11.sp)
                        GlassButton(
                            if (kind == NewKind.OPTIFINE) "Continue" else "Create instance",
                            { createNow() },
                            style = GlassStyle.PRIMARY,
                            enabled = canCreate,
                            icon = "check",
                            height = if (compact) 34.dp else 38.dp,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }

    if (LocalInspectionMode.current) studioBody()
    else androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) { studioBody() }
}

private enum class EditSection(val label: String, val icon: String, val hint: String) {
    BASICS("Basics & Look", "image", "Name, icon & backdrop"),
    PERFORMANCE("Performance", "bolt", "RAM, renderer & controls"),
    ADVANCED("Advanced", "settings", "Folders, Java & args")
}

@Composable
fun ProfileEditorScreen(vm: LauncherViewModel, id: String, onBack: () -> Unit) {
    val p = LocalPalette.current
    val reduce = LocalReduceMotion.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val original = ui.profiles.profiles.firstOrNull { it.id == id }
    if (original == null) { LaunchedEffect(id) { onBack() }; return }
    var e by remember(id) { mutableStateOf(original) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val dirty = e != original
    var confirmDiscard by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<String?>(null) }
    var activeTab by rememberSaveable(id) { mutableStateOf(EditSection.BASICS) }
    var showExpertArgs by remember { mutableStateOf(false) }
    val leave = { if (dirty) confirmDiscard = true else onBack() }
    if (!LocalInspectionMode.current) androidx.activity.compose.BackHandler(dirty) { confirmDiscard = true }
    if (confirmDiscard) ConfirmDialog("Discard changes?", "Your edits to “${original.name}” are not saved yet.", "Discard", destructive = true,
        onConfirm = onBack, onDismiss = { confirmDiscard = false })

    val layouts = remember { ControlLayoutStore(Services.controlsDir).list() }
    val renderers = remember { Services.renderers.backends }
    val runtimes = remember { runCatching { Services.runtimes.list() }.getOrDefault(emptyList()) }
    val jvmFindings = remember(e.jvmArgs) { JvmArgs.validate(JvmArgs.tokenize(e.jvmArgs)).filter { it.severity != JvmArgs.Severity.INFO } }
    val mediaScope = rememberCoroutineScope()
    fun setLook(n: Profile) { e = n; vm.saveProfileLook(id, n.iconKey, n.iconImage, n.backgroundImage) }
    var mediaBusy by remember { mutableStateOf<pro.cslauncher.app.ui.media.ProfileMedia.Kind?>(null) }
    fun pickInto(kind: pro.cslauncher.app.ui.media.ProfileMedia.Kind, uri: android.net.Uri?) {
        if (uri == null) return
        mediaBusy = kind
        mediaScope.launch {
            vm.importProfileImage(id, kind, uri)
                .onSuccess { path -> setLook(if (kind == pro.cslauncher.app.ui.media.ProfileMedia.Kind.ICON) e.copy(iconImage = path) else e.copy(backgroundImage = path)) }
                .onFailure { vm.toast(it.message ?: "Could not use this image") }
            mediaBusy = null
        }
    }
    val pickIcon = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pickInto(pro.cslauncher.app.ui.media.ProfileMedia.Kind.ICON, it) }
    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pickInto(pro.cslauncher.app.ui.media.ProfileMedia.Kind.BACKGROUND, it) }
    val pickEditFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            pro.cslauncher.app.game.branding.GameBrandingManager.resolvePathFromTreeUri(uri)?.let {
                e = e.copy(customGameDir = it)
            }
        }
    }

    val renv = remember(e.versionId) {
        if (e.isNativeEngine) null else pro.cslauncher.core.renderer.gameNeedsCoreProfileHint(e.versionId)?.let { needsCore ->
            runCatching {
                pro.cslauncher.core.renderer.RendererEnvironment(
                    Services.platform, android.os.Build.VERSION.SDK_INT, Services.device.glesVersion,
                    Services.device.vulkanApi, Services.components.availableLibraries(Services.abi),
                    e.versionId, true, needsCore
                )
            }.getOrNull()
        }
    }
    val statuses = remember(renv) { renderers.associate { r -> r.id to renv?.let { env -> runCatching { r.status(env) }.getOrNull() } } }

    if (picker == "renderer") {
        PickerDialog(
            "Choose renderer",
            listOf(PickOption("auto", "Automatic", "Uses the best renderer installed for this phone and Minecraft ${e.versionId}.", icon = "bolt", recommended = true)) +
                renderers.map { r ->
                    val st = statuses[r.id]
                    val (badge, color) = st?.let { rendererBadge(it, e.versionId) } ?: (null to null)
                    PickOption(r.id, r.displayName, r.description, badge, color, enabled = st == null || st.usable || r.id == e.rendererId,
                        icon = rendererIcon(r.id), note = st?.takeIf { !it.usable }?.reason)
                },
            e.rendererId,
            { e = e.copy(rendererId = it, rendererMemo = null) },
            { picker = null },
            icon = "bolt",
            footer = "Incompatible renderers for Minecraft ${e.versionId} are shown with reasons."
        )
    }
    if (picker == "java") {
        PickerDialog(
            "Choose Java",
            listOf(PickOption<String?>(null, "Automatic", "Picks the Java version Minecraft ${e.versionId} needs (8, 17, 21 or 25).", icon = "bolt", recommended = true)) +
                runtimes.sortedByDescending { it.major }.map { r ->
                    PickOption<String?>(r.id, "Java ${r.major}", "${r.version} · ${r.vendor ?: "OpenJDK"} · ${r.arch.name.lowercase()}",
                        r.source.name.lowercase().replaceFirstChar(Char::uppercase), icon = "terminal")
                },
            e.runtimeId,
            { e = e.copy(runtimeId = it) },
            { picker = null },
            icon = "terminal"
        )
    }
    if (picker == "layout") {
        PickerDialog(
            "Choose control layout",
            layouts.map { l ->
                PickOption(l.id, l.name, "${l.modes.values.sumOf { it.size }} controls · ${l.modes.size} mode${if (l.modes.size == 1) "" else "s"}",
                    if (l.id == settings.defaultControlLayoutId) "DEFAULT" else null, p.accent, icon = "gamepad")
            },
            e.controlLayoutId,
            { e = e.copy(controlLayoutId = it) },
            { picker = null },
            icon = "gamepad",
            footer = "New instances use your default layout."
        )
    }

    val versionSummary = buildString {
        if (e.isStarlingEngine) append("26.3 · Starling Preview · not ready")
        else if (e.isCsEngine) append("${CsEngineSpec.MINECRAFT_VERSION} · ${CsEngineSpec.DISPLAY_NAME}")
        else {
            append("MC ${e.versionId}")
            e.loader?.takeIf { it.type != LoaderType.VANILLA }?.let { append(" · ${loaderName(it.type)}") }
            if (e.isOptiFine) append(" · OptiFine")
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (dirty) "Edit Instance •" else "Edit Instance", leave) {
            if (dirty) {
                HeaderAction("Reset", "refresh", { e = original }, style = GlassStyle.GLASS)
            }
            HeaderAction(
                "Save Changes",
                "check",
                {
                    val problems = ProfileValidator.validate(e).map { it.message } +
                        listOfNotNull(if ((e.memoryMb ?: 512) > vm.userMaxHeapMb()) "Memory exceeds device limit (${vm.userMaxHeapMb()} MB)" else null)
                    if (problems.isEmpty()) { vm.saveProfile(e); onBack() } else vm.toast(problems.joinToString("\n"))
                },
                style = if (dirty) GlassStyle.PRIMARY else GlassStyle.GLASS
            )
        }

        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ==================== LEFT HERO PREVIEW & SIMPLE SECTION NAV ====================
            GlassCard(
                Modifier.weight(0.36f).fillMaxHeight(),
                padding = 10.dp,
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Live Instance Preview Card
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1.9f)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.5.dp, if (dirty) p.accent.copy(alpha = 0.7f) else Color(0x28FFFFFF), RoundedCornerShape(14.dp))
                    ) {
                        pro.cslauncher.app.ui.media.ProfileBackdrop(e.backgroundImage, Modifier.fillMaxSize(), maxPx = 700)
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x22000000), Color(0xCC06080E)))))
                        Row(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ProfileArt(e, 38.dp, 22.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    e.name.ifBlank { "Unnamed instance" },
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    versionSummary,
                                    color = p.accent,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 3 Clean Section Tabs
                    EditSection.entries.forEach { sec ->
                        val selected = activeTab == sec
                        val k by animateFloatAsState(if (selected) 1f else 0f, spring(0.7f, 450f), label = "editTab")
                        Row(
                            Modifier.fillMaxWidth()
                                .graphicsLayer { val sc = 0.98f + 0.02f * k; scaleX = sc; scaleY = sc }
                                .clip(RoundedCornerShape(12.dp))
                                .background(lerp(Color(0x16FFFFFF), p.accent.copy(alpha = 0.22f), k))
                                .border(1.dp, lerp(Color(0x18FFFFFF), p.accent.copy(alpha = 0.7f), k), RoundedCornerShape(12.dp))
                                .pressable(scaleTo = 0.96f) { activeTab = sec }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(lerp(Color(0x18FFFFFF), p.accent.copy(alpha = 0.28f), k)),
                                contentAlignment = Alignment.Center
                            ) {
                                AppIcon(sec.icon, size = 14.dp, tint = lerp(p.textSecondary, p.accent, k))
                            }
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text(sec.label, color = lerp(p.textSecondary, Color.White, k), fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, fontSize = 11.5.sp, maxLines = 1)
                                Text(sec.hint, color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // ==================== RIGHT FOCUSED EDITOR CONTENT ====================
            GlassCard(
                Modifier.weight(0.64f).fillMaxHeight(),
                padding = 12.dp,
                shape = RoundedCornerShape(18.dp)
            ) {
                AnimatedContent(
                    activeTab,
                    label = "editSectionAnim",
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        if (reduce) EnterTransition.None togetherWith ExitTransition.None
                        else (
                            fadeIn(tween(220)) +
                            slideInVertically(spring(0.8f, 460f)) { it / 16 }
                        ) togetherWith (
                            fadeOut(tween(150)) +
                            slideOutVertically(tween(150)) { -it / 24 }
                        )
                    }
                ) { sec ->
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (sec) {
                            EditSection.BASICS -> {
                                GlassTextField(e.name, { e = e.copy(name = it) }, label = "Instance name", placeholder = "My Minecraft World")

                                // Icon Symbol Strip
                                Column {
                                    Text("Choose an icon", color = p.textSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
                                    FlowRowCompat {
                                        (if (e.isCsEngine) listOf(CsEngineSpec.ICON_KEY) + PROFILE_ICON_CHOICES else PROFILE_ICON_CHOICES).forEach { ic ->
                                            val sel = e.iconImage == null && profileIcon(e) == ic
                                            val k by animateFloatAsState(if (sel) 1f else 0f, spring(0.55f, 480f), label = "ic")
                                            Box(
                                                Modifier.size(38.dp)
                                                    .graphicsLayer { val sc = 0.94f + 0.08f * k; scaleX = sc; scaleY = sc }
                                                    .glass(RoundedCornerShape(12.dp), strong = true, elevation = (2 + 4 * k).dp)
                                                    .border((2 * k).dp, p.accent.copy(alpha = k), RoundedCornerShape(12.dp))
                                                    .pressable(scaleTo = 0.9f) { setLook(e.copy(iconKey = storedIconKey(ic), iconImage = null)) }
                                                    .semantics { contentDescription = ic },
                                                contentAlignment = Alignment.Center
                                            ) { ProfileGlyph(ic, 22.dp) }
                                        }
                                    }
                                }

                                // Side-by-side simple Custom Icon & Wallpaper actions
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassCard(Modifier.weight(1f), padding = 10.dp, shape = RoundedCornerShape(14.dp)) {
                                        Text("Custom Icon Photo", color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text(if (e.iconImage != null) "Custom photo active" else "Optional custom image", color = p.textMuted, fontSize = 9.5.sp)
                                        Spacer(Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            GlassButton(if (mediaBusy == pro.cslauncher.app.ui.media.ProfileMedia.Kind.ICON) "Copying…" else "Pick", { pickIcon.launch(arrayOf("image/*")) }, icon = "image", height = 32.dp, fontSize = 10.sp, enabled = mediaBusy == null)
                                            if (e.iconImage != null) GlassButton("Reset", { setLook(e.copy(iconImage = null)) }, style = GlassStyle.DANGER, icon = "trash", height = 32.dp, fontSize = 10.sp)
                                        }
                                    }
                                    GlassCard(Modifier.weight(1f), padding = 10.dp, shape = RoundedCornerShape(14.dp)) {
                                        Text("Card Wallpaper", color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text("PNG, JPEG, GIF • wallpapers also support MP4", color = p.textMuted, fontSize = 9.5.sp)
                                        Spacer(Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            GlassButton(if (mediaBusy == pro.cslauncher.app.ui.media.ProfileMedia.Kind.BACKGROUND) "Copying…" else "Pick", { pickBackground.launch(arrayOf("image/*", "video/mp4")) }, icon = "image", height = 32.dp, fontSize = 10.sp, enabled = mediaBusy == null)
                                            if (e.backgroundImage != null) GlassButton("Remove", { setLook(e.copy(backgroundImage = null)) }, style = GlassStyle.DANGER, icon = "trash", height = 32.dp, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }

                            EditSection.PERFORMANCE -> {
                                if (e.isCsEngine) {
                                    CsEngineEditorSections(vm, e) { e = it }
                                } else if (e.isStarlingEngine) {
                                    Text("Starling settings will be available when the engine bridge is ready.", color = p.textSecondary, fontSize = 10.sp)
                                } else {
                                    PanelSection("RAM / Memory", "chart") {
                                        val maxHeap = vm.userMaxHeapMb()
                                        SwitchRow("Automatic RAM (Recommended)", "Uses ${vm.recommendedHeapMb()} MB tuned for your phone", e.memoryMb == null) {
                                            e = e.copy(memoryMb = if (it) null else vm.recommendedHeapMb())
                                        }
                                        AnimatedVisibility(e.memoryMb != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                FlowRowCompat {
                                                    listOf(1024, 2048, 3072, 4096, 6144, 8192).filter { it <= maxHeap }.forEach { mb ->
                                                        GlassButton("${mb / 1024} GB", { e = e.copy(memoryMb = mb) },
                                                            style = if (e.memoryMb == mb) GlassStyle.SELECTED else GlassStyle.GLASS, height = 30.dp, fontSize = 10.sp)
                                                    }
                                                }
                                                e.memoryMb?.let { m ->
                                                    SliderRow("Fine tune", m.toFloat().coerceIn(512f, maxHeap.toFloat()), 512f..maxHeap.toFloat(), format = { memoryLabel(it.toInt()) }) { v ->
                                                        e = e.copy(memoryMb = (v / 64).toInt() * 64)
                                                    }
                                                }
                                                MemoryHint(e.memoryMb, vm.maxHeapMb(), maxHeap)
                                            }
                                        }
                                    }

                                    PanelSection("Renderer", "bolt") {
                                        val curStatus = statuses[e.rendererId]
                                        PickerField(
                                            "Renderer",
                                            if (e.rendererId == "auto") "Automatic" else renderers.firstOrNull { it.id == e.rendererId }?.displayName ?: e.rendererId,
                                            detail = if (e.rendererId == "auto") "Best working backend for Minecraft ${e.versionId}" else renderers.firstOrNull { it.id == e.rendererId }?.description,
                                            icon = rendererIcon(e.rendererId),
                                            badge = curStatus?.let { rendererBadge(it, e.versionId).first },
                                            badgeColor = curStatus?.let { rendererBadge(it, e.versionId).second }
                                        ) { picker = "renderer" }
                                        val ob = renderers.firstOrNull { it.id == (if (e.rendererId == "auto") "mobileglues" else e.rendererId) }
                                        if (ob != null && ob.options.isNotEmpty()) {
                                            Spacer(Modifier.height(6.dp))
                                            ob.options.forEach { o ->
                                                val cur = e.rendererOptions[o.key] ?: o.default
                                                val title = o.label + if (o.experimental) " (experimental)" else ""
                                                fun set(v: String) { e = e.copy(rendererOptions = if (v == o.default) e.rendererOptions - o.key else e.rendererOptions + (o.key to v)) }
                                                when (o.type) {
                                                    OptionType.BOOL -> SwitchRow(title, o.description, cur == "1" || cur == "true") { set(if (it) "1" else "0") }
                                                    OptionType.CHOICE -> ChoiceRow(title, o.choices, if (cur in o.choices) cur else o.default,
                                                        label = { c -> if (c.length == 2 && c.all(Char::isDigit)) "${c[0]}.${c[1]}" else c.replaceFirstChar(Char::uppercase) }) { set(it) }
                                                }
                                            }
                                        }
                                    }
                                }

                                PanelSection("Controls", "gamepad") {
                                    PickerField(
                                        "Control layout",
                                        layouts.firstOrNull { it.id == e.controlLayoutId }?.name ?: e.controlLayoutId,
                                        icon = "gamepad",
                                        badge = if (e.controlLayoutId == settings.defaultControlLayoutId) "DEFAULT" else null,
                                        badgeColor = p.accent
                                    ) { picker = "layout" }
                                    Spacer(Modifier.height(6.dp))
                                    GlassButton("Open Control Layout Editor", { ControlEditorActivity.open(vm.getApplication(), e.controlLayoutId) }, icon = "edit", height = 34.dp, fontSize = 10.5.sp)
                                }
                            }

                            EditSection.ADVANCED -> {
                                PanelSection("Game Folder", "folder") {
                                    Text(runCatching { e.gameDir(Services.dirs).toString() }.getOrDefault("Invalid directory"), color = p.textMuted, fontSize = 10.sp)
                                    if (!e.isNativeEngine) {
                                        Spacer(Modifier.height(6.dp))
                                        ChoiceRow("Location", GameDirMode.entries, e.gameDirMode, label = {
                                            when (it) {
                                                GameDirMode.ISOLATED -> "Separate"
                                                GameDirMode.SHARED -> "Shared"
                                                GameDirMode.CUSTOM -> "Custom folder"
                                            }
                                        }) { e = e.copy(gameDirMode = it) }
                                        if (e.gameDirMode == GameDirMode.CUSTOM) {
                                            var customPath by remember(e.customGameDir) { mutableStateOf(e.customGameDir ?: "") }
                                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.weight(1f)) {
                                                    GlassTextField(customPath, {
                                                        customPath = it
                                                        e = e.copy(customGameDir = it.trim().ifBlank { null })
                                                    }, placeholder = "/storage/emulated/0/...", label = "Custom folder path")
                                                }
                                                GlassButton("Browse", { pickEditFolder.launch(null) }, icon = "folder", height = 36.dp, fontSize = 10.sp)
                                            }
                                        }
                                    }
                                }

                                if (!e.isNativeEngine) {
                                    PanelSection("Display & Java", "terminal") {
                                        val rtSel = runtimes.firstOrNull { it.id == e.runtimeId }
                                        PickerField("Java runtime", rtSel?.let { "Java ${it.major}" } ?: "Automatic", detail = rtSel?.let { "${it.version} · ${it.vendor ?: it.source.name.lowercase()}" } ?: "Auto-matched for ${e.versionId}", icon = "terminal") { picker = "java" }
                                        Spacer(Modifier.height(6.dp))
                                        SwitchRow("CS Custom Game Home Screen", "Panorama title screen & custom buttons", settings.minecraftBranding) { v ->
                                            vm.updateSettings { it.copy(minecraftBranding = v) }
                                        }
                                        SwitchRow("Fullscreen game", "Hide status bar during play", e.fullscreen) { e = e.copy(fullscreen = it) }
                                        ResolutionField("Resolution", pro.cslauncher.core.settings.Resolutions.percentOf(e.renderScale), e.resolutionWidth, e.resolutionHeight,
                                            subtitle = "Lower scale runs smoother on mid-range GPUs",
                                            onPercent = { v -> e = e.copy(renderScale = pro.cslauncher.core.settings.Resolutions.scaleOf(v), resolutionWidth = null, resolutionHeight = null) },
                                            onExact = { w, h -> e = e.copy(resolutionWidth = w, resolutionHeight = h) })
                                    }

                                    GraphicsApiSection(e) { e = it }

                                    LinkButton(if (showExpertArgs) "Hide launch arguments" else "Show JVM & game arguments", { showExpertArgs = !showExpertArgs }, icon = "terminal")
                                    AnimatedVisibility(showExpertArgs, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                        GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                                            GlassTextField(e.jvmArgs, { e = e.copy(jvmArgs = it) }, label = "JVM arguments", singleLine = false)
                                            jvmFindings.forEach { f -> Text("${f.arg}: ${f.message}", color = if (f.severity == JvmArgs.Severity.ERROR) p.danger else p.warning, fontSize = 10.5.sp) }
                                            Spacer(Modifier.height(8.dp))
                                            GlassTextField(e.gameArgs, { e = e.copy(gameArgs = it) }, label = "Game arguments", singleLine = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun rendererIcon(id: String) = when (id) {
    "auto" -> "bolt"; "gl4es", "krypton" -> "layers"; "mobileglues", "csge", "ltw" -> "speed"; else -> "cube"
}

@Composable
private fun rendererBadge(st: pro.cslauncher.core.renderer.RendererStatus, version: String): Pair<String, Color> {
    val p = LocalPalette.current
    return when (st.state) {
        RendererState.AVAILABLE -> "READY" to p.success
        RendererState.MISSING_COMPONENT -> "MISSING" to p.warning
        RendererState.DEVICE_UNSUPPORTED -> "DEVICE" to p.danger
        RendererState.GAME_UNSUPPORTED -> "NOT $version".take(16) to p.warning
        RendererState.NOT_APPLICABLE -> "N/A" to p.textMuted
    }
}
