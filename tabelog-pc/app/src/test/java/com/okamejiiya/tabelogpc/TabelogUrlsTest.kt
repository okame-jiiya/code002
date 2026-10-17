package com.okamejiiya.tabelogpc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabelogUrlsTest {
    @Test
    fun extractsUrlFromSharedText() {
        assertEquals(
            "https://tabelog.com/tokyo/A1301/A130101/13000001/",
            TabelogUrls.extractUrl("すし店 (銀座/寿司) - 食べログ https://tabelog.com/tokyo/A1301/A130101/13000001/"),
        )
        assertEquals("https://tabelog.com/tokyo/", TabelogUrls.extractUrl("ここ→https://tabelog.com/tokyo/。"))
        assertEquals("https://tabelog.com/x", TabelogUrls.extractUrl("「https://tabelog.com/x」"))
        assertNull(TabelogUrls.extractUrl("URLなし"))
        assertNull(TabelogUrls.extractUrl(null))
    }

    @Test
    fun recognisesTabelogHosts() {
        assertTrue(TabelogUrls.isTabelogHost("tabelog.com"))
        assertTrue(TabelogUrls.isTabelogHost("s.tabelog.com"))
        assertFalse(TabelogUrls.isTabelogHost("nottabelog.com"))
        assertFalse(TabelogUrls.isTabelogHost(null))
        assertEquals("tabelog.com", TabelogUrls.hostOf("https://Tabelog.com:443/tokyo/"))
        assertTrue(TabelogUrls.opensInApp("ssl.kakaku.com"))
        assertFalse(TabelogUrls.opensInApp("www.google.com"))
    }

    @Test
    fun convertsToPcUrl() {
        assertEquals(
            "https://tabelog.com/osaka/A2701/?a=1",
            TabelogUrls.toPcUrl("http://s.tabelog.com/osaka/A2701/?a=1"),
        )
        assertEquals("https://tabelog.com/", TabelogUrls.toPcUrl("https://tabelog.com/"))
        assertEquals("https://example.com/a", TabelogUrls.toPcUrl("https://example.com/a"))
    }

    @Test
    fun addsRankingSortToListPages() {
        assertEquals(
            "https://tabelog.com/tokyo/rstLst/?SrtT=rt",
            TabelogUrls.withRankingSort("https://tabelog.com/tokyo/rstLst/"),
        )
        assertEquals(
            "https://tabelog.com/tokyo/A1301/rstLst/sushi/?LstRange=SF&SrtT=rt",
            TabelogUrls.withRankingSort("https://tabelog.com/tokyo/A1301/rstLst/sushi/?SrtT=trend&LstRange=SF&Srt=D"),
        )
        assertEquals(
            "https://tabelog.com/map/?lat=35.6&SrtT=rt#top",
            TabelogUrls.withRankingSort("https://tabelog.com/map/?lat=35.6#top"),
        )
        assertNull(TabelogUrls.withRankingSort("https://tabelog.com/tokyo/A1301/A130101/13000001/"))
        assertNull(TabelogUrls.withRankingSort("https://example.com/rstLst/"))
    }

    @Test
    fun buildsDesktopUserAgent() {
        val webView = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP2A; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.39 Mobile Safari/537.36"
        val ua = TabelogUrls.desktopUserAgent(webView)
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            ua,
        )
        assertFalse(ua.contains("Mobile"))
        assertFalse(ua.contains("Android"))
        assertTrue(TabelogUrls.desktopUserAgent(null).contains("Chrome/140.0.0.0"))
    }
}
