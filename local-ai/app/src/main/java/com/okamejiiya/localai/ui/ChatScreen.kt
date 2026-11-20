package com.okamejiiya.localai.ui

import androidx.compose.foundation.background
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.okamejiiya.localai.domain.LinkText
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.content.Intent
import android.net.Uri
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.okamejiiya.localai.domain.ChatMessage
import com.okamejiiya.localai.domain.Format
import com.okamejiiya.localai.domain.Role
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    state: UiState,
    vm: MainViewModel,
    onOpenModels: () -> Unit,
    contentPadding: PaddingValues,
) {
    var showHistory by remember { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.toggleVoice() else vm.toast("マイクの許可がないと音声で話せません")
    }
    val onMic = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.toggleVoice()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // 音声認識の部品を先に作っておき、マイクを押してからの待ちを短くする
    LaunchedEffect(state.settings.cloudRecognition) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.warmUpVoice()
        }
    }

    Column(Modifier.fillMaxSize().padding(contentPadding).consumeWindowInsets(contentPadding).imePadding()) {
        // 上部: 会話名・モデルの状態・履歴/新規
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    state.current?.title ?: "新しい会話",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (state.learning) "会話から覚えています…" else engineLabel(state.engine),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.learning) {
                TextButton(onClick = { vm.cancelLearning() }) { Text("やめる") }
            } else if (state.memory.enabled) {
                TextButton(
                    onClick = { vm.learnNow() },
                    enabled = state.current != null && !state.generating && !state.learning &&
                        state.engine is EngineState.Ready,
                ) { Text("覚える") }
            }
            TextButton(onClick = { showHistory = true }) { Text("履歴") }
            TextButton(onClick = { vm.newChat() }, enabled = !state.generating) { Text("新規") }
        }
        HorizontalDivider()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val e = state.engine) {
                EngineState.NoModel -> NoModelCard(onOpenModels)
                is EngineState.Failed -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("モデルを読み込めませんでした", fontWeight = FontWeight.Bold)
                    Text(e.message, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.size(12.dp))
                    Button(onClick = { vm.ensureLoaded() }) { Text("もう一度読み込む") }
                    Text("設定で「CPU」を選ぶと動く場合があります", style = MaterialTheme.typography.bodySmall)
                }
                else -> MessageList(state, onRate = vm::rate, photoUri = vm::photoUri)
            }
            if (state.engine is EngineState.Loading) {
                Column(
                    Modifier.align(Alignment.Center).background(
                        MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp),
                    ).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.size(8.dp))
                    Text("${(state.engine as EngineState.Loading).modelName} を読み込み中…")
                    Text("初回は10秒ほどかかります", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // 予定の登録の確認
        state.pendingEvent?.let {
            Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("この予定をカレンダーに登録しますか？", style = MaterialTheme.typography.labelMedium)
                    Text(state.pendingEventText, fontWeight = FontWeight.Bold)
                    if (it.description.isNotBlank()) Text(it.description, style = MaterialTheme.typography.bodySmall)
                    Row {
                        Button(onClick = { vm.confirmEvent() }) { Text("登録") }
                        Spacer(Modifier.size(8.dp))
                        TextButton(onClick = { vm.cancelEvent() }) { Text("やめる") }
                    }
                    if (state.voiceActive) {
                        Text("「はい」「やめて」と声でも答えられます", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // 音声会話中の表示
        if (state.voiceActive) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when {
                        state.listening && !state.micReady && state.heard.isEmpty() -> "🎙 準備中…"
                        state.listening -> "🎙 どうぞ… " + state.heard
                        state.generating -> "考えています…"
                        state.speaking -> "🔊 話しています"
                        else -> "音声会話中"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { vm.stopVoice() }) { Text("終了") }
            }
        } else if (state.speaking) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🔊 読み上げ中", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { vm.stopSpeaking() }) { Text("止める") }
            }
        }

        // 入力欄
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f).heightIn(max = 160.dp),
                placeholder = { Text("メッセージ（端末の中だけで処理されます）") },
            )
            Spacer(Modifier.size(8.dp))
            if (input.isBlank() && !state.generating) {
                FilledIconButton(
                    onClick = onMic,
                    enabled = state.engine is EngineState.Ready && !state.learning,
                ) {
                    Text(if (state.voiceActive) "■" else "🎙")
                }
                Spacer(Modifier.size(4.dp))
            }
            if (state.generating) {
                FilledIconButton(onClick = { vm.stop() }) {
                    Icon(Icons.Filled.Close, contentDescription = "停止")
                }
            } else {
                FilledIconButton(
                    onClick = {
                        vm.send(input)
                        input = ""
                    },
                    enabled = input.isNotBlank() && state.engine is EngineState.Ready,
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "送信")
                }
            }
        }
    }

    if (showHistory) HistoryDialog(state, vm, onDismiss = { showHistory = false })
}

private fun engineLabel(e: EngineState) = when (e) {
    EngineState.NoModel -> "モデル未選択"
    EngineState.Idle -> "待機中"
    is EngineState.Loading -> "読み込み中: ${e.modelName}"
    is EngineState.Ready -> "${e.modelName}（${e.backend}）・オフライン"
    is EngineState.Failed -> "読み込み失敗"
}

