package pro.cslauncher.app.friends

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pro.cslauncher.app.hosting.WorldHost
import pro.cslauncher.app.ui.screens.DlPhase
import pro.cslauncher.app.ui.screens.FlowProgress
import pro.cslauncher.app.ui.theme.*
import pro.cslauncher.core.friends.ChatMessage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Mobile-first liquid-glass direct chat view with grouped bubble tails, spring message entrances,
 * swipe-right & double-tap quick replies, animated world invites, quick starters, and jump-to-latest pill.
 */
@Composable
internal fun FriendChatView(
    friendId: String,
    st: FriendsClient.State,
    inGame: Boolean,
    toast: (String) -> Unit,
    onJoin: ((String, String?, String?, String?) -> Unit)?
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val msgs = remember(st.snapshot.messages, friendId) { st.conversation(friendId) }
    val friend = st.snapshot.friend(friendId)
    val hostState by WorldHost.state.collectAsStateWithLifecycle()
    val myId = st.profile.id
    val list = rememberLazyListState()
    var text by rememberSaveable(friendId) { mutableStateOf("") }
    var replyTo by remember(friendId) { mutableStateOf<ChatMessage?>(null) }
    var menuFor by remember { mutableStateOf<ChatMessage?>(null) }
    var photo by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var sendingPhoto by remember { mutableStateOf(false) }

    val showJumpBottom by remember { derivedStateOf { list.canScrollForward && msgs.size > 4 } }

    LaunchedEffect(msgs.size) {
        if (msgs.isNotEmpty()) {
            list.animateScrollToItem(msgs.size - 1)
            FriendsClient.markConversationRead(friendId)
        }
    }

    fun sendText(raw: String = text) {
        val clean = raw.trim()
        if (clean.isEmpty()) return
        val reply = replyTo?.id
        if (raw == text) text = ""
        replyTo = null
        scope.launch { FriendsClient.send(friendId, clean, reply)?.let(toast) }
    }

    fun sendPhoto(upload: suspend () -> String) {
        if (sendingPhoto) return
        sendingPhoto = true
        val caption = text.trim()
        val reply = replyTo?.id
        scope.launch {
            try {
                val url = upload()
                text = ""
                replyTo = null
                FriendsClient.send(friendId, caption, reply, url)?.let(toast)
            } catch (e: Exception) {
                toast(e.message ?: "The photo could not be sent")
            }
            sendingPhoto = false
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) sendPhoto { ChatMedia.upload(ctx, uri) }
    }
    val replyAuthor: (String?) -> String = { id ->
        when (id) {
            null -> ""
            myId -> "You"
            else -> st.snapshot.friend(id)?.name ?: friend?.name ?: ""
        }
    }

    Box(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (msgs.isEmpty()) {
                    EmptyChatStarters(
                        friendName = friend?.name ?: "your friend",
                        reduceMotion = reduce,
                        onQuickSend = { msg -> sendText(msg) },
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = list,
                        contentPadding = PaddingValues(top = 6.dp, bottom = 10.dp)
                    ) {
                        itemsIndexed(msgs, key = { _, m -> m.id }) { idx, m ->
                            val prev = msgs.getOrNull(idx - 1)
                            val next = msgs.getOrNull(idx + 1)
                            val showDay = prev == null || !sameDay(prev.at, m.at)
                            val mine = m.mine(myId)
                            val groupedWithPrev = prev != null && !showDay && prev.mine(myId) == mine && !prev.isInvite && !m.isInvite
                            val groupedWithNext = next != null && sameDay(m.at, next.at) && next.mine(myId) == mine && !next.isInvite && !m.isInvite

                            Column(
                                Modifier.fillMaxWidth()
                                    .animateItem(fadeInSpec = tween(200), placementSpec = spring(0.8f, 440f))
                                    .padding(top = if (groupedWithPrev) 2.dp else 8.dp)
                            ) {
                                if (showDay) {
                                    DayDividerPill(dayLabel(m.at))
                                    Spacer(Modifier.height(6.dp))
                                }

                                ChatBubbleItem(
                                    message = m,
                                    mine = mine,
                                    groupedPrev = groupedWithPrev,
                                    groupedNext = groupedWithNext,
                                    st = st,
                                    inGame = inGame,
                                    reduceMotion = reduce,
                                    replyAuthor = replyAuthor,
                                    onReply = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        replyTo = m
                                    },
                                    onOpenMenu = { menuFor = m },
                                    onJumpReply = { targetId ->
                                        val i = msgs.indexOfFirst { it.id == targetId }
                                        if (i >= 0) scope.launch { list.animateScrollToItem(i) }
                                    },
                                    onOpenPhoto = { photo = it },
                                    onJoin = onJoin
                                )
                            }
                        }
                    }
                }

                // Floating Jump-to-Latest Pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = showJumpBottom,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 8.dp),
                    enter = fadeIn(tween(180)) + scaleIn(spring(0.75f, 460f), initialScale = 0.8f) + slideInVertically { it / 2 },
                    exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.85f)
                ) {
                    Row(
                        Modifier.glass(PillShape, strong = true, elevation = 10.dp)
                            .border(1.dp, p.accent.copy(alpha = 0.45f), PillShape)
                            .pressable(scaleTo = 0.92f) {
                                scope.launch { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.size - 1) }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcon("arrow_right", size = 13.dp, tint = p.accent, modifier = Modifier.graphicsLayer { rotationZ = 90f })
                        Spacer(Modifier.width(4.dp))
                        Text("Latest", color = p.text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Uploading photo indicator
            AnimatedVisibility(
                visible = sendingPhoto,
                enter = expandVertically(spring(0.8f, 440f)) + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 5.dp)
                        .glass(RoundedCornerShape(12.dp), fill = p.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcon("image", size = 13.dp, tint = p.accent)
                    Spacer(Modifier.width(8.dp))
                    Text("Uploading photo…", color = p.text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(10.dp))
                    FlowProgress(null, DlPhase.ACTIVE, Modifier.weight(1f), height = 4.dp)
                }
            }

            // Animated Reply Strip
            AnimatedVisibility(
                visible = replyTo != null,
                enter = expandVertically(spring(0.78f, 460f)) + fadeIn(tween(160)) + slideInVertically { it / 3 },
                exit = shrinkVertically(tween(140)) + fadeOut(tween(120))
            ) {
                val r = replyTo
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 5.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x28140D17))
                        .border(1.dp, p.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.width(3.dp).height(24.dp).clip(PillShape).background(p.accent))
                    Spacer(Modifier.width(8.dp))
                    AppIcon("reply", size = 13.dp, tint = p.accent)
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Replying to " + (if (r?.mine(myId) == true) "yourself" else friend?.name ?: ""),
                            color = p.accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            r?.body?.takeIf { it.isNotEmpty() } ?: "Photo",
                            color = p.textSecondary,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    GlassIconButton("close", "Cancel reply", { replyTo = null }, size = 24.dp)
                }
            }

            // Liquid-Glass Animated Composer Bar
            ChatComposerBar(
                text = text,
                onTextChange = { text = it.take(1000) },
                sendingPhoto = sendingPhoto,
                canQuickInvite = inGame && hostState.published && !hostState.address.isNullOrBlank(),
                reduceMotion = reduce,
                onAttach = { picking = true },
                onQuickInvite = {
                    val addr = hostState.address ?: return@ChatComposerBar
                    scope.launch {
                        val err = FriendsClient.invite(friendId, addr, hostState.world, "java")
                        if (err == null) toast("World invite sent!") else toast(err)
                    }
                },
                onSend = { sendText() }
            )
        }
    }

    menuFor?.let { m ->
        GlassDialog({ menuFor = null }, "Message Actions", widthFraction = 0.46f, icon = "chat") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassButton("Reply", { replyTo = m; menuFor = null }, Modifier.fillMaxWidth(), style = GlassStyle.PRIMARY, icon = "reply")
                if (m.hasText) GlassButton("Copy Text", { clip.setText(AnnotatedString(m.body)); toast("Copied"); menuFor = null }, Modifier.fillMaxWidth(), icon = "copy")
                m.image?.let { url ->
                    GlassButton("Save Photo", {
                        menuFor = null
                        scope.launch { toast(runCatching { "Saved to " + ChatMedia.save(ctx, url) }.getOrElse { "Could not save photo" }) }
                    }, Modifier.fillMaxWidth(), icon = "download")
                }
            }
        }
    }

    photo?.let { url ->
        GlassDialog({ photo = null }, "Photo", widthFraction = 0.8f, icon = "image", buttons = {
            GlassButton("Save Photo", {
                scope.launch { toast(runCatching { "Saved to " + ChatMedia.save(ctx, url) }.getOrElse { "Could not save" }) }
            }, icon = "download")
        }) {
            val img by produceState(ChatMedia.peek(url), url) { if (value == null) value = ChatMedia.load(url) }
            img?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit) }
                ?: Text("Loading photo…", color = p.textMuted)
        }
    }

    if (picking) {
        AttachDialog(
            onDismiss = { picking = false },
            onGallery = {
                picking = false
                runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    .onFailure { Toast.makeText(ctx, "No photo picker on this phone", Toast.LENGTH_SHORT).show() }
            },
            onShot = { f -> picking = false; sendPhoto { ChatMedia.upload(f) } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubbleItem(
    message: ChatMessage,
    mine: Boolean,
    groupedPrev: Boolean,
    groupedNext: Boolean,
    st: FriendsClient.State,
    inGame: Boolean,
    reduceMotion: Boolean,
    replyAuthor: (String?) -> String,
    onReply: () -> Unit,
    onOpenMenu: () -> Unit,
    onJumpReply: (String) -> Unit,
    onOpenPhoto: (String) -> Unit,
    onJoin: ((String, String?, String?, String?) -> Unit)?
) {
    val p = LocalPalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val enter = remember(message.id) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(message.id, reduceMotion) {
        if (reduceMotion) enter.snapTo(1f)
        else enter.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 460f))
    }

    val dragX = remember(message.id) { Animatable(0f) }
    val swipeTriggerPx = with(density) { 44.dp.toPx() }
    val swipeMaxPx = with(density) { 64.dp.toPx() }
    var triggeredSwipe by remember { mutableStateOf(false) }

    val cornerTop = if (groupedPrev) 6.dp else 18.dp
    val cornerBot = if (groupedNext) 6.dp else 18.dp
    val bubbleShape = if (mine) {
        RoundedCornerShape(topStart = 18.dp, topEnd = cornerTop, bottomEnd = cornerBot, bottomStart = 18.dp)
    } else {
        RoundedCornerShape(topStart = cornerTop, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = cornerBot)
    }

    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                val e = enter.value.coerceIn(0f, 1.04f)
                alpha = e.coerceIn(0f, 1f)
                val sc = 0.92f + 0.08f * e
                scaleX = sc
                scaleY = sc
                translationY = (1f - e) * 14f
            }
            .pointerInput(message.id) {
                detectHorizontalDragGestures(
                    onDragStart = { triggeredSwipe = false },
                    onDragEnd = {
                        if (dragX.value >= swipeTriggerPx) onReply()
                        scope.launch { dragX.animateTo(0f, spring(0.62f, 520f)) }
                    },
                    onDragCancel = {
                        scope.launch { dragX.animateTo(0f, spring(0.62f, 520f)) }
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (dragX.value + dragAmount * 0.78f).coerceIn(0f, swipeMaxPx)
                        if (!triggeredSwipe && next >= swipeTriggerPx) {
                            triggeredSwipe = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        scope.launch { dragX.snapTo(next) }
                    }
                )
            },
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        val swipeFraction = (dragX.value / swipeTriggerPx).coerceIn(0f, 1f)
        if (swipeFraction > 0.04f) {
            Box(
                Modifier.align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(28.dp)
                    .graphicsLayer {
                        alpha = swipeFraction
                        val sc = 0.6f + 0.45f * swipeFraction
                        scaleX = sc
                        scaleY = sc
                    }
                    .clip(CircleShape)
                    .background(p.accent.copy(alpha = 0.25f * swipeFraction))
                    .border(1.dp, p.accent.copy(alpha = 0.7f * swipeFraction), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                AppIcon("reply", size = 14.dp, tint = p.accent)
            }
        }

        Column(
            Modifier.offset { IntOffset(dragX.value.roundToInt(), 0) }
                .widthIn(min = 56.dp, max = 420.dp)
                .fillMaxWidth(0.76f)
                .wrapContentWidth(if (mine) Alignment.End else Alignment.Start)
                .clip(bubbleShape)
                .background(
                    if (mine) Brush.linearGradient(listOf(p.accent.copy(alpha = 0.26f), p.accent.copy(alpha = 0.14f)))
                    else Brush.linearGradient(listOf(Color(0x421A111B), Color(0x30100912)))
                )
                .border(
                    1.dp,
                    if (mine) p.accent.copy(alpha = 0.42f) else Color(0x22FFFFFF),
                    bubbleShape
                )
                .combinedClickable(
                    onClick = {},
                    onDoubleClick = onReply,
                    onLongClick = onOpenMenu
                )
                .padding(horizontal = 11.dp, vertical = 7.dp)
        ) {
            if (message.replyTo != null) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0x32000000))
                        .pressable(scaleTo = 0.98f) { onJumpReply(message.replyTo!!) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.width(2.5.dp).height(20.dp).clip(PillShape).background(p.accent))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(replyAuthor(message.replyFrom), color = p.accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(message.replyBody?.takeIf { it.isNotEmpty() } ?: "Photo", color = p.textSecondary, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(5.dp))
            }

            message.image?.let { url ->
                ChatImage(url, Modifier.padding(bottom = if (message.hasText) 5.dp else 2.dp)) { onOpenPhoto(url) }
            }

            if (message.isInvite) {
                WorldInviteBubbleCard(message, mine, st, inGame, reduceMotion, onJoin)
            } else if (message.hasText) {
                Text(message.body, color = Color.White, fontSize = 11.5.sp, lineHeight = 16.sp)
            }

            Row(
                Modifier.align(Alignment.End).padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(clockTime(message.at), color = p.textMuted, fontSize = 8.sp)
                if (mine) {
                    AppIcon("check", size = 9.dp, tint = p.accent.copy(alpha = 0.85f))
                }
            }
        }
    }
}

