package com.okamejiiya.gyoseiquiz.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrueFalseTest {
    private val base = Question(
        id = "min-x", subject = "民法", topic = "時効",
        stem = "時効に関する次の記述のうち、民法の規定に照らし、妥当なものはどれか。",
        choices = listOf("A", "B", "C"), answer = 1, explanation = "全体の解説",
        choiceNotes = listOf("誤り。a", "正しい。b", "誤り。改正前は正しかった。"), sources = listOf("民法"),
        revision = Revision("法改正", "改正法", "2020-04-01", "時効期間が変わった。改正前は肢3が正しかった。", 2),
        origin = "", imported = false,
    )

    @Test
    fun eachChoiceBecomesAStatement() {
        val tf = TrueFalse.derive(base)
        assertEquals(listOf("min-x/1", "min-x/2", "min-x/3"), tf.map { it.id })
        assertEquals(listOf(1, 0, 1), tf.map { it.answer })
        assertEquals("時効に関する次の記述は、民法の規定に照らし、正しいか（妥当か）。\n\nB", tf[1].stem)
        assertTrue(tf[0].explanation.startsWith("誤り。a"))
        assertTrue(tf.all { it.fixedOrder && it.choices == TrueFalse.CHOICES })
        assertEquals("min-x", TrueFalse.parentId(tf[0].id))
    }

    @Test
    fun revisionTellsTheOldTruthPerStatement() {
        val tf = TrueFalse.derive(base)
        assertEquals("時効期間が変わった。", tf[2].revision?.summary)
        // 肢3は改正前「正しい」だった → 改正前の正答は○
        assertEquals(0, tf[2].revision?.beforeAnswer)
        // 今の正答の肢2は改正前「誤り」だった → 改正前の正答は×
        assertEquals(1, tf[1].revision?.beforeAnswer)
        // 肢1は改正の前後で変わらない
        assertNull(tf[0].revision?.beforeAnswer)
    }

    @Test
    fun negativeStemUsesValidityNotes() {
        val q = base.copy(
            stem = "次の記述のうち、判例に照らし、妥当でないものはどれか。",
            choiceNotes = listOf("妥当。a", "妥当でない。b", "妥当。c"), revision = null,
        )
        assertEquals(listOf(0, 1, 0), TrueFalse.derive(q).map { it.answer })
    }

    @Test
    fun questionsWithoutNotesAreSkipped() {
        assertEquals(emptyList<Question>(), TrueFalse.derive(base.copy(choiceNotes = emptyList())))
    }
}
