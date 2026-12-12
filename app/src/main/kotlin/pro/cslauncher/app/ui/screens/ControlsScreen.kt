package pro.cslauncher.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import pro.cslauncher.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import pro.cslauncher.core.controls.ElementKind
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.cslauncher.app.Services
import pro.cslauncher.app.ui.ControlEditorActivity
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.controls.ControlLayout
import pro.cslauncher.core.controls.ControlLayoutCodec
import pro.cslauncher.core.controls.ControlLayoutStore

/**
 * Makes [id] the default control layout: new instances use it, and every instance that used the previous default (or a
 * layout that no longer exists) switches to it. Instances that picked another layout on purpose keep theirs.
 * Safe from any process and thread; runs the file work on a background thread.
 */
fun setDefaultControlLayout(id: String, done: (() -> Unit)? = null) {
    Thread({
        runCatching {
            val old = Services.settings.state.value.defaultControlLayoutId
            Services.settings.update { it.copy(defaultControlLayoutId = id) }
            val known = ControlLayoutStore(Services.controlsDir).list().map { it.id }.toSet()
            Services.profiles.load().profiles.filter { it.controlLayoutId != id && (it.controlLayoutId == old || it.controlLayoutId !in known) }
                .forEach { pr -> runCatching { Services.profiles.upsert(pr.copy(controlLayoutId = id)) } }
        }
        done?.let { android.os.Handler(android.os.Looper.getMainLooper()).post(it) }
    }, "cs-default-controls").start()
}

/**
 * Controls page: every control layout in the `controlmap` folder, which one is the default, and editing, importing,
 * exporting and deleting them. Files copied into the folder (Files app → CS Launcher X → controlmap) are imported
 * automatically whenever this page opens or the launcher comes back to the front.
 */
