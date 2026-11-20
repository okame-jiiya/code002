package com.okamejiiya.localai.data

import android.content.Context
import com.okamejiiya.localai.domain.ChatMessage
import com.okamejiiya.localai.domain.ChatSession
import com.okamejiiya.localai.domain.Role
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 会話は 1 件 1 ファイル（filesDir/chats/<id>.json）で端末内にだけ保存する。 */
class ChatStore(context: Context) {
    private val dir = File(context.filesDir, "chats").apply { mkdirs() }

    fun list(): List<ChatSession> =
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { f -> runCatching { fromJson(JSONObject(f.readText())) }.getOrNull() }
            .sortedByDescending { it.updatedAt }

    fun save(session: ChatSession) {
        val tmp = File(dir, session.id + ".json.tmp")
        tmp.writeText(toJson(session).toString())
        tmp.renameTo(File(dir, session.id + ".json"))
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }

    private fun toJson(s: ChatSession) = JSONObject().apply {
        put("id", s.id)
        put("title", s.title)
        put("createdAt", s.createdAt)
        put("updatedAt", s.updatedAt)
        put("modelId", s.modelId)
        put("messages", JSONArray().apply {
            s.messages.forEach { m ->
                put(JSONObject().apply {
                    put("role", m.role.name)
                    put("text", m.text)
                    if (m.thought.isNotEmpty()) put("thought", m.thought)
                    put("createdAt", m.createdAt)
                    if (m.charsPerSecond > 0) put("cps", m.charsPerSecond)
                    if (m.error) put("error", true)
                    if (m.rating != 0) put("rating", m.rating)
                    if (m.photos.isNotEmpty()) put("photos", JSONArray(m.photos))
                })
            }
        })
    }

    private fun fromJson(o: JSONObject): ChatSession {
        val arr = o.getJSONArray("messages")
        val messages = (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            ChatMessage(
                role = Role.valueOf(m.getString("role")),
                text = m.getString("text"),
                thought = m.optString("thought", ""),
                createdAt = m.optLong("createdAt", 0),
                charsPerSecond = m.optDouble("cps", 0.0),
                error = m.optBoolean("error", false),
                rating = m.optInt("rating", 0),
                photos = m.optJSONArray("photos")?.let { a -> (0 until a.length()).map { a.getLong(it) } }.orEmpty(),
            )
        }
        return ChatSession(
            id = o.getString("id"),
            title = o.getString("title"),
            createdAt = o.getLong("createdAt"),
            updatedAt = o.getLong("updatedAt"),
            modelId = o.optString("modelId", ""),
            messages = messages,
        )
    }
}
