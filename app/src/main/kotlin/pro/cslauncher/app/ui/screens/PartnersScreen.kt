@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package pro.cslauncher.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pro.cslauncher.app.R
import pro.cslauncher.app.partners.*
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.partners.*

private val PartnerPurple = Color(0xFFC5A9FF)
private const val PARTNER_SITE = "https://officialpojavtierlist.freesrv.com/"

@Composable
internal fun PartnersScreen() {
    val inspection = LocalInspectionMode.current
    val model: PartnersViewModel? = if (inspection) null else androidx.lifecycle.viewmodel.compose.viewModel()
    val state = model?.state?.collectAsStateWithLifecycle()?.value ?: RankingsUi()
    var rankings by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<OptlPlayer?>(null) }
    BackHandler(rankings || selected != null) { if (selected != null) selected = null else rankings = false }
    if (selected != null) PlayerProfile(selected!!) { selected = null }
    else if (!rankings) PartnerOverview { rankings = true }
    else {
        LaunchedEffect(Unit) { model?.load() }
        RankingsBoard(state, { model?.load(force = true) }, { rankings = false }, { selected = it })
    }
}

@Composable
private fun PartnerOverview(open: () -> Unit) {
    val p = LocalPalette.current
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("COMMUNITY CONNECTIONS", color = PartnerPurple, fontSize = 9.sp, letterSpacing = 2.sp)
        Text("Partners", color = p.text, fontWeight = FontWeight.Bold, fontSize = 27.sp)
        val shape = RoundedCornerShape(22.dp)
        Row(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xFF241837), Color(0xFF100912))))
            .border(1.dp, PartnerPurple.copy(alpha = .35f), shape).semantics { contentDescription = "Official Pojav Tierlist partner. Open rankings" }
            .pressable(onClick = open).padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.optl_partner_logo), "Official Pojav Tierlist — supplied partner logo",
                Modifier.size(116.dp).clip(RoundedCornerShape(17.dp)), contentScale = ContentScale.Fit)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("FEATURED PARTNER  /  OPTL", color = PartnerPurple, fontSize = 9.sp, letterSpacing = 1.6.sp)
                Text("Official Pojav Tierlist", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("CS Launcher X × OPTL", color = Color(0xFFE6D8FF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Bringing the mobile Minecraft PvP community closer. Explore partner rankings, discover the top ten, and look up players across competitive gamemodes—without leaving your launcher.",
                    color = Color(0xFFC5C7D6), fontSize = 12.sp)
                Text("VIEW RANKINGS  →", color = PartnerPurple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("Built around the community", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text("OPTL is a community-run tierlist for mobile Minecraft PvP players, including Pojav and other Android launcher communities. This partnership gives CS Launcher X a dedicated place to discover their public standings, overall tiers and gamemode results.", color = p.textSecondary, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Top 10", "Player search", "Gamemode tiers", "Skin profiles").forEach { Badge(it) }
        }
        GlassButton("Visit partner website", { uri.openUri(PARTNER_SITE) }, icon = "world")
        Text("Rankings and testing decisions belong to OPTL. No exclusive perks, automatic rank, endorsement by Mojang/Microsoft, or test-server access is promised. Skin availability depends on public Minecraft identity data.", color = p.textMuted, fontSize = 10.sp)
    }
}

@Composable
internal fun RankingsBoard(state: RankingsUi, refresh: () -> Unit, back: () -> Unit, select: (OptlPlayer) -> Unit) {
    val p = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var all by rememberSaveable { mutableStateOf(false) }
    var region by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableStateOf<String?>(null) }
    val filtered = remember(state.players, query, region, mode, all) {
        val matches = OptlRankings.search(state.players, query, region, mode)
        if (query.isBlank() && region == null && mode == null && !all) matches.take(10) else matches
    }
    val regions = remember(state.players) { state.players.map { it.region }.distinct().sorted() }
    val modes = remember(state.players) { state.players.flatMap { it.ranks.keys }.distinct().sorted() }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassButton(null, back, icon = "back", height = 34.dp, contentDescription = "Back to partners")
            Image(painterResource(R.drawable.optl_partner_logo), "OPTL", Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)) {
                Text("Official Pojav Tierlist", color = p.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(if (state.loading) "Updating partner rankings…" else "${state.players.size} records · ${if (state.cached) "cached" else "latest fetched"} snapshot",
                    color = p.textMuted, fontSize = 9.sp)
            }
            GlassButton("Refresh", refresh, enabled = !state.loading, icon = "refresh", height = 32.dp, fontSize = 10.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassTextField(query, { query = it.take(64) }, Modifier.weight(1f), placeholder = "Search any player name…", leadingIcon = "search")
            GlassButton(if (all) "All players" else "Top 10", { all = !all }, height = 36.dp, fontSize = 10.sp)
            FilterChoice(region ?: "All regions", listOf<String?>(null) + regions, { region = it }) { it ?: "All regions" }
            FilterChoice(mode ?: "All modes", listOf<String?>(null) + modes, { mode = it }) { it ?: "All modes" }
        }
        state.updatedAt?.let { time ->
            Text("${if (state.cached) "Saved snapshot" else "Fetched"}: ${java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(time))} · Positions are overall, not renumbered by search/filters.", color = p.textMuted, fontSize = 9.sp)
        }
        state.error?.let { Text(it + if (state.players.isNotEmpty()) " Showing saved results." else "", color = p.warning, fontSize = 11.sp) }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = PartnerPurple)
        if (state.players.isEmpty() && !state.loading) {
            Text(if (state.error == null) "No rankings have been published." else "Rankings unavailable. Tap Refresh to retry.", color = p.textSecondary)
        } else if (filtered.isEmpty() && !state.loading) Text("No matching player records. Try another name or clear the filters.", color = p.textSecondary)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(filtered, key = { it.key }) { player -> RankingRow(player) { select(player) } }
        }
        Text("Points, overall tier and mode ranks are supplied by OPTL. Equal-point records retain API order; duplicate names remain separate.", color = p.textMuted, fontSize = 9.sp)
    }
}