@Composable
fun ControlsScreen(vm: LauncherViewModel, onBack: () -> Unit, onBrowse: () -> Unit = {}) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val store = remember { ControlLayoutStore(Services.controlsDir) }
    var layouts by remember { mutableStateOf<List<ControlLayout>>(emptyList()) }
    var deleting by remember { mutableStateOf<ControlLayout?>(null) }
    var exporting by remember { mutableStateOf<ControlLayout?>(null) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val inUse = remember(ui.profiles) { ui.profiles.profiles.groupingBy { it.controlLayoutId }.eachCount() }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    fun refresh(announce: Boolean = true) = scope.launch {
        val (list, imported) = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrDefault(emptyList()) to store.lastImported }
        layouts = list
        if (announce && imported.isNotEmpty()) toast("Imported from controlmap: " + imported.joinToString(", "))
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val name = ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    store.importWithReport(text, name)
                }
            }
            r.onSuccess { toast("Imported '${it.layout.name}'"); refresh(false) }.onFailure { toast("Not a control layout: ${it.message}") }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val l = exporting; exporting = null
        if (uri != null && l != null) runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(ControlLayoutCodec.encode(l).toByteArray()) } }
            .onSuccess { toast("Exported '${l.name}'") }.onFailure { toast("Export failed: ${it.message}") }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Control Studio", onBack) {
            HeaderAction("Edit default", "edit", { ControlEditorActivity.open(vm.getApplication(), settings.defaultControlLayoutId) }, style = GlassStyle.PRIMARY)
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp),
            contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item("hero") {
                GlassCard(Modifier.fillMaxWidth(), strong = true, padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconChip("gamepad", Tint.MINT, 42.dp)
                        Column(Modifier.weight(1f)) {
                            Text("YOUR GAME, YOUR CONTROLS", color = p.accent, fontWeight = FontWeight.Black, fontSize = 9.sp, letterSpacing = 0.8.sp)
                            Text("Make every touch yours", color = p.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Drag to move · tap to edit · resize from the corner", color = p.textSecondary, fontSize = 10.sp, maxLines = 2)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        GlassButton("Browse packs", onBrowse, Modifier.weight(1f), style = GlassStyle.PRIMARY, icon = "download", height = 36.dp, fontSize = 10.sp)
                        GlassButton("Import", { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) },
                            Modifier.weight(1f), icon = "folder", height = 36.dp, fontSize = 10.sp)
                        GlassIconButton("refresh", "Refresh controlmap folder", { refresh() }, size = 36.dp)
                    }
                }
            }
            item("title") {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Your layouts", Modifier.weight(1f))
                    Text("${layouts.size} layouts", color = p.textMuted, fontSize = 10.sp)
                }
            }
            itemsIndexed(layouts, key = { _, l -> l.id }) { i, l ->
                val isDefault = l.id == settings.defaultControlLayoutId
                GlassCard(Modifier.fillMaxWidth().staggerIn(i), selected = isDefault, padding = 10.dp) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val showPreview = maxWidth >= 420.dp
                        Column(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (showPreview) LayoutMiniPreview(l, Modifier.width(132.dp).height(68.dp))
                                else IconChip("gamepad", if (isDefault) Tint.MINT else Tint.SLATE, 38.dp)
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(l.name, color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                        if (isDefault) { Spacer(Modifier.width(6.dp)); Badge("DEFAULT", p.accent, icon = "check") }
                                    }
                                    val n = inUse[l.id] ?: 0
                                    Text("${l.modes.values.sumOf { it.size }} controls · ${l.modes.size} modes" + (if (n > 0) " · $n instances" else ""),
                                        color = p.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Tap Edit to customize", color = p.textMuted, fontSize = 9.sp)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlassButton("Edit layout", { ControlEditorActivity.open(vm.getApplication(), l.id) }, Modifier.weight(1f),
                                    style = if (isDefault) GlassStyle.PRIMARY else GlassStyle.GLASS, icon = "edit", height = 34.dp, fontSize = 10.sp)
                                if (!isDefault) GlassButton("Use", { setDefaultControlLayout(l.id) { vm.reload(); toast("'${l.name}' is now the default layout") } }, icon = "check", height = 34.dp, fontSize = 10.sp)
                                GlassIconButton("upload", "Export ${l.name}", { exporting = l; exporter.launch("${l.id}.json") }, size = 34.dp)
                                GlassIconButton(if (l.id == ControlLayoutStore.DEFAULT_ID) "refresh" else "trash",
                                    if (l.id == ControlLayoutStore.DEFAULT_ID) "Reset the built-in layout" else "Delete ${l.name}", { deleting = l }, style = GlassStyle.DANGER, size = 34.dp)
                            }
                        }
                    }
                }
            }
            item("folder") {
                GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconChip("folder", Tint.AMBER, 32.dp)
                        Column(Modifier.weight(1f)) {
                            Text("Your layouts stay yours", color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Text("Import or export JSON · Files → CS Launcher X → controlmap", color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp)
                        }
                    }
                }
            }
        }
    }

    deleting?.let { l ->
        val builtIn = l.id == ControlLayoutStore.DEFAULT_ID
        ConfirmDialog(if (builtIn) "Reset '${l.name}'?" else "Delete '${l.name}'?",
            if (builtIn) "Your changes to the built-in layout are removed and it goes back to the original." else "Instances using it switch to the default layout. The file is removed from controlmap.",
            if (builtIn) "Reset" else "Delete", true,
            onConfirm = {
                deleting = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { if (builtIn) store.resetDefault() else store.delete(l.id) } }
                    r.onFailure { toast(it.message ?: "Failed") }
                    if (!builtIn && l.id == settings.defaultControlLayoutId) setDefaultControlLayout(ControlLayoutStore.DEFAULT_ID) { vm.reload() }
                    refresh(false)
                }
            }, onDismiss = { deleting = null })
    }
}

/** Small, non-interactive map of the actual controls, so imported layouts remain recognizable. */
@Composable
private fun LayoutMiniPreview(layout: ControlLayout, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.clip(shape).background(Color(0xFF140D17)).border(1.dp, Color(0xAAFFFFFF), shape)) {
        Image(painterResource(R.drawable.control_studio_scene), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
        val elements = layout.elements(layout.defaultMode).filter { it.parentId == null && it.opacity > 0.01f }
        elements.forEach { e ->
            val x = e.x.coerceIn(0f, 1f) * size.width
            val y = e.y.coerceIn(0f, 1f) * size.height
            val w = (e.widthDp / 700f * size.width).coerceIn(3f, size.width * 0.3f)
            val h = (e.heightDp / 360f * size.height).coerceIn(3f, size.height * 0.6f)
            val left = (x - w / 2).coerceIn(0f, size.width - w)
            val top = (y - h / 2).coerceIn(0f, size.height - h)
            val c = if (e.kind == ElementKind.JOYSTICK) Color(0xCC4C81A3) else Color(0xC95C839C)
            drawRoundRect(c, Offset(left, top), Size(w, h), CornerRadius(if (e.kind == ElementKind.JOYSTICK) w / 2 else 3.dp.toPx()))
        }
    }
}
}
