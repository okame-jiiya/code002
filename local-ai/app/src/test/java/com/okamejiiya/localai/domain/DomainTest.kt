package com.okamejiiya.localai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelUrlsTest {
    @Test
    fun blobUrlIsTurnedIntoDownloadUrl() {
        val r = ModelUrls.parse("https://huggingface.co/a/b/blob/main/my-model.litertlm")
        assertEquals(ModelUrls.Parsed.Ok("https://huggingface.co/a/b/resolve/main/my-model.litertlm", "my-model.litertlm"), r)
    }

    @Test
    fun queryStringIsIgnoredForFileName() {
        val r = ModelUrls.parse(" https://huggingface.co/a/b/resolve/main/x.litertlm?download=true ")
        assertTrue(r is ModelUrls.Parsed.Ok)
        assertEquals("x.litertlm", (r as ModelUrls.Parsed.Ok).fileName)
    }

    @Test
    fun percentEncodedNameIsDecoded() {
        assertEquals("日本 語.litertlm", ModelUrls.fileNameFromUrl("https://e.com/%E6%97%A5%E6%9C%AC%20%E8%AA%9E.litertlm"))
    }

    @Test
    fun rejectsOtherFormatsAndHttp() {
        assertTrue(ModelUrls.parse("https://e.com/model.gguf") is ModelUrls.Parsed.Error)
        assertTrue(ModelUrls.parse("http://e.com/model.litertlm") is ModelUrls.Parsed.Error)
        assertTrue(ModelUrls.parse("") is ModelUrls.Parsed.Error)
        assertTrue(ModelUrls.parse("https://e.com/") is ModelUrls.Parsed.Error)
    }

    @Test
    fun unsafeCharactersAreRemoved() {
        assertEquals("a_b_c.litertlm", ModelUrls.safeFileName("..a/b\\c.litertlm"))
    }

    @Test
    fun customSpecIsTextOnly() {
        val s = ModelUrls.customSpec("https://e.com/m.litertlm", "m.litertlm")
        assertEquals("custom:m", s.id)
        assertFalse(s.builtIn)
        assertFalse(s.supportsImage)
    }
}

class CatalogTest {
    @Test
    fun defaultIsGemma4AndIdsAreUnique() {
        val d = ModelCatalog.find(ModelCatalog.DEFAULT_ID, emptyList())
        assertNotNull(d)
        assertTrue(d!!.displayName.startsWith("Gemma 4"))
        assertEquals(ModelCatalog.builtIn.size, ModelCatalog.builtIn.map { it.id }.toSet().size)
        assertEquals(ModelCatalog.builtIn.size, ModelCatalog.builtIn.map { it.fileName }.toSet().size)
    }

    @Test
    fun builtInUrlsParseToTheirFileNames() {
        ModelCatalog.builtIn.forEach { spec ->
            val r = ModelUrls.parse(spec.url)
            assertEquals(spec.id, ModelUrls.Parsed.Ok(spec.url, spec.fileName), r)
        }
    }

    @Test
    fun customModelsAreFound() {
        val c = ModelUrls.customSpec("", "z.litertlm")
        assertEquals(c, ModelCatalog.find("custom:z", listOf(c)))
        assertNull(ModelCatalog.find("nope", listOf(c)))
    }
}

class ChatRulesTest {
    private fun u(t: String) = ChatMessage(Role.USER, t)
    private fun m(t: String, error: Boolean = false) = ChatMessage(Role.MODEL, t, error = error)

    @Test
    fun titleIsShortenedToOneLine() {
        assertEquals("新しい会話", ChatRules.titleFrom("  "))
        assertEquals("a b", ChatRules.titleFrom("a\n b"))
        val long = "あ".repeat(30)
        assertEquals("あ".repeat(ChatRules.TITLE_LENGTH) + "…", ChatRules.titleFrom(long))
    }

    @Test
    fun tokenEstimateCountsJapaneseAsOneEach() {
        assertEquals(3, ChatRules.estimateTokens("日本語"))
        assertEquals(2, ChatRules.estimateTokens("abcdefgh"))
        assertEquals(0, ChatRules.estimateTokens(""))
    }

    @Test
    fun historyKeepsNewestWithinBudgetAndStartsWithUser() {
        val msgs = listOf(u("あ".repeat(100)), m("い".repeat(100)), u("う".repeat(10)), m("え".repeat(10)))
        val h = ChatRules.historyForModel(msgs, budgetTokens = 140)
        // 新しい 2 件 + 古い応答 1 件は入るが、先頭が応答になるので外れる
        assertEquals(listOf(msgs[2], msgs[3]), h)
    }

    @Test
    fun errorRepliesAreNotSentToModel() {
        val msgs = listOf(u("q"), m("エラー", error = true), u("q2"))
        assertEquals(listOf(msgs[0], msgs[2]), ChatRules.historyForModel(msgs, 1000))
    }
}

class FormatTest {
    @Test
    fun bytesAndPercent() {
        assertEquals("3.66 GB", Format.bytes(3_659_530_240))
        assertEquals("585 MB", Format.bytes(584_717_280))
        assertEquals("—", Format.bytes(0))
        assertEquals(50, Format.percent(50, 100))
        assertEquals(100, Format.percent(150, 100))
        assertNull(Format.percent(1, 0))
    }
}
