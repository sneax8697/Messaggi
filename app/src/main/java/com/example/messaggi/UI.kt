package com.example.messaggi

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

val IosBlue = Color(0xFF007AFF)
val IosGreen = Color(0xFF34C759)
val IosGray = Color(0xFF8E8E93)
val IosRed = Color(0xFFFF3B30)
val BubbleGray = Color(0xFFE9E9EB)
val HeaderGray = Color(0xFFF7F7F7)
val Sep = Color(0xFFD8D8DC)

sealed class Screen(val depth: Int)
object ListS : Screen(0)
object NewS : Screen(1)
data class ChatS(val threadId: Long, val address: String, val name: String) : Screen(2)

fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

fun openMeet(ctx: Context) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://meet.google.com/new")))
    } catch (e: Exception) { toast(ctx, "Impossibile aprire Google Meet") }
}

fun openContact(ctx: Context, address: String) {
    try {
        val i = Intent(ContactsContract.Intents.SHOW_OR_CREATE_CONTACT, Uri.fromParts("tel", address, null))
        i.putExtra(ContactsContract.Intents.EXTRA_FORCE_CREATE, false)
        ctx.startActivity(i)
    } catch (e: Exception) { toast(ctx, "Impossibile aprire il contatto") }
}

@Composable
fun App(granted: Int, onAskRole: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<Screen>(ListS) }
    var tick by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { tick++ }
        }
        ctx.contentResolver.registerContentObserver(Uri.parse("content://sms"), true, obs)
        onDispose { ctx.contentResolver.unregisterContentObserver(obs) }
    }

    val isDefault = remember(granted, tick) { Repo.isDefault(ctx) }
    val sims = remember(granted) { Repo.sims(ctx) }
    val convs by produceState(emptyList<Conv>(), tick, granted) {
        value = withContext(Dispatchers.IO) { Repo.conversations(ctx) }
    }
    val inNew = screen is NewS
    val contacts by produceState(emptyList<PContact>(), inNew, granted) {
        if (inNew) value = withContext(Dispatchers.IO) { Repo.contacts(ctx) }
    }
    val sources = remember(contacts) { Repo.sources(ctx, contacts) }
    val cur = screen
    val msgs by produceState(emptyList<Msg>(), cur, tick) {
        if (cur is ChatS) value = withContext(Dispatchers.IO) {
            Repo.markRead(ctx, cur.threadId)
            Repo.messages(ctx, cur.threadId)
        }
    }

    BackHandler(enabled = screen !is ListS) { screen = ListS }

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val fwd = targetState.depth > initialState.depth
            val t = tween<IntOffset>(350, easing = FastOutSlowInEasing)
            val spec = if (fwd) slideInHorizontally(t) { it } togetherWith slideOutHorizontally(t) { -it / 4 }
            else slideInHorizontally(t) { -it / 4 } togetherWith slideOutHorizontally(t) { it }
            spec.targetContentZIndex = targetState.depth.toFloat()
            spec
        },
        label = "nav"
    ) { s ->
        when (s) {
            ListS -> ListScreen(
                convs, isDefault, onAskRole,
                { c -> screen = ChatS(c.threadId, c.address, c.name) },
                { screen = NewS },
                { ids -> scope.launch(Dispatchers.IO) { ids.forEach { Repo.deleteThread(ctx, it) } } },
                { scope.launch(Dispatchers.IO) { Repo.markAllRead(ctx) } }
            )
            NewS -> NewScreen(contacts, sources, { screen = ListS }) { name, num ->
                scope.launch {
                    val t = withContext(Dispatchers.IO) { Repo.threadFor(ctx, num) }
                    screen = ChatS(t, num, name)
                }
            }
            is ChatS -> ChatScreen(
                s, msgs, sims, { screen = ListS },
                { text, subId ->
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { Repo.send(ctx, s.address, text, subId) }
                        if (err == "NODEFAULT") {
                            toast(ctx, "Imposta l'app come SMS predefinita per vedere i messaggi inviati")
                            onAskRole()
                        } else if (err != null) toast(ctx, "Invio non riuscito: $err")
                    }
                },
                { id -> scope.launch(Dispatchers.IO) { Repo.deleteMsg(ctx, id) } }
            )
        }
    }
}

