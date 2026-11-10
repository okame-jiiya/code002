package com.okamejiiya.localai.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.okamejiiya.localai.domain.MemoryItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 編集ダイアログの対象。id が null なら新規追加。 */
private data class EditTarget(val id: String?, val kind: MemoryItem.Kind, val text: String)

@Composable
fun MemoryScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val mem = state.memory
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("M/d", Locale.JAPAN) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportMemory(uri)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importMemory(uri)
    }
    val candidates = mem.items.filter { !it.approved }
    val approved = mem.items.filter { it.approved }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
        item {
            Text("記憶", style = MaterialTheme.typography.headlineSmall)
            Text(
                "会話を切り替えたときや「覚える」を押したときに、AIが会話を読み返して覚えることを書き出します。" +
                    "覚えたことは次の会話から指示文に添えて使います。すべて端末内にだけ保存されます。",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.size(8.dp))
            SwitchRow("記憶を使う", "オフにすると覚えず、使いもしません", mem.enabled, vm::setMemoryEnabled)
            SwitchRow(
                "候補を自動で承認",
                "オフなら、AIが見つけた事柄は下の「候補」で確認してから使います",
                mem.autoApprove,
                vm::setAutoApprove,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }

        if (candidates.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("候補（${candidates.size}件）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = vm::approveAllMemory) { Text("すべて承認") }
                }
            }
            items(candidates, key = { it.id }) { item ->
                MemoryCard(
                    item,
                    highlight = true,
                    actions = {
                        TextButton(onClick = { vm.approveMemory(item.id) }) { Text("承認") }
                        TextButton(onClick = { editing = EditTarget(item.id, item.kind, item.text) }) { Text("直す") }
                        TextButton(onClick = { vm.deleteMemory(item.id) }) { Text("捨てる") }
                    },
                )
            }
        }

        MemoryItem.Kind.entries.forEach { kind ->
            val list = approved.filter { it.kind == kind }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                    Text(kind.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { editing = EditTarget(null, kind, "") }) { Text("＋ 追加") }
                }
                if (list.isEmpty()) {
                    Text(
                        if (kind == MemoryItem.Kind.PROFILE) "例: 仕事は○○、趣味は△△、使っているパソコンは…" else "例: 結論から短く、専門用語はそのままでよい",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(list, key = { it.id }) { item ->
                MemoryCard(
                    item,
                    highlight = false,
                    actions = {
                        TextButton(onClick = { editing = EditTarget(item.id, item.kind, item.text) }) { Text("直す") }
                        TextButton(onClick = { vm.deleteMemory(item.id) }) { Text("忘れる") }
                    },
                )
            }
        }

        item {
            Text("会話の要約（${mem.summaries.size}件）", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp))
            Text("新しい会話の最初の質問に近い要約を、最大3件まで思い出して使います。",
                style = MaterialTheme.typography.bodySmall)
        }
        items(mem.summaries, key = { "s:" + it.sessionId }) { s ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("${fmt.format(Date(s.updatedAt))}　${s.title}", fontWeight = FontWeight.Bold)
                    Text(s.summary, style = MaterialTheme.typography.bodySmall)
                    if (s.keywords.isNotEmpty()) {
                        Text(s.keywords.joinToString("・"), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row {
                        TextButton(onClick = { vm.openChat(s.sessionId) }) { Text("会話を開く") }
                        TextButton(onClick = { vm.deleteSummary(s.sessionId) }) { Text("忘れる") }
                    }
                }
            }
        }

        item {
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("バックアップ", style = MaterialTheme.typography.titleMedium)
            Text("機種変更のときは書き出したファイルを新しいスマホで読み込んでください。",
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                OutlinedButton(onClick = { exporter.launch("local-ai-memory.json") }) { Text("書き出す") }
                OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "*/*")) }) { Text("読み込む") }
            }
            TextButton(onClick = { confirmClear = true }) {
                Text("記憶をすべて消す", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.size(24.dp))
        }
    }

    editing?.let { target ->
        EditDialog(
            target,
            onDismiss = { editing = null },
            onSave = { kind, text ->
                if (target.id == null) vm.addMemory(kind, text) else vm.editMemoryText(target.id, text)
                editing = null
            },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("記憶をすべて消しますか？") },
            text = { Text("プロフィール・好み・要約がすべて消えます。会話の履歴は残ります。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearMemory()
                    confirmClear = false
                }) { Text("消す") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("やめる") } },
        )
    }
}

@Composable
private fun SwitchRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(note, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun MemoryCard(item: MemoryItem, highlight: Boolean, actions: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = if (highlight) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp)) {
            Text(item.text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (highlight) item.kind.label + "・" else "") + if (item.auto) "会話から" else "手入力",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                actions()
            }
        }
    }
}

@Composable
private fun EditDialog(target: EditTarget, onDismiss: () -> Unit, onSave: (MemoryItem.Kind, String) -> Unit) {
    var text by remember { mutableStateOf(target.text) }
    var kind by remember { mutableStateOf(target.kind) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (target.id == null) "覚えることを追加" else "記憶を直す") },
        text = {
            Column {
                if (target.id == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MemoryItem.Kind.entries.forEach { k ->
                            FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label) })
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(kind, text) }, enabled = text.isNotBlank()) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("やめる") } },
    )
}
