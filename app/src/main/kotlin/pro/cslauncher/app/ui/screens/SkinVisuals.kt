package pro.cslauncher.app.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.account.Account
import pro.cslauncher.core.account.AccountType
import pro.cslauncher.core.account.SkinImages
import java.io.File

// =====================================================================================================================
// Loading
// =====================================================================================================================

/** Minecraft texture URLs are served over HTTPS too; the launcher only fetches HTTPS. */
internal fun secureTextureUrl(url: String?): String? = when {
    url == null -> null
    url.startsWith("https://textures.minecraft.net/") -> url
    url.startsWith("http://textures.minecraft.net/") -> "https://" + url.removePrefix("http://")
    else -> null
}

private fun decodePng(f: File?): ImageBitmap? = f?.takeIf { it.isFile && it.length() in 1..2_000_000 }?.let { file ->
    runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
}

/** Skin texture of an account: the local file for offline accounts, the service's texture otherwise. */
@Composable
fun rememberAccountSkin(vm: LauncherViewModel, account: Account?): ImageBitmap? {
    if (account == null || LocalInspectionMode.current) return null
    val ctx = LocalContext.current
    val version by vm.skinVersion.collectAsStateWithLifecycle()
    val img by produceState<ImageBitmap?>(null, account.id, account.skinUrl, version) {
        value = if (account.type == AccountType.OFFLINE) withContext(Dispatchers.IO) { decodePng(vm.skins.effectiveSkinFile(account.id)?.toFile()) }
        else secureTextureUrl(account.skinUrl)?.let { ImageCache.load(ctx, it, 64) }
    }
    return img
}

@Composable
internal fun rememberOfflineCape(vm: LauncherViewModel, accountId: String): ImageBitmap? {
    if (LocalInspectionMode.current) return null
    val version by vm.skinVersion.collectAsStateWithLifecycle()
    val img by produceState<ImageBitmap?>(null, accountId, version) { value = withContext(Dispatchers.IO) { decodePng(vm.skins.effectiveCapeFile(accountId)?.toFile()) } }
    return img
}

// =====================================================================================================================
// Drawing
// =====================================================================================================================

private fun DrawScope.part(img: ImageBitmap, u: Int, v: Int, w: Int, h: Int, x: Float, y: Float, px: Float, grow: Float = 0f, k: Int = 1) {
    if ((u + w) * k > img.width || (v + h) * k > img.height) return
    drawImage(img, IntOffset(u * k, v * k), IntSize(w * k, h * k),
        IntOffset(((x - grow) * px).toInt(), ((y - grow) * px).toInt()), IntSize(((w + 2 * grow) * px).toInt().coerceAtLeast(1), ((h + 2 * grow) * px).toInt().coerceAtLeast(1)),
        filterQuality = FilterQuality.None)
}

/** Face with the hat layer, pixel-sharp; the plain head icon when there is no skin. */
@Composable
fun SkinFace(skin: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    if (skin == null || skin.width < 64 || skin.height < 32) { ArtIcon("head", modifier, size = size * 0.85f); return }
    Canvas(modifier.size(size)) {
        val px = this.size.minDimension / 9f
        part(skin, 8, 8, 8, 8, 0.5f, 0.5f, px)
        part(skin, 40, 8, 8, 8, 0.5f, 0.5f, px, grow = 0.5f)
    }
}

/** The account's face (skin head) shown before its name everywhere. */
@Composable
fun AccountFace(vm: LauncherViewModel, account: Account?, size: Dp, modifier: Modifier = Modifier) = SkinFace(rememberAccountSkin(vm, account), size, modifier)

/**
 * Flat 2D render of a skin, front or back (the back shows the cape). Follows the 64×64 layout, with the classic or slim
 * (3-pixel) arms; old 64×32 skins reuse the right limbs for the left ones like the game does.
 */
@Composable
fun SkinBody2D(skin: ImageBitmap?, slim: Boolean, cape: ImageBitmap?, back: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val px = minOf(size.width / 16f, size.height / 32f)
        val ox = (size.width - 16 * px) / 2 / px
        translate(top = (size.height - 32 * px) / 2) { drawFigure(skin, slim, cape, back, px, ox) }
    }
}