fun fmtTime(ms: Long): String {
    fun sod(c: Calendar): Long {
        val x = c.clone() as Calendar
        x.set(Calendar.HOUR_OF_DAY, 0); x.set(Calendar.MINUTE, 0); x.set(Calendar.SECOND, 0); x.set(Calendar.MILLISECOND, 0)
        return x.timeInMillis
    }
    val d = Calendar.getInstance().apply { timeInMillis = ms }
    val diff = Math.round((sod(Calendar.getInstance()) - sod(d)) / 86400000.0).toInt()
    return when {
        diff <= 0 -> SimpleDateFormat("h:mm a", Locale.US).format(Date(ms))
        diff == 1 -> "Yesterday"
        diff < 7 -> SimpleDateFormat("EEEE", Locale.US).format(Date(ms))
        else -> SimpleDateFormat("dd/MM/yy", Locale.US).format(Date(ms))
    }
}

@Composable
fun Avatar(name: String, size: Dp) {
    val letters = name.split(" ").filter { it.isNotBlank() && it[0].isLetter() }
        .take(2).map { it[0].uppercaseChar() }.joinToString("")
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0xFFA5ABB8), Color(0xFF858993)))),
        contentAlignment = Alignment.Center
    ) {
        if (letters.isEmpty()) Icon(Icons.Filled.Person, null, tint = Color.White, modifier = Modifier.size(size * 0.65f))
        else Text(letters, color = Color.White, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun RoundBtn(bg: Color, tint: Color, icon: ImageVector, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint)
    }
}

@Composable
fun SearchBar(q: String, onChange: (String) -> Unit, hint: String = "Search") {
    val ctx = LocalContext.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (t != null) onChange(t)
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height(38.dp)
            .clip(RoundedCornerShape(10.dp)).background(Color(0xFFEEEEF0)).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Search, null, tint = IosGray, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            if (q.isEmpty()) Text(hint, color = IosGray, fontSize = 17.sp)
            BasicTextField(q, onChange, singleLine = true, textStyle = TextStyle(fontSize = 17.sp), modifier = Modifier.fillMaxWidth())
        }
        Icon(Icons.Filled.Mic, null, tint = IosGray, modifier = Modifier.size(22.dp).clickable {
            try {
                voice.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                )
            } catch (e: Exception) { toast(ctx, "Dettatura non disponibile") }
        })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListScreen(
    convs: List<Conv>, isDefault: Boolean, onAskRole: () -> Unit,
    onOpen: (Conv) -> Unit, onNew: () -> Unit,
    onDelete: (Set<Long>) -> Unit, onReadAll: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var menu by remember { mutableStateOf(false) }
    var onlyUnread by remember { mutableStateOf(false) }
    val shown = convs.filter {
        (!onlyUnread || it.unread) && (q.isBlank() || it.name.contains(q, true) || it.snippet.contains(q, true))
    }
    val gutter by animateDpAsState(if (editing) 44.dp else 20.dp, tween(250), label = "gutter")

    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding()) {
        Text(
            if (editing) "Done" else "Edit", color = IosBlue, fontSize = 17.sp,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp).clickable { editing = !editing; selected = emptySet() }
        )
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Messages", fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box {
                RoundBtn(Color(0xFFEDEDF0), IosBlue, Icons.Filled.MoreHoriz) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Read All") }, onClick = { onReadAll(); menu = false })
                    DropdownMenuItem(
                        text = { Text(if (onlyUnread) "Show All" else "Unread Only") },
                        onClick = { onlyUnread = !onlyUnread; menu = false }
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            RoundBtn(IosBlue, Color.White, Icons.Filled.EditNote, onNew)
        }
        if (!isDefault) Text(
            "Tap here to set this app as your default SMS app", color = Color.White, fontSize = 14.sp,
            modifier = Modifier.padding(top = 8.dp).fillMaxWidth().background(IosBlue).clickable(onClick = onAskRole).padding(10.dp)
        )
        SearchBar(q, { q = it })
        HorizontalDivider(color = Sep, thickness = 0.5.dp)
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.threadId }) { c ->
                val sel = c.threadId in selected
                Column(
                    Modifier.fillMaxWidth().animateItemPlacement().clickable {
                        if (editing) selected = if (sel) selected - c.threadId else selected + c.threadId
                        else onOpen(c)
                    }
                ) {
                    Row(Modifier.fillMaxWidth().padding(end = 12.dp)) {
                        Box(Modifier.width(gutter).height(72.dp), contentAlignment = Alignment.Center) {
                            if (editing) Icon(
                                if (sel) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                                tint = if (sel) IosBlue else IosGray, modifier = Modifier.size(26.dp)
                            )
                            else if (c.unread) Box(Modifier.size(10.dp).clip(CircleShape).background(IosBlue))
                        }
                        Box(Modifier.padding(vertical = 8.dp)) { Avatar(c.name, 56.dp) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(c.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(fmtTime(c.date), color = IosGray, fontSize = 15.sp)
                                Icon(Icons.Filled.ChevronRight, null, tint = Color(0xFFC4C4C7), modifier = Modifier.size(20.dp))
                            }
                            Text(c.snippet, color = IosGray, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 86.dp), color = Sep, thickness = 0.5.dp)
                }
            }
        }
        if (editing) {
            HorizontalDivider(color = Sep, thickness = 0.5.dp)
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
                Text(
                    "Delete", fontSize = 17.sp, color = if (selected.isEmpty()) IosGray else IosRed,
                    modifier = Modifier.clickable(enabled = selected.isNotEmpty()) {
                        onDelete(selected); editing = false; selected = emptySet()
                    }
                )
            }
        }
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

