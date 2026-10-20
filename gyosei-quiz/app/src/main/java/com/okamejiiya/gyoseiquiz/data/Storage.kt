package com.okamejiiya.gyoseiquiz.data

import com.okamejiiya.gyoseiquiz.domain.Attempt
import com.okamejiiya.gyoseiquiz.domain.QuestionStat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 学習記録と取り込んだ問題を端末内のファイルに保存する（通信なし） */
class Storage(private val dir: File) {
    private val progressFile = File(dir, "progress.json")
    private val importedFile = File(dir, "imported_questions.json")

    fun loadStats(): Map<String, QuestionStat> {
        if (!progressFile.exists()) return emptyMap()
        return runCatching { statsFromJson(JSONObject(progressFile.readText())) }.getOrElse { emptyMap() }
    }

    fun saveStats(stats: Map<String, QuestionStat>) = writeAtomic(progressFile, statsToJson(stats).toString())

    fun loadImported(): String? = if (importedFile.exists()) importedFile.readText() else null

    fun saveImported(text: String?) {
        if (text == null) importedFile.delete() else writeAtomic(importedFile, text)
    }

    private fun writeAtomic(file: File, text: String) {
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }

    companion object {
        fun statsToJson(stats: Map<String, QuestionStat>) = JSONObject().apply {
            put("v", 1)
            put("stats", JSONObject().apply {
                stats.forEach { (id, s) ->
                    put(id, JSONObject().apply {
                        put("attempts", s.attempts)
                        put("corrects", s.corrects)
                        put("wrongs", s.wrongs)
                        put("inReview", s.inReview)
                        put("reviewStreak", s.reviewStreak)
                        put("bookmarked", s.bookmarked)
                        put("history", JSONArray().apply {
                            s.history.forEach { a ->
                                put(JSONObject().apply {
                                    put("at", a.at)
                                    put("chosen", a.chosen)
                                    put("correct", a.correct)
                                })
                            }
                        })
                    })
                }
            })
        }

        fun statsFromJson(root: JSONObject): Map<String, QuestionStat> {
            val obj = root.optJSONObject("stats") ?: return emptyMap()
            return obj.keys().asSequence().associateWith { id ->
                val o = obj.getJSONObject(id)
                val h = o.optJSONArray("history") ?: JSONArray()
                QuestionStat(
                    history = (0 until h.length()).map {
                        val a = h.getJSONObject(it)
                        Attempt(a.optLong("at"), a.optInt("chosen"), a.optBoolean("correct"))
                    },
                    attempts = o.optInt("attempts"),
                    corrects = o.optInt("corrects"),
                    wrongs = o.optInt("wrongs"),
                    inReview = o.optBoolean("inReview"),
                    reviewStreak = o.optInt("reviewStreak"),
                    bookmarked = o.optBoolean("bookmarked"),
                )
            }
        }
    }
}
