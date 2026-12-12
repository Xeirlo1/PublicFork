package pro.cslauncher.app.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import pro.cslauncher.app.Services
import pro.cslauncher.core.presence.ServerPing
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import pro.cslauncher.app.R
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.servers.DirectoryServer
import pro.cslauncher.core.servers.ServerDirectory
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/** Existing server-list artwork, not generated illustrations. See docs/CSX_SERVERS.md for provenance. */
internal data class FeaturedServer(val name: String, val address: String, val category: String,
    val icon: Int, val banner: Int, val still: Int, val scene: Int, val accent: Color,
    val tallBanner: Boolean = false, val description: String = "", val bannerUrl: String = "",
    val iconUrl: String = "", val featured: Boolean = false, val comingSoon: Boolean = false,
    val hasBundledArtwork: Boolean = true)
internal val featuredServers = listOf(
    FeaturedServer("Hypixel", "mc.hypixel.net", "MINIGAMES · SKYBLOCK", R.drawable.hypixel_server_icon,
        R.drawable.hypixel_server_banner, R.drawable.hypixel_server_banner_still, R.drawable.hypixel_server_banner_still, Color(0xFFA9D8FF)),
    FeaturedServer("DonutSMP", "donutsmp.net", "SURVIVAL · ECONOMY · PVP", R.drawable.donutsmp_server_icon,
        R.drawable.donutsmp_server_banner, R.drawable.donutsmp_server_banner_still, R.drawable.donutsmp_server_scene, Color(0xFF9FE6DD)),
    FeaturedServer("EliteSMP", "play.elitesmp.fun", "MINECRAFT SERVER", R.drawable.elitesmp_server_icon,
        R.drawable.elitesmp_server_banner, R.drawable.elitesmp_server_banner_still,
        R.drawable.elitesmp_server_banner_still, Color(0xFF64E8E0), tallBanner = true),
)
/** Use bundled artwork for the pre-existing curated entries; custom servers can supply HTTPS images. */
private fun DirectoryServer.card(): FeaturedServer {
    val match = featuredServers.firstOrNull { it.address.equals(address, ignoreCase = true) }
    val artwork = match ?: featuredServers[0]
    return artwork.copy(name = name, address = address, category = tags, description = description,
        bannerUrl = bannerUrl, iconUrl = iconUrl, featured = featured, comingSoon = comingSoon,
        tallBanner = artwork.address == "play.elitesmp.fun" && bannerUrl.isEmpty(), hasBundledArtwork = match != null)
}

private fun fetchDirectory(): Pair<String, List<FeaturedServer>> {
    check(ServerDirectoryConfig.ANON_KEY.isNotBlank()) { "Server directory is not configured in this build" }
    val url = ServerDirectoryConfig.BASE + "/rest/v1/csx_servers?select=id,name,address,description,tags,banner_url,icon_url,featured,coming_soon,sort_order&order=featured.desc,sort_order.asc,name.asc&limit=200"
    val req = Request.Builder().url(url).header("apikey", ServerDirectoryConfig.ANON_KEY)
        .header("Authorization", "Bearer " + ServerDirectoryConfig.ANON_KEY).build()
    return statusHttp.newCall(req).execute().use { response ->
        check(response.isSuccessful) { "Server directory unavailable" }
        val body = response.body ?: error("Empty directory response")
        val out = java.io.ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buf = ByteArray(4096)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                check(out.size() + n <= 524288) { "Directory response too large" }
                out.write(buf, 0, n)
            }
        }
        val raw = out.toString("UTF-8")
        raw to ServerDirectory.parse(raw).map { it.card() }
    }
}

private data class ServerStatus(val online: Boolean?, val players: Int? = null, val max: Int? = null,
    val motd: String = "Fetching live server information…", val checked: Boolean = false,
    val icon: androidx.compose.ui.graphics.ImageBitmap? = null)
