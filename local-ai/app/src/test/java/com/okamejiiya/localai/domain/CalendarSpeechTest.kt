package com.okamejiiya.localai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class CalendarRulesTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")

    @Test
    fun nowTextHasDateAndWeekday() {
        val t = CalendarRules.nowText(ZonedDateTime.of(2026, 11, 10, 9, 5, 0, 0, tokyo))
        assertTrue(t, t.startsWith("現在の日時は2026年11月10日(火) 09:05"))
    }

    @Test
    fun parsesTimes() {
        assertEquals(LocalTime.of(9, 30), CalendarRules.parseTime("9:30"))
        assertEquals(LocalTime.of(14, 0), CalendarRules.parseTime("14時"))
        assertEquals(LocalTime.of(14, 15), CalendarRules.parseTime("14時15分"))
        assertEquals(null, CalendarRules.parseTime("25:00"))
        assertEquals(null, CalendarRules.parseTime("午後"))
        assertEquals(LocalDate.of(2026, 11, 12), CalendarRules.parseDate("2026/11/12"))
    }

    @Test
    fun timedDraftDefaultsToOneHour() {
        val r = CalendarRules.draft("打合せ", "2026-11-12", "10:00", null, "会議室A", null, tokyo)
        val d = (r as CalendarRules.DraftResult.Ok).draft
        assertEquals(60 * 60 * 1000L, d.endMillis - d.startMillis)
        assertEquals("11/12(木) 10:00〜11:00 打合せ ＠会議室A", CalendarRules.describe(d, tokyo))
    }

    @Test
    fun allDayDraftUsesUtcMidnight() {
        val d = (CalendarRules.draft("休み", "2026-11-23", null, null, null, null, tokyo) as CalendarRules.DraftResult.Ok).draft
        assertTrue(d.allDay)
        assertEquals(0L, d.startMillis % 86_400_000L)
        assertEquals(86_400_000L, d.endMillis - d.startMillis)
        assertEquals("11/23(月) 終日 休み", CalendarRules.describe(d, tokyo))
    }

    @Test
    fun endBeforeStartRollsToNextDay() {
        val d = (CalendarRules.draft("夜勤", "2026-11-12", "22:00", "06:00", null, null, tokyo) as CalendarRules.DraftResult.Ok).draft
        assertEquals(8 * 3600 * 1000L, d.endMillis - d.startMillis)
    }

    @Test
    fun badInputsAreErrors() {
        assertTrue(CalendarRules.draft("", "2026-11-12", null, null, null, null, tokyo) is CalendarRules.DraftResult.Error)
        assertTrue(CalendarRules.draft("x", "来週", null, null, null, null, tokyo) is CalendarRules.DraftResult.Error)
        assertTrue(CalendarRules.draft("x", "2026-11-12", "朝", null, null, null, tokyo) is CalendarRules.DraftResult.Error)
    }

    @Test
    fun rangeClampsDays() {
        val today = LocalDate.of(2026, 11, 10)
        val (a, b) = CalendarRules.range(null, 100, tokyo, today)
        assertEquals(31L * 86_400_000L, b - a)
        assertEquals(today.atStartOfDay(tokyo).toInstant().toEpochMilli(), a)
    }

    @Test
    fun listForModelDescribesEvents() {
        val from = LocalDate.of(2026, 11, 12).atStartOfDay(tokyo).toInstant().toEpochMilli()
        val to = from + 86_400_000L
        assertTrue(CalendarRules.listForModel(emptyList(), from, to, tokyo).contains("予定はありません"))
        val e = CalendarEvent("歯医者", from + 9 * 3600_000L, from + 10 * 3600_000L, false)
        val text = CalendarRules.listForModel(listOf(e), from, to, tokyo)
        assertTrue(text, text.contains("- 11/12(木) 9:00〜10:00 歯医者"))
    }
}

class SpeechTest {
    @Test
    fun splitsIntoSentencesAsTextArrives() {
        val s = SentenceSplitter(minLength = 4)
        assertEquals(emptyList<String>(), s.push("こんにち"))
        assertEquals(listOf("こんにちは。"), s.push("は。明日"))
        assertEquals(listOf("明日は晴れです！"), s.push("は晴れです！は"))
        assertEquals(listOf("は"), s.flush())
        assertEquals(emptyList<String>(), s.flush())
    }

    @Test
    fun shortPiecesAreJoined() {
        val s = SentenceSplitter(minLength = 8)
        assertEquals(listOf("はい。わかりました。"), s.push("はい。わかりました。"))
    }

    @Test
    fun cleanRemovesMarkdownAndUrls() {
        assertEquals("見出し 太字 です リンク", SpeechText.clean("## 見出し\n**太字** です https://example.com/a"))
        assertEquals("項目", SpeechText.clean("- 項目"))
    }
}
