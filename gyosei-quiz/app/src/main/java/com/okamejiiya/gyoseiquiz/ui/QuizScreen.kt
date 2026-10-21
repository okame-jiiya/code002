package com.okamejiiya.gyoseiquiz.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.okamejiiya.gyoseiquiz.AppViewModel
import com.okamejiiya.gyoseiquiz.Session
import com.okamejiiya.gyoseiquiz.UiState
import com.okamejiiya.gyoseiquiz.domain.ChoiceOrder
import com.okamejiiya.gyoseiquiz.domain.Question
import com.okamejiiya.gyoseiquiz.domain.QuestionStat
import com.okamejiiya.gyoseiquiz.domain.TrueFalse

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuizScreen(state: UiState, session: Session, vm: AppViewModel, modifier: Modifier = Modifier) {
    val id = session.ids[session.index]
    val q = state.byId[id] ?: run {
        // 取り込み直しなどで問題が消えた場合は次へ進める
        LaunchedEffect(id) { vm.next() }
        return
    }
    val chosen = session.answers[id]
    val order = session.orders[id] ?: ChoiceOrder.identity(q.choices.size)
    val stat = state.stats[id] ?: QuestionStat()
    val scroll = rememberScrollState()
    LaunchedEffect(id) { scroll.scrollTo(0) }

    Column(modifier.fillMaxSize()) {
        LinearProgressIndicator(
            progress = { (session.index + 1).toFloat() / session.ids.size },
            modifier = Modifier.fillMaxWidth(),
        )
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${session.index + 1} / ${session.ids.size}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.toggleBookmark(id) }) {
                    // ★ = ブックマーク中、☆ = 未登録
                    Text(if (stat.bookmarked) "★" else "☆", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(q.subject)
                if (q.topic.isNotBlank()) Tag(q.topic, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                q.revision?.let { Tag(it.kind + "あり", QuizColors.revision(), Color.White) }
                if (stat.wrongs > 0) Tag("過去に${stat.wrongs}回誤答", QuizColors.wrong(), Color.White)
            }
            Text(q.stem, style = MaterialTheme.typography.bodyLarge)
            // 表示は今回の並び順で、解答は元の肢番号で記録する
            order.positions.forEachIndexed { position, original ->
                ChoiceCard(position, original, q, order, chosen) { vm.answer(original) }
            }
            if (chosen != null) Explanation(q, order, chosen)
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.previous() }, enabled = session.index > 0, modifier = Modifier.weight(1f)) { Text("前へ") }
            Button(onClick = { vm.next() }, enabled = chosen != null, modifier = Modifier.weight(2f)) {
                Text(if (session.index + 1 >= session.ids.size) "結果を見る" else "次の問題へ")
            }
        }
    }
}

@Composable
private fun ChoiceCard(position: Int, index: Int, q: Question, order: ChoiceOrder, chosen: Int?, onClick: () -> Unit) {
    val answered = chosen != null
    val isAnswer = index == q.answer
    val border = when {
        answered && isAnswer -> BorderStroke(2.dp, QuizColors.correct())
        answered && index == chosen -> BorderStroke(2.dp, QuizColors.wrong())
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    OutlinedCard(onClick = onClick, enabled = !answered, border = border, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                choiceLabel(position),
                fontWeight = FontWeight.Bold,
                color = when {
                    answered && isAnswer -> QuizColors.correct()
                    answered && index == chosen -> QuizColors.wrong()
                    else -> MaterialTheme.colorScheme.primary
                },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(q.choices[index], color = MaterialTheme.colorScheme.onSurface)
                if (answered) {
                    q.choiceNotes.getOrNull(index)?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            (if (isAnswer) "【正答】" else "") + order.relabel(it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Explanation(q: Question, order: ChoiceOrder, chosen: Int) {
    val correct = chosen == q.answer
    // ○×問題は「○」「×」で、5肢問題は表示している肢番号で示す
    fun label(original: Int) =
        if (TrueFalse.isTrueFalseId(q.id)) q.choices[original].take(1) else choiceLabel(order.displayOf(original))
    Card(
        colors = CardDefaults.cardColors(
            containerColor = (if (correct) QuizColors.correct() else QuizColors.wrong()).copy(alpha = 0.12f),
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (correct) "○ 正解！（正答 ${label(q.answer)}）" else "× 不正解（正答 ${label(q.answer)}・あなたの解答 ${label(chosen)}）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (correct) QuizColors.correct() else QuizColors.wrong(),
            )
            if (!correct) Text("この問題は復習リストに入りました。", style = MaterialTheme.typography.bodySmall)
            if (q.explanation.isNotBlank()) Text(order.relabel(q.explanation))
            if (q.sources.isNotEmpty()) {
                Text("根拠: " + q.sources.joinToString("／"), style = MaterialTheme.typography.bodySmall)
            }
            Text("出どころ: " + q.origin, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    q.revision?.let { r ->
        Card(colors = CardDefaults.cardColors(containerColor = QuizColors.revision().copy(alpha = 0.14f))) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${r.kind}: ${r.law}", fontWeight = FontWeight.Bold, color = QuizColors.revision())
                if (r.effective.isNotBlank()) {
                    Text((if (r.kind == "判例変更") "判決・決定日: " else "施行日: ") + formatIsoDate(r.effective), style = MaterialTheme.typography.bodySmall)
                }
                Text(order.relabel(r.summary))
                Text(
                    if (r.beforeAnswer != null && r.beforeAnswer != q.answer) {
                        "※ ${r.kind}前の基準では正答は ${label(r.beforeAnswer)} でした。古い過去問題集の解答と食い違うことがあります。"
                    } else {
                        "※ この問題の正答は${r.kind}の前後で変わりませんが、根拠や理由づけが変わっています。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun ResultScreen(state: UiState, session: Session, vm: AppViewModel, modifier: Modifier = Modifier) {
    val results = session.ids.mapNotNull { id -> state.byId[id]?.let { it to session.answers[id] } }
    val correct = results.count { (q, a) -> a == q.answer }
    val wrong = results.filter { (q, a) -> a != null && a != q.answer }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("$correct / ${results.size} 問正解", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("復習リスト: いま ${state.reviewCount}問（間違えた問題は、続けて${QuestionStat.REVIEW_CLEAR_STREAK}回正解するとリストから外れます）")
        if (wrong.isNotEmpty()) {
            Button(onClick = { vm.retryWrong() }, modifier = Modifier.fillMaxWidth()) { Text("間違えた${wrong.size}問をもう一度") }
            Text("間違えた問題", style = MaterialTheme.typography.titleMedium)
            wrong.forEach { (q, a) ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${q.subject}・${q.topic}", style = MaterialTheme.typography.labelMedium)
                        Text(listText(q), maxLines = 4, style = MaterialTheme.typography.bodyMedium)
                        // 肢の番号は出題ごとに変わるので、正答の文そのものを出す
                        Text("正答: " + q.choices[q.answer], maxLines = 2, style = MaterialTheme.typography.bodySmall, color = QuizColors.correct())
                        a?.let { Text("あなたの解答: " + q.choices[it], maxLines = 2, style = MaterialTheme.typography.bodySmall, color = QuizColors.wrong()) }
                    }
                }
            }
        }
        OutlinedButton(onClick = { vm.previous() }, modifier = Modifier.fillMaxWidth()) { Text("最後の問題に戻る") }
        OutlinedButton(onClick = { vm.closeSession() }, modifier = Modifier.fillMaxWidth()) { Text("ホームに戻る") }
    }
}
