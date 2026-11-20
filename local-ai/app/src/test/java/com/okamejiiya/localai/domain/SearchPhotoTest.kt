package com.okamejiiya.localai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId

class SearchPhotoTest {
    private val ddg = """
        <html><body>
        <div class="result results_links results_links_deep result--ad">
          <a class="result__a" href="https://ad.example.com/">広告</a>
        </div>
        <div class="result results_links results_links_deep web-result">
          <h2 class="result__title"><a rel="nofollow" class="result__a"
            href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.jma.go.jp%2Fbosai%2Fforecast%2F&amp;rut=abc">気象庁 天気予報</a></h2>
          <a class="result__snippet" href="#">全国の<b>天気予報</b>を掲載しています。</a>
        </div>
        <div class="result results_links web-result">
          <a class="result__a" href="https://tenki.jp/">tenki.jp</a>
          <div class="result__snippet">日本気象協会の天気予報</div>
        </div>
        <div class="result web-result">
          <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Ftenki.jp%2F">重複</a>
        </div>
        </body></html>
    """.trimIndent()

    @Test fun parsesDuckDuckGoResults() {
        val hits = WebSearchRules.parseDuckDuckGo(ddg)
        assertEquals(2, hits.size)
        assertEquals("気象庁 天気予報", hits[0].title)
        assertEquals("https://www.jma.go.jp/bosai/forecast/", hits[0].url)
        assertEquals("全国の天気予報を掲載しています。", hits[0].snippet)
        assertEquals("https://tenki.jp/", hits[1].url)
    }

    @Test fun detectsBlockPage() {
        assertTrue(WebSearchRules.looksBlocked("<div class=\"anomaly-modal__title\">"))
        assertFalse(WebSearchRules.looksBlocked(ddg))
    }

    @Test fun extractsPageText() {
        val html = "<html><head><title>記事</title><script>var x=1</script></head><body>" +
            "<nav>メニュー</nav><article><h1>見出し</h1><p>本文 です。</p></article><footer>著作権</footer></body></html>"
        val (title, text) = WebSearchRules.pageText(html)
        assertEquals("記事", title)
        assertEquals("見出し 本文 です。", text)
        val long = WebSearchRules.pageText("<body><p>${"あ".repeat(50)}</p></body>", max = 10).second
        assertTrue(long.startsWith("ああああああああああ…"))
    }

    @Test fun formatsForModelWithNumbers() {
        val out = WebSearchRules.forModel("天気", listOf(SearchHit("A", "https://a.jp/", "説明")), "DuckDuckGo")
        assertTrue(out.contains("[1] A"))
        assertTrue(out.contains("https://a.jp/"))
        assertTrue(WebSearchRules.forModel("天気", emptyList(), "x").contains("ありませんでした"))
    }

    @Test fun refusesLocalUrls() {
        assertTrue(WebSearchRules.isFetchable("https://www.example.co.jp/page?a=1"))
        assertFalse(WebSearchRules.isFetchable("http://192.168.1.1/admin"))
        assertFalse(WebSearchRules.isFetchable("http://localhost:8080/"))
        assertFalse(WebSearchRules.isFetchable("file:///sdcard/a.txt"))
        assertFalse(WebSearchRules.isFetchable("javascript:alert(1)"))
    }

    private fun day(s: String) = LocalDate.parse(s).atStartOfDay(ZoneId.of("Asia/Tokyo")).toInstant().toEpochMilli()

    private val index = listOf(
        PhotoVector(1, day("2026-08-01"), PhotoIndexRules.normalize(floatArrayOf(1f, 0f, 0f))),
        PhotoVector(2, day("2026-08-15"), PhotoIndexRules.normalize(floatArrayOf(0.8f, 0.6f, 0f))),
        PhotoVector(3, day("2026-10-01"), PhotoIndexRules.normalize(floatArrayOf(0f, 0f, 1f))),
    )

    @Test fun searchesBySimilarityAndDate() {
        val all = PhotoIndexRules.search(index, floatArrayOf(2f, 0f, 0f))
        assertEquals(listOf(1L, 2L, 3L), all.map { it.id })
        assertEquals(1f, all[0].score, 1e-5f)
        val summer = PhotoIndexRules.search(index, floatArrayOf(0f, 0f, 1f), from = day("2026-08-10"), to = day("2026-09-01"))
        assertEquals(listOf(2L), summer.map { it.id })
        val newest = PhotoIndexRules.search(index, null, limit = 2)
        assertEquals(listOf(3L, 2L), newest.map { it.id })
        assertEquals(listOf(1L, 2L), PhotoIndexRules.search(index, floatArrayOf(1f, 0f, 0f), minScore = 0.5f).map { it.id })
    }

    @Test fun indexRoundTrip() {
        val out = ByteArrayOutputStream()
        PhotoIndexRules.write(out, index)
        val back = PhotoIndexRules.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(index.map { it.id }, back.map { it.id })
        assertEquals(index[1].takenAt, back[1].takenAt)
        assertEquals(index[1].vector.toList(), back[1].vector.toList())
    }

    @Test fun photoMessageForModel() {
        val zone = ZoneId.of("Asia/Tokyo")
        val hits = listOf(PhotoHit(1, day("2026-08-01"), 0.3f), PhotoHit(2, day("2026-08-01"), 0.2f))
        val msg = PhotoIndexRules.forModel("海", hits, 100, zone)
        assertTrue(msg, msg.contains("「海」に近い写真を 2 枚"))
        assertTrue(msg, msg.contains("8/1(土) 2枚"))
        assertTrue(PhotoIndexRules.forModel("海", emptyList(), 0, zone).contains("索引がまだありません"))
    }
}
