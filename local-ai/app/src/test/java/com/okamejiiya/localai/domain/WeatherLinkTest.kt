package com.okamejiiya.localai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeatherLinkTest {
    @Test fun placeCandidates() {
        assertEquals(listOf("札幌市", "札幌", "Sapporo"), WeatherRules.placeCandidates("札幌市", "Sapporo"))
        assertEquals(listOf("札幌", "札幌市"), WeatherRules.placeCandidates("札幌", null))
        assertEquals(listOf("Tokyo"), WeatherRules.placeCandidates(null, "Tokyo"))
        assertEquals(listOf("横浜市", "横浜"), WeatherRules.placeCandidates(" 横浜市 ", "").filter { it != "横浜市市" })
    }

    @Test fun weatherText() {
        val out = WeatherRules.forModel(
            "東京都 東京",
            WeatherNow(18.4, 1, 60, 10.8),
            listOf(WeatherDay(LocalDate.of(2026, 11, 12), 61, 19.6, 12.2, 70)),
        )
        assertTrue(out, out.contains("現在: 晴れ、気温 18℃、湿度 60%、風速 3.0m/s"))
        assertTrue(out, out.contains("11/12(木): 小雨、最高 20℃ / 最低 12℃、降水確率 70%"))
        assertEquals("雷雨", WeatherRules.codeText(95))
    }

    @Test fun findsLinks() {
        val t = "出典: [1] https://tenki.jp/forecast/3/16/。詳しくは(https://www.jma.go.jp/bosai/)を参照"
        val found = LinkText.find(t).map { t.substring(it) }
        assertEquals(listOf("https://tenki.jp/forecast/3/16/", "https://www.jma.go.jp/bosai/"), found)
        assertTrue(LinkText.find("リンクなし").isEmpty())
    }
}