private val statusHttp by lazy { OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(6, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build() }

@Composable
internal fun ServersScreen(vm: LauncherViewModel) {
    val p = LocalPalette.current
    val ui by vm.ui.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var servers by remember { mutableStateOf(featuredServers) }
    var directoryOffline by remember { mutableStateOf(false) }
    LaunchedEffect(context, refresh, lifecycle) {
        if (!inspection) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val prefs = context.getSharedPreferences("csx-server-directory", android.content.Context.MODE_PRIVATE)
            val cached = prefs.getString("last-good", null)
            if (cached != null) runCatching { ServerDirectory.parse(cached).map { it.card() } }.getOrNull()?.let { servers = it }
            while (true) {
                val result = withContext(Dispatchers.IO) { runCatching { fetchDirectory() } }
                result.onSuccess { (raw, list) ->
                    servers = list; directoryOffline = false
                    prefs.edit().putString("last-good", raw).apply()
                }.onFailure { directoryOffline = true }
                delay(30000)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Every card uses the same height, regardless of banner source or artwork.
    val cardHeight = 250.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    val columns = if (maxWidth < 600.dp) 1 else 2
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("FIND YOUR NEXT WORLD", color = p.accent, fontSize = 9.sp, letterSpacing = 1.8.sp)
                Text("Servers", color = p.text, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f)) {
                Text("PLAYING WITH", color = p.textMuted, fontSize = 8.sp, letterSpacing = 1.2.sp)
                Text(ui.selected?.name ?: "Select an instance", color = p.text, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(p.glassStrong)
                .semantics { contentDescription = "Refresh server status" }.pressable { refresh++ }, contentAlignment = Alignment.Center) {
                AppIcon("refresh", size = 17.dp, tint = p.accent)
            }
        }
        // Avoid squeezing text and buttons on narrow screens; wider screens keep aligned pairs.
        if (directoryOffline) Text("Directory offline · showing the last available list", color = p.warning, fontSize = 9.sp)
        if (servers.isEmpty()) Text("No servers are listed yet. Check back soon!", color = p.textSecondary, fontSize = 12.sp)
        servers.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { server ->
                    ServerCard(server, refresh, !server.comingSoon && ui.selected != null && !ui.launching && !ui.gameRunning && !ui.engineRunning,
                        { vm.playServer(server.address) }, Modifier.weight(1f),
                        cardHeight)
                }
                if (columns == 2 && row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("Server authentication depends on each server · Status: direct Minecraft ping, every minute while visible. Independent listings, no partnership implied.",
            color = p.textMuted, fontSize = 9.sp)
    }
    }
}

@Composable
internal fun ServerCard(server: FeaturedServer, refresh: Int, enabled: Boolean, onPlay: () -> Unit, modifier: Modifier, cardHeight: androidx.compose.ui.unit.Dp) {
    val status = rememberServerStatus(server, refresh)
    val shape = RoundedCornerShape(18.dp)
    val inspection = LocalInspectionMode.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val motion = !LocalReduceMotion.current && !inspection && resumed
    Box(modifier.height(cardHeight).clip(shape).background(Color(0xFF100912))
        .border(1.dp, Brush.verticalGradient(listOf(server.accent.copy(alpha = .5f), Color.White.copy(alpha = .1f))), shape)) {
        if (server.hasBundledArtwork) AnimatedServerScene(server.scene, motion, Modifier.fillMaxSize(), fitArtwork = server.tallBanner)
        else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF241126), Color(0xFF140D17), Color(0xFF08070B)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x7509121B), Color(0xEA09121B), Color(0xFA09121B)))))
        Column(Modifier.fillMaxSize()) {
            // Consistent banner and body alignment across both columns.
            val bannerModifier = Modifier.fillMaxWidth().height(64.dp)
            val context = LocalContext.current
            if (server.bannerUrl.isNotEmpty()) coil.compose.AsyncImage(model = server.bannerUrl,
                imageLoader = remember(context.applicationContext) { CatalogImageLoader.get(context.applicationContext) },
                placeholder = if (server.hasBundledArtwork) painterResource(server.still) else null,
                error = if (server.hasBundledArtwork) painterResource(server.still) else null,
                contentDescription = "${server.name} server banner", modifier = bannerModifier, contentScale = ContentScale.Crop)
            else if (!server.hasBundledArtwork) Box(bannerModifier.background(Color(0xFF241126)), contentAlignment = Alignment.Center) {
                AppIcon("world", size = 22.dp, tint = Color(0xFFFF4FD8), contentDescription = "Server banner")
            }
            else if (!motion) Image(painterResource(server.still), "${server.name} server banner",
                bannerModifier, contentScale = ContentScale.Fit)
            else coil.compose.AsyncImage(model = server.banner,
                imageLoader = remember(context.applicationContext) { CatalogImageLoader.get(context.applicationContext) },
                contentDescription = "${server.name} server banner", modifier = bannerModifier, contentScale = ContentScale.Fit)
            Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (status.icon != null) {
                        Image(status.icon, "${server.name} live server icon", Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                    } else if (server.iconUrl.isNotEmpty()) {
                        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            if (server.hasBundledArtwork) Image(painterResource(server.icon), null, Modifier.fillMaxSize())
                            else IconChip("world", Tint.TEAL, 34.dp)
                            coil.compose.AsyncImage(model = server.iconUrl,
                                imageLoader = remember(context.applicationContext) { CatalogImageLoader.get(context.applicationContext) },
                                contentDescription = "${server.name} icon", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    } else if (server.hasBundledArtwork) Image(painterResource(server.icon), "${server.name} icon", Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
                    else IconChip("world", Tint.TEAL, 34.dp)
                    Column(Modifier.weight(1f)) {
                        Text(server.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(server.address, color = Color(0xFFD7CAD8), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val onlineColor = when (status.online) { true -> Color(0xFF8CE5B6); false -> Color(0xFFFF9FA6); null -> Color(0xFFB6A8B8) }
                    Text(if (server.comingSoon) "COMING SOON" else when (status.online) { true -> "● LIVE"; false -> "● OFFLINE"; null -> if (status.checked) "UNKNOWN" else "CHECKING" },
                        color = onlineColor, fontSize = 7.sp, modifier = Modifier.background(onlineColor.copy(alpha = .1f), RoundedCornerShape(6.dp)).padding(5.dp))
                }
                Text((if (server.featured) "★ FEATURED  ·  " else "") + server.category, color = server.accent, fontSize = 7.sp, letterSpacing = 1.sp)
                Text(server.description.ifBlank { if (server.comingSoon) "Coming soon. Check back for updates." else status.motd }, color = Color(0xFFE4EBF4), fontSize = 11.sp, maxLines = 3,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(if (status.online == true && status.players != null) "%,d".format(java.util.Locale.US, status.players) else "—",
                            color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (status.online == true && status.max != null) "of %,d online".format(java.util.Locale.US, status.max) else "players online",
                            color = Color(0xFFB6A8B8), fontSize = 8.sp)
                    }
                    Box(Modifier.height(34.dp).width(100.dp).clip(RoundedCornerShape(9.dp))
                        .background(Brush.verticalGradient(if (enabled) listOf(Color(0xFFFFD8F2), Color(0xFFFF4FD8)) else listOf(Color(0xFF53646D), Color(0xFF374850))))
                        .semantics { contentDescription = if (server.comingSoon) "${server.name} coming soon" else "Play ${server.name} with selected instance" }
                        .pressable(enabled = enabled, onClick = onPlay), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppIcon("play", size = 15.dp, tint = Color(0xFF180713))
                            Text(if (server.comingSoon) "SOON" else "PLAY", color = Color(0xFF180713), fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 1.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Subtle lifecycle-gated pan of the artwork; reduced-motion users get a still. */
@Composable
private fun AnimatedServerScene(resource: Int, motion: Boolean, modifier: Modifier, fitArtwork: Boolean = false) {
    val progress = if (motion) {
        val transition = rememberInfiniteTransition(label = "Server artwork pan")
        val value by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse), label = "Pan")
        value
    } else 0f
    Image(painterResource(resource), null, modifier.graphicsLayer {
        scaleX = 1.12f + progress * .06f; scaleY = scaleX
        translationX = (progress - .5f) * 12.dp.toPx()
    }, contentScale = if (fitArtwork) ContentScale.Fit else ContentScale.Crop)
}

@Composable
private fun rememberServerStatus(server: FeaturedServer, refresh: Int): ServerStatus {
    var status by remember(server.address) { mutableStateOf(ServerStatus(null)) }
    val inspection = LocalInspectionMode.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(server.address, server.comingSoon, refresh, lifecycle) {
        if (!inspection && !server.comingSoon && server.address.isNotEmpty()) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val previousIcon = status.icon
                status = withContext(Dispatchers.IO) {
                    runCatching {
                        val parts = server.address.split(":", limit = 2)
                        val port = if (parts.size == 2) parts[1].toInt().also { require(it in 1..65535) } else 25565
                        val live = if (parts.size == 2) ServerPing.ping(parts[0], port)
                            else ServerPing.query(Services.http, parts[0], port)
                        // Minecraft sends 64x64 PNG icons. Check bounds before decoding untrusted data.
                        val icon = live.favicon?.let { bytes ->
                            runCatching {
                                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                                if (options.outWidth == 64 && options.outHeight == 64 && options.outMimeType == "image/png")
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                else null
                            }.getOrNull()
                        }
                        ServerStatus(true, live.online, live.max, live.motd ?: "No message supplied by the server", true, icon)
                    }.getOrElse {
                        // A failed ping is not proof the server is offline (firewalls, DNS or network can block it).
                        ServerStatus(null, motd = "Status unavailable. You can still try joining.", checked = true, icon = previousIcon)
                    }
                }
                delay(60000)
            }
        }
    }
    return status
}
