package com.example.messaggi

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.database.ContentObserver
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

val IosBlue = Color(0xFF007AFF)
val IosGreen = Color(0xFF34C759)
val IosGray = Color(0xFF8E8E93)
val BubbleGray = Color(0xFFE9E9EB)
val HeaderGray = Color(0xFFF7F7F7)
val Sep = Color(0xFFD8D8DC)

sealed class Screen(val depth: Int)
object ListS : Screen(0)
object NewS : Screen(1)
data class ChatS(val threadId: Long, val address: String, val name: String) : Screen(2)

@Composable
fun App(granted: Int) {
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
            val t = tween<IntOffset>(320)
            val spec = if (fwd) slideInHorizontally(t) { it } togetherWith slideOutHorizontally(t) { -it / 4 }
            else slideInHorizontally(t) { -it / 4 } togetherWith slideOutHorizontally(t) { it }
            spec.targetContentZIndex = targetState.depth.toFloat()
            spec
        },
        label = "nav"
    ) { s ->
        when (s) {
            ListS -> ListScreen(convs, { c -> screen = ChatS(c.threadId, c.address, c.name) }, { screen = NewS })
            NewS -> NewScreen(contacts, sources, { screen = ListS }) { name, num ->
                scope.launch {
                    val t = withContext(Dispatchers.IO) { Repo.threadFor(ctx, num) }
                    screen = ChatS(t, num, name)
                }
            }
            is ChatS -> ChatScreen(s, msgs, { screen = ListS }) { text ->
                scope.launch(Dispatchers.IO) { Repo.send(ctx, s.address, text) }
            }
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
        Icon(Icons.Filled.Mic, null, tint = IosGray, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun ListScreen(convs: List<Conv>, onOpen: (Conv) -> Unit, onNew: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val shown = if (q.isBlank()) convs else convs.filter { it.name.contains(q, true) || it.snippet.contains(q, true) }
    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding()) {
        Text("Edit", color = IosBlue, fontSize = 17.sp, modifier = Modifier.padding(start = 16.dp, top = 14.dp))
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Messages", fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            RoundBtn(Color(0xFFEDEDF0), IosBlue, Icons.Filled.MoreHoriz) {}
            Spacer(Modifier.width(12.dp))
            RoundBtn(IosBlue, Color.White, Icons.Filled.EditNote, onNew)
        }
        SearchBar(q, { q = it })
        HorizontalDivider(color = Sep, thickness = 0.5.dp)
        LazyColumn(Modifier.weight(1f).navigationBarsPadding()) {
            items(shown, key = { it.threadId }) { c ->
                Column(Modifier.fillMaxWidth().clickable { onOpen(c) }) {
                    Row(Modifier.fillMaxWidth().padding(end = 12.dp)) {
                        Box(Modifier.width(20.dp).height(72.dp), contentAlignment = Alignment.Center) {
                            if (c.unread) Box(Modifier.size(10.dp).clip(CircleShape).background(IosBlue))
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
    }
}

@Composable
fun ChatScreen(chat: ChatS, msgs: List<Msg>, onBack: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val state = rememberLazyListState()
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) state.scrollToItem(msgs.size - 1) }
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Column(Modifier.fillMaxWidth().background(HeaderGray)) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.fillMaxWidth().height(86.dp)) {
                Icon(Icons.Filled.ChevronLeft, null, tint = IosBlue,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp).size(40.dp).clickable(onClick = onBack))
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(chat.name, 48.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(chat.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                        Icon(Icons.Filled.ChevronRight, null, tint = Color(0xFFC4C4C7), modifier = Modifier.size(14.dp))
                    }
                }
                Icon(Icons.Filled.Videocam, null, tint = IosBlue,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp).size(30.dp))
            }
            HorizontalDivider(color = Sep, thickness = 0.5.dp)
        }
        val lastMine = msgs.indexOfLast { it.mine }
        LazyColumn(state = state, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            itemsIndexed(msgs) { i, m ->
                val gap = if (i > 0 && msgs[i - 1].mine != m.mine) 7.dp else 1.dp
                Column(Modifier.fillMaxWidth().padding(top = gap), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                    Box(
                        Modifier.widthIn(max = 290.dp).clip(RoundedCornerShape(18.dp))
                            .background(if (m.mine) IosGreen else BubbleGray).padding(horizontal = 12.dp, vertical = 7.dp)
                    ) { Text(m.body, color = if (m.mine) Color.White else Color.Black, fontSize = 17.sp) }
                    if (m.mine && i == lastMine && i == msgs.lastIndex)
                        Text("Delivered", color = IosGray, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, end = 4.dp))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(Color.White)
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Icon(Icons.Filled.CameraAlt, null, tint = IosGray, modifier = Modifier.padding(bottom = 3.dp).size(30.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.padding(bottom = 4.dp).size(28.dp).clip(CircleShape).background(IosGray), contentAlignment = Alignment.Center) {
                Text("A", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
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
                if (text.isBlank()) Icon(Icons.Filled.Mic, null, tint = IosGray, modifier = Modifier.padding(3.dp).size(26.dp))
                else Box(
                    Modifier.size(28.dp).clip(CircleShape).background(IosGreen)
                        .clickable { onSend(text.trim()); text = "" },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.ArrowUpward, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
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