@Composable
private fun NoModelCard(onOpenModels: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("まずモデルを入れましょう", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.size(8.dp))
                Text(
                    "このアプリはAIモデルをスマホに保存して、通信なしで動かします。" +
                        "「モデル」タブで Gemma 4 E4B（約3.7GB）をダウンロードしてください。Wi-Fi をおすすめします。",
                )
                Spacer(Modifier.size(12.dp))
                Button(onClick = onOpenModels) { Text("モデルを選ぶ") }
            }
        }
    }
}

@Composable
private fun MessageList(state: UiState, onRate: (Int, Int) -> Unit, photoUri: (Long) -> Uri) {
    val messages = state.current?.messages.orEmpty()
    val listState = rememberLazyListState()
    val count = messages.size + if (state.generating) 1 else 0
    LaunchedEffect(count, state.partial.length / 80) {
        if (count > 0) listState.animateScrollToItem(count - 1)
    }
    if (count == 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("何でも聞いてください", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(12.dp)) {
        itemsIndexed(messages) { i, m -> Bubble(m, photoUri, onRate = { v -> onRate(i, v) }) }
        if (state.generating) {
            item {
                Bubble(
                    ChatMessage(Role.MODEL, state.partial.ifEmpty { "考えています…" }, thought = state.partialThought),
                    photoUri,
                    live = true,
                    status = state.toolStatus,
                )
            }
        }
    }
}

@Composable
private fun Bubble(
    m: ChatMessage,
    photoUri: (Long) -> Uri,
    live: Boolean = false,
    status: String = "",
    onRate: ((Int) -> Unit)? = null,
) {
    val mine = m.role == Role.USER
    var showThought by remember { mutableStateOf(live) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            Modifier.widthIn(max = 320.dp)
                .background(
                    when {
                        m.error -> MaterialTheme.colorScheme.errorContainer
                        mine -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    RoundedCornerShape(14.dp),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (m.thought.isNotBlank()) {
                Text(
                    if (showThought) "▼ 考えた過程" else "▶ 考えた過程",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { showThought = !showThought },
                )
                if (showThought) {
                    Text(m.thought, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(6.dp))
                }
            }
            if (live && status.isNotEmpty()) {
                Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            SelectionContainer { Text(linked(m.text)) }
            if (m.photos.isNotEmpty()) PhotoStrip(m.photos, photoUri)
            if (!mine && !live && !m.error) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Format.speed(m.charsPerSecond), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
                    if (onRate != null) {
                        Spacer(Modifier.size(8.dp))
                        RateButton("👍", selected = m.rating == 1) { onRate(1) }
                        RateButton("👎", selected = m.rating == -1) { onRate(-1) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryDialog(state: UiState, vm: MainViewModel, onDismiss: () -> Unit) {
    val fmt = remember { SimpleDateFormat("M/d HH:mm", Locale.JAPAN) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
        title = { Text("会話の履歴") },
        text = {
            if (state.sessions.isEmpty()) {
                Text("まだ会話がありません")
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(state.sessions, key = { it.id }) { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                vm.openChat(s.id)
                                onDismiss()
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (s.id == state.current?.id) FontWeight.Bold else FontWeight.Normal)
                                Text("${fmt.format(Date(s.updatedAt))}・${s.messages.size}件",
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { confirmDelete = s.id }) { Text("削除") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
    )
    confirmDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("この会話を削除しますか？") },
            text = { Text("端末から完全に消え、元に戻せません。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteChat(id)
                    confirmDelete = null
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("やめる") } },
        )
    }
}

/** 応答の評価ボタン。評価は「話し方の好み」を覚える手がかりになる。 */
@Composable
private fun RateButton(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else androidx.compose.ui.graphics.Color.Transparent,
                RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** AI が見つけた写真の一覧。押すと写真アプリなどで開く。 */
@Composable
private fun PhotoStrip(ids: List<Long>, photoUri: (Long) -> Uri) {
    val context = LocalContext.current
    LazyRow(
        Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(ids, key = { it }) { id ->
            val uri = photoUri(id)
            val bitmap by produceState<ImageBitmap?>(null, uri) {
                value = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.loadThumbnail(uri, Size(256, 256), null).asImageBitmap() }.getOrNull()
                }
            }
            Box(
                Modifier.size(96.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable {
                        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        runCatching { context.startActivity(intent) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val b = bitmap
                if (b != null) {
                    Image(b, contentDescription = "見つかった写真", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Text("🖼", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** 文中の URL をタップでブラウザが開くリンクにする。 */
@Composable
private fun linked(text: String): AnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    return remember(text, color) {
        val ranges = LinkText.find(text)
        if (ranges.isEmpty()) return@remember AnnotatedString(text)
        buildAnnotatedString {
            append(text)
            val style = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
            ranges.forEach { r ->
                addLink(LinkAnnotation.Url(text.substring(r), style), r.first, r.last + 1)
            }
        }
    }
}