private fun DrawScope.drawFigure(skin: ImageBitmap?, slim: Boolean, cape: ImageBitmap?, back: Boolean, px: Float, ox: Float) {
    run {
        val s = skin?.takeIf { it.width == 64 && (it.height == 64 || it.height == 32) }
        if (s == null) {
            val c = Color(0x33FFFFFF)
            listOf(floatArrayOf(4f, 0f, 8f, 8f), floatArrayOf(4f, 8f, 8f, 12f), floatArrayOf(0f, 8f, 4f, 12f), floatArrayOf(12f, 8f, 4f, 12f), floatArrayOf(4f, 20f, 4f, 12f), floatArrayOf(8f, 20f, 4f, 12f))
                .forEach { r -> drawRect(c, androidx.compose.ui.geometry.Offset((ox + r[0]) * px, r[1] * px), androidx.compose.ui.geometry.Size(r[2] * px - 1f, r[3] * px - 1f)) }
            return
        }
        val modern = s.height == 64
        val aw = if (slim) 3 else 4
        if (!back) {
            part(s, 8, 8, 8, 8, ox + 4, 0f, px); part(s, 20, 20, 8, 12, ox + 4, 8f, px)
            part(s, 44, 20, aw, 12, ox + 4 - aw, 8f, px)                               // right arm (viewer's left)
            if (modern) part(s, 36, 52, aw, 12, ox + 12, 8f, px) else part(s, 44, 20, aw, 12, ox + 12, 8f, px)
            part(s, 4, 20, 4, 12, ox + 4, 20f, px)
            if (modern) part(s, 20, 52, 4, 12, ox + 8, 20f, px) else part(s, 4, 20, 4, 12, ox + 8, 20f, px)
            if (modern) {
                part(s, 20, 36, 8, 12, ox + 4, 8f, px, 0.25f); part(s, 44, 36, aw, 12, ox + 4 - aw, 8f, px, 0.25f); part(s, 52, 52, aw, 12, ox + 12, 8f, px, 0.25f)
                part(s, 4, 36, 4, 12, ox + 4, 20f, px, 0.25f); part(s, 4, 52, 4, 12, ox + 8, 20f, px, 0.25f)
            }
            part(s, 40, 8, 8, 8, ox + 4, 0f, px, 0.5f)
        } else {
            part(s, 24, 8, 8, 8, ox + 4, 0f, px); part(s, 32, 20, 8, 12, ox + 4, 8f, px)
            val rb = if (slim) 51 else 52; val lb = if (slim) 43 else 44
            if (modern) part(s, lb, 52, aw, 12, ox + 4 - aw, 8f, px) else part(s, rb, 20, aw, 12, ox + 4 - aw, 8f, px)   // left arm (viewer's left from behind)
            part(s, rb, 20, aw, 12, ox + 12, 8f, px)
            if (modern) part(s, 28, 52, 4, 12, ox + 4, 20f, px) else part(s, 12, 20, 4, 12, ox + 4, 20f, px)
            part(s, 12, 20, 4, 12, ox + 8, 20f, px)
            if (modern) {
                part(s, 32, 36, 8, 12, ox + 4, 8f, px, 0.25f); part(s, rb, 36, aw, 12, ox + 12, 8f, px, 0.25f); part(s, lb + 16, 52, aw, 12, ox + 4 - aw, 8f, px, 0.25f)
                part(s, 12, 36, 4, 12, ox + 8, 20f, px, 0.25f); part(s, 12, 52, 4, 12, ox + 4, 20f, px, 0.25f)
            }
            part(s, 56, 8, 8, 8, ox + 4, 0f, px, 0.5f)
        }
        if (back && cape != null && cape.width >= 64) part(cape, 1, 1, 10, 16, ox + 3, 8f, px, k = cape.width / 64)
    }
}

// =====================================================================================================================
// Skin & cape page (offline accounts)
// =====================================================================================================================

