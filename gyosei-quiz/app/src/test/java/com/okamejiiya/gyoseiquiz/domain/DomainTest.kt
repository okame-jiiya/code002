package com.okamejiiya.gyoseiquiz.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class DomainTest {
    private fun q(id: String, subject: String = "民法", answer: Int = 0, revision: Revision? = null) = Question(
        id = id, subject = subject, topic = "", stem = "問 $id", choices = listOf("a", "b", "c", "d", "e"),
        answer = answer, explanation = "", choiceNotes = emptyList(), sources = listOf("x"), revision = revision,
        origin = "テスト", imported = false,
    )

    @Test
    fun wrongAnswerPutsQuestionInReviewUntilTwoCorrectInARow() {
        var s = QuestionStat().record(Attempt(1, 2, correct = false))
        assertTrue(s.inReview)
        s = s.record(Attempt(2, 0, correct = true))
        assertTrue("1回正解しただけではまだ復習リストに残る", s.inReview)
        s = s.record(Attempt(3, 1, correct = false))
        assertTrue(s.inReview)
        assertEquals(0, s.reviewStreak)
        s = s.record(Attempt(4, 0, correct = true)).record(Attempt(5, 0, correct = true))
        assertFalse("続けて2回正解したら外れる", s.inReview)
        assertEquals(5, s.attempts)
        assertEquals(3, s.corrects)
        assertEquals(2, s.wrongs)
    }

    @Test
    fun correctAnswerWithoutMistakeNeverEntersReview() {
        val s = QuestionStat().record(Attempt(1, 0, correct = true))
        assertFalse(s.inReview)
        assertEquals(true, s.lastCorrect)
    }

    @Test
    fun historyIsCapped() {
        var s = QuestionStat()
        repeat(QuestionStat.MAX_HISTORY + 5) { s = s.record(Attempt(it.toLong(), 0, correct = true)) }
        assertEquals(QuestionStat.MAX_HISTORY, s.history.size)
        assertEquals(QuestionStat.MAX_HISTORY + 5, s.attempts)
    }

    @Test
    fun reviewModeListsOnlyQuestionsInReviewMostMissedFirst() {
        val qs = listOf(q("a"), q("b"), q("c"))
        val wrong = Attempt(1, 1, correct = false)
        val stats = mapOf(
            "a" to QuestionStat().record(wrong),
            "b" to QuestionStat().record(wrong).record(wrong.copy(at = 2)),
            "c" to QuestionStat().record(Attempt(1, 0, correct = true)),
        )
        assertEquals(listOf("b", "a"), QuizBuilder.build(QuizMode.Review, qs, stats, Random(1)))
    }

    @Test
    fun randomModePrefersUnansweredAndFiltersSubject() {
        val qs = listOf(q("m1"), q("m2"), q("m3"), q("k1", subject = "憲法"))
        val stats = mapOf("m1" to QuestionStat().record(Attempt(1, 0, correct = true)))
        val ids = QuizBuilder.build(QuizMode.Random(2, "民法"), qs, stats, Random(7))
        assertEquals(setOf("m2", "m3"), ids.toSet())
    }

    @Test
    fun revisionModeListsRevisedQuestions() {
        val r = Revision("法改正", "x", "2020-04-01", "y", 1)
        val qs = listOf(q("a"), q("b", revision = r))
        assertEquals(listOf("b"), QuizBuilder.build(QuizMode.Revisions, qs, emptyMap(), Random(1)))
    }

    @Test
    fun parserUsesOneBasedAnswersAndReportsErrors() {
        val json = """
            {"source": "自分用", "questions": [
              {"id": "x1", "subject": "行政法", "stem": "問", "choices": ["1","2","3"], "answer": 3,
               "revision": {"kind": "法改正", "law": "L", "effective": "2026-01-01", "summary": "S", "beforeAnswer": 1}},
              {"id": "x2", "subject": "行政法", "stem": "問", "choices": ["1","2"], "answer": 5},
              {"subject": "行政法", "stem": "問", "choices": ["1","2"], "answer": 1}
            ]}
        """.trimIndent()
        val r = QuestionParser.parse(json, imported = true)
        assertEquals(1, r.questions.size)
        val q = r.questions.single()
        assertEquals(2, q.answer)
        assertEquals(0, q.revision?.beforeAnswer)
        assertEquals("自分用", q.origin)
        assertTrue(q.imported)
        assertEquals(2, r.errors.size)
    }

    @Test
    fun encodeRoundTrips() {
        val original = listOf(q("a", answer = 3, revision = Revision("判例変更", "判決", "2024-07-03", "要旨", null)))
        val back = QuestionParser.parse(QuestionParser.encode(original), imported = true).questions
        assertEquals(original.map { it.copy(imported = true) }, back)
        assertNull(back.single().revision?.beforeAnswer)
    }

    @Test
    fun examIsSecondSundayOfNovember() {
        assertEquals(LocalDate.of(2026, 11, 8), ExamDate.secondSundayOfNovember(2026))
        assertEquals(LocalDate.of(2025, 11, 9), ExamDate.secondSundayOfNovember(2025))
        assertEquals(LocalDate.of(2026, 11, 8), ExamDate.next(LocalDate.of(2026, 10, 20)))
        assertEquals(19L, ExamDate.daysUntil(LocalDate.of(2026, 10, 20)))
        assertEquals(LocalDate.of(2027, 11, 14), ExamDate.next(LocalDate.of(2026, 11, 9)))
    }

    @Test
    fun summariesFollowExamOrder() {
        val qs = listOf(q("m"), q("k", subject = "憲法"), q("g", subject = "行政法"))
        assertEquals(listOf("憲法", "行政法", "民法"), Summaries.bySubject(qs, emptyMap()).map { it.subject })
    }
}
