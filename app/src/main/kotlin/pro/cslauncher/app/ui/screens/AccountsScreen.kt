package pro.cslauncher.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.MicrosoftLoginActivity
import pro.cslauncher.app.ui.MsaState
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.account.Account
import pro.cslauncher.core.account.AccountType
import pro.cslauncher.core.account.OfflineIdentity

/** The four ways to add an account; each has its own page. */
enum class AccountKind(val title: String, val shortTag: String, val icon: String, val tagline: String) {
    MICROSOFT("Microsoft", "Official Login", "microsoft", "Official login · online servers, Realms and your skin"),
    ELY("Ely.by", "Free Skins", "ely", "Free Ely.by account with its own skin system"),
    CUSTOM("Custom server", "Authlib / Yggdrasil", "link", "LittleSkin, Blessing Skin or any authlib-injector server"),
    OFFLINE("Offline", "Local & LAN", "offline", "Local name for single-player and offline-mode servers"),
}

private fun accountBadgeText(a: Account): String = when (a.type) {
    AccountType.MICROSOFT -> "MICROSOFT"
    AccountType.ELY_BY -> "ELY.BY"
    AccountType.CUSTOM -> a.authServerName ?: "CUSTOM"
    AccountType.OFFLINE -> "OFFLINE"
}

// =====================================================================================================================
// Accounts hub (Dark Monochrome Frosted Glassmorphism)
// =====================================================================================================================

