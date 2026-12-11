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
                        androidx.compose.animation.AnimatedVisibility(visible = text.isBlank(), enter = fadeIn(), exit = fadeOut()) {
                            Icon(Icons.Filled.Mic, null, tint = IosGray, modifier = Modifier.size(26.dp).clickable {
                                try {
                                    dictate.launch(
                                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    )
                                } catch (e: Exception) { toast(ctx, "Dettatura non disponibile") }
                            })
                        }
                        androidx.compose.animation.AnimatedVisibility(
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

