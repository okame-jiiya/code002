package com.okamejiiya.localai.domain

enum class Role { USER, MODEL }

data class ChatMessage(
    val role: Role,
    val text: String,
    /** 思考モードで出た「考えた過程」。 */
    val thought: String = "",
    val createdAt: Long = 0,
    /** 応答の速さ（文字/秒）。モデルの応答にだけ入る。 */
    val charsPerSecond: Double = 0.0,
    val error: Boolean = false,
    /** 利用者の評価。1 = 良い、-1 = 良くない、0 = なし。話し方の好みを学ぶのに使う。 */
    val rating: Int = 0,
    /** AI が写真検索で見つけた写真（端末の写真の ID）。 */
    val photos: List<Long> = emptyList(),
)

data class ChatSession(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val modelId: String,
    val messages: List<ChatMessage>,
)

object ChatRules {
    const val TITLE_LENGTH = 24

    fun titleFrom(firstUserText: String): String {
        val oneLine = firstUserText.replace(Regex("\\s+"), " ").trim()
        if (oneLine.isEmpty()) return "新しい会話"
        return if (oneLine.length <= TITLE_LENGTH) oneLine else oneLine.take(TITLE_LENGTH) + "…"
    }

    /**
     * トークン数のおおよその見積もり。日本語などは 1 文字 ≒ 1 トークン、英数字は 4 文字 ≒ 1 トークン。
     */
    fun estimateTokens(text: String): Int {
        var wide = 0
        var narrow = 0
        for (c in text) if (c.code < 0x80) narrow++ else wide++
        return wide + (narrow + 3) / 4
    }

    /**
     * 会話を開き直したとき、モデルに渡す過去のやり取りを選ぶ。
     * 新しいものから予算内に収まるだけ残し、先頭が利用者の発言になるように揃える。
     * エラーになった応答は渡さない。
     */
    fun historyForModel(messages: List<ChatMessage>, budgetTokens: Int): List<ChatMessage> {
        val usable = messages.filter { !it.error && it.text.isNotBlank() }
        val picked = ArrayDeque<ChatMessage>()
        var used = 0
        for (m in usable.asReversed()) {
            val cost = estimateTokens(m.text) + 4
            if (used + cost > budgetTokens) break
            picked.addFirst(m)
            used += cost
        }
        while (picked.isNotEmpty() && picked.first().role != Role.USER) picked.removeFirst()
        return picked.toList()
    }
}
