package com.okamejiiya.localai.domain

/** 覚えている事柄 1 件。 */
data class MemoryItem(
    val id: String,
    val kind: Kind,
    val text: String,
    val createdAt: Long,
    /** false = AI が見つけた候補で、利用者の承認待ち。 */
    val approved: Boolean,
    /** AI が会話から見つけたか、利用者が自分で書いたか。 */
    val auto: Boolean,
) {
    enum class Kind(val label: String) { PROFILE("プロフィール"), STYLE("話し方の好み") }
}

/** 会話 1 件の要約。似た話題のときに思い出して使う。 */
data class ChatSummary(
    val sessionId: String,
    val title: String,
    val summary: String,
    val keywords: List<String>,
    val updatedAt: Long,
    /** 要約したときの発言数＋評価数（[MemoryRules.learningMark]）。増えていたら要約し直す。 */
    val messageCount: Int,
)

data class MemoryState(
    val enabled: Boolean = true,
    /** true なら候補を承認なしで使う。 */
    val autoApprove: Boolean = false,
    val items: List<MemoryItem> = emptyList(),
    val summaries: List<ChatSummary> = emptyList(),
)

/** AI に会話を読ませて取り出した結果。 */
data class Extraction(
    val summary: String,
    val keywords: List<String>,
    val profile: List<String>,
    val style: List<String>,
)

object MemoryRules {
    /** 指示文に入れる記憶の上限（文字数）。小さいモデルの読む量を抑える。 */
    const val PROFILE_BUDGET = 800
    const val SUMMARY_BUDGET = 900
    const val MAX_SUMMARIES = 3
    const val MIN_MESSAGES_TO_LEARN = 2

    /**
     * 会話を読んで覚えることを書き出させる指示。
     * 小さいモデルでも崩れにくいよう、JSON ではなく見出し付きの行で答えさせる。
     */
    fun extractionPrompt(session: ChatSession, known: List<MemoryItem>): String = buildString {
        appendLine("次の会話を読み、あとで役立つことを書き出してください。必ず次の形式だけで答えてください。")
        appendLine("要約: （会話の内容を2〜3文で）")
        appendLine("キーワード: （話題の語を5個まで、読点区切り）")
        appendLine("プロフィール:")
        appendLine("- （利用者本人について、会話からはっきり分かった長く変わらない事実。職業・関心・家族・住まい・使う道具など。無ければ「なし」）")
        appendLine("好み:")
        appendLine("- （利用者が望む答え方。長さ・口調・形式など。会話中の指摘や評価から分かるものだけ。無ければ「なし」）")
        appendLine()
        appendLine("注意: 推測は書かない。一時的な用事は書かない。パスワードや口座番号などの秘密は書かない。")
        if (known.isNotEmpty()) {
            appendLine("すでに覚えていること（同じ内容は書かない）:")
            known.take(30).forEach { appendLine("・${it.text}") }
        }
        appendLine()
        appendLine("--- 会話 ---")
        val lines = session.messages.filter { !it.error }.map { m ->
            val who = if (m.role == Role.USER) "利用者" else "AI"
            val rate = when (m.rating) { 1 -> "（利用者の評価: 良い）"; -1 -> "（利用者の評価: 良くない）"; else -> "" }
            "$who$rate: ${m.text.take(600)}"
        }
        // 長い会話は新しい方を優先して 6000 文字まで
        var total = 0
        val kept = ArrayDeque<String>()
        for (l in lines.asReversed()) {
            if (total + l.length > 6000) break
            kept.addFirst(l)
            total += l.length
        }
        kept.forEach { appendLine(it) }
    }

    /** 抽出結果の行を読む。形式が崩れていても読めるところだけ拾う。 */
    fun parseExtraction(raw: String): Extraction {
        var summary = ""
        var keywords = emptyList<String>()
        val profile = mutableListOf<String>()
        val style = mutableListOf<String>()
        var section = ""
        for (line0 in raw.lines()) {
            val line = line0.trim().removePrefix("**").replace("**", "").trim()
            if (line.isEmpty()) continue
            val head = Regex("^(要約|キーワード|プロフィール|好み)\\s*[:：]\\s*(.*)$").find(line)
            if (head != null) {
                section = head.groupValues[1]
                val rest = head.groupValues[2].trim()
                when (section) {
                    "要約" -> summary = rest
                    "キーワード" -> keywords = splitList(rest)
                    "プロフィール" -> addBullet(rest, profile)
                    "好み" -> addBullet(rest, style)
                }
                continue
            }
            when (section) {
                "要約" -> summary = (summary + " " + line).trim()
                "キーワード" -> keywords = keywords + splitList(line)
                "プロフィール" -> addBullet(line, profile)
                "好み" -> addBullet(line, style)
            }
        }
        return Extraction(summary.take(400), keywords.distinct().take(8), profile.take(5), style.take(5))
    }

    private fun splitList(s: String): List<String> =
        s.split('、', ',', '，', '・', '/', '／').map { it.trim().trim('「', '」') }
            .filter { it.isNotEmpty() && it != "なし" }

    private val NONE = Regex("^(なし|無し|特になし|ありません|不明)[。.]?$")

