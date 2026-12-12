package pro.cslauncher.app.friends

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import pro.cslauncher.app.hosting.CsRelaySecure
import pro.cslauncher.app.Services
import pro.cslauncher.app.hosting.WorldHost
import pro.cslauncher.app.ui.screens.ConfirmDialog
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.friends.*
import pro.cslauncher.core.presence.PresenceComposer

/** Category sub-tabs for the redesigned gaming social hub. */
private enum class FriendsTab(val label: String, val icon: String) {
    FRIENDS("Friends", "group"),
    REQUESTS("Requests", "user_add"),
    HOSTING("World Sharing", "broadcast"),
    SETTINGS("Host Settings", "shield"),
    ACCOUNT("CS Account", "person_check")
}

/**
 * Completely redesigned CS Friends Hub:
 * - High-tech frosted glass category navigation (Friends, Requests & Invites, World Sharing, Host Settings, CS Account).
 * - Live presence highlighting (Hosting worlds with glowing JOIN triggers, online activities, offline roster).
 * - Instant "Add by Code" capsule with quick clipboard sharing.
 * - Real-time e4mc / CS Relay broadcasting radar and connected guests manager.
 * - Fluid iOS spring physics on all interactive cards, buttons, and direct chat bubbles.
 */
@Composable
fun FriendsPanel(
    inGame: Boolean,
    toast: (String) -> Unit,
    modifier: Modifier = Modifier,
    onJoin: ((String, String?, String?, String?) -> Unit)? = null,
    openChatSignal: String? = null,
    myHead: @Composable (Dp) -> Unit = { FriendHeads.Head(null, it) },
    onClose: (() -> Unit)? = null,
) {
    val st by FriendsClient.state.collectAsStateWithLifecycle()
    val hostState by WorldHost.state.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { FriendsClient.attach(); onDispose { FriendsClient.detach(); FriendsClient.setChatOpen(null) } }
    var chatWith by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openChatSignal) { if (openChatSignal != null) chatWith = openChatSignal }
    LaunchedEffect(chatWith) { FriendsClient.setChatOpen(chatWith); chatWith?.let { FriendsClient.markConversationRead(it) } }
    var inboxOpen by remember { mutableStateOf(false) }
    var currentTab by rememberSaveable { mutableStateOf(FriendsTab.FRIENDS) }
    val p = LocalPalette.current
    val reduce = LocalReduceMotion.current
    val clip = LocalClipboardManager.current

    Column(modifier.fillMaxSize()) {
        // ---- Cyber-Glass Top Hub Header
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (chatWith != null) {
                GlassIconButton("back", "Back to friends", { chatWith = null }, size = 34.dp)
                Spacer(Modifier.width(10.dp))
                val chatFriend = st.snapshot.friend(chatWith)
                val pulseAlpha = if ((chatFriend?.online == true || chatFriend?.hosting == true) && !reduce) {
                    rememberInfiniteTransition(label = "chatStatusPulse").animateFloat(0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a").value
                } else 1f
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.fillMaxSize().clip(CircleShape)
                                .background(Color(0x24FFFFFF))
                                .border(
                                    1.5.dp,
                                    when {
                                        chatFriend?.hosting == true -> p.accent.copy(alpha = 0.85f * pulseAlpha)
                                        chatFriend?.online == true -> p.success.copy(alpha = 0.8f * pulseAlpha)
                                        else -> Color(0x28FFFFFF)
                                    },
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            FriendHeads.Head(chatFriend?.name, 22.dp)
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Column {
                        GlassTitle(chatFriend?.name ?: "Chat", fontSize = 15.sp)
                        Text(
                            chatFriend?.let { statusText(it) } ?: "Active Chat",
                            color = if (chatFriend?.hosting == true) p.accent else if (chatFriend?.online == true) p.success else p.textMuted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (chatFriend?.hosting == true && !inGame && onJoin != null && chatFriend.address != null) {
                    GlassButton("Join", { onJoin(chatFriend.address!!, chatFriend.engine, chatFriend.version, chatFriend.id) }, style = GlassStyle.PRIMARY, icon = "world", height = 32.dp, fontSize = 10.sp)
                    Spacer(Modifier.width(6.dp))
                }
            } else {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (st.signedIn) p.accent else p.warning, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    GlassTitle("FRIENDS & MULTIPLAYER", fontSize = 15.sp)
                    if (st.signedIn && st.profile.code.isNotEmpty()) {
                        Spacer(Modifier.width(10.dp))
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(Color(0x24FFFFFF))
                                .pressable(scaleTo = 0.94f) {
                                    clip.setText(AnnotatedString(st.profile.code))
                                    toast("Friend code copied: ${st.profile.code}")
                                }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("CODE ", color = p.textMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            Text(st.profile.code, color = p.accent, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (st.signedIn) {
                Box {
                    GlassIconButton("bell", "Notifications", { inboxOpen = true }, size = 32.dp)
                    if (st.inbox.unread > 0) CountDot(st.inbox.unread, Modifier.align(Alignment.TopEnd))
                }
                Spacer(Modifier.width(6.dp))
                GlassIconButton("refresh", "Refresh", { FriendsClient.refreshNow() }, size = 32.dp)
            }
            if (onClose != null) {
                Spacer(Modifier.width(6.dp))
                GlassIconButton("close", "Close", onClose, size = 32.dp)
            }
        }

        // ---- Animated Sub-Navigation Glass Tabs
        AnimatedVisibility(
            visible = chatWith == null,
            enter = expandVertically(spring(0.8f, 440f)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FriendsTab.entries.forEach { t ->
                    val selected = currentTab == t
                    val badge = when (t) {
                        FriendsTab.FRIENDS -> st.snapshot.friends.size.takeIf { it > 0 }
                        FriendsTab.REQUESTS -> (st.openInvites.size + st.snapshot.requests.count { it.incoming }).takeIf { it > 0 }
                        FriendsTab.HOSTING -> if (hostState.published) hostState.guestCount else null
                        else -> null
                    }
                    val hasAlert = t == FriendsTab.REQUESTS && (st.openInvites.isNotEmpty() || st.snapshot.requests.any { it.incoming })
                    val isLive = t == FriendsTab.HOSTING && hostState.published

                    Row(
                        Modifier.height(34.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) p.accent.copy(alpha = 0.22f) else Color(0x28000000))
                            .border(1.dp, if (selected) p.accent.copy(alpha = 0.5f) else Color(0x20FFFFFF), RoundedCornerShape(12.dp))
                            .pressable(scaleTo = 0.94f) { currentTab = t }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcon(t.icon, size = 14.dp, tint = if (selected) p.accent else if (isLive) p.success else p.textSecondary)
                        Spacer(Modifier.width(6.dp))
                        Text(t.label, color = if (selected) p.text else p.textMuted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        if (badge != null) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier.heightIn(min = 16.dp).widthIn(min = 16.dp).clip(CircleShape)
                                    .background(if (hasAlert) p.danger else if (selected) p.accent else Color(0x33FFFFFF))
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(badge.toString(), color = if (hasAlert) Color.White else if (selected) p.onAccent else p.text, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // ---- Animated Dynamic Main Content Area
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = chatWith,
                label = "friendsChatSwitch",
                transitionSpec = {
                    if (reduce) EnterTransition.None togetherWith ExitTransition.None
                    else if (targetState != null) {
                        (slideInHorizontally(spring(0.82f, 440f)) { it / 4 } + fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.97f)) togetherWith
                            (slideOutHorizontally(tween(150)) { -it / 6 } + fadeOut(tween(130)))
                    } else {
                        (slideInHorizontally(spring(0.82f, 440f)) { -it / 5 } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(150)) { it / 4 } + fadeOut(tween(130)))
                    }
                }
            ) { activeChat ->
                if (activeChat != null) {
                    FriendChatView(activeChat, st, inGame, toast, onJoin)
                } else {
                    AnimatedContent(
                        targetState = currentTab,
                        label = "friendsTabSwitch",
                        transitionSpec = {
                            if (reduce) EnterTransition.None togetherWith ExitTransition.None
                            else (fadeIn(tween(190)) + slideInVertically(spring(0.8f, 450f)) { it / 16 }) togetherWith
                                (fadeOut(tween(130)) + slideOutVertically(tween(130)) { -it / 24 })
                        }
                    ) { tab ->
                        when (tab) {
                            FriendsTab.FRIENDS -> FriendsRosterView(st, inGame, toast, onJoin, myHead) { chatWith = it }
                            FriendsTab.REQUESTS -> RequestsView(st, inGame, toast, onJoin)
                            FriendsTab.HOSTING -> WorldHostView(inGame, toast)
                            FriendsTab.SETTINGS -> HostSettingsView(inGame, toast)
                            FriendsTab.ACCOUNT -> AccountView(st, inGame, toast, myHead)
                        }
                    }
                }
            }
        }
    }

    if (inboxOpen) InboxDialog(st, inGame, onJoin, onOpenChat = { chatWith = it; inboxOpen = false }) { inboxOpen = false }
}

@Composable
private fun CountDot(n: Int, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(modifier.offset(x = 4.dp, y = (-3).dp).heightIn(min = 16.dp).widthIn(min = 16.dp).background(p.accent, CircleShape).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Text(if (n > 99) "99+" else n.toString(), color = p.onAccent, fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
    }
}

private fun statusText(f: Friend): String = when {
    f.hosting -> "Hosting" + (f.world?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "") + if (f.isHorizon) " · CS Engine" else " · Java" + (f.version?.let { " $it" } ?: "")
    f.inGame -> "In game"
    f.online -> "Online"
    else -> "Offline"
}

// ==================================================================== 1. FRIENDS ROSTER VIEW

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FriendsRosterView(
    st: FriendsClient.State,
    inGame: Boolean,
    toast: (String) -> Unit,
    onJoin: ((String, String?, String?, String?) -> Unit)?,
    myHead: @Composable (Dp) -> Unit,
    onChat: (String) -> Unit
) {
    val p = LocalPalette.current
    val friends = st.snapshot.friends
    val scope = rememberCoroutineScope()
    val host by WorldHost.state.collectAsStateWithLifecycle()
    val hosting = inGame && host.published
    var removing by remember { mutableStateOf<Friend?>(null) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Quick "Add Friend" Bar
        AddFriendBar(toast)

        if (!st.signedIn) {
            AccountHeroPrompt(toast)
        } else if (friends.isEmpty()) {
            // Elegant Empty Friends State
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(48.dp).background(Color(0x22FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                        AppIcon("group", size = 24.dp, tint = p.accent)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("No Friends Added Yet", color = p.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Enter a player's 6-character code above, or share your own code with them to play together!",
                        color = p.textSecondary, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        } else {
            val sorted = remember(friends) {
                friends.sortedWith(compareByDescending<Friend> { it.hosting }.thenByDescending { it.online }.thenBy { it.name.lowercase() })
            }

            // Group 1: Hosting Worlds (Top Priority Hero Section)
            val hostingFriends = sorted.filter { it.hosting }
            if (hostingFriends.isNotEmpty()) {
                Eyebrow("Hosting Worlds (${hostingFriends.size})")
                hostingFriends.forEach { f ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x35000000))
                            .border(1.dp, p.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .combinedClickable(onClick = { onChat(f.id) }, onLongClick = { removing = f })
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(34.dp).background(Color(0x22FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                            FriendHeads.Head(f.name, 24.dp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(f.name, color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.size(6.dp).background(p.accent, CircleShape))
                            }
                            Text(statusText(f), color = p.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (!inGame && onJoin != null && f.address != null) {
                            GlassButton("Join", { onJoin(f.address!!, f.engine, f.version, f.id) }, style = GlassStyle.PRIMARY, height = 32.dp, fontSize = 11.sp)
                            Spacer(Modifier.width(6.dp))
                        }
                        GlassIconButton("chat", "Chat", { onChat(f.id) }, size = 32.dp)
                    }
                }
            }

            // Group 2: Online & In-Game
            val onlineFriends = sorted.filter { !it.hosting && it.online }
            if (onlineFriends.isNotEmpty()) {
                Eyebrow("Online Players (${onlineFriends.size})")
                onlineFriends.forEach { f ->
                    FriendRow(f, st, inGame, hosting, host, scope, toast, onChat, onJoin = null) { removing = f }
                }
            }

            // Group 3: Offline Friends
            val offlineFriends = sorted.filter { !it.hosting && !it.online }
            if (offlineFriends.isNotEmpty()) {
                Eyebrow("Offline (${offlineFriends.size})")
                offlineFriends.forEach { f ->
                    FriendRow(f, st, inGame, hosting, host, scope, toast, onChat, onJoin = null) { removing = f }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    removing?.let { f ->
        ConfirmDialog("Remove friend", "Remove ${f.name} from your friends? You can add them again anytime with their code.", "Remove", destructive = true,
            onConfirm = { scope.launch { FriendsClient.removeFriend(f.id)?.let(toast) } }, onDismiss = { removing = null })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FriendRow(
    f: Friend,
    st: FriendsClient.State,
    inGame: Boolean,
    hosting: Boolean,
    host: WorldHost.State,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
    onChat: (String) -> Unit,
    onJoin: ((String, String?, String?, String?) -> Unit)?,
    onLongClick: () -> Unit
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x22000000))
            .border(1.dp, Color(0x18FFFFFF), RoundedCornerShape(12.dp))
            .combinedClickable(onClick = { onChat(f.id) }, onLongClick = onLongClick)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(30.dp).background(Color(0x1AFFFFFF), CircleShape), contentAlignment = Alignment.Center) {
            FriendHeads.Head(f.name, 22.dp)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.name, color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(5.dp).background(if (f.online) p.success else Color(0x55FFFFFF), CircleShape))
            }
            Text(statusText(f), color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        if (hosting) {
            GlassButton("Invite", {
                scope.launch {
                    val e = FriendsClient.invite(f.id, host.address!!, host.world, "java")
                    if (e == null) { WorldHost.noteInvited(f.name); toast("Invite sent to ${f.name}") } else toast(e)
                }
            }, height = 28.dp, fontSize = 9.5.sp, icon = "send")
            Spacer(Modifier.width(6.dp))
        }
        val unread = st.inbox.unreadFrom(f.id)
        Box {
            GlassIconButton("chat", "Chat with ${f.name}", { onChat(f.id) }, size = 28.dp)
            if (unread > 0) CountDot(unread, Modifier.align(Alignment.TopEnd))
        }
        Spacer(Modifier.width(4.dp))
        val pinned = f.id in st.pinned
        GlassIconButton(if (pinned) "pin" else "pin_off", if (pinned) "Unpin" else "Pin", {
            FriendsClient.setPinned(f.id, !pinned)
            toast(if (!pinned) "Pinned — ${f.name}'s messages ring as notifications" else "Unpinned")
        }, size = 28.dp, style = if (pinned) GlassStyle.SELECTED else GlassStyle.GLASS)
    }
}

@Composable
private fun AddFriendBar(toast: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val add = {
        val c = code.trim()
        if (c.isNotEmpty() && !busy) {
            busy = true
            scope.launch {
                val e = FriendsClient.addFriend(c)
                busy = false
                if (e == null) { code = ""; toast("Friend request sent!") } else toast(e)
            }
        }
    }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x35000000))
            .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassTextField(
            code,
            { code = it.uppercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' }.take(20) },
            Modifier.weight(1f),
            placeholder = "Enter Friend Code (e.g. CS-AB12)",
            leadingIcon = "user_add",
            onDone = { add() }
        )
        Spacer(Modifier.width(8.dp))
        GlassButton(
            if (busy) "…" else "Add Friend",
            {
                pro.cslauncher.app.audio.VoiceGuide.play(pro.cslauncher.app.Services.app, pro.cslauncher.app.audio.VoiceGuide.Clip.ADD_FRIEND)
                add()
            },
            style = GlassStyle.PRIMARY,
            enabled = !busy && code.isNotBlank(),
            height = 36.dp,
            fontSize = 10.5.sp
        )
    }
}

// ==================================================================== 2. REQUESTS & INVITES

@Composable
private fun RequestsView(
    st: FriendsClient.State,
    inGame: Boolean,
    toast: (String) -> Unit,
    onJoin: ((String, String?, String?, String?) -> Unit)?
) {
    val p = LocalPalette.current
    val invites = st.openInvites
    val reqs = st.snapshot.requests
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. World Invites
        if (invites.isNotEmpty()) {
            Eyebrow("World Invites (${invites.size})")
            invites.forEach { v ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x35000000))
                        .border(1.dp, p.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(32.dp).background(Color(0x22FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                        FriendHeads.Head(v.from, 22.dp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.from, color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text(
                            (if (v.world.isNullOrEmpty()) v.address else "${v.world} • ${v.address}") +
                                if (v.engine.equals("horizon", true)) " • CS Engine" else " • Java" + (v.version?.let { " $it" } ?: ""),
                            color = p.textMuted,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (!inGame && onJoin != null) {
                        GlassButton("Join", { FriendsClient.declineInvite(v.id); onJoin(v.address, v.engine, v.version, v.fromId) }, style = GlassStyle.PRIMARY, height = 30.dp, fontSize = 10.sp)
                        Spacer(Modifier.width(6.dp))
                    }
                    GlassButton("Decline", { FriendsClient.declineInvite(v.id) }, style = GlassStyle.DANGER, height = 30.dp, fontSize = 10.sp)
                }
            }
        }

        // 2. Friend Requests
        if (reqs.isNotEmpty()) {
            Eyebrow("Friend Requests (${reqs.size})")
            reqs.forEach { q ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x25000000))
                        .border(1.dp, Color(0x20FFFFFF), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(30.dp).background(Color(0x1AFFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                        FriendHeads.Head(q.name, 20.dp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(q.name, color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        Text("Code: ${q.code}", color = p.textMuted, fontSize = 9.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    if (q.incoming) {
                        GlassButton("Accept", {
                            if (!busy) {
                                busy = true
                                scope.launch { FriendsClient.respond(q.id, true)?.let(toast); busy = false }
                            }
                        }, style = GlassStyle.PRIMARY, height = 30.dp, fontSize = 10.sp, enabled = !busy)
                        Spacer(Modifier.width(6.dp))
                        GlassButton("Decline", {
                            if (!busy) {
                                busy = true
                                scope.launch { FriendsClient.respond(q.id, false)?.let(toast); busy = false }
                            }
                        }, style = GlassStyle.DANGER, height = 30.dp, fontSize = 10.sp, enabled = !busy)
                    } else {
                        Box(Modifier.background(Color(0x18FFFFFF), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("Pending", color = p.textSecondary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (invites.isEmpty() && reqs.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AppIcon("check", size = 26.dp, tint = p.success)
                    Spacer(Modifier.height(8.dp))
                    Text("No Pending Invites or Requests", color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("When friends invite you to worlds or send friend requests, they will appear here.", color = p.textMuted, fontSize = 10.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ==================================================================== 3. WORLD HOST & LAN

@Composable
fun WorldHostView(inGame: Boolean, toast: (String) -> Unit) {
    val p = LocalPalette.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val h by WorldHost.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var cloudDialog by rememberSaveable { mutableStateOf<String?>(null) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(h.address) { if (h.address != null) flash.animateTo(0.5f, tween(700)) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // LAN discovery alone never starts a relay. Sharing requires a deliberate action.
        GlassCard(Modifier.fillMaxWidth(), strong = true) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconChip("broadcast", if (h.published) Tint.MINT else Tint.INDIGO, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("World Host", color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(when {
                        h.published -> "Your world is shared with friends"
                        h.phase == WorldHost.Phase.STARTING -> "Starting your relay…"
                        h.port > 0 -> "LAN world ready · choose an address to host"
                        else -> "Open a single-player world to LAN first"
                    }, color = p.textMuted, fontSize = 9.5.sp, lineHeight = 13.sp)
                }
                if (!h.published) GlassButton("Host World", {
                    if (!WorldHost.requestHostChoice()) toast("Open your world to LAN first")
                }, enabled = inGame && h.port > 0 && h.phase != WorldHost.Phase.STARTING,
                    style = GlassStyle.PRIMARY, height = 36.dp, fontSize = 10.sp)
            }
        }

        // Informational entry only: this does not start, sell, or promise a cloud server.
        GlassCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("24/7 World Hosting", color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("Pro access information", color = p.textMuted, fontSize = 9.5.sp)
                }
                GlassButton("24/7", { cloudDialog = "info" }, style = GlassStyle.PRIMARY, height = 32.dp, fontSize = 10.sp)
            }
        }

        // Live Radar / Broadcast Status
        when (h.phase) {
            WorldHost.Phase.PUBLISHED -> {
                GlassCard(Modifier.fillMaxWidth().border(1.dp, p.success.copy(alpha = 0.5f), CardShape)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(p.success, CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text("LIVE BROADCAST ACTIVE", color = p.success, fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 0.5.sp)
                    }
                    val addr = h.address.orEmpty()
                    Spacer(Modifier.height(8.dp))
                    CodePill(addr, { clip.setText(AnnotatedString(addr)); toast("Address copied: $addr") }, flash.value)
                    h.relayName?.let { Text("Relay: " + (if (h.activeTunnel == WorldHost.TUNNEL_CS_RELAY) "🇮🇳 " else "🌐 ") + it, color = p.textMuted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp)) }
                    h.fallbackNote?.let { Text(it, color = p.warning, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp)) }
                    if (h.activeTunnel == WorldHost.TUNNEL_CS_RELAY) {
                        Text("New addresses may take a little time to resolve. If joining fails, retry shortly.", color = p.textMuted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("${h.guestCount} Connected Guest(s)", color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    h.guests.forEach { g ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            FriendHeads.Head(g, 20.dp); Spacer(Modifier.width(6.dp))
                            Text(g, color = p.text, fontSize = 10.5.sp, modifier = Modifier.weight(1f))
                            GlassButton("Kick", { WorldHost.kick(g); toast("$g removed") }, style = GlassStyle.DANGER, height = 26.dp, fontSize = 9.sp)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassButton("Copy IP", { clip.setText(AnnotatedString(addr)); toast("Address copied") }, Modifier.weight(1f), icon = "copy", height = 32.dp, fontSize = 10.sp)
                        GlassButton("Invite All", {
                            scope.launch {
                                val e = FriendsClient.invite(null, addr, h.world, "java")
                                if (e == null) { WorldHost.noteInvitedAll(); toast("Invite sent to all friends!") } else toast(e)
                            }
                        }, Modifier.weight(1f), style = GlassStyle.PRIMARY, icon = "send", height = 32.dp, fontSize = 10.sp)
                        GlassButton("Stop", { WorldHost.stop() }, Modifier.weight(1f), style = GlassStyle.DANGER, icon = "stop", height = 32.dp, fontSize = 10.sp)
                    }
                }
            }
            WorldHost.Phase.STARTING -> {
                GlassCard(Modifier.fillMaxWidth()) {
                    StatusLine("Establishing relay tunnel connection…", p.warning)
                }
            }
            WorldHost.Phase.FAILED -> {
                GlassCard(Modifier.fillMaxWidth().border(1.dp, p.danger.copy(alpha = 0.5f), CardShape)) {
                    StatusLine(h.problem ?: "Relay tunnel failed to connect", p.danger)
                    if (h.port > 0) {
                        Spacer(Modifier.height(6.dp))
                        GlassButton("Choose & retry", { WorldHost.requestHostChoice() }, style = GlassStyle.PRIMARY, height = 30.dp, fontSize = 10.sp)
                    }
                }
            }
            WorldHost.Phase.IDLE -> {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(4.dp)) {
                        Text("How to Host a World with Friends:", color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("1. Open your single-player world to LAN.\n2. Tap the Host Your World banner or open CS menu → World Host.\n3. Choose your username or a custom subdomain, then tap Host World.",
                            color = p.textSecondary, fontSize = 10.sp, lineHeight = 14.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (h.chooseSubdomain) {
        var customMode by remember(h.chooseSubdomain) { mutableStateOf(false) }
        var custom by remember(h.chooseSubdomain) { mutableStateOf("") }
        val userLabel = remember(h.chooseSubdomain) { WorldHost.usernameSubdomain() }
        val label = if (customMode) custom else userLabel
        val valid = RelaySubdomain.valid(label)
        val token = remember(h.chooseSubdomain) { Services.friendsStore.token() }
        val usesCs = remember(h.chooseSubdomain) { Services.friendsStore.hostSettings().relayPriority == HostSettings.PRIORITY_CS_RELAY }
        val lockScope = rememberCoroutineScope()
        var lockedName by remember(h.chooseSubdomain) { mutableStateOf("") }
        var busy by remember(h.chooseSubdomain) { mutableStateOf(token != null && usesCs) }
        var lockError by remember(h.chooseSubdomain) { mutableStateOf<String?>(null) }
        LaunchedEffect(token, usesCs) {
            if (token != null && usesCs) {
                val result = runCatching { withContext(Dispatchers.IO) { CsRelaySecure.manage(token, "status") } }
                result.onSuccess { lockedName = it; if (it.isNotEmpty()) { customMode = true; custom = it } }
                    .onFailure { lockError = it.message ?: "Could not check your lock" }
                busy = false
            }
        }
        GlassDialog(onDismiss = { WorldHost.dismissHostChoice() }, title = "Choose your world address",
            widthFraction = 0.72f, icon = "link", tint = Tint.INDIGO,
            buttons = {
                GlassButton("Cancel", { WorldHost.dismissHostChoice() }, height = 34.dp)
                GlassButton("Host World", {
                    if (!WorldHost.startChosen(label)) toast("Open your world to LAN and choose a valid subdomain")
                }, enabled = valid && h.port > 0 && !busy, style = GlassStyle.PRIMARY, icon = "broadcast", height = 34.dp)
            }) {
            Text("Choose a name for your CS Relay address.", color = p.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassButton("Use username", { customMode = false }, Modifier.weight(1f),
                    style = if (!customMode) GlassStyle.PRIMARY else GlassStyle.GLASS, height = 32.dp, fontSize = 10.sp)
                GlassButton("Custom", { customMode = true }, Modifier.weight(1f),
                    style = if (customMode) GlassStyle.PRIMARY else GlassStyle.GLASS, height = 32.dp, fontSize = 10.sp)
            }
            Spacer(Modifier.height(8.dp))
            if (customMode) {
                GlassTextField(custom, { custom = it.lowercase(java.util.Locale.ROOT).take(24) },
                    Modifier.fillMaxWidth(), placeholder = "your-world", label = "Custom subdomain")
                if (!valid) Text("Use 1–24 lowercase letters, numbers or single hyphens; no dots or reserved names.",
                    color = p.warning, fontSize = 9.sp, lineHeight = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
            Text(if (usesCs) (if (valid) label else "your-name") + ".cscloud.cyou:19100" else "e4mc assigns its own address", color = p.accent,
                fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            if (usesCs) {
                Spacer(Modifier.height(7.dp))
                if (token == null) {
                    Text("Sign in to your CS account to lock a subdomain across devices.", color = p.textMuted, fontSize = 9.sp, lineHeight = 12.sp)
                } else {
                    Text(if (lockError != null) "Could not verify locked subdomain" else if (lockedName.isEmpty()) "No locked subdomain" else "Locked to your CS account: $lockedName.cscloud.cyou",
                        color = p.textSecondary, fontSize = 9.sp, lineHeight = 12.sp)
                    lockError?.let { Text(it, color = p.warning, fontSize = 9.sp, lineHeight = 12.sp) }
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassButton(if (lockedName == label) "Locked" else if (lockedName.isEmpty()) "Lock this name" else "Change lock to this name", {
                            busy = true; lockError = null
                            lockScope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { CsRelaySecure.manage(token, "lock", label) } }
                                result.onSuccess { lockedName = it }.onFailure { lockError = it.message ?: "Could not lock name" }
                                busy = false
                            }
                        }, enabled = valid && !busy && lockedName != label, height = 30.dp, fontSize = 9.sp)
                        if (lockedName.isNotEmpty()) GlassButton("Unlock", {
                            busy = true; lockError = null
                            lockScope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { CsRelaySecure.manage(token, "unlock") } }
                                result.onSuccess { lockedName = "" }.onFailure { lockError = it.message ?: "Could not unlock name" }
                                busy = false
                            }
                        }, enabled = !busy, height = 30.dp, fontSize = 9.sp)
                    }
                    Text("One lock per CS account. Changing it releases the previous name; stop hosting first.",
                        color = p.textMuted, fontSize = 9.sp, lineHeight = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            } else Text("e4mc uses its own address and does not support CS Relay locks.", color = p.textMuted, fontSize = 9.sp, lineHeight = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }

    when (cloudDialog) {
        "info" -> GlassDialog(onDismiss = { cloudDialog = null }, title = "24/7 World Hosting", icon = "info", tint = Tint.INDIGO,
            buttons = {
                GlassButton("Not now", { cloudDialog = null })
                GlassButton("Upgrade to Pro", { cloudDialog = "pro" }, style = GlassStyle.PRIMARY)
            }) {
            Text("24/7 hosting is not available yet. Usage will be limited; Pro access information will be announced when hosting is available.",
                color = p.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        "pro" -> GlassDialog(onDismiss = { cloudDialog = null }, title = "Upgrade to Pro", icon = "group", tint = Tint.INDIGO,
            buttons = {
                GlassButton("Back", { cloudDialog = "info" })
                GlassButton("Got it", { cloudDialog = null }, style = GlassStyle.PRIMARY)
            }) {
            Text("Pro access information is not available yet. 24/7 hosting is not available yet; no purchase or activation happens here.",
                color = p.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

// ==================================================================== 4. HOST SETTINGS

@Composable
private fun HostSettingsView(inGame: Boolean, toast: (String) -> Unit) {
    val p = LocalPalette.current
    var hs by remember { mutableStateOf(Services.friendsStore.hostSettings()) }
    val update: ((HostSettings) -> HostSettings) -> Unit = { f -> hs = Services.friendsStore.updateHostSettings(f); if (inGame) WorldHost.applyPolicy() }
    val live by WorldHost.state.collectAsStateWithLifecycle()
    var relay by remember { mutableStateOf(hs.relay) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GlassCard(Modifier.fillMaxWidth()) {
            Eyebrow("Access & Security")
            val accessHint = when (hs.access) {
                HostSettings.ACCESS_INVITED -> if (live.invited.isEmpty()) "Nobody invited yet; offline names can be impersonated." else "${live.invited.size} invited."
                HostSettings.ACCESS_FRIENDS -> "Matches guest names; offline names can be impersonated."
                else -> "Anyone with the address can join."
            }
            SettingRow("shield", "Access Policy", HostSettings.accessLabel(hs.access), accessHint) {
                GlassButton("Change", { update { it.copy(access = (it.access + 1) % 3) } }, height = 28.dp, fontSize = 9.5.sp)
            }

            SettingRow("group", "Player Limit", hs.xMaxPlayers.toString(), "Up to 12 players, including you.") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    GlassButton("−", { update { it.copy(maxPlayers = it.xStepMaxPlayers(-1)) } }, height = 28.dp, fontSize = 12.sp)
                    GlassButton("+", { update { it.copy(maxPlayers = it.xStepMaxPlayers(1)) } }, height = 28.dp, fontSize = 12.sp)
                }
            }

            Eyebrow("Network Relays")
            SettingRow("link", "Primary Relay", HostSettings.relayPriorityLabel(hs.relayPriority),
                if (hs.relayPriority == HostSettings.PRIORITY_CS_RELAY) "CS Relay (relay.cscloud.cyou) is active." else "e4mc distributed broker.") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    GlassButton("🇮🇳 CS Relay", { update { it.copy(relayPriority = HostSettings.PRIORITY_CS_RELAY) } },
                        style = if (hs.relayPriority == HostSettings.PRIORITY_CS_RELAY) GlassStyle.PRIMARY else GlassStyle.GLASS, height = 28.dp, fontSize = 9.sp)
                    GlassButton("e4mc", { update { it.copy(relayPriority = HostSettings.PRIORITY_E4MC) } },
                        style = if (hs.relayPriority == HostSettings.PRIORITY_E4MC) GlassStyle.PRIMARY else GlassStyle.GLASS, icon = "world", height = 28.dp, fontSize = 9.sp)
                }
            }

            Eyebrow("World appearance")
            SettingRow("edit", "Server MOTD", "Game default", "Custom description is not available in this edition.") {
                GlassButton("Upgrade to Pro", {}, enabled = false, height = 32.dp, fontSize = 9.sp)
            }
            SettingRow("image", "Server icon", "Default", "Your own server-icon.png is never replaced.") {
                GlassButton("Upgrade to Pro", {}, enabled = false, height = 32.dp, fontSize = 9.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ==================================================================== 5. ACCOUNT VIEW

@Composable
private fun AccountView(
    st: FriendsClient.State,
    inGame: Boolean,
    toast: (String) -> Unit,
    myHead: @Composable (Dp) -> Unit
) {
    val p = LocalPalette.current
    val clip = LocalClipboardManager.current
    var dialog by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!st.signedIn) {
            AccountHeroPrompt(toast)
        } else {
            val me = st.profile
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).background(Color(0x22FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                        myHead(32.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(me.displayName.ifEmpty { me.username }, color = p.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("@${me.username}", color = p.textMuted, fontSize = 10.sp)
                    }
                    CodePill("Code: ${me.code}", {
                        clip.setText(AnnotatedString(me.code))
                        toast("Friend code copied: ${me.code}")
                    })
                }

                if (!inGame) {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton("Change Password", { dialog = "password" }, Modifier.weight(1f), icon = "key", height = 34.dp, fontSize = 10.5.sp)
                        GlassButton("Sign Out", { dialog = "signout" }, Modifier.weight(1f), icon = "logout", height = 34.dp, fontSize = 10.5.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    when (dialog) {
        "password" -> PasswordDialog(toast) { dialog = null }
        "signout" -> ConfirmDialog(
            "Sign out of CS Friends?",
            "Friends will see you as offline. Your friends, chats, and code stay preserved.",
            "Sign out",
            destructive = true,
            onConfirm = { FriendsClient.signOut(); FriendHeads.invalidateMissing() },
            onDismiss = { dialog = null }
        )
    }
}

@Composable
private fun AccountHeroPrompt(toast: (String) -> Unit) {
    val p = LocalPalette.current
    var dialog by remember { mutableStateOf<String?>(null) }
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(Color(0x22FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                    AppIcon("person_check", size = 20.dp, tint = p.accent)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("CS Friends Account", color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Free cloud account for CS Launcher X & CS Launcher Plus", color = p.textMuted, fontSize = 9.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Sign in or create a free CS account to add friends with codes, chat in real-time, send world invites, and join friends' worlds with one tap.",
                color = p.textSecondary, fontSize = 10.5.sp, lineHeight = 14.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton("Sign In", { dialog = "login" }, Modifier.weight(1f), style = GlassStyle.PRIMARY, icon = "login", height = 36.dp, fontSize = 11.sp)
                GlassButton("Create Account", { dialog = "register" }, Modifier.weight(1f), icon = "user_add", height = 36.dp, fontSize = 11.sp)
            }
        }
    }
    when (dialog) {
        "login", "register" -> AccountDialog(register = dialog == "register", toast) { dialog = null }
    }
}

// (Direct chat UI moved to FriendChatScreen.kt)

// ==================================================================== INBOX NOTIFICATIONS

@Composable
private fun InboxDialog(st: FriendsClient.State, inGame: Boolean, onJoin: ((String, String?, String?, String?) -> Unit)?, onOpenChat: (String) -> Unit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    GlassDialog(onDismiss, "Notifications", widthFraction = 0.65f, icon = "bell", buttons = {
        GlassButton("Clear all", { FriendsClient.clearInbox() }, style = GlassStyle.DANGER)
        GlassButton("Mark all read", { FriendsClient.markAllRead() })
    }) {
        if (st.inbox.notes.isEmpty()) Text("No new notifications.", color = p.textMuted, fontSize = 11.sp)
        st.inbox.notes.forEach { n ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).pressable(scaleTo = 0.98f) {
                    FriendsClient.markRead(n.key)
                    if (n.kind == FriendNote.Kind.MESSAGE && n.fromId != null) onOpenChat(n.fromId!!)
                }.padding(vertical = 5.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(6.dp).background(if (n.read) Color.Transparent else p.accent, CircleShape)); Spacer(Modifier.width(6.dp))
                IconChip(when (n.kind) { FriendNote.Kind.INVITE -> "world"; FriendNote.Kind.REQUEST -> "user_add"; FriendNote.Kind.HOSTING -> "broadcast"; FriendNote.Kind.MESSAGE -> "chat"; FriendNote.Kind.INFO -> "info" }, Tint.SLATE, 24.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(n.title, color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                    Text(n.body, color = p.textSecondary, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (n.joinable && !inGame && onJoin != null) {
                    GlassButton("Join", { FriendsClient.markRead(n.key); onDismiss(); onJoin(n.address!!, n.engine, n.version, n.fromId) }, style = GlassStyle.PRIMARY, height = 26.dp, fontSize = 9.sp)
                    Spacer(Modifier.width(4.dp))
                }
                GlassIconButton("close", "Dismiss", { FriendsClient.dismiss(n.key) }, size = 24.dp)
            }
        }
    }
}

// ==================================================================== FLOATING BANNER

@Composable
fun FriendsBanner(modifier: Modifier = Modifier, inGame: Boolean, onOpen: (FriendNote) -> Unit, onJoin: ((String, String?, String?, String?) -> Unit)?) {
    val p = LocalPalette.current
    var current by remember { mutableStateOf<FriendNote?>(null) }
    LaunchedEffect(Unit) {
        FriendsClient.notes.collect { n ->
            if (n.kind == FriendNote.Kind.MESSAGE && FriendsClient.openChat == n.fromId) return@collect
            current = n; kotlinx.coroutines.delay(5_500); if (current == n) current = null
        }
    }
    AnimatedVisibility(current != null, modifier, enter = slideInVertically(tween(220)) { -it } + fadeIn(tween(180)), exit = slideOutVertically(tween(180)) { -it } + fadeOut(tween(140))) {
        var last by remember { mutableStateOf<FriendNote?>(null) }
        current?.let { last = it }
        val n = last ?: return@AnimatedVisibility
        Row(Modifier.widthIn(max = 520.dp).glass(PillShape, strong = true, elevation = 16.dp).pressable(scaleTo = 0.98f) { current = null; onOpen(n) }
            .padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).background(Color(0x1AFFFFFF), CircleShape), contentAlignment = Alignment.Center) { FriendHeads.Head(n.title, 20.dp) }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(n.title, color = p.text, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(n.body, color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (n.joinable && !inGame && onJoin != null) {
                Spacer(Modifier.width(8.dp))
                GlassButton("Join", { current = null; FriendsClient.markRead(n.key); onJoin(n.address!!, n.engine, n.version, n.fromId) }, style = GlassStyle.PRIMARY, height = 30.dp, fontSize = 10.sp)
            }
        }
    }
}

// ==================================================================== DIALOGS & HELPERS

@Composable
private fun AccountDialog(register: Boolean, toast: (String) -> Unit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    val submit = {
        val problem = when {
            !FriendsApi.validUsername(user.trim()) -> "Username: 3–16 letters, digits or _"
            !FriendsApi.validPassword(pass) -> "Password: 6–72 characters"
            else -> null
        }
        if (problem != null) error = problem
        else if (!busy) {
            busy = true; error = null
            scope.launch {
                val e = FriendsClient.account(register, user, pass, name.takeIf { register })
                busy = false
                if (e == null) { toast(if (register) "Account created — share your friend code!" else "Signed in!"); onDismiss() } else error = e
            }
        }
    }
    GlassDialog(onDismiss, if (register) "Create CS Account" else "Sign In to CS Friends", widthFraction = 0.55f, icon = if (register) "user_add" else "login", tint = Tint.GRASS, buttons = {
        GlassButton("Cancel", onDismiss)
        GlassButton(if (busy) "Please wait…" else if (register) "Create" else "Sign In", { submit() }, style = GlassStyle.PRIMARY, enabled = !busy)
    }) {
        Text("Your account works seamlessly across CS Launcher X and CS Launcher Plus.", color = p.textMuted, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
        GlassTextField(user, { user = it.take(16) }, Modifier.fillMaxWidth(), placeholder = "Username (3-16 chars)", label = "Username", leadingIcon = "head")
        Spacer(Modifier.height(8.dp))
        GlassTextField(pass, { pass = it.take(72) }, Modifier.fillMaxWidth(), placeholder = "Password (6+ chars)", label = "Password", leadingIcon = "key", secret = true, onDone = if (register) null else ({ submit() }))
        if (register) {
            Spacer(Modifier.height(8.dp))
            GlassTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), placeholder = "Display Name (optional)", label = "Display Name", leadingIcon = "edit", onDone = { submit() })
        }
        if (error != null) { Spacer(Modifier.height(8.dp)); Text(error!!, color = p.danger, fontSize = 11.sp) }
    }
}

@Composable
private fun PasswordDialog(toast: (String) -> Unit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }; var new by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    GlassDialog(onDismiss, "Change Password", widthFraction = 0.5f, icon = "key", buttons = {
        GlassButton("Cancel", onDismiss)
        GlassButton(if (busy) "Saving…" else "Update", {
            if (!FriendsApi.validPassword(new)) error = "New password: 6–72 characters"
            else if (!busy) {
                busy = true; error = null
                scope.launch {
                    val e = FriendsClient.changePassword(old, new); busy = false
                    if (e == null) { toast("Password updated successfully!"); onDismiss() } else error = e
                }
            }
        }, style = GlassStyle.PRIMARY, enabled = !busy)
    }) {
        GlassTextField(old, { old = it.take(72) }, Modifier.fillMaxWidth(), label = "Current password", secret = true)
        Spacer(Modifier.height(8.dp))
        GlassTextField(new, { new = it.take(72) }, Modifier.fillMaxWidth(), label = "New password", placeholder = "6+ characters", secret = true)
        if (error != null) { Spacer(Modifier.height(8.dp)); Text(error!!, color = p.danger, fontSize = 11.sp) }
    }
}

@Composable
private fun Eyebrow(text: String) = Text(
    text.uppercase(),
    color = LocalPalette.current.textMuted,
    fontWeight = FontWeight.Bold,
    fontSize = 9.sp,
    letterSpacing = 0.8.sp,
    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
)

@Composable
private fun SettingRow(icon: String, title: String, value: String, hint: String?, action: @Composable () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).background(Color(0x18FFFFFF), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            AppIcon(icon, size = 14.dp, tint = p.text)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 11.5.sp)
            Text(value, color = p.accent, fontWeight = FontWeight.Bold, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!hint.isNullOrEmpty()) Text(hint, color = p.textMuted, fontSize = 8.5.sp)
        }
        Spacer(Modifier.width(8.dp))
        action()
    }
}

@Composable
private fun CodePill(text: String, onClick: () -> Unit, glow: Float = 0f) {
    val p = LocalPalette.current
    Box(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(Color(0x28000000))
            .border(1.dp, p.accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .pressable(scaleTo = 0.95f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (glow > 0.02f) Box(Modifier.matchParentSize().background(p.accent.copy(alpha = 0.16f * glow), RoundedCornerShape(10.dp)))
        Text(text, color = p.accent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun StatusLine(text: String, color: Color) = Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(6.dp).background(color, CircleShape)); Spacer(Modifier.width(6.dp))
    Text(text, color = color, fontSize = 10.5.sp)
}
