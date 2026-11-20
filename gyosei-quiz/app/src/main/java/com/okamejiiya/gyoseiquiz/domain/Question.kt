package com.okamejiiya.gyoseiquiz.domain

import org.json.JSONArray
import org.json.JSONObject

/** 試験科目。並び順は本試験の出題順に合わせる */
object Subjects {
    val order = listOf("基礎法学", "憲法", "行政法", "民法", "商法・会社法", "基礎知識")

    fun sortKey(subject: String): Int = order.indexOf(subject).let { if (it < 0) order.size else it }
}

/** 法改正・判例変更で、試験当時と今とで扱いが変わった点 */
data class Revision(
    /** 「法改正」または「判例変更」 */
    val kind: String,
    /** 改正した法律や判決の名前 */
    val law: String,
    /** 施行日・判決日（yyyy-MM-dd） */
    val effective: String,
    /** 何が変わったか */
    val summary: String,
    /** 改正前の基準で解いたときの正答（0始まり）。正答が変わらないなら null */
    val beforeAnswer: Int?,
)

data class Question(
    val id: String,
    val subject: String,
    val topic: String,
    val stem: String,
    val choices: List<String>,
    /** 正答の肢（0始まり） */
    val answer: Int,
    val explanation: String,
    /** 肢ごとの解説。choices と同じ数か空 */
    val choiceNotes: List<String>,
    /** 根拠条文・判例 */
    val sources: List<String>,
    val revision: Revision?,
    /** 問題の出どころ（収録問題なら「条文・判例をもとに作成」、取り込んだ問題なら取込ファイルの記載） */
    val origin: String,
    val imported: Boolean,
    /** true なら肢を並べ替えずに出す（「ア・イ」の組合せ問題など、順番に意味がある問題用） */
    val fixedOrder: Boolean = false,
)

/**
 * 問題ファイル（JSON）の読み込み。
 *
 * ```
 * { "source": "出どころ", "questions": [ { "id": "...", "subject": "民法", "topic": "...", "stem": "...",
 *   "choices": ["...", ...], "answer": 1, "explanation": "...", "choiceNotes": [...], "sources": [...],
 *   "revision": { "kind": "法改正", "law": "...", "effective": "2020-04-01", "summary": "...", "beforeAnswer": 3 } } ] }
 * ```
 * answer は 1始まりの肢番号で書く（本試験の「1〜5」に合わせる）。
 * 出題時は肢の順番を毎回並べ替える。並べ替えたくない問題は "fixedOrder": true を付ける。
 */
object QuestionParser {
    class Result(val questions: List<Question>, val errors: List<String>)

    fun parse(text: String, imported: Boolean): Result {
        val root = runCatching { JSONObject(text) }.getOrElse {
            return Result(emptyList(), listOf("JSON として読めません: ${it.message}"))
        }
        val defaultOrigin = root.optString("source").ifBlank { if (imported) "取り込んだ問題" else "条文・判例をもとに作成" }
        val arr = root.optJSONArray("questions") ?: return Result(emptyList(), listOf("\"questions\" の配列がありません"))
        val out = ArrayList<Question>()
        val errors = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                errors += "${i + 1}問目: オブジェクトではありません"
                continue
            }
            val label = o.optString("id").ifBlank { "${i + 1}問目" }
            val problems = ArrayList<String>()
            val choices = o.optJSONArray("choices").strings()
            val answer = o.optInt("answer", 0) - 1
            val notes = o.optJSONArray("choiceNotes").strings()
            if (o.optString("id").isBlank()) problems += "id がありません"
            if ("/" in o.optString("id")) problems += "id に「/」は使えません"
            if (o.optString("subject").isBlank()) problems += "subject がありません"
            if (o.optString("stem").isBlank()) problems += "stem（問題文）がありません"
            if (choices.size < 2) problems += "choices は2つ以上必要です"
            if (answer !in choices.indices) problems += "answer は 1〜${choices.size} の番号にしてください"
            if (notes.isNotEmpty() && notes.size != choices.size) problems += "choiceNotes の数が choices と違います"
            val revision = o.optJSONObject("revision")?.let { r ->
                val before = if (r.has("beforeAnswer") && !r.isNull("beforeAnswer")) r.optInt("beforeAnswer") - 1 else null
                if (before != null && before !in choices.indices) problems += "revision.beforeAnswer の番号が範囲外です"
                Revision(
                    kind = r.optString("kind").ifBlank { "法改正" },
                    law = r.optString("law"),
                    effective = r.optString("effective"),
                    summary = r.optString("summary"),
                    beforeAnswer = before,
                )
            }
            if (problems.isNotEmpty()) {
                errors += "$label: ${problems.joinToString("、")}"
                continue
            }
            out += Question(
                id = o.getString("id"),
                subject = o.getString("subject"),
                topic = o.optString("topic"),
                stem = o.getString("stem"),
                choices = choices,
                answer = answer,
                explanation = o.optString("explanation"),
                choiceNotes = notes,
                sources = o.optJSONArray("sources").strings(),
                revision = revision,
                origin = o.optString("origin").ifBlank { defaultOrigin },
                imported = imported,
                fixedOrder = o.optBoolean("fixedOrder", false),
            )
        }
        return Result(out, errors)
    }

    /** parse で読める形に書き戻す（取り込んだ問題の保存用） */
    fun encode(questions: List<Question>): String = JSONObject().apply {
        put("questions", JSONArray().apply {
            questions.forEach { q ->
                put(JSONObject().apply {
                    put("id", q.id)
                    put("subject", q.subject)
                    put("topic", q.topic)
                    put("stem", q.stem)
                    put("choices", JSONArray(q.choices))
                    put("answer", q.answer + 1)
                    put("explanation", q.explanation)
                    if (q.choiceNotes.isNotEmpty()) put("choiceNotes", JSONArray(q.choiceNotes))
                    put("sources", JSONArray(q.sources))
                    put("origin", q.origin)
                    if (q.fixedOrder) put("fixedOrder", true)
                    q.revision?.let { r ->
                        put("revision", JSONObject().apply {
                            put("kind", r.kind)
                            put("law", r.law)
                            put("effective", r.effective)
                            put("summary", r.summary)
                            r.beforeAnswer?.let { put("beforeAnswer", it + 1) }
                        })
                    }
                })
            }
        })
    }.toString()

    private fun JSONArray?.strings(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }
    }
}
