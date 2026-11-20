package com.okamejiiya.localai.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.dp
import com.okamejiiya.localai.data.AppSettings
import com.okamejiiya.localai.data.BackendChoice
import com.okamejiiya.localai.domain.Format
import com.okamejiiya.localai.domain.ModelCatalog
import com.okamejiiya.localai.domain.SearchProvider
import android.os.Build
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val s = state.settings
    var prompt by remember(s.systemPrompt) { mutableStateOf(s.systemPrompt) }
    var temp by remember(s.temperature) { mutableStateOf(s.temperature) }
    var tokens by remember(s.maxTokens) { mutableStateOf(s.maxTokens) }
    var rate by remember(s.speechRate) { mutableStateOf(s.speechRate) }
    val context = LocalContext.current
    fun calendarGranted() = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR).all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var calGranted by remember { mutableStateOf(calendarGranted()) }
    val calPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        calGranted = calendarGranted()
        vm.onPermissionsChanged()
        if (!calGranted) vm.toast("カレンダーの許可がないと予定を扱えません")
    }

    var braveKey by remember(s.braveApiKey) { mutableStateOf(s.braveApiKey) }
    var homeArea by remember(s.homeArea) { mutableStateOf(s.homeArea) }
    val photo = state.photo
    val photoPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onPermissionsChanged()
        if (it.values.none { ok -> ok }) vm.toast("写真の許可がないと写真を探せません")
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("設定", style = MaterialTheme.typography.headlineSmall)

        Text("計算に使う部品", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BackendChoice.entries.forEach { b ->
                FilterChip(
                    selected = s.backend == b,
                    onClick = { vm.updateSettings(s.copy(backend = b)) },
                    label = { Text(b.label) },
                )
            }
        }
        Text(
            "GPUで読み込めない場合は自動でCPUに切り替えます。",
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider()

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("思考モード", style = MaterialTheme.typography.titleSmall)
                Text("考えてから答えます。難しい質問に強くなる代わりに遅くなります（Gemma 4 のみ）。",
                    style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = s.thinking, onCheckedChange = { vm.updateSettings(s.copy(thinking = it)) })
        }
        HorizontalDivider()

        Text("答え方の自由さ: ${String.format(Locale.US, "%.1f", temp)}", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = temp,
            onValueChange = { temp = (it * 10).roundToInt() / 10f },
            onValueChangeFinished = { vm.updateSettings(s.copy(temperature = temp)) },
            valueRange = 0f..1.5f,
        )
        Text("低いほど毎回同じような堅い答え、高いほど多様な答えになります。", style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()

        Text(
            "一度に扱える長さ: " + if (tokens == 0) "モデルの既定値" else "$tokens トークン",
            style = MaterialTheme.typography.titleSmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 4096, 8192, 16384, 32000).forEach { n ->
                FilterChip(
                    selected = tokens == n,
                    onClick = {
                        tokens = n
                        vm.updateSettings(s.copy(maxTokens = n))
                    },
                    label = { Text(if (n == 0) "既定" else "${n / 1000}K") },
                )
            }
        }
        Text("長くすると過去の会話を多く覚えていられますが、メモリを多く使い読み込みも遅くなります。",
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()

        Text("音声", style = MaterialTheme.typography.titleMedium)
        Text(
            if (vm.onDeviceRecognition) "音声認識: 端末内（オフライン）で処理します" else
                "音声認識: 端末内の日本語認識が見つかりません。Google の音声入力を使います（通信する場合があります）。" +
                    "端末の設定 → システム → 言語 → 音声入力 で日本語のオフライン音声をダウンロードすると端末内で処理できます。",
            style = MaterialTheme.typography.bodySmall,
        )
        SettingSwitch("ハンズフリー", "話し終わったら自動でまた聞き取ります。「終了」で止まります", s.handsFree) {
            vm.updateSettings(s.copy(handsFree = it))
        }
        SettingSwitch("文字で聞いたときも読み上げる", "オフなら、マイクで話したときだけ声で答えます", s.speakAllReplies) {
            vm.updateSettings(s.copy(speakAllReplies = it))
        }
        SettingSwitch(
            "高精度の音声認識（通信あり）",
            "オンにすると Google の音声認識を使います。精度は上がりますが、声がGoogleに送られます。" +
                "オフなら端末内で認識します" + if (vm.onDeviceRecognition) "" else "（この端末では端末内の日本語認識が見つからないため、オフでも通信します）",
            s.cloudRecognition,
        ) { vm.updateSettings(s.copy(cloudRecognition = it)) }
        Text("読み上げの速さ: ${String.format(Locale.US, "%.1f", rate)}倍", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = rate,
            onValueChange = { rate = (it * 10).roundToInt() / 10f },
            onValueChangeFinished = { vm.updateSettings(s.copy(speechRate = rate)) },
            valueRange = 0.6f..2.0f,
        )
        HorizontalDivider()

        Text("Googleカレンダー", style = MaterialTheme.typography.titleMedium)
        Text(
            "スマホに同期しているカレンダーの予定を確認・登録します（Gemma 4 のときだけ使えます）。" +
                "登録は確認画面で「登録」を押したときだけ行います。",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!calGranted) {
            Button(onClick = {
                calPermission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
            }) { Text("カレンダーを許可する") }
        } else {
            SettingSwitch("AIにカレンダーを使わせる", "オフにすると予定を見たり登録したりしません", s.calendarEnabled) {
                vm.updateSettings(s.copy(calendarEnabled = it))
            }
        }
        HorizontalDivider()

        Text("オンライン検索", style = MaterialTheme.typography.titleMedium)
        Text(
            "最新の情報が必要なとき、AIがインターネットで調べて出典つきで答えます（Gemma 4 のときだけ使えます）。" +
                "外に送るのは検索する言葉と、読むページのURLだけです。",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SearchProvider.entries.forEach { p ->
                FilterChip(
                    selected = s.searchProvider == p,
                    onClick = { vm.updateSettings(s.copy(searchProvider = p)) },
                    label = { Text(p.short) },
                )
            }
        }
        Text(
            when (s.searchProvider) {
                SearchProvider.OFF -> "検索しません。"
                SearchProvider.DUCKDUCKGO -> "APIキーなしで使えます。ただし公式のAPIではなく検索ページを読み取る方式なので、" +
                    "DuckDuckGo側の変更や回数制限で使えなくなることがあります。下にBraveのキーを入れておくと、失敗したときBraveで探し直します。"
                SearchProvider.BRAVE -> "Brave Search の公式APIを使います。安定していますが、キーが必要です" +
                    "（brave.com/search/api で取得。無料枠あり）。"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        if (s.searchProvider != SearchProvider.OFF) {
            OutlinedTextField(
                value = braveKey,
                onValueChange = { braveKey = it.trim() },
                label = { Text("Brave Search APIキー" + if (s.searchProvider == SearchProvider.DUCKDUCKGO) "（任意）" else "") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (braveKey != s.braveApiKey) {
                TextButton(onClick = { vm.updateSettings(s.copy(braveApiKey = braveKey)) }) { Text("キーを保存") }
            }
        }
        OutlinedTextField(
            value = homeArea,
            onValueChange = { homeArea = it },
            label = { Text("天気の地域（例: 横浜市）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (homeArea.trim() != s.homeArea) {
            TextButton(onClick = { vm.updateSettings(s.copy(homeArea = homeArea.trim())) }) { Text("地域を保存") }
        }
        Text(
            "天気は Open-Meteo（APIキー不要）から予報の数値を取ってきます。地名を言わずに「明日の天気は？」と聞くと、この地域で調べます。",
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider()

        Text("写真検索", style = MaterialTheme.typography.titleMedium)
        Text(
            "「去年の海の写真」「ホワイトボードを撮った写真」のように頼むと、AIがスマホの写真から探して表示します" +
                "（Gemma 4 のときだけ使えます）。写真はスマホの外に出しません。" +
                "写真の中身を調べるため、専用モデル ${ModelCatalog.EMBEDDING.displayName}（${Format.bytes(ModelCatalog.EMBEDDING.sizeBytes)}）を使います。",
            style = MaterialTheme.typography.bodySmall,
        )
        when {
            !photo.permission -> Button(onClick = {
                photoPermission.launch(
                    when {
                        Build.VERSION.SDK_INT >= 34 -> arrayOf(
                            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                        )
                        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                    },
                )
            }) { Text("写真を許可する") }
            !photo.modelInstalled -> {
                val dl = photo.download
                if (dl == null || dl.failed) {
                    if (dl?.failed == true) Text("ダウンロードに失敗しました: ${dl.reason}", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { vm.downloadPhotoModel() }) { Text("写真検索の準備（ダウンロード）") }
                } else {
                    Text(
                        "ダウンロード中 ${Format.bytes(dl.downloadedBytes)} / ${Format.bytes(dl.totalBytes)}" +
                            if (dl.paused) "（${dl.reason}）" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { if (dl.totalBytes > 0) dl.downloadedBytes.toFloat() / dl.totalBytes else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { vm.cancelPhotoModel() }) { Text("やめる") }
                }
            }
            else -> {
                SettingSwitch("AIに写真を探させる", "オフにすると写真を探しません", s.photoSearchEnabled) {
                    vm.updateSettings(s.copy(photoSearchEnabled = it))
                }
                Text(
                    "検索できる写真: ${photo.indexed}枚" +
                        (photo.pending?.let { if (it > 0) "（未登録 ${it}枚）" else "（すべて登録済み）" } ?: "") +
                        if (photo.backend.isNotEmpty()) "・${photo.backend}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (photo.running) {
                    Text(
                        "写真を調べています ${photo.progressDone} / ${photo.progressTotal}（アプリを開いている間だけ進みます）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { if (photo.progressTotal > 0) photo.progressDone.toFloat() / photo.progressTotal else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { vm.stopIndexing() }) { Text("一時停止") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.startIndexing() }, enabled = photo.pending != 0) { Text("新しい写真を登録") }
                        TextButton(onClick = { vm.refreshPhotoIndex() }) { Text("数え直す") }
                    }
                    Text(
                        "新しい写真から順に調べます。途中で止めても続きから再開できます。充電しながらがおすすめです。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row {
                        TextButton(onClick = { vm.clearPhotoIndex() }) { Text("索引を消す") }
                        TextButton(onClick = { vm.deletePhotoModel() }) { Text("モデルも削除") }
                    }
                }
            }
        }
        HorizontalDivider()

        Text("AIへの基本の指示", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
        )
        Row {
            TextButton(
                onClick = { vm.updateSettings(s.copy(systemPrompt = prompt)) },
                enabled = prompt != s.systemPrompt,
            ) { Text("保存") }
            TextButton(onClick = {
                prompt = AppSettings.DEFAULT_SYSTEM_PROMPT
                vm.updateSettings(s.copy(systemPrompt = AppSettings.DEFAULT_SYSTEM_PROMPT))
            }) { Text("初期値に戻す") }
        }
        HorizontalDivider()

        Text("このアプリについて", style = MaterialTheme.typography.titleSmall)
        Text(
            "会話・記憶・設定・モデル・写真の索引はすべてこのスマホの中に保存され、外部に送信されません。" +
                "通信するのはモデルのダウンロードと、オンライン検索（検索する言葉とページのURLだけ）のときです。\n" +
                "法律・税務・保険などの回答は一般的な情報です。個別の判断は専門家に確認してください。",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun SettingSwitch(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(note, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
