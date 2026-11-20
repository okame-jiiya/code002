package com.okamejiiya.gyoseiquiz.domain

/**
 * 5肢択一の各肢を、1つずつ「正しい／誤り」で答える一問一答（○×）問題に作り直す。
 * 肢ごとの解説が「正しい」「誤り」（「妥当でないもの」を選ぶ問題では「妥当」「妥当でない」）で始まることを使って正誤を決める。
 */
object TrueFalse {
    const val ID_SEPARATOR = "/"
    val CHOICES = listOf("○ 正しい（妥当）", "× 誤り（妥当でない）")

    private val STEM = Regex("次の記述のうち、(.*?)(妥当なもの|妥当でないもの|正しいもの|誤っているもの)はどれか。")
    private val CHOICE_REF = Regex("[^。]*肢[1-9][^。]*。?")

    fun isTrueFalseId(id: String) = ID_SEPARATOR in id

    /** 元の5肢問題の id（○×問題でなければそのまま） */
    fun parentId(id: String) = id.substringBefore(ID_SEPARATOR)

    /** 解説の書き出しから肢の正誤を判定する。判定できなければ null */
    fun truth(note: String, negativeStem: Boolean): Boolean? = when {
        negativeStem && note.startsWith("妥当でない") -> false
        negativeStem && note.startsWith("妥当") -> true
        note.startsWith("正しい") -> true
        note.startsWith("誤り") -> false
        else -> null
    }

    fun derive(questions: List<Question>): List<Question> = questions.flatMap { q -> derive(q) }

    fun derive(q: Question): List<Question> {
        if (q.choiceNotes.size != q.choices.size) return emptyList()
        val negative = "妥当でないもの" in q.stem || "誤っているもの" in q.stem
        val lead = STEM.find(q.stem)?.let { m ->
            q.stem.substring(0, m.range.first) + "次の記述は、" + m.groupValues[1] + "正しいか（妥当か）。"
        } ?: "次の記述は正しいか（妥当か）。"
        return q.choices.indices.mapNotNull { i ->
            val isTrue = truth(q.choiceNotes[i], negative) ?: return@mapNotNull null
            Question(
                id = q.id + ID_SEPARATOR + (i + 1),
                subject = q.subject,
                topic = q.topic,
                stem = lead + "\n\n" + q.choices[i],
                choices = CHOICES,
                answer = if (isTrue) 0 else 1,
                explanation = q.choiceNotes[i] + if (q.explanation.isBlank()) "" else "\n\n" + q.explanation,
                choiceNotes = emptyList(),
                sources = q.sources,
                revision = q.revision?.let { r -> revisionFor(r, q, i, isTrue, negative) },
                origin = q.origin,
                imported = q.imported,
                fixedOrder = true,
            )
        }
    }

    /** 「改正前は肢2が正しかった」のような肢番号つきの説明は○×では意味がないので、その文を外して改正前の正誤に置き換える */
    private fun revisionFor(r: Revision, q: Question, index: Int, isTrue: Boolean, negative: Boolean): Revision {
        val before = r.beforeAnswer
        // 改正前に正答だった肢は、改正前は「正しい」（妥当でないものを選ぶ問題なら「誤り」）だった
        val beforeTrue = when {
            before == null -> null
            index == before -> !negative
            index == q.answer -> negative
            else -> null
        }
        return r.copy(
            summary = CHOICE_REF.replace(r.summary, "").trim().ifEmpty { "${r.kind}で扱いが変わった論点です。" },
            beforeAnswer = beforeTrue?.takeIf { it != isTrue }?.let { if (it) 0 else 1 },
        )
    }
}