/** Skin and cape for an offline account, shown in game through the local skin server. */
@Composable
fun OfflineSkinPage(vm: LauncherViewModel, account: Account, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by vm.skinVersion.collectAsStateWithLifecycle()
    val skin = rememberAccountSkin(vm, account)
    val cape = rememberOfflineCape(vm, account.id)
    val meta = remember(version) { vm.skins.meta(account.id) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var premiumName by remember { mutableStateOf(account.username) }

    fun readPng(uri: Uri): ByteArray? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { ins -> ins.readBytes().takeIf { it.size <= 1_048_576 } ?: error("The file is larger than 1 MB") }
    }.onFailure { note = it.message }.getOrNull()

    val pickSkin = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val b = uri?.let(::readPng) ?: return@rememberLauncherForActivityResult
        SkinImages.skinProblem(b)?.let { note = it; return@rememberLauncherForActivityResult }
        scope.launch { busy = true; vm.setOfflineSkin(account.id, b, meta.slim).onSuccess { note = "Skin updated" }.onFailure { note = it.message }; busy = false }
    }
    val pickCape = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val b = uri?.let(::readPng) ?: return@rememberLauncherForActivityResult
        SkinImages.capeProblem(b)?.let { note = it; return@rememberLauncherForActivityResult }
        scope.launch { busy = true; vm.setOfflineCape(account.id, b).onSuccess { note = "Cape updated" }.onFailure { note = it.message }; busy = false }
    }

    val customSkin = remember(account.id, version) { vm.skins.skinFile(account.id) != null }
    val customCape = remember(account.id, version) { vm.skins.capeFile(account.id) != null }
    val slim = if (customSkin) meta.slim else pro.cslauncher.core.account.OfflineSkinStore.DEFAULT_SLIM
    var tool by remember { mutableStateOf("Skin") }
    var back by remember { mutableStateOf(false) }
    var walkingPreview by remember { mutableStateOf(false) }
    var exportCape by remember { mutableStateOf(false) }
    val saveTexture = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            runCatching {
                withContext(Dispatchers.IO) {
                    val file = if (exportCape) vm.skins.effectiveCapeFile(account.id) else vm.skins.effectiveSkinFile(account.id)
                    requireNotNull(file) { "No cape equipped" }
                    checkNotNull(ctx.contentResolver.openOutputStream(uri)).use { output -> file.toFile().inputStream().use { it.copyTo(output) } }
                }
            }.onSuccess { note = "Texture saved" }.onFailure { note = it.message }
            busy = false
        }
    }
    val preview: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.background(Brush.verticalGradient(listOf(Color(0xFF1A111B), Color(0xFF08070B))), RoundedCornerShape(24.dp))
            .border(1.dp, Color(0xFF4A2340), RoundedCornerShape(24.dp)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LIVE PREVIEW", color = Color(0xFFFFD8F2), fontSize = 9.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                    Text(account.username, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Text(if (customSkin) "CUSTOM" else "CS ORIGINAL", color = Color.White, fontSize = 8.sp,
                    modifier = Modifier.background(Color(0xFF3A1830), RoundedCornerShape(6.dp)).padding(7.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (back) SkinBody2D(skin, slim, cape, back = true, modifier = Modifier.fillMaxSize().padding(18.dp))
                else SkinModel3D(skin, slim, modifier = Modifier.fillMaxSize().padding(12.dp), cape = cape, emote = if (walkingPreview) PlayerEmote.WALK else PlayerEmote.IDLE)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton("3D view", { back = false }, style = if (!back) GlassStyle.PRIMARY else GlassStyle.GLASS, height = 32.dp, fontSize = 10.sp)
                GlassButton("Back & cape", { back = true }, style = if (back) GlassStyle.PRIMARY else GlassStyle.GLASS, height = 32.dp, fontSize = 10.sp)
            }
            Text(if (back) "Cape view · pixel-perfect textures" else "Drag to rotate · your look, every angle", color = Color(0xFFB6A8B8), fontSize = 9.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
    val controls: @Composable () -> Unit = {
        Text("MAKE IT YOURS.", color = p.text, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text("CS Launcher X  /  Character studio", color = p.textMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp, bottom = 14.dp))
        ChoiceRow("Customize", listOf("Skin", "Cape", "Player"), tool, label = { it }) { tool = it }
        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth(), padding = 16.dp, shape = RoundedCornerShape(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (tool) {
                    "Skin" -> {
                        Text(if (customSkin) "Your custom skin" else "Midnight · CS Original", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(if (customSkin) "${sourceLabel(meta.skinSource ?: "file")} · ${if (slim) "Slim" else "Classic"} model" else "Black hoodie. Silver stripes. Icy eyes. The signature CS look.", color = p.textSecondary, fontSize = 11.sp)
                        GlassButton("Import skin PNG", { pickSkin.launch(arrayOf("image/png")) }, Modifier.fillMaxWidth(), style = GlassStyle.PRIMARY, icon = "upload", enabled = !busy, height = 42.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton("CS default", { vm.clearOfflineSkin(account.id); note = "CS Original skin equipped" }, Modifier.weight(1f), enabled = !busy && customSkin, height = 36.dp, fontSize = 11.sp)
                            GlassButton("Export PNG", { exportCape = false; saveTexture.launch("CS-Launcher-X-skin.png") }, Modifier.weight(1f), enabled = !busy, height = 36.dp, fontSize = 11.sp)
                        }
                        ChoiceRow("Arm model", listOf(false, true), slim, label = { if (it) "Slim · 3px" else "Classic · 4px" }) { v ->
                            if (customSkin && !busy) vm.setOfflineSkinSlim(account.id, v) else note = "CS Original matches the reference with slim arms. Import a skin to change its model."
                        }
                        Text("64 × 64 or 64 × 32 PNG · up to 1 MB. Restoring the default never changes your cape.", color = p.textMuted, fontSize = 10.sp, lineHeight = 14.sp)
                    }
                    "Cape" -> {
                        Text(if (customCape) "Your custom cape" else if (cape != null) "Lunar · CS Original" else "No cape equipped", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("A silver crescent, the CS monogram and a cloud-lined hem. Designed to match Midnight.", color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                        GlassButton(if (walkingPreview) "Stop walking preview" else "Preview walking & cape", { walkingPreview = !walkingPreview; back = false }, enabled = !busy, height = 36.dp, fontSize = 11.sp)
                        Text("In-game motion: native cape sway while walking, sprinting and falling. Switch to third-person to see it. Elytra or a server's cosmetics settings can hide capes. This is cloth movement, not an animated logo texture.", color = p.textSecondary, fontSize = 10.sp, lineHeight = 14.sp)
                        GlassButton("Import cape PNG", { pickCape.launch(arrayOf("image/png")) }, Modifier.fillMaxWidth(), style = GlassStyle.PRIMARY, icon = "upload", enabled = !busy, height = 42.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton("CS cape", { vm.useDefaultCape(account.id); note = "Lunar cape equipped" }, Modifier.weight(1f), enabled = !busy, height = 36.dp, fontSize = 11.sp)
                            GlassButton("Hide cape", { vm.clearOfflineCape(account.id); note = "Cape hidden" }, Modifier.weight(1f), enabled = !busy && cape != null, height = 36.dp, fontSize = 11.sp)
                        }
                        GlassButton("Export cape PNG", { exportCape = true; saveTexture.launch("CS-Launcher-X-cape.png") }, enabled = !busy && cape != null, height = 36.dp, fontSize = 11.sp)
                        Text("64 × 32 or a larger 2:1 PNG · up to 1 MB. Your custom cape takes priority over the bundled one.", color = p.textMuted, fontSize = 10.sp, lineHeight = 14.sp)
                    }
                    else -> {
                        Text("Borrow a player's look", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Look up a Java Edition player and copy their public skin and cape to this offline account.", color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                        GlassTextField(premiumName, { premiumName = it.take(16) }, Modifier.fillMaxWidth(), label = "Java player name", leadingIcon = "head")
                        GlassButton(if (busy) "Finding player…" else "Apply player look", {
                            scope.launch {
                                busy = true
                                vm.applyPremiumSkin(account.id, premiumName.trim()).onSuccess { note = it }.onFailure { note = "Could not load: ${it.message}" }
                                busy = false
                            }
                        }, Modifier.fillMaxWidth(), style = GlassStyle.PRIMARY, icon = "download", enabled = !busy && premiumName.trim().length >= 3, height = 42.dp)
                    }
                }
            }
        }
        if (busy) GlassProgress(null, Modifier.padding(top = 10.dp).fillMaxWidth())
        note?.let {
            Text(it, color = p.text, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                .background(Color(0x18FF4FD8), RoundedCornerShape(10.dp)).padding(12.dp))
        }
        Text("YOUR LOOK, IN GAME", color = p.textMuted, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 5.dp))
        Text("For offline accounts: visible in single-player and LAN through the local skin server. Visibility to other players depends on the server. Official account skins and cape ownership are unchanged.",
            color = p.textMuted, fontSize = 10.sp, lineHeight = 14.sp)
        Spacer(Modifier.height(18.dp))
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Character studio", onBack)
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 14.dp).padding(bottom = 12.dp)) {
            if (maxWidth >= 620.dp) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    preview(Modifier.fillMaxHeight().weight(0.36f))
                    Column(Modifier.weight(0.64f).fillMaxHeight().verticalScroll(rememberScrollState())) { controls() }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    preview(Modifier.fillMaxWidth().height(340.dp))
                    Column { controls() }
                }
            }
        }
    }
}

private fun sourceLabel(src: String) = when {
    src.startsWith("premium:") -> "from ${src.removePrefix("premium:")}"
    src == "file" -> "your file"
    src.startsWith("littleskin:") -> "from LittleSkin"
    else -> src
}

/** Small framed face used in lists. */
@Composable
fun FaceTile(vm: LauncherViewModel, account: Account?, size: Dp) {
    Box(Modifier.size(size).background(Color(0x14FFFFFF), RoundedCornerShape(size * 0.28f)).border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(size * 0.28f)), contentAlignment = Alignment.Center) {
        AccountFace(vm, account, size * 0.66f)
    }
}