/** Active player glass showcase on the left; saved accounts + 2x2 glass sign-in cards on the right. */
@Composable
fun AccountsScreen(vm: LauncherViewModel, onBack: () -> Unit, onAdd: (AccountKind) -> Unit = {}, openSkin: String? = null) {
    val p = LocalPalette.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<String?>(null) }
    var skinFor by remember { mutableStateOf(openSkin) }
    val accounts = ui.accounts.accounts
    val servers by vm.authServers.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.reloadAuthServers() }
    accounts.firstOrNull { it.id == skinFor && it.type == AccountType.OFFLINE }?.let { acc ->
        OfflineSkinPage(vm, acc) { if (openSkin != null) onBack() else skinFor = null }
        return
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Accounts", onBack)
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
            val compact = maxWidth < 740.dp || maxHeight < 340.dp
            val showcaseWidth = if (compact) 192.dp else 222.dp
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val active = accounts.firstOrNull { it.id == ui.accounts.activeId }
                val skin = rememberAccountSkin(vm, active)
                val skinVersion by vm.skinVersion.collectAsStateWithLifecycle()
                val slim = remember(active?.id, skinVersion) { if (active?.type == AccountType.OFFLINE) vm.skins.effectiveSlim(active.id) else false }
                val cape = if (active?.type == AccountType.OFFLINE) rememberOfflineCape(vm, active.id) else null

                // ==================== LEFT: GLASSMORPHIC ACTIVE PLAYER SHOWCASE ====================
                GlassCard(
                    Modifier.width(showcaseWidth).fillMaxHeight(),
                    strong = true,
                    padding = if (compact) 10.dp else 12.dp,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(6.dp).background(if (active != null) p.accent else p.textMuted, CircleShape))
                                Spacer(Modifier.width(6.dp))
                                Text(if (active != null) "ACTIVE" else "NO LOGIN", color = p.textSecondary, fontWeight = FontWeight.Bold, fontSize = 9.sp, letterSpacing = 0.7.sp)
                            }
                            if (active != null) {
                                Badge(accountBadgeText(active), color = if (active.type == AccountType.OFFLINE) p.warning else p.text)
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        // Inset glass stage for the interactive 3D character
                        Box(
                            Modifier.weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (p.reduceTransparency) Color(0xFF140D17) else Color(0x30000000))
                                .border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            SkinModel3D(
                                skin = skin,
                                slim = slim,
                                modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                                emote = if (active != null) PlayerEmote.IDLE else PlayerEmote.SHRUG,
                                cape = cape,
                                pitch = 0.16f
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        Text(
                            active?.username ?: "No account",
                            color = p.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 13.sp else 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            when {
                                active == null -> "Choose a sign-in method"
                                active.needsRelogin -> "Sign in again to play"
                                active.type == AccountType.OFFLINE -> "Offline account"
                                active.type == AccountType.CUSTOM -> active.authServerName ?: "Custom server"
                                else -> active.type.name.replace('_', ' ')
                            },
                            color = if (active?.needsRelogin == true) p.danger else p.textMuted,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (active?.type == AccountType.OFFLINE) {
                            Spacer(Modifier.height(8.dp))
                            GlassButton(
                                "Character studio",
                                { skinFor = active.id },
                                Modifier.fillMaxWidth(),
                                style = GlassStyle.PRIMARY,
                                icon = "painting",
                                height = if (compact) 32.dp else 36.dp,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                // ==================== RIGHT: SAVED ACCOUNTS & SIGN-IN PROVIDERS ====================
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    SectionTitle("Your accounts (${accounts.size})", Modifier.padding(top = 0.dp))

                    if (accounts.isEmpty()) {
                        GlassCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), padding = 12.dp, shape = RoundedCornerShape(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconChip("user_add", Tint.SLATE, 34.dp)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("No accounts yet", color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text("Choose a sign-in method below to get started.", color = p.textSecondary, fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    accounts.forEachIndexed { i, a ->
                        val selected = a.id == ui.accounts.activeId
                        GlassCard(
                            Modifier.fillMaxWidth().padding(bottom = 6.dp).staggerIn(i),
                            selected = selected,
                            padding = 9.dp,
                            shape = RoundedCornerShape(16.dp),
                            onClick = {
                                pro.cslauncher.app.audio.MinecraftSound.playSelect()
                                vm.setActiveAccount(a.id)
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ArtSlot(38.dp) { AccountFace(vm, a, 28.dp) }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            a.username,
                                            color = p.text,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            accountBadgeText(a),
                                            color = if (a.type == AccountType.OFFLINE) p.warning else p.textSecondary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 8.sp,
                                            maxLines = 1,
                                            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                                .background(Color(0x18FFFFFF))
                                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                        )
                                    }
                                    Text(
                                        when {
                                            a.needsRelogin -> "Sign in again to play"
                                            a.type == AccountType.OFFLINE -> "Offline: single-player and offline-mode servers"
                                            a.type == AccountType.CUSTOM -> a.authServerName ?: "Custom server"
                                            else -> "Ready for online play & skins"
                                        },
                                        color = if (a.needsRelogin) p.danger else p.textMuted,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (a.type == AccountType.OFFLINE) {
                                    Spacer(Modifier.width(6.dp))
                                    GlassIconButton("painting", "Edit skin for ${a.username}", { skinFor = a.id }, size = 34.dp)
                                }
                                if (selected) {
                                    Spacer(Modifier.width(6.dp))
                                    Badge("ACTIVE", icon = "check")
                                }
                                Spacer(Modifier.width(6.dp))
                                GlassIconButton("trash", "Remove ${a.username}", { removing = a.id }, style = GlassStyle.DANGER, size = 34.dp)
                            }
                        }
                    }

                    SectionTitle("Add an account")

                    val kinds = AccountKind.entries
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (rowStart in kinds.indices step 2) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (col in 0..1) {
                                    val k = kinds.getOrNull(rowStart + col)
                                    if (k != null) {
                                        ProviderCard(k, compact, Modifier.weight(1f)) { onAdd(k) }
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    if (servers.isNotEmpty()) {
                        SectionTitle("Your servers")
                        servers.forEach { srv ->
                            GlassCard(
                                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                padding = 9.dp,
                                shape = RoundedCornerShape(14.dp),
                                onClick = { vm.pickedAuthServer.value = srv.apiRoot; onAdd(AccountKind.CUSTOM) }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconChip("link", Tint.SLATE, 32.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(srv.name, color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(srv.host, color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    AppIcon("arrow_right", size = 16.dp, tint = p.textMuted)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }

    removing?.let { id ->
        ConfirmDialog(
            "Remove account?",
            "The account and its stored session are removed from this device. Instances and worlds are not affected.",
            "Remove",
            true,
            { vm.removeAccount(id) },
            { removing = null }
        )
    }
}

@Composable
private fun ProviderCard(kind: AccountKind, compact: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    GlassCard(modifier, padding = if (compact) 9.dp else 11.dp, shape = RoundedCornerShape(16.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconChip(kind.icon, Tint.SLATE, if (compact) 34.dp else 38.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(kind.title, color = p.text, fontWeight = FontWeight.Bold, fontSize = if (compact) 11.sp else 12.sp, maxLines = 1)
                Text(kind.shortTag, color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AppIcon("arrow_right", size = 15.dp, tint = p.textMuted)
        }
    }
}

// =====================================================================================================================
// Add-account pages
// =====================================================================================================================

/** Dedicated page for one account type: an explanation panel on the left and that type's own sign-in flow on the right. */
@Composable
fun AddAccountScreen(vm: LauncherViewModel, kind: AccountKind, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(when (kind) { AccountKind.MICROSOFT -> "Sign in with Microsoft"; AccountKind.ELY -> "Sign in to Ely.by"; AccountKind.CUSTOM -> "Custom authentication server"; AccountKind.OFFLINE -> "Create offline account" }, onBack)
        Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoPanel(vm, kind, Modifier.width(250.dp).fillMaxHeight())
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (kind) {
                    AccountKind.MICROSOFT -> MicrosoftFlow(vm, onBack)
                    AccountKind.ELY -> ElyFlow(vm, onBack)
                    AccountKind.CUSTOM -> CustomServerFlow(vm, onBack)
                    AccountKind.OFFLINE -> OfflineFlow(vm, onBack)
                }
            }
        }
    }
}

/** Left panel: big icon, what this account type is for, and what to keep in mind. */
@Composable
private fun InfoPanel(vm: LauncherViewModel, kind: AccountKind, modifier: Modifier) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val points: List<Pair<String, String>> = when (kind) {
        AccountKind.MICROSOFT -> listOf(
            "check" to "Online servers, Realms and your own skin",
            "shield" to "You sign in on Microsoft's page; the launcher never sees your password",
            "key" to "Session stored encrypted on this phone",
        )
        AccountKind.ELY -> listOf(
            "check" to "Ely.by skins and servers that use Ely.by",
            "shield" to "Password goes to Ely.by over HTTPS and is not saved",
            "key" to "2FA codes supported",
        )
        AccountKind.CUSTOM -> listOf(
            "check" to "Servers that log in through LittleSkin, Blessing Skin or their own auth server",
            "check" to "That server's skins and capes in game (authlib-injector)",
            "shield" to "Password goes to the server over HTTPS once and is not saved",
        )
        AccountKind.OFFLINE -> listOf(
            "check" to "Single-player and LAN worlds",
            "check" to "Servers running in offline mode",
            "warning" to "Not a Minecraft login: online-mode servers and Realms need Microsoft",
        )
    }
    GlassCard(modifier.staggerIn(0), padding = 16.dp, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val still = LocalInspectionMode.current || LocalReduceMotion.current
            val appear = remember { Animatable(if (still) 1f else 0.6f) }
            LaunchedEffect(Unit) { appear.animateTo(1f, spring(0.45f, 300f)) }
            Box(Modifier.size(54.dp).graphicsLayer { scaleX = appear.value; scaleY = appear.value }
                .background(if (kind == AccountKind.OFFLINE) p.warning.copy(alpha = 0.14f) else Color(0x1FFFFFFF), CircleShape)
                .border(1.dp, Color(0x26FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                AppIcon(kind.icon, size = 28.dp, tint = if (kind == AccountKind.OFFLINE) p.warning else p.text)
            }
            Spacer(Modifier.height(10.dp))
            Text(kind.title, color = p.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(kind.tagline, color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(12.dp))
            points.forEachIndexed { i, (icon, text) ->
                Row(Modifier.padding(vertical = 4.dp).staggerIn(i + 1), verticalAlignment = Alignment.Top) {
                    AppIcon(icon, size = 15.dp, tint = when (icon) { "warning" -> p.warning; "check" -> p.accent; else -> p.textSecondary })
                    Spacer(Modifier.width(8.dp))
                    Text(text, color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
            if (kind == AccountKind.ELY) LinkButton("Create Ely.by account", {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://account.ely.by/register")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { vm.toast("Could not open the browser") }
            }, Modifier.padding(top = 8.dp), icon = "open")
        }
    }
}

/** Numbered step dots joined by a line that fills as the flow advances. */
@Composable
private fun Steps(labels: List<String>, current: Int) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, l ->
            val done = i < current; val now = i == current
            val k by animateFloatAsState(if (done || now) 1f else 0f, tween(260), label = "step")
            Box(Modifier.size(26.dp).background(androidx.compose.ui.graphics.lerp(Color(0x1FFFFFFF), p.accent, k), CircleShape).popOnChange(now && i > 0),
                contentAlignment = Alignment.Center) {
                if (done) AppIcon("check", size = 14.dp, tint = p.onAccent)
                else Text("${i + 1}", color = if (now) p.onAccent else p.textMuted, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            Spacer(Modifier.width(6.dp))
            Text(l, color = if (now) p.text else p.textMuted, fontWeight = if (now) FontWeight.SemiBold else FontWeight.Normal, fontSize = 11.sp, maxLines = 1)
            if (i < labels.lastIndex) {
                val f by animateFloatAsState(if (i < current) 1f else 0f, tween(400), label = "line")
                Canvas(Modifier.weight(1f).height(2.dp).padding(horizontal = 8.dp)) {
                    drawRect(Color(0x1FFFFFFF)); drawRect(p.accent, size = Size(size.width * f, size.height))
                }
            }
        }
    }
}

/** Success state shared by all three pages: a ring draws itself, the check pops, then Done / add another. */
@Composable
private fun SuccessPane(title: String, subtitle: String, onDone: () -> Unit, onAnother: (() -> Unit)? = null) {
    val p = LocalPalette.current
    val still = LocalInspectionMode.current || LocalReduceMotion.current
    val ring = remember { Animatable(if (still) 1f else 0f) }
    val pop = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!still) pro.cslauncher.app.audio.MinecraftSound.playChallenge()
        ring.animateTo(1f, tween(420, easing = FastOutSlowInEasing)); pop.animateTo(1f, spring(0.4f, 420f))
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 5.dp.toPx()
                drawArc(Color(0x1FFFFFFF), 0f, 360f, false, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), style = Stroke(sw))
                drawArc(p.accent, -90f, 360f * ring.value, false, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
            }
            AppIcon("check", Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }, size = 40.dp, tint = p.accent)
        }
        Spacer(Modifier.height(14.dp))
        Text(title, color = p.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(subtitle, color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).widthIn(max = 360.dp))
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onAnother != null) GlassButton("Add another", onAnother, icon = "plus", height = 40.dp)
            GlassButton("Done", onDone, style = GlassStyle.PRIMARY, icon = "check", height = 40.dp)
        }
    }
}

/** Page body wrapper: one glass card whose content cross-fades/slides between the steps of the flow. */
@Composable
private fun <S> FlowCard(state: S, content: @Composable (S) -> Unit) {
    val reduce = LocalReduceMotion.current
    GlassCard(Modifier.fillMaxSize().staggerIn(1), padding = 16.dp, shape = RoundedCornerShape(22.dp)) {
        AnimatedContent(state, Modifier.fillMaxSize(), label = "flow", transitionSpec = {
            if (reduce) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(220)) + slideInHorizontally(spring(0.85f, 380f)) { it / 6 }) togetherWith (fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { -it / 8 })
        }) { s -> content(s) }
    }
}

// ------------------------------------------------------------------------------------------------ Microsoft

private enum class MsStep { START, SIGNING_IN, DONE, ERROR }

/**
 * Microsoft sign-in like CSL2: Microsoft's own page opens inside the launcher ([MicrosoftLoginActivity]); after the
 * user signs in there the page hands back a one-time code and the launcher finishes the Xbox/Minecraft steps here.
 */
@Composable
private fun MicrosoftFlow(vm: LauncherViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val msa by vm.msa.collectAsStateWithLifecycle()
    // A finished or failed earlier attempt should not greet the user on a fresh visit.
    LaunchedEffect(Unit) { if (msa is MsaState.Done || msa is MsaState.Error) vm.cancelMicrosoft() }
    val page = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val code = r.data?.getStringExtra(MicrosoftLoginActivity.EXTRA_CODE)
        val error = r.data?.getStringExtra(MicrosoftLoginActivity.EXTRA_ERROR)
        when {
            r.resultCode == android.app.Activity.RESULT_OK && !code.isNullOrBlank() -> vm.finishMicrosoft(code)
            error != null -> vm.failMicrosoft(error)
        }
    }
    fun open() = runCatching { page.launch(Intent(ctx, MicrosoftLoginActivity::class.java)) }
        .onFailure { vm.failMicrosoft("This phone's Android System WebView is missing or disabled. Enable or update it in the Play Store, then try again.") }
    val step = when (msa) {
        MsaState.Idle -> MsStep.START
        is MsaState.Working -> MsStep.SIGNING_IN
        is MsaState.Done -> MsStep.DONE
        is MsaState.Error -> MsStep.ERROR
    }
    Column(Modifier.fillMaxSize()) {
        Steps(listOf("Microsoft page", "Minecraft", "Done"), when (step) { MsStep.START, MsStep.ERROR -> 0; MsStep.SIGNING_IN -> 1; MsStep.DONE -> 3 })
        Spacer(Modifier.height(10.dp))
        FlowCard(step) { s ->
            when (s) {
                MsStep.START, MsStep.ERROR -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                    Text("Use the Microsoft account that owns Minecraft: Java Edition.", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
                    Text("Microsoft's sign-in page opens right here. Sign in there (email, password, 2-step code if you use one); the launcher continues by itself as soon as Microsoft is done.",
                        color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 4.dp))
                    (msa as? MsaState.Error)?.let { e ->
                        Row(Modifier.padding(top = 10.dp).fillMaxWidth().background(p.danger.copy(alpha = 0.10f), RoundedCornerShape(12.dp)).padding(10.dp), verticalAlignment = Alignment.Top) {
                            AppIcon("warning", size = 16.dp, tint = p.danger); Spacer(Modifier.width(8.dp))
                            Text(e.message, color = p.danger, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    GlassButton(if (s == MsStep.ERROR) "Try again" else "Sign in with Microsoft", { open() }, style = GlassStyle.PRIMARY,
                        icon = if (s == MsStep.ERROR) "refresh" else "microsoft", height = 44.dp, fontSize = 13.sp)
                }
                MsStep.SIGNING_IN -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text((msa as? MsaState.Working)?.message ?: "Signing in…", color = p.text, fontSize = 12.sp)
                    GlassProgress(null, Modifier.padding(top = 10.dp).widthIn(max = 320.dp))
                    Spacer(Modifier.height(10.dp))
                    GlassButton("Cancel", { vm.cancelMicrosoft() }, height = 36.dp, fontSize = 11.sp)
                }
                MsStep.DONE -> SuccessPane("Signed in", "${(msa as? MsaState.Done)?.name ?: "Your account"} is ready and selected for playing.", onBack)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ Custom server

private sealed interface CustomState { data object Form : CustomState; data object Working : CustomState; data class Done(val account: Account) : CustomState }

/**
 * Any Yggdrasil / authlib-injector server (CSL2's "add server"): add a server once by its address (the launcher follows
 * the authlib-injector API location and reads the server's name and links), then sign in on it with that server's
 * login and password. The game is started with authlib-injector pointing at the server.
 */
@Composable
private fun CustomServerFlow(vm: LauncherViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val servers by vm.authServers.collectAsStateWithLifecycle()
    val picked by vm.pickedAuthServer.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.reloadAuthServers() }
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(servers, picked) {
        if (picked != null && servers.any { it.apiRoot == picked }) { selected = picked; vm.pickedAuthServer.value = null }
        else if (selected == null || servers.none { it.apiRoot == selected }) selected = servers.firstOrNull()?.apiRoot
    }
    val server = servers.firstOrNull { it.apiRoot == selected }
    var address by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<pro.cslauncher.core.account.AuthServer?>(null) }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf<CustomState>(CustomState.Form) }
    var error by remember { mutableStateOf<String?>(null) }
    var shake by remember { mutableIntStateOf(0) }
    fun add() {
        if (address.isBlank()) { shake++; return }
        adding = true; addError = null
        scope.launch {
            vm.addAuthServer(address).onSuccess { selected = it.apiRoot; address = ""; vm.toast("${it.name} added") }
                .onFailure { addError = it.message ?: "Could not add the server" }
            adding = false
        }
    }
    fun submit() {
        val srv = server ?: run { shake++; return }
        if (name.isBlank() || password.isEmpty()) { shake++; return }
        state = CustomState.Working; error = null
        scope.launch {
            vm.signInCustom(srv, name, password).onSuccess { password = ""; state = CustomState.Done(it) }
                .onFailure { error = it.message ?: "Sign-in failed"; state = CustomState.Form; shake++ }
        }
    }
    fun browse(url: String?) { url ?: return; runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { vm.toast("Could not open the browser") } }
    FlowCard(state is CustomState.Done) { done ->
        if (done) (state as? CustomState.Done)?.let { SuccessPane("Signed in to ${it.account.authServerName ?: "the server"}", "${it.account.username} is ready and selected for playing.", onBack) }
        else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // Servers: add by address, pick one, remove.
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                Text("Servers", color = p.textSecondary, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                if (servers.isEmpty()) Text("No server yet. Add one by its address below, e.g. littleskin.cn", color = p.textMuted, fontSize = 11.sp, lineHeight = 15.sp)
                servers.forEachIndexed { i, srv ->
                    val on = srv.apiRoot == selected
                    GlassCard(Modifier.fillMaxWidth().padding(bottom = 6.dp).staggerIn(i), selected = on, padding = 9.dp, onClick = { selected = srv.apiRoot; error = null }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(30.dp).background(if (on) p.accent.copy(alpha = 0.16f) else Color(0x14FFFFFF), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                                AppIcon("link", size = 16.dp, tint = if (on) p.accent else p.textSecondary)
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(srv.name, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(srv.host, color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            GlassIconButton("trash", "Remove ${srv.name}", { removing = srv }, style = GlassStyle.DANGER, size = 30.dp)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    GlassTextField(address, { address = it.trim(); addError = null }, Modifier.weight(1f), label = "Add server", placeholder = "littleskin.cn or API address", leadingIcon = "link")
                    Spacer(Modifier.width(6.dp))
                    GlassButton(if (adding) "Checking…" else "Add", { add() }, icon = "plus", enabled = !adding, height = 44.dp)
                }
                AnimatedVisibility(adding) { GlassProgress(null, Modifier.padding(top = 6.dp).fillMaxWidth()) }
                AnimatedVisibility(addError != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Text(addError.orEmpty(), color = p.danger, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Text("Works with any authlib-injector (Yggdrasil) server: LittleSkin, Blessing Skin sites, Ely.by's API, or your own. Only HTTPS servers are accepted.",
                    color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
            // Sign-in on the selected server.
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).shakeOn(shake)) {
                if (server == null) {
                    Text("Add or pick a server first.", color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 20.dp))
                    return@Column
                }
                Text("Sign in to ${server.name}", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(server.apiRoot, color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                GlassTextField(name, { name = it; error = null }, label = "Email or username", leadingIcon = "head")
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    GlassTextField(password, { password = it; error = null }, Modifier.weight(1f), label = "Password", leadingIcon = "key", secret = !show)
                    Spacer(Modifier.width(6.dp))
                    GlassIconButton(if (show) "eye_off" else "eye", if (show) "Hide password" else "Show password", { show = !show }, size = 40.dp)
                }
                AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth().background(p.danger.copy(alpha = 0.10f), RoundedCornerShape(12.dp)).padding(10.dp)) {
                        AppIcon("warning", size = 16.dp, tint = p.danger); Spacer(Modifier.width(8.dp))
                        Text(error.orEmpty(), color = p.danger, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassButton(if (state == CustomState.Working) "Signing in…" else "Sign in", { submit() }, Modifier.fillMaxWidth(), style = GlassStyle.PRIMARY, icon = "login",
                    enabled = state != CustomState.Working, height = 44.dp, fontSize = 13.sp)
                AnimatedVisibility(state == CustomState.Working) { GlassProgress(null, Modifier.padding(top = 8.dp).fillMaxWidth()) }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    server.register?.let { LinkButton("Create account", { browse(it) }, icon = "open") }
                    server.homepage?.let { LinkButton("Website", { browse(it) }, icon = "open") }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
    removing?.let { srv -> ConfirmDialog("Remove ${srv.name}?", "The server disappears from the sign-in options. Accounts already signed in on it stay until you remove them.", "Remove", true,
        { vm.removeAuthServer(srv.apiRoot) }, { removing = null }) }
}

// ------------------------------------------------------------------------------------------------ Ely.by

private sealed interface ElyState { data object Form : ElyState; data object Working : ElyState; data class Done(val account: Account) : ElyState }

@Composable
private fun ElyFlow(vm: LauncherViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ElyState>(ElyState.Form) }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var shake by remember { mutableIntStateOf(0) }
    fun submit() {
        if (name.isBlank() || password.isEmpty()) { shake++; return }
        state = ElyState.Working; error = null
        scope.launch {
            vm.signInEly(name, password, otp).onSuccess { password = ""; otp = ""; state = ElyState.Done(it) }
                .onFailure { error = it.message ?: "Sign-in failed"; state = ElyState.Form; shake++ }
        }
    }
    FlowCard(state is ElyState.Done) { done ->
        if (done) (state as? ElyState.Done)?.let { SuccessPane("Signed in to Ely.by", "${it.account.username} is ready and selected for playing.", onBack) }
        else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).shakeOn(shake)) {
            GlassTextField(name, { name = it; error = null }, label = "Username or email", leadingIcon = "head")
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                GlassTextField(password, { password = it; error = null }, Modifier.weight(1f), label = "Password", leadingIcon = "key", secret = !show)
                Spacer(Modifier.width(6.dp))
                GlassIconButton(if (show) "eye_off" else "eye", if (show) "Hide password" else "Show password", { show = !show }, size = 40.dp)
            }
            Spacer(Modifier.height(6.dp))
            AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().background(p.danger.copy(alpha = 0.10f), RoundedCornerShape(12.dp)).padding(10.dp)) {
                    AppIcon("warning", size = 16.dp, tint = p.danger); Spacer(Modifier.width(8.dp))
                    Text(error.orEmpty(), color = p.danger, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                GlassTextField(otp, { otp = it.filter(Char::isDigit).take(8) }, Modifier.weight(1f), label = "2FA code (if enabled)", leadingIcon = "shield")
                Spacer(Modifier.width(10.dp))
                GlassButton(if (state == ElyState.Working) "Signing in…" else "Sign in", { submit() }, style = GlassStyle.PRIMARY, icon = "login",
                    enabled = state != ElyState.Working, height = 44.dp, fontSize = 13.sp)
            }
            AnimatedVisibility(state == ElyState.Working) { GlassProgress(null, Modifier.padding(top = 10.dp).fillMaxWidth()) }
            Spacer(Modifier.height(40.dp))
        }
    }
}

// ------------------------------------------------------------------------------------------------ Offline

@Composable
private fun OfflineFlow(vm: LauncherViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var created by remember { mutableStateOf<Account?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var shake by remember { mutableIntStateOf(0) }
    val lengthOk = name.length in 3..16
    val charsOk = name.isNotEmpty() && name.all { it.isLetterOrDigit() && it.code < 128 || it == '_' }
    val exists = name.isNotEmpty() && vm.hasAccount("offline-" + name.lowercase())
    val valid = OfflineIdentity.validName(name) && !exists
    // Premium name check (debounced): an offline account named like a Java Edition player can use that player's skin & cape.
    var premium by remember { mutableStateOf<pro.cslauncher.core.account.PremiumSkinLookup.PremiumProfile?>(null) }
    var checking by remember { mutableStateOf(false) }
    var usePremium by remember { mutableStateOf(true) }
    val inspection = LocalInspectionMode.current
    LaunchedEffect(name, valid) {
        premium = null
        if (!valid || inspection) { checking = false; return@LaunchedEffect }
        checking = true
        kotlinx.coroutines.delay(600)
        premium = vm.lookupPremium(name).getOrNull()
        checking = false
    }
    val ctx = LocalContext.current
    val premiumSkin by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, premium) {
        value = secureTextureUrl(premium?.skinUrl)?.let { pro.cslauncher.app.ui.theme.ImageCache.load(ctx, it, 64) }
    }
    FlowCard(created != null) { done ->
        val acc = created
        if (done && acc != null) SuccessPane("Offline account created", "${acc.username} is selected. Remember: it works only in single-player and on offline-mode servers.",
            onBack, onAnother = { created = null; name = "" })
        else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).shakeOn(shake)) {
                GlassTextField(name, { name = it.take(16); error = null }, label = "Player name", placeholder = "e.g. Steve_42", leadingIcon = "head")
                Spacer(Modifier.height(10.dp))
                Rule("3 to 16 characters", lengthOk, name.isEmpty())
                Rule("Only letters, digits and _", charsOk, name.isEmpty())
                Rule("Not already added", !exists, name.isEmpty())
                AnimatedVisibility(valid && (checking || premium != null), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column(Modifier.padding(top = 10.dp).fillMaxWidth().background(Color(0x12FFFFFF), RoundedCornerShape(14.dp)).padding(10.dp)) {
                        val pr = premium
                        if (pr == null) Row(verticalAlignment = Alignment.CenterVertically) {
                            GlassProgress(null, Modifier.width(40.dp)); Spacer(Modifier.width(8.dp))
                            Text("Checking Java Edition players…", color = p.textMuted, fontSize = 11.sp)
                        } else SwitchRow("Use ${pr.name}'s skin" + if (pr.capeUrl != null) " and cape" else "",
                            if (pr.skinUrl == null) "${pr.name} is a premium player with the default skin" else "Premium player found · applied in game through the launcher's local skin server", usePremium) { usePremium = it }
                    }
                }
                AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Text(error.orEmpty(), color = p.danger, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(14.dp))
                GlassButton("Create account", {
                    if (!valid) { shake++; return@GlassButton }
                    scope.launch { vm.createOffline(name, usePremiumSkin = usePremium && premium != null).onSuccess { created = it }.onFailure { error = it.message; shake++ } }
                }, style = GlassStyle.PRIMARY, icon = "plus", height = 44.dp, fontSize = 13.sp, enabled = name.isNotEmpty())
                Spacer(Modifier.height(40.dp))
            }
            // Live 3D glass preview of the new offline player
            Column(
                Modifier.width(185.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x14FFFFFF))
                    .border(1.dp, if (valid) p.accent.copy(alpha = 0.6f) else Color(0x1FFFFFFF), RoundedCornerShape(16.dp))
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("PREVIEW", color = p.textMuted, fontWeight = FontWeight.Bold, fontSize = 9.sp, letterSpacing = 1.sp)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val face = premiumSkin.takeIf { usePremium && premium != null }
                    SkinModel3D(
                        skin = face,
                        slim = false,
                        modifier = Modifier.fillMaxSize().padding(2.dp),
                        emote = if (valid) PlayerEmote.WAVE else PlayerEmote.IDLE,
                        pitch = 0.16f
                    )
                }
                AnimatedContent(name.ifEmpty { "Player" }, label = "previewName", transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(80)) }) { n ->
                    Text(n, color = if (name.isEmpty()) p.textMuted else p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(3.dp))
                Badge("OFFLINE", p.warning)
                if (valid) Text(
                    OfflineIdentity.uuidFor(name).toString(),
                    color = p.textMuted,
                    fontSize = 7.5.sp,
                    lineHeight = 10.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/** One validation rule with an animated tick. */
@Composable
private fun Rule(text: String, ok: Boolean, idle: Boolean) {
    val p = LocalPalette.current
    val col by animateColorAsState(when { idle -> p.textMuted; ok -> p.accent; else -> p.danger }, tween(200), label = "rule")
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(if (ok || idle) "check" else "close", Modifier.popOnChange(ok), size = 14.dp, tint = col)
        Spacer(Modifier.width(6.dp))
        Text(text, color = col, fontSize = 11.sp)
    }
}

// =====================================================================================================================
// Helpers
// =====================================================================================================================
