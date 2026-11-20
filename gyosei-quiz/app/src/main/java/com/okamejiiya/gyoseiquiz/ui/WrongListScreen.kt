package com.okamejiiya.gyoseiquiz.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.okamejiiya.gyoseiquiz.AppViewModel
import com.okamejiiya.gyoseiquiz.UiState
import com.okamejiiya.gyoseiquiz.domain.QuestionStat
import com.okamejiiya.gyoseiquiz.domain.QuizMode
import com.okamejiiya.gyoseiquiz.domain.TrueFalse

/** 一度でも間違えた問題の一覧。復習中のものだけに絞り込める */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrongListScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    var onlyReview by rememberSaveable { mutableStateOf(true) }
    var subject by rememberSaveable { mutableStateOf<String?>(null) }
    val all = state.all.mapNotNull { q -> state.stats[q.id]?.takeIf { it.wrongs > 0 }?.let { q to it } }
    val list = all
        .filter { (_, s) -> !onlyReview || s.inReview }
        .filter { (q, _) -> subject == null || q.subject == subject }
        .sortedWith(compareByDescending<Pair<*, QuestionStat>> { it.second.inReview }.thenByDescending { it.second.wrongs }.thenByDescending { it.second.lastAt })
    val subjects = all.map { it.first.subject }.distinct()

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "間違えた問題は復習リストに入り、続けて${QuestionStat.REVIEW_CLEAR_STREAK}回正解すると外れます。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = onlyReview, onClick = { onlyReview = true }, label = { Text("復習待ちのみ") })
                FilterChip(selected = !onlyReview, onClick = { onlyReview = false }, label = { Text("克服した問題も") })
                FilterChip(selected = subject == null, onClick = { subject = null }, label = { Text("全科目") })
                subjects.forEach { s -> FilterChip(selected = subject == s, onClick = { subject = s }, label = { Text(s) }) }
            }
        }
        if (state.reviewCount > 0) {
            item {
                Button(onClick = { vm.start(QuizMode.Review) }, modifier = Modifier.fillMaxWidth()) {
                    Text("復習待ち${state.reviewCount}問をまとめて解き直す")
                }
            }
        }
        if (list.isEmpty()) {
            item { Text(if (all.isEmpty()) "まだ間違えた問題はありません。" else "条件に合う問題はありません。") }
        }
        items(list, key = { it.first.id }) { (q, s) ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        val kind = if (TrueFalse.isTrueFalseId(q.id)) "○×" else "5肢"
                        Text("$kind・${q.subject}・${q.topic}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        if (s.inReview) Tag("復習待ち", QuizColors.wrong(), androidx.compose.ui.graphics.Color.White) else Tag("克服")
                    }
                    Text(listText(q), maxLines = 4, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "誤答 ${s.wrongs}回 / 解答 ${s.attempts}回　最終 ${formatDate(s.lastAt)}（${if (s.lastCorrect == true) "正解" else "不正解"}）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    // 肢の番号は出題ごとに並べ替わるので、選んだ肢の文で示す
                    val chosenWrong = s.history.filter { !it.correct }.map { it.chosen }.distinct().mapNotNull { q.choices.getOrNull(it) }
                    chosenWrong.forEach {
                        Text("選んでしまった肢: $it", maxLines = 2, style = MaterialTheme.typography.bodySmall, color = QuizColors.wrong())
                    }
                    Text("正答: " + q.choices[q.answer], maxLines = 2, style = MaterialTheme.typography.bodySmall, color = QuizColors.correct())
                    Row {
                        TextButton(onClick = { vm.start(QuizMode.Single(q.id)) }) { Text("解き直す") }
                        if (s.inReview) TextButton(onClick = { vm.removeFromReview(q.id) }) { Text("リストから外す") }
                    }
                }
            }
        }
    }
}