@Composable
private fun WorldInviteBubbleCard(
    m: ChatMessage,
    mine: Boolean,
    st: FriendsClient.State,
    inGame: Boolean,
    reduceMotion: Boolean,
    onJoin: ((String, String?, String?, String?) -> Unit)?
) {
    val p = LocalPalette.current
    val world = m.inviteWorld?.takeIf { it.isNotEmpty() } ?: "Multiplayer World"
    val engine = if (m.inviteEngine.equals("horizon", true)) "CS Engine" else "Java" + (m.inviteVersion?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "")
    val inviter = if (mine) null else st.snapshot.friend(m.from)
    val live = m.inviteLive(System.currentTimeMillis()) || (inviter != null && inviter.hosting && m.inviteAddress == inviter.address)
    val pulse = if (live && !reduceMotion) {
        rememberInfiniteTransition(label = "invPulse").animateFloat(0.45f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a").value
    } else 1f

    Column(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(Color(0x38000000))
            .border(1.dp, if (live) p.success.copy(alpha = 0.5f * pulse) else Color(0x1CFFFFFF), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background((if (live) p.success else p.textMuted).copy(alpha = pulse)))
            Text(
                if (live) "LIVE WORLD INVITE" else "WORLD INVITE · EXPIRED",
                color = if (live) p.success else p.textMuted,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.6.sp
            )
        }
        Text(
            if (mine) "Invited to $world" else "Join $world",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(engine, color = p.textSecondary, fontSize = 9.5.sp)
        if (!mine && live && !inGame && onJoin != null && !m.inviteAddress.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            GlassButton(
                "Join World Now",
                { onJoin(m.inviteAddress!!, m.inviteEngine ?: "java", m.inviteVersion, m.from) },
                style = GlassStyle.PRIMARY,
                icon = "world",
                height = 30.dp,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun EmptyChatStarters(
    friendName: String,
    reduceMotion: Boolean,
    onQuickSend: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalPalette.current
    val bobY = if (reduceMotion) 0f else rememberInfiniteTransition(label = "chatEmptyBob")
        .animateFloat(-4f, 4f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob").value
    val starters = remember { listOf("Hey! Wanna play?", "Join my world!", "Which version?", "On my way!") }

    GlassCard(modifier.widthIn(max = 460.dp), padding = 14.dp, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(46.dp)
                    .graphicsLayer { translationY = bobY }
                    .clip(CircleShape)
                    .background(p.accent.copy(alpha = 0.18f))
                    .border(1.dp, p.accent.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                FriendHeads.Head(friendName, 28.dp)
            }
            Text("Start chatting with $friendName", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("Tap any quick message below or write your own, or swipe right on any message to reply fast.",
                color = p.textSecondary, fontSize = 10.sp, lineHeight = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                starters.forEach { line ->
                    GlassButton(line, { onQuickSend(line) }, style = GlassStyle.GLASS, height = 30.dp, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun DayDividerPill(label: String) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.clip(PillShape)
                .background(Color(0x45100912))
                .border(1.dp, Color(0x1EFFFFFF), PillShape)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(label, color = p.textMuted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ChatComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    sendingPhoto: Boolean,
    canQuickInvite: Boolean,
    reduceMotion: Boolean,
    onAttach: () -> Unit,
    onQuickInvite: () -> Unit,
    onSend: () -> Unit
) {
    val p = LocalPalette.current
    val ready = text.isNotBlank()
    val sendPulse by animateFloatAsState(
        if (ready) 1f else 0.9f,
        if (reduceMotion) snap() else spring(0.55f, 480f),
        label = "sendScale"
    )
    val borderColor = lerp(Color(0x22FFFFFF), p.accent.copy(alpha = 0.65f), if (ready) 1f else 0f)

    Row(
        Modifier.fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0x44140D17))
            .border(1.dp, borderColor, RoundedCornerShape(20.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassIconButton("image", "Attach photo", onAttach, size = 34.dp, enabled = !sendingPhoto)
        if (canQuickInvite) {
            Spacer(Modifier.width(5.dp))
            GlassIconButton("world", "Invite to world", onQuickInvite, style = GlassStyle.SELECTED, size = 34.dp)
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            GlassTextField(text, onTextChange, Modifier.fillMaxWidth(), placeholder = "Message… (double-tap / swipe to reply)", onDone = onSend)
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size(36.dp)
                .graphicsLayer {
                    scaleX = sendPulse
                    scaleY = sendPulse
                    rotationZ = if (ready) -10f else 0f
                }
                .drawBehind {
                    if (ready) drawCircle(p.accent.copy(alpha = 0.28f), radius = size.minDimension * 0.65f)
                }
        ) {
            GlassIconButton(
                "send",
                "Send",
                onSend,
                style = if (ready) GlassStyle.PRIMARY else GlassStyle.GLASS,
                size = 36.dp,
                enabled = ready
            )
        }
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    if (a <= 0L || b <= 0L) return true
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

private fun dayLabel(ms: Long): String {
    if (ms <= 0L) return "Recent"
    val now = System.currentTimeMillis()
    if (sameDay(ms, now)) return "Today"
    if (sameDay(ms, now - 86_400_000L)) return "Yesterday"
    return SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ms))
}

private fun clockTime(ms: Long): String =
    if (ms <= 0) "" else SimpleDateFormat(if (System.currentTimeMillis() - ms < 86_400_000L) "HH:mm" else "d MMM HH:mm", Locale.getDefault()).format(Date(ms))

@Composable
private fun ChatImage(url: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val img by produceState<ImageBitmap?>(ChatMedia.peek(url), url) { if (value == null) value = ChatMedia.load(url) }
    val shape = RoundedCornerShape(12.dp)
    val b = img
    if (b != null) Image(b, "Photo", modifier.widthIn(max = 240.dp).heightIn(max = 180.dp).clip(shape).pressable(scaleTo = 0.98f, onClick = onClick), contentScale = ContentScale.Crop)
    else Box(modifier.size(150.dp, 100.dp).clip(shape).background(Color(0x26000000)), contentAlignment = Alignment.Center) { AppIcon("image", size = 20.dp, tint = LocalPalette.current.textMuted) }
}

@Composable
private fun AttachDialog(onDismiss: () -> Unit, onGallery: () -> Unit, onShot: (File) -> Unit) {
    val shots by produceState<List<File>?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ChatMedia.screenshots(60) } }
    GlassDialog(onDismiss, "Send Photo", widthFraction = 0.75f, icon = "image", scroll = false, buttons = { GlassButton("From Gallery", onGallery, style = GlassStyle.PRIMARY, icon = "folder") }) {
        val list = shots
        when {
            list == null -> Text("Scanning for screenshots…", color = LocalPalette.current.textMuted)
            list.isEmpty() -> Text("No in-game screenshots yet. Choose from gallery instead.", color = LocalPalette.current.textMuted, fontSize = 11.sp)
            else -> {
                Text("Recent Game Screenshots", color = LocalPalette.current.textMuted, fontSize = 10.sp)
                Spacer(Modifier.height(6.dp))
                LazyVerticalGrid(GridCells.Adaptive(90.dp), Modifier.heightIn(max = 240.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(list, key = { it.absolutePath }) { f ->
                        val thumb by produceState<ImageBitmap?>(null, f) { value = ChatMedia.thumbnail(f, 160) }
                        Box(Modifier.aspectRatio(16f / 10f).clip(RoundedCornerShape(10.dp)).background(Color(0x26000000)).pressable(scaleTo = 0.96f) { onShot(f) }) {
                            thumb?.let { Image(it, f.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                    }
                }
            }
        }
    }
}
