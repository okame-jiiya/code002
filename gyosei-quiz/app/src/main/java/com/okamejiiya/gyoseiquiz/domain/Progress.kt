package com.okamejiiya.gyoseiquiz.domain

/** 1回の解答 */
data class Attempt(val at: Long, val chosen: Int, val correct: Boolean)

/** 1問ごとの学習記録 */
data class QuestionStat(
    val history: List<Attempt> = emptyList(),
    val attempts: Int = 0,
    val corrects: Int = 0,
    val wrongs: Int = 0,
    /** 復習リストに入っているか（間違えると入り、続けて正解すると外れる） */
    val inReview: Boolean = false,
    /** 復習リストに入ってから続けて正解した回数 */
    val reviewStreak: Int = 0,
    val bookmarked: Boolean = false,
) {
    val lastAt: Long get() = history.lastOrNull()?.at ?: 0L
    val lastCorrect: Boolean? get() = history.lastOrNull()?.correct

    fun record(attempt: Attempt): QuestionStat {
        val streak = when {
            !attempt.correct -> 0
            inReview -> reviewStreak + 1
            else -> 0
        }
        return copy(
            history = (history + attempt).takeLast(MAX_HISTORY),
            attempts = attempts + 1,
            corrects = corrects + if (attempt.correct) 1 else 0,
            wrongs = wrongs + if (attempt.correct) 0 else 1,
            inReview = if (attempt.correct) inReview && streak < REVIEW_CLEAR_STREAK else true,
            reviewStreak = if (attempt.correct && streak < REVIEW_CLEAR_STREAK) streak else 0,
        )
    }

    companion object {
        /** 復習リストから外れるのに必要な連続正解数 */
        const val REVIEW_CLEAR_STREAK = 2
        const val MAX_HISTORY = 30
    }
}

/** 出題のしかた */
sealed interface QuizMode {
    val title: String

    data class Random(val count: Int, val subject: String? = null) : QuizMode {
        override val title get() = (subject ?: "全科目") + " ランダム${count}問"
    }

    /** 5肢の各肢を1問ずつ○×で答える一問一答 */
    data class TrueFalseRandom(val count: Int, val subject: String? = null) : QuizMode {
        override val title get() = "○×一問一答 " + (subject ?: "全科目") + " ${count}問"
    }

    data class Subject(val subject: String, val unansweredFirst: Boolean = true) : QuizMode {
        override val title get() = "$subject（順番に）"
    }

    /** 復習リスト（誤答して、まだ克服していない問題） */
    data object Review : QuizMode {
        override val title get() = "誤答の復習"
    }

    data object Revisions : QuizMode {
        override val title get() = "法改正・判例変更の問題"
    }

    data object Bookmarks : QuizMode {
        override val title get() = "ブックマーク"
    }

    data class Single(val id: String) : QuizMode {
        override val title get() = "1問だけ解き直す"
    }
}

object QuizBuilder {
    /** 未回答 → 復習中 → その他 の順に優先して count 問を選ぶ */
    private fun pick(questions: List<Question>, subject: String?, count: Int, stats: Map<String, QuestionStat>, random: kotlin.random.Random) =
        questions
            .filter { subject == null || it.subject == subject }
            .shuffled(random)
            .sortedBy { val s = stats[it.id] ?: QuestionStat(); if (s.attempts == 0) 0 else if (s.inReview) 1 else 2 }
            .take(count)
            .shuffled(random)

    fun build(mode: QuizMode, questions: List<Question>, stats: Map<String, QuestionStat>, random: kotlin.random.Random): List<String> {
        fun stat(q: Question) = stats[q.id] ?: QuestionStat()
        return when (mode) {
            is QuizMode.Random -> pick(questions, mode.subject, mode.count, stats, random)
            is QuizMode.TrueFalseRandom -> pick(questions, mode.subject, mode.count, stats, random)
            is QuizMode.Subject -> questions
                .filter { it.subject == mode.subject }
                .let { list -> if (mode.unansweredFirst) list.sortedBy { if (stat(it).attempts == 0) 0 else 1 } else list }
            QuizMode.Review -> questions
                .filter { stat(it).inReview }
                // 間違えた回数が多い問題から
                .sortedWith(compareByDescending<Question> { stat(it).wrongs }.thenBy { stat(it).lastAt })
            QuizMode.Revisions -> questions.filter { it.revision != null }
            QuizMode.Bookmarks -> questions.filter { stat(it).bookmarked }
            is QuizMode.Single -> questions.filter { it.id == mode.id }
        }.map { it.id }
    }
}

/** 科目ごとの集計 */
data class SubjectSummary(
    val subject: String,
    val total: Int,
    val answered: Int,
    val attempts: Int,
    val corrects: Int,
    val inReview: Int,
) {
    /** 正答率（解答した回数ベース）。未解答なら null */
    val rate: Double? get() = if (attempts == 0) null else corrects.toDouble() / attempts
}

object Summaries {
    fun bySubject(questions: List<Question>, stats: Map<String, QuestionStat>): List<SubjectSummary> =
        questions.groupBy { it.subject }
            .map { (subject, list) ->
                val s = list.map { stats[it.id] ?: QuestionStat() }
                SubjectSummary(
                    subject = subject,
                    total = list.size,
                    answered = s.count { it.attempts > 0 },
                    attempts = s.sumOf { it.attempts },
                    corrects = s.sumOf { it.corrects },
                    inReview = s.count { it.inReview },
                )
            }
            .sortedBy { Subjects.sortKey(it.subject) }
}