@Composable
fun Appear(animate: Boolean, mine: Boolean, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(!animate) }
    LaunchedEffect(Unit) { shown = true }
    val p by animateFloatAsState(if (shown) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 350f), label = "appear")
    Box(
        Modifier.graphicsLayer {
            val s = 0.5f + 0.5f * p
            scaleX = s
            scaleY = s
            alpha = p.coerceIn(0f, 1f)
            transformOrigin = TransformOrigin(if (mine) 1f else 0f, 1f)
            translationY = (1f - p) * 40f
        }
    ) { content() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    chat: ChatS, msgs: List<Msg>, sims: List<Pair<Int, Int>>,
    onBack: () -> Unit, onSend: (String, Int?) -> Unit, onDelete: (Long) -> Unit
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var simSel by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<Long?>(null) }
    var baseline by remember { mutableIntStateOf(-1) }
    val curSize by rememberUpdatedState(msgs.size)
    LaunchedEffect(Unit) { delay(500); baseline = curSize }
    var first by remember { mutableStateOf(true) }
    val state = rememberLazyListState()
    LaunchedEffect(msgs.size) {
        if (msgs.isNotEmpty()) {
            if (first) { state.scrollToItem(msgs.size - 1); first = false }
            else state.animateScrollToItem(msgs.size - 1)
        }
    }
    val dictate = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (t != null) text = if (text.isBlank()) t else "$text $t"
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Column(Modifier.fillMaxWidth().background(HeaderGray)) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.fillMaxWidth().height(86.dp)) {
                Icon(Icons.Filled.ChevronLeft, null, tint = IosBlue,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp).size(40.dp).clickable(onClick = onBack))
                Column(
                    Modifier.align(Alignment.Center).clickable { openContact(ctx, chat.address) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Avatar(chat.name, 48.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(chat.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                        Icon(Icons.Filled.ChevronRight, null, tint = Color(0xFFC4C4C7), modifier = Modifier.size(14.dp))
                    }
                }
                Icon(Icons.Filled.Videocam, null, tint = IosBlue,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp).size(30.dp).clickable { openMeet(ctx) })
            }
            HorizontalDivider(color = Sep, thickness = 0.5.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
                itemsIndexed(msgs, key = { _, m -> m.id }) { i, m ->
                    val gap = if (i > 0 && msgs[i - 1].mine != m.mine) 7.dp else 1.dp
                    val last = i == msgs.lastIndex
                    Column(
                        Modifier.fillMaxWidth().padding(top = gap).animateItemPlacement(),
                        horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start
                    ) {
                        Appear(baseline in 0..i, m.mine) {
                            Box {
                                Box(
                                    Modifier.widthIn(max = 290.dp).clip(RoundedCornerShape(18.dp))
                                        .background(if (m.mine) IosGreen else BubbleGray)
                                        .combinedClickable(onClick = {}, onLongClick = { menuFor = m.id })
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) { Text(m.body, color = if (m.mine) Color.White else Color.Black, fontSize = 17.sp) }
                                DropdownMenu(expanded = menuFor == m.id, onDismissRequest = { menuFor = null }) {
                                    DropdownMenuItem(text = { Text("Copy") }, onClick = {
                                        clipboard.setText(AnnotatedString(m.body)); menuFor = null
                                    })
                                    DropdownMenuItem(text = { Text("Delete") }, onClick = { onDelete(m.id); menuFor = null })
                                }
                            }
                        }
                        if (m.mine && (m.type == 5 || last)) {
                            val st = when (m.type) { 4, 6 -> "Sending…"; 5 -> "Not Delivered"; else -> "Sent" }
                            Text(st, color = if (m.type == 5) IosRed else IosGray, fontSize = 12.sp,
                                modifier = Modifier.padding(top = 3.dp, end = 4.dp))
                        }
                    }
                }
            }
            Box(
                Modifier.align(Alignment.CenterStart).fillMaxHeight().width(20.dp).pointerInput(Unit) {
                    var acc = 0f
                    detectHorizontalDragGestures(
                        onDragEnd = { if (acc > 120f) onBack(); acc = 0f },
                        onDragCancel = { acc = 0f }
                    ) { _, d -> acc += d }
                }
            )
        }
        Column(
            Modifier.fillMaxWidth().background(Color.White)
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
        ) {
            if (sims.size > 1) Text(
                "Send with SIM ${sims[simSel % sims.size].first} · tap to change", color = IosBlue, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().clickable { simSel = (simSel + 1) % sims.size }
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                Icon(Icons.Filled.CameraAlt, null, tint = IosGray,
                    modifier = Modifier.padding(bottom = 3.dp).size(30.dp)
                        .clickable { toast(ctx, "Le foto (MMS) non sono ancora supportate") })
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.padding(bottom = 4.dp).size(28.dp).clip(CircleShape).background(IosGray)
                        .clickable { toast(ctx, "Non ancora disponibile") },
                    contentAlignment = Alignment.Center
                ) { Text("A", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                Spacer(Modifier.width(10.dp))
                Row(
                    Modifier.weight(1f).heightIn(min = 36.dp)
                        .border(0.8.dp, Color(0xFFC8C8CC), RoundedCornerShape(19.dp))
                        .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 3.dp)) {
                        if (text.isEmpty()) Text("Text Message", color = Color(0xFFB0B0B5), fontSize = 17.sp)
                        BasicTextField(text, { text = it }, maxLines = 5, textStyle = TextStyle(fontSize = 17.sp), modifier = Modifier.fillMaxWidth())
                    }
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        AnimatedVisibility(visible = text.isBlank(), enter = fadeIn(), exit = fadeOut()) {
                            Icon(Icons.Filled.Mic, null, tint = IosGray, modifier = Modifier.size(26.dp).clickable {
                                try {
                                    dictate.launch(
                                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    )
                                } catch (e: Exception) { toast(ctx, "Dettatura non disponibile") }
                            })
                        }
                        AnimatedVisibility(
                            visible = text.isNotBlank(),
                            enter = scaleIn(spring(dampingRatio = 0.55f)) + fadeIn(),
                            exit = scaleOut() + fadeOut()
                        ) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(IosGreen).clickable {
                                    val sub = if (sims.isEmpty()) null else sims[simSel % sims.size].second
                                    onSend(text.trim(), sub); text = ""
                                },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Filled.ArrowUpward, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NewScreen(
    contacts: List<PContact>, sources: List<Src>,
    onCancel: () -> Unit, onPick: (String, String) -> Unit
) {
    var q by remember { mutableStateOf("") }
    var src by remember { mutableStateOf("all") }
    val numberLike = q.count { it.isDigit() } >= 3 && q.all { it.isDigit() || it in "+ -()" }
    var list = contacts.filter {
        (src == "all" || it.srcKey == src) &&
            (q.isBlank() || it.name.contains(q, true) || it.number.contains(q))
    }
    if (src == "all") list = list.distinctBy { it.name.lowercase() + Repo.digits(it.number) }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Column(Modifier.fillMaxWidth().background(HeaderGray)) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.fillMaxWidth().height(52.dp)) {
                Text("Cancel", color = IosBlue, fontSize = 17.sp,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp).clickable(onClick = onCancel))
                Text("New Message", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
            }
            HorizontalDivider(color = Sep, thickness = 0.5.dp)
        }
        SearchBar(q, { q = it }, "To: name or number")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sources) { s ->
                val sel = s.key == src
                Text(
                    s.label, fontSize = 15.sp, color = if (sel) Color.White else Color.Black,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp))
                        .background(if (sel) IosBlue else Color(0xFFEEEEF0))
                        .clickable { src = s.key }.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = Sep, thickness = 0.5.dp)
        LazyColumn(Modifier.weight(1f).navigationBarsPadding()) {
            if (numberLike) item {
                Text("Send to $q", color = IosBlue, fontSize = 17.sp,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(q.trim(), q.trim()) }.padding(16.dp))
            }
            items(list) { c ->
                Row(Modifier.fillMaxWidth().clickable { onPick(c.name, c.number) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.name, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(c.name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.number, fontSize = 14.sp, color = IosGray)
                    }
                }
            }
        }
    }
}
