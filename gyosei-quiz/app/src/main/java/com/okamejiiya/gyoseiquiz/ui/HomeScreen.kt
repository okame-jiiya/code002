package com.okamejiiya.gyoseiquiz.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.okamejiiya.gyoseiquiz.AppViewModel
import com.okamejiiya.gyoseiquiz.UiState
import com.okamejiiya.gyoseiquiz.domain.ExamDate
import com.okamejiiya.gyoseiquiz.domain.QuizMode
import com.okamejiiya.gyoseiquiz.domain.SubjectSummary
import com.okamejiiya.gyoseiquiz.domain.Summaries
import java.time.LocalDate

@Composable
fun HomeScreen(state: UiState, vm: AppViewModel, onOpen: (Screen) -> Unit, modifier: Modifier = Modifier) {
    val summaries = remember(state.questions, state.stats) { Summaries.bySubject(state.questions, state.stats) }
    val tfSummaries = remember(state.trueFalse, state.stats) {
        Summaries.bySubject(state.trueFalse, state.stats).associateBy { it.subject }
    }
    var picked by remember { mutableStateOf<SubjectSummary?>(null) }
    val revisionCount = state.questions.count { it.revision != null }
    val bookmarkCount = state.all.count { state.stats[it.id]?.bookmarked == true }

    picked?.let { s ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(s.subject) },
            text = {
                val tf = tfSummaries[s.subject]
                Text(
                    "5肢択一 全${s.total}問（解いた問題 ${s.answered}問・復習待ち ${s.inReview}問）" +
                        (tf?.let { "\n○×一問一答 全${it.total}問（解いた問題 ${it.answered}問・復習待ち ${it.inReview}問）" } ?: ""),
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { picked = null; vm.start(QuizMode.Random(10, s.subject)) }) { Text("5肢択一をランダムに10問") }
                    TextButton(onClick = { picked = null; vm.start(QuizMode.Subject(s.subject)) }) { Text("5肢択一を全問（未回答から）") }
                    TextButton(onClick = { picked = null; vm.start(QuizMode.TrueFalseRandom(20, s.subject)) }) { Text("○×一問一答を20問") }
                }
            },
            dismissButton = { TextButton(onClick = { picked = null }) { Text("閉じる") } },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { OverviewCard(state, summaries) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.start(QuizMode.Random(10)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("5肢択一 全科目からランダムに10問")
                }
                Button(onClick = { vm.start(QuizMode.TrueFalseRandom(20)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("○×一問一答 全科目から20問（${state.trueFalse.size}問収録）")
                }
                FilledTonalButton(
                    onClick = { vm.start(QuizMode.Review) },
                    enabled = state.reviewCount > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (state.reviewCount > 0) "誤答を復習する（${state.reviewCount}問）" else "誤答の復習（いまはありません）") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.start(QuizMode.Revisions) },
                        enabled = revisionCount > 0,
                        modifier = Modifier.weight(1f),
                    ) { Text("法改正・判例変更（$revisionCount）") }
                    OutlinedButton(
                        onClick = { vm.start(QuizMode.Bookmarks) },
                        enabled = bookmarkCount > 0,
                        modifier = Modifier.weight(1f),
                    ) { Text("ブックマーク（$bookmarkCount）") }
                }
            }
        }
        item { Text("科目別", style = MaterialTheme.typography.titleMedium) }
        items(summaries, key = { it.subject }) { s -> SubjectRow(s, tfSummaries[s.subject]) { picked = s } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onOpen(Screen.WrongList) }, modifier = Modifier.weight(1f)) { Text("誤答の記録") }
                OutlinedButton(onClick = { onOpen(Screen.Settings) }, modifier = Modifier.weight(1f)) { Text("問題の追加・設定") }
            }
        }
    }
}

@Composable
private fun OverviewCard(state: UiState, summaries: List<SubjectSummary>) {
    val today = LocalDate.now()
    val exam = ExamDate.next(today)
    val days = ExamDate.daysUntil(today)
    val attempts = summaries.sumOf { it.attempts }
    val corrects = summaries.sumOf { it.corrects }
    val answered = summaries.sumOf { it.answered }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (days == 0L) "今日は試験日（例年11月第2日曜）です" else "試験日（例年11月第2日曜 ${exam.monthValue}/${exam.dayOfMonth}）まで あと${days}日",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "法令基準日: ${exam.year}年4月1日（この日に施行されている法令で出題）",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("収録 5肢択一 ${state.questions.size}問・○× ${state.trueFalse.size}問")
            Text("5肢択一 解いた問題 ${answered}問　正答率 ${percent(if (attempts == 0) null else corrects.toDouble() / attempts)}")
        }
    }
}

@Composable
private fun SubjectRow(s: SubjectSummary, tf: SubjectSummary?, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.subject, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text("${s.answered}/${s.total}問　正答率 ${percent(s.rate)}", style = MaterialTheme.typography.bodySmall)
            }
            LinearProgressIndicator(
                progress = { if (s.total == 0) 0f else s.answered.toFloat() / s.total },
                modifier = Modifier.fillMaxWidth(),
            )
            tf?.let {
                Text("○× ${it.answered}/${it.total}問　正答率 ${percent(it.rate)}", style = MaterialTheme.typography.bodySmall)
            }
            val review = s.inReview + (tf?.inReview ?: 0)
            if (review > 0) {
                Text("復習待ち ${review}問", style = MaterialTheme.typography.labelSmall, color = QuizColors.wrong())
            }
        }
    }
}