    private fun addBullet(s: String, out: MutableList<String>) {
        val t = s.trim().removePrefix("-").removePrefix("・").removePrefix("*").trim()
        if (t.isEmpty() || NONE.matches(t) || t.startsWith("（")) return
        if (looksSecret(t)) return
        if (t.length > 120) return
        out.add(t)
    }

    /** 秘密らしい内容は覚えない。 */
    fun looksSecret(t: String): Boolean =
        Regex("パスワード|暗証|PIN|口座番号|カード番号|マイナンバー|\\d{7,}").containsMatchIn(t)

    // ---------------- 似ているかどうか ----------------

    /** 日本語にも効くよう、2 文字ずつの組（バイグラム）で比べる。 */
    fun bigrams(s: String): Set<String> {
        val t = s.lowercase().filter { it.isLetterOrDigit() }
        if (t.length < 2) return if (t.isEmpty()) emptySet() else setOf(t)
        return (0 until t.length - 1).map { t.substring(it, it + 2) }.toSet()
    }

    fun similarity(a: String, b: String): Double {
        val x = bigrams(a)
        val y = bigrams(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        val inter = x.intersect(y).size.toDouble()
        return inter / (x.size + y.size - inter)
    }

    /** すでに同じような記憶があれば true。 */
    fun isDuplicate(text: String, existing: List<MemoryItem>): Boolean =
        existing.any { similarity(it.text, text) >= 0.55 }

    /**
     * 抽出結果を今の記憶に反映する。新しい事柄は候補（autoApprove なら承認済み）として足し、
     * 要約は会話ごとに置き換える。
     */
    fun merge(
        state: MemoryState,
        session: ChatSession,
        ex: Extraction,
        now: Long,
        newId: () -> String,
    ): MemoryState {
        val items = state.items.toMutableList()
        fun add(kind: MemoryItem.Kind, list: List<String>) {
            for (t in list) {
                if (isDuplicate(t, items)) continue
                items.add(MemoryItem(newId(), kind, t, now, approved = state.autoApprove, auto = true))
            }
        }
        add(MemoryItem.Kind.PROFILE, ex.profile)
        add(MemoryItem.Kind.STYLE, ex.style)
        val summaries = if (ex.summary.isBlank()) {
            state.summaries
        } else {
            state.summaries.filterNot { it.sessionId == session.id } + ChatSummary(
                sessionId = session.id,
                title = session.title,
                summary = ex.summary,
                keywords = ex.keywords,
                updatedAt = now,
                messageCount = learningMark(session),
            )
        }
        return state.copy(items = items, summaries = summaries.sortedByDescending { it.updatedAt })
    }

    /** 要約し直す必要があるか（新しい発言が増えたか）。 */
    fun needsLearning(state: MemoryState, session: ChatSession): Boolean {
        if (!state.enabled) return false
        val n = session.messages.count { !it.error }
        if (n < MIN_MESSAGES_TO_LEARN) return false
        val s = state.summaries.firstOrNull { it.sessionId == session.id } ?: return true
        return learningMark(session) > s.messageCount
    }

    /** 発言が増えるか、👍👎 が付くと増える数。 */
    fun learningMark(session: ChatSession): Int =
        session.messages.size + session.messages.count { it.rating != 0 }

    /** 今の話題に近い過去の会話の要約を選ぶ（今の会話自身は除く）。 */
    fun relevantSummaries(state: MemoryState, query: String, excludeSessionId: String?): List<ChatSummary> {
        if (query.isBlank()) return emptyList()
        return state.summaries.asSequence()
            .filter { it.sessionId != excludeSessionId }
            .map { s -> s to similarity(query, s.title + " " + s.summary + " " + s.keywords.joinToString(" ")) }
            .filter { it.second >= 0.04 }
            .sortedByDescending { it.second }
            .take(MAX_SUMMARIES)
            .map { it.first }
            .toList()
    }

    /** 基本の指示に記憶を書き足した指示文を作る。 */
    fun buildSystemPrompt(base: String, state: MemoryState, related: List<ChatSummary>): String {
        if (!state.enabled) return base
        val active = state.items.filter { it.approved }
        val profile = active.filter { it.kind == MemoryItem.Kind.PROFILE }
        val style = active.filter { it.kind == MemoryItem.Kind.STYLE }
        if (profile.isEmpty() && style.isEmpty() && related.isEmpty()) return base
        return buildString {
            append(base.trim())
            appendLine()
            appendLine()
            if (profile.isNotEmpty()) {
                appendLine("【利用者について覚えていること】")
                appendWithin(profile.map { it.text }, PROFILE_BUDGET)
            }
            if (style.isNotEmpty()) {
                appendLine("【利用者が好む答え方】")
                appendWithin(style.map { it.text }, PROFILE_BUDGET)
            }
            if (related.isNotEmpty()) {
                appendLine("【関係しそうな過去の会話】")
                appendWithin(related.map { "${it.title}: ${it.summary}" }, SUMMARY_BUDGET)
            }
            append("これらは必要なときだけ自然に使い、覚えていることをいちいち言わないでください。")
        }
    }

    private fun StringBuilder.appendWithin(lines: List<String>, budget: Int) {
        var used = 0
        for (l in lines) {
            if (used + l.length > budget) break
            appendLine("・$l")
            used += l.length
        }
    }
}
