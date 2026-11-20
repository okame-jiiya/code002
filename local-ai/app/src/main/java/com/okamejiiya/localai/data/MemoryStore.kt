package com.okamejiiya.localai.data

import android.content.Context
import com.okamejiiya.localai.domain.ChatSummary
import com.okamejiiya.localai.domain.MemoryItem
import com.okamejiiya.localai.domain.MemoryState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 記憶は端末内の 1 ファイル（filesDir/memory.json）に保存する。 */
class MemoryStore(context: Context) {
    private val file = File(context.filesDir, "memory.json")

    fun load(): MemoryState =
        if (!file.isFile) MemoryState() else runCatching { fromJson(file.readText()) }.getOrDefault(MemoryState())

    fun save(state: MemoryState) {
        val tmp = File(file.parentFile, "memory.json.tmp")
        tmp.writeText(toJson(state))
        tmp.renameTo(file)
    }

    fun toJson(s: MemoryState): String = JSONObject().apply {
        put("version", 1)
        put("enabled", s.enabled)
        put("autoApprove", s.autoApprove)
        put("items", JSONArray().apply {
            s.items.forEach {
                put(JSONObject().apply {
                    put("id", it.id)
                    put("kind", it.kind.name)
                    put("text", it.text)
                    put("createdAt", it.createdAt)
                    put("approved", it.approved)
                    put("auto", it.auto)
                })
            }
        })
        put("summaries", JSONArray().apply {
            s.summaries.forEach {
                put(JSONObject().apply {
                    put("sessionId", it.sessionId)
                    put("title", it.title)
                    put("summary", it.summary)
                    put("keywords", JSONArray(it.keywords))
                    put("updatedAt", it.updatedAt)
                    put("messageCount", it.messageCount)
                })
            }
        })
    }.toString(2)

    fun fromJson(text: String): MemoryState {
        val o = JSONObject(text)
        val items = o.optJSONArray("items") ?: JSONArray()
        val sums = o.optJSONArray("summaries") ?: JSONArray()
        return MemoryState(
            enabled = o.optBoolean("enabled", true),
            autoApprove = o.optBoolean("autoApprove", false),
            items = (0 until items.length()).map { i ->
                val m = items.getJSONObject(i)
                MemoryItem(
                    id = m.getString("id"),
                    kind = runCatching { MemoryItem.Kind.valueOf(m.getString("kind")) }
                        .getOrDefault(MemoryItem.Kind.PROFILE),
                    text = m.getString("text"),
                    createdAt = m.optLong("createdAt", 0),
                    approved = m.optBoolean("approved", true),
                    auto = m.optBoolean("auto", false),
                )
            },
            summaries = (0 until sums.length()).map { i ->
                val m = sums.getJSONObject(i)
                val kw = m.optJSONArray("keywords") ?: JSONArray()
                ChatSummary(
                    sessionId = m.getString("sessionId"),
                    title = m.optString("title", ""),
                    summary = m.getString("summary"),
                    keywords = (0 until kw.length()).map { kw.getString(it) },
                    updatedAt = m.optLong("updatedAt", 0),
                    messageCount = m.optInt("messageCount", 0),
                )
            },
        )
    }
}
