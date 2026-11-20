package com.okamejiiya.localai.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.okamejiiya.localai.domain.Format
import com.okamejiiya.localai.domain.ModelSpec

@Composable
fun ModelsScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    var showUrl by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ModelSpec?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModel(uri)
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        item {
            Text("AIモデル", style = MaterialTheme.typography.headlineSmall)
            Text(
                "使うモデルを1つ選びます。モデルはスマホ内に保存され、会話は通信なしで処理されます。" +
                    "空き容量: ${Format.bytes(state.freeBytes)}",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showUrl = true }) { Text("URLから追加") }
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("ファイルを取り込む") }
            }
            Spacer(Modifier.size(12.dp))
        }
        items(state.models, key = { it.spec.id }) { row ->
            ModelCard(
                row = row,
                active = row.spec.id == state.settings.activeModelId,
                onDownload = { vm.download(row.spec) },
                onCancel = { vm.cancelDownload(row.spec) },
                onUse = { vm.useModel(row.spec) },
                onDelete = { confirmDelete = row.spec },
            )
            Spacer(Modifier.size(10.dp))
        }
        item {
            Text(
                "モデルは Hugging Face（litert-community など）で公開されている LiteRT-LM 形式（.litertlm）に対応しています。" +
                    "各モデルのライセンスに従って使ってください。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showUrl) AddUrlDialog(onDismiss = { showUrl = false }, onAdd = vm::addModelUrl)
    confirmDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("${spec.displayName} を削除しますか？") },
            text = { Text("モデルのファイル（${Format.bytes(spec.sizeBytes)}）を端末から消します。会話の履歴は残ります。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteModel(spec)
                    confirmDelete = null
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("やめる") } },
        )
    }
}

@Composable
private fun ModelCard(
    row: ModelRow,
    active: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
) {
    val spec = row.spec
    Card(
        colors = if (active) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(spec.displayName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (active) Text("使用中", style = MaterialTheme.typography.labelMedium)
            }
            Text(spec.description, style = MaterialTheme.typography.bodySmall)
            val tags = buildList {
                add(Format.bytes(if (row.sizeOnDisk > 0) row.sizeOnDisk else spec.sizeBytes))
                if (spec.minRamGb > 0) add("RAM ${spec.minRamGb}GB〜")
                add(
                    listOfNotNull("文章", "画像".takeIf { spec.supportsImage }, "音声".takeIf { spec.supportsAudio })
                        .joinToString("・"),
                )
                if (spec.supportsThinking) add("思考モード")
                if (spec.license.isNotEmpty()) add(spec.license)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { AssistChip(onClick = {}, label = { Text(it, style = MaterialTheme.typography.labelSmall) }) }
            }

            val dl = row.download
            when {
                row.importing != null -> {
                    Text("取り込み中… ${Format.bytes(row.importing)}", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                dl != null && !dl.failed -> {
                    val pct = Format.percent(dl.downloadedBytes, dl.totalBytes)
                    Text(
                        buildString {
                            append("ダウンロード中 ")
                            append(Format.bytes(dl.downloadedBytes))
                            append(" / ")
                            append(Format.bytes(dl.totalBytes))
                            if (pct != null) append("（$pct%）")
                            if (dl.reason.isNotEmpty()) append("・${dl.reason}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (pct != null) {
                        LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = onCancel) { Text("中止") }
                }
                row.installed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!active) Button(onClick = onUse) { Text("これを使う") }
                    OutlinedButton(onClick = onDelete) { Text("削除") }
                }
                else -> {
                    if (dl?.failed == true) {
                        Text(dl.reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (spec.url.isNotEmpty()) Button(onClick = onDownload) { Text("ダウンロード") }
                        if (!spec.builtIn) OutlinedButton(onClick = onDelete) { Text("一覧から外す") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddUrlDialog(onDismiss: () -> Unit, onAdd: (String) -> String?) {
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("URLからモデルを追加") },
        text = {
            Column {
                Text(
                    "Hugging Face などの .litertlm ファイルのURLを貼り付けてください。" +
                        "ログインが必要なモデルには対応していません。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        error = null
                    },
                    placeholder = { Text("https://huggingface.co/…/model.litertlm") },
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val e = onAdd(url)
                if (e == null) onDismiss() else error = e
            }) { Text("追加してダウンロード") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("やめる") } },
    )
}
