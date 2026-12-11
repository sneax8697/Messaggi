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
