package com.okamejiiya.localai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTest {
    private fun session(id: String, vararg texts: String, rating: Int = 0) = ChatSession(
        id = id, title = "t$id", createdAt = 0, updatedAt = 0, modelId = "m",
        messages = texts.mapIndexed { i, t ->
            ChatMessage(if (i % 2 == 0) Role.USER else Role.MODEL, t, rating = if (i % 2 == 1) rating else 0)
        },
    )

    @Test
    fun parsesWellFormedExtraction() {
        val raw = """
            要約: 太陽光発電の売電価格について相談した。FIPへの移行を検討中。
            キーワード: 太陽光、FIP、売電
            プロフィール:
            - 千葉県で低圧の太陽光発電所を持っている
            - なし
            好み:
            - 結論から短く答えてほしい
        """.trimIndent()
        val ex = MemoryRules.parseExtraction(raw)
        assertTrue(ex.summary.startsWith("太陽光発電"))
        assertEquals(listOf("太陽光", "FIP", "売電"), ex.keywords)
        assertEquals(listOf("千葉県で低圧の太陽光発電所を持っている"), ex.profile)
        assertEquals(listOf("結論から短く答えてほしい"), ex.style)
    }

    @Test
    fun parsesLooseFormattingAndSkipsNoneAndSecrets() {
        val raw = "**要約**：猫の話。\n**プロフィール**： なし\n好み：- 箇条書きが好き\n・暗証番号は1234\n- 口座番号 12345678"
        val ex = MemoryRules.parseExtraction(raw)
        assertEquals("猫の話。", ex.summary)
        assertTrue(ex.profile.isEmpty())
        assertEquals(listOf("箇条書きが好き"), ex.style)
    }

    @Test
    fun mergeAddsCandidatesWithoutDuplicatesAndReplacesSummary() {
        var n = 0
        val s = session("a", "q", "a")
        val start = MemoryState(
            items = listOf(MemoryItem("x", MemoryItem.Kind.STYLE, "結論から短く答えてほしい", 0, approved = true, auto = false)),
            summaries = listOf(ChatSummary("a", "old", "古い要約", emptyList(), 0, 1)),
        )
        val ex = Extraction("新しい要約", listOf("k"), listOf("猫を2匹飼っている"), listOf("結論から短く答えて欲しい"))
        val merged = MemoryRules.merge(start, s, ex, now = 5) { "id${n++}" }
        assertEquals(2, merged.items.size)
        val added = merged.items.last()
        assertEquals("猫を2匹飼っている", added.text)
        assertFalse(added.approved)
        assertTrue(added.auto)
        assertEquals(listOf("新しい要約"), merged.summaries.map { it.summary })
        assertEquals(MemoryRules.learningMark(s), merged.summaries.single().messageCount)
    }

    @Test
    fun autoApproveMakesItemsActive() {
        val merged = MemoryRules.merge(
            MemoryState(autoApprove = true), session("a", "q", "a"),
            Extraction("", emptyList(), listOf("東京在住"), emptyList()), 0,
        ) { "id" }
        assertTrue(merged.items.single().approved)
        assertTrue(merged.summaries.isEmpty())
    }

    @Test
    fun needsLearningWhenNewMessagesOrRatings() {
        val s = session("a", "q", "a")
        assertTrue(MemoryRules.needsLearning(MemoryState(), s))
        assertFalse(MemoryRules.needsLearning(MemoryState(enabled = false), s))
        assertFalse(MemoryRules.needsLearning(MemoryState(), session("b", "q")))
        val learned = MemoryState(summaries = listOf(ChatSummary("a", "", "x", emptyList(), 0, MemoryRules.learningMark(s))))
        assertFalse(MemoryRules.needsLearning(learned, s))
        assertTrue(MemoryRules.needsLearning(learned, session("a", "q", "a", "q2")))
        assertTrue(MemoryRules.needsLearning(learned, session("a", "q", "a", rating = -1)))
    }

    @Test
    fun relevantSummariesPickSimilarTopicsOnly() {
        val state = MemoryState(
            summaries = listOf(
                ChatSummary("1", "相続", "遺言書の書き方と相続税の基礎控除について", listOf("相続", "遺言"), 0, 2),
                ChatSummary("2", "料理", "カレーのスパイスの配合", listOf("カレー"), 0, 2),
                ChatSummary("3", "今の会話", "相続の話", emptyList(), 0, 2),
            ),
        )
        val r = MemoryRules.relevantSummaries(state, "相続税の基礎控除はいくら？", excludeSessionId = "3")
        assertEquals(listOf("1"), r.map { it.sessionId })
        assertTrue(MemoryRules.relevantSummaries(state, "", null).isEmpty())
    }

    @Test
    fun systemPromptIncludesOnlyApprovedItems() {
        val state = MemoryState(
            items = listOf(
                MemoryItem("1", MemoryItem.Kind.PROFILE, "大阪在住", 0, approved = true, auto = true),
                MemoryItem("2", MemoryItem.Kind.PROFILE, "未承認の事柄", 0, approved = false, auto = true),
                MemoryItem("3", MemoryItem.Kind.STYLE, "敬語は不要", 0, approved = true, auto = false),
            ),
        )
        val p = MemoryRules.buildSystemPrompt("基本", state, emptyList())
        assertTrue(p.startsWith("基本"))
        assertTrue(p.contains("・大阪在住"))
        assertTrue(p.contains("・敬語は不要"))
        assertFalse(p.contains("未承認"))
        assertEquals("基本", MemoryRules.buildSystemPrompt("基本", state.copy(enabled = false), emptyList()))
        assertEquals("基本", MemoryRules.buildSystemPrompt("基本", MemoryState(), emptyList()))
    }

    @Test
    fun extractionPromptListsKnownItemsAndRatings() {
        val p = MemoryRules.extractionPrompt(
            session("a", "質問です", "答えです", rating = -1),
            listOf(MemoryItem("1", MemoryItem.Kind.PROFILE, "大阪在住", 0, approved = true, auto = true)),
        )
        assertTrue(p.contains("・大阪在住"))
        assertTrue(p.contains("利用者: 質問です"))
        assertTrue(p.contains("AI（利用者の評価: 良くない）: 答えです"))
    }
}
