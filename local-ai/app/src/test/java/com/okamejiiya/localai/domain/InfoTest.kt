package com.okamejiiya.localai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class InfoTest {
    private val zone = ZoneId.of("Asia/Tokyo")

    @Test fun parsesNhkRss() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>NHK</title>
            <item><title>東京で初雪</title><link>https://www3.nhk.or.jp/news/html/20261111/k1.html</link>
            <description>東京都心で初雪を観測しました。</description><pubDate>Wed, 11 Nov 2026 09:30:00 +0900</pubDate></item>
            <item><title>リンクなし</title><link></link></item>
            </channel></rss>"""
        val items = InfoRules.parseRss(xml, "NHK")
        assertEquals(1, items.size)
        assertEquals("東京で初雪", items[0].title)
        assertEquals("東京都心で初雪を観測しました。", items[0].summary)
        val out = InfoRules.newsForModel("主要ニュース", items, zone)
        assertTrue(out, out.contains("[1] 東京で初雪（NHK 11/11 9:30）"))
    }

    @Test fun parsesGoogleNewsRss() {
        val xml = """<rss><channel><item><title>円安が進む - 日本経済新聞</title>
            <link>https://news.google.com/rss/articles/abc</link>
            <pubDate>Wed, 11 Nov 2026 01:00:00 GMT</pubDate>
            <description>&lt;a href="x"&gt;円安が進む&lt;/a&gt;&amp;nbsp;&lt;font&gt;日本経済新聞&lt;/font&gt;</description>
            <source url="https://www.nikkei.com">日本経済新聞</source></item></channel></rss>"""
        val n = InfoRules.parseRss(xml, "Google ニュース").single()
        assertEquals("円安が進む", n.title)
        assertEquals("日本経済新聞", n.source)
        assertEquals("", n.summary)
        assertEquals(10, n.published!!.withZoneSameInstant(zone).hour)
    }

    @Test fun quakeText() {
        val out = InfoRules.quakesForModel(
            listOf(Quake("2026/11/11 08:12", "千葉県北西部", 4.3, InfoRules.intensity(40), InfoRules.tsunamiText("None"), InfoRules.intensity(30))),
        )
        assertTrue(out, out.contains("2026/11/11 08:12 千葉県北西部 M4.3 最大震度4（東京都内 震度3）、津波の心配なし"))
        assertEquals("5弱", InfoRules.intensity(45))
    }

    @Test fun holidays() {
        val all = mapOf(LocalDate.of(2026, 11, 23) to "勤労感謝の日", LocalDate.of(2027, 1, 1) to "元日")
        val out = InfoRules.holidaysForModel(all, LocalDate.of(2026, 11, 11), LocalDate.of(2026, 12, 31))
        assertTrue(out, out.contains("2026年11/23(月) 勤労感謝の日"))
        assertTrue(!out.contains("元日"))
    }
}