@Composable
private fun FilterChoice(label: String, options: List<String?>, select: (String?) -> Unit, title: (String?) -> String) {
    var open by remember { mutableStateOf(false) }
    Box {
        GlassButton(label, { open = true }, height = 36.dp, fontSize = 10.sp)
        DropdownMenu(open, { open = false }) {
            options.forEach { option -> DropdownMenuItem(text = { Text(title(option)) }, onClick = { select(option); open = false }) }
        }
    }
}

@Composable
private fun RankingRow(player: OptlPlayer, onClick: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val skin by produceState<PartnerSkin?>(null, player.name) { if (!inspection) value = PartnerSkins.load(context, player.name) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.glassStrong)
        .semantics { contentDescription = "${player.name}, position ${player.position}, ${player.tier}, ${player.points} points. Open profile" }
        .pressable(onClick = onClick).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("#${player.position}", color = if (player.position <= 3) PartnerPurple else p.textMuted,
            fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.width(56.dp))
        Box(Modifier.size(34.dp).background(p.inset, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            skin?.let { Image(it.head, "${player.name} skin head", Modifier.fillMaxSize(), filterQuality = FilterQuality.None) }
                ?: AppIcon("group", size = 18.dp, tint = p.textMuted)
        }
        Column(Modifier.weight(1f)) {
            Text(player.name, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${player.region} · ${player.ranks.size} mode records", color = p.textMuted, fontSize = 9.sp)
        }
        Badge(player.tier)
        Text("${player.points} pts", color = p.text, fontSize = 12.sp, modifier = Modifier.width(66.dp))
        Text("›", color = p.textMuted, fontSize = 20.sp)
    }
}

@Composable
internal fun PlayerProfile(player: OptlPlayer, close: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    var loading by remember(player.name) { mutableStateOf(true) }
    val skin by produceState<PartnerSkin?>(null, player.name) {
        if (!inspection) value = PartnerSkins.load(context, player.name)
        loading = false
    }
    // Native in-launcher profile destination, not a separate platform dialog window.
    Box(Modifier.fillMaxSize().background(p.background), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth(.9f).fillMaxHeight(.9f).clip(RoundedCornerShape(22.dp)).background(p.background)
            .border(1.dp, PartnerPurple.copy(alpha = .4f), RoundedCornerShape(22.dp)).padding(18.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.weight(.36f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("#${player.position}", color = PartnerPurple, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    skin?.let { SkinModel3D(it.skin, it.slim, Modifier.fillMaxSize()) }
                        ?: Text(if (loading) "Loading skin…" else "Skin unavailable\nNo verified public Java skin found", color = p.textMuted, fontSize = 11.sp)
                }
                Text("Skin resolved by Minecraft username; custom/offline skins may differ.", color = p.textMuted, fontSize = 9.sp)
            }
            Column(Modifier.weight(.64f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(player.name, color = p.text, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("OPTL player profile · ${player.region}", color = p.textMuted, fontSize = 11.sp)
                    }
                    GlassButton("Close", close, height = 30.dp, fontSize = 10.sp)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Badge(player.tier); Badge("${player.points} points"); Badge("Overall #${player.position}")
                }
                Text("GAMEMODE RANKS", color = PartnerPurple, fontSize = 9.sp, letterSpacing = 1.5.sp)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(player.ranks.entries.toList(), key = { it.key }) { (mode, rank) ->
                        Row(Modifier.fillMaxWidth().background(p.glassStrong, RoundedCornerShape(8.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(mode, color = p.text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Badge(rank)
                        }
                    }
                    if (player.ranks.isEmpty()) item { Text("No gamemode ranks supplied", color = p.textMuted) }
                }
                Text("Ranks are shown exactly as supplied. HT/LT = high/low tier; R-prefixed tier entries are retired. Overall position uses points, with API order for ties.", color = p.textMuted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(text, color = PartnerPurple, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.background(PartnerPurple.copy(alpha = .1f), RoundedCornerShape(7.dp))
            .border(1.dp, PartnerPurple.copy(alpha = .18f), RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 5.dp))
}
