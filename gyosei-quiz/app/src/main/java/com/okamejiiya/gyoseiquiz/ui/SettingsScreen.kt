package com.okamejiiya.gyoseiquiz.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.okamejiiya.gyoseiquiz.AppViewModel
import com.okamejiiya.gyoseiquiz.UiState

private const val SAMPLE = """{
  "source": "令和○年度 本試験 問○（自分用メモ）",
  "questions": [
    {
      "id": "my-001",
      "subject": "行政法",
      "topic": "行政手続法",
      "stem": "問題文",
      "choices": ["肢1", "肢2", "肢3", "肢4", "肢5"],
      "answer": 3,
      "explanation": "解説",
      "choiceNotes": ["肢1の解説", "", "", "", ""],
      "sources": ["行政手続法5条"],
      "revision": {
        "kind": "法改正",
        "law": "○○法改正",
        "effective": "2026-04-01",
        "summary": "何が変わったか",
        "beforeAnswer": 2
      }
    }
  ]
}"""

@Composable
fun SettingsScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            message = runCatching {
                context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            }.fold(onSuccess = { vm.importQuestions(it) }, onFailure = { "ファイルを読めませんでした: ${it.message}" })
        }
    }
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }

    message?.let {
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("学習記録を消しますか？") },
            text = { Text("正答率・誤答の記録・ブックマークがすべて消えます。元に戻せません。") },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetProgress() }) { Text("消す") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("やめる") } },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("取り込んだ問題を消しますか？") },
            text = { Text("取り込んだ${state.importedCount}問を削除します（学習記録は残ります）。") },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearImported() }) { Text("消す") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("やめる") } },
        )
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("収録問題について", style = MaterialTheme.typography.titleMedium)
        Text(
            "収録問題は、本試験で繰り返し問われる論点を、条文・判例（著作権の対象外）を根拠にして作ったオリジナル問題です。" +
                "本試験の問題文そのものではありません。各問に根拠条文・判例を付け、法改正や判例変更で扱いが変わった問題には" +
                "施行日と改正前の正答を表示します。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "公式の過去問題（行政書士試験研究センターが公表）は著作物のため収録していません。公式サイトで確認し、" +
                "自分用に問題を作った場合は下の「問題ファイルを取り込む」から追加できます。",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(onClick = { open("https://gyosei-shiken.or.jp/") }, modifier = Modifier.fillMaxWidth()) {
            Text("行政書士試験研究センター（公式）を開く")
        }
        OutlinedButton(onClick = { open("https://laws.e-gov.go.jp/") }, modifier = Modifier.fillMaxWidth()) {
            Text("e-Gov 法令検索で条文を確認する")
        }
        HorizontalDivider()
        Text("問題の追加", style = MaterialTheme.typography.titleMedium)
        Text("取り込み済み: ${state.importedCount}問（同じ id の問題は取り込んだほうで置き換わります）")
        Button(onClick = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, modifier = Modifier.fillMaxWidth()) {
            Text("問題ファイル（JSON）を取り込む")
        }
        if (state.importedCount > 0) {
            OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) { Text("取り込んだ問題を削除") }
        }
        Text("ファイルの書き方（answer と beforeAnswer は 1〜5 の肢番号、revision は省略可）。肢は出題のたびに並べ替えて表示し、解説中の「肢N」も表示上の番号に置き換えます。組合せ問題など順番を変えたくない問題には \"fixedOrder\": true を付けてください。", style = MaterialTheme.typography.bodySmall)
        Card(Modifier.fillMaxWidth()) {
            Text(SAMPLE, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        }
        HorizontalDivider()
        Text("学習記録", style = MaterialTheme.typography.titleMedium)
        Text("記録はこの端末の中だけに保存されます（通信はしません）。", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) { Text("学習記録をすべて消す") }
    }
}
