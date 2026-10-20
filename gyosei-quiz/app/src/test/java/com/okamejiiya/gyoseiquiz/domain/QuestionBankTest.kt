package com.okamejiiya.gyoseiquiz.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** 同梱の問題データ（assets/questions の JSON）がすべて正しく読めて、解説の正誤表示と正答が食い違っていないかを確かめる */
class QuestionBankTest {
    private val dir = File("src/main/assets/questions")

    private fun load(): List<Question> {
        val files = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }
        assertTrue("問題ファイルが見つかりません: ${dir.absolutePath}", files.isNotEmpty())
        return files.flatMap { f ->
            val result = QuestionParser.parse(f.readText(), imported = false)
            assertEquals("${f.name} の読み込みエラー: ${result.errors}", emptyList<String>(), result.errors)
            result.questions
        }
    }

    @Test
    fun everyQuestionIsWellFormed() {
        val qs = load()
        assertTrue("収録問題が少なすぎます: ${qs.size}", qs.size >= 100)
        assertEquals("id が重複しています", qs.size, qs.map { it.id }.toSet().size)
        for (q in qs) {
            assertTrue("${q.id}: 科目名 ${q.subject}", q.subject in Subjects.order)
            assertEquals("${q.id}: 5肢択一", 5, q.choices.size)
            assertEquals("${q.id}: 肢ごとの解説", q.choices.size, q.choiceNotes.size)
            assertTrue("${q.id}: 根拠がありません", q.sources.isNotEmpty())
            assertTrue("${q.id}: 解説がありません", q.explanation.isNotBlank())
        }
    }

    @Test
    fun choiceNotesAgreeWithAnswer() {
        for (q in load()) {
            val negative = "妥当でないもの" in q.stem
            q.choiceNotes.forEachIndexed { i, note ->
                val ok = when {
                    negative && i == q.answer -> note.startsWith("妥当でない")
                    negative -> note.startsWith("妥当")
                    i == q.answer -> note.startsWith("正しい")
                    else -> note.startsWith("誤り")
                }
                assertTrue("${q.id} 肢${i + 1}: 解説「${note.take(20)}」と正答 ${q.answer + 1} が合いません", ok)
            }
        }
    }

    @Test
    fun revisionsAreConsistent() {
        val qs = load()
        assertTrue("法改正・判例変更の問題が少なすぎます", qs.count { it.revision != null } >= 20)
        for (q in qs) {
            val r = q.revision ?: continue
            assertTrue("${q.id}: kind", r.kind == "法改正" || r.kind == "判例変更")
            assertTrue("${q.id}: 名称", r.law.isNotBlank() && r.summary.isNotBlank())
            // 施行日・判決日が日付として読め、令和8年度試験の法令基準日（2026年4月1日）までのものであること
            val date = LocalDate.parse(r.effective)
            assertTrue("${q.id}: 基準日より後の改正 ${r.effective}", !date.isAfter(LocalDate.of(2026, 4, 1)))
            r.beforeAnswer?.let { assertNotEquals("${q.id}: 改正前の正答が今と同じ", q.answer, it) }
        }
    }
}
