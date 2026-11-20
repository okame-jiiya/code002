package com.okamejiiya.localai.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** 端末のカレンダーにある予定 1 件。 */
data class CalendarEvent(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean,
    val location: String = "",
    val calendarName: String = "",
)

/** 登録しようとしている予定（利用者の確認待ち）。 */
data class EventDraft(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean,
    val location: String = "",
    val description: String = "",
)

object CalendarRules {
    const val DEFAULT_MINUTES = 60
    const val MAX_DAYS = 31

    private val WEEK = listOf("月", "火", "水", "木", "金", "土", "日")

    fun weekday(d: LocalDate): String = WEEK.get(d.dayOfWeek.value - 1)

    /** モデルに今の日時を教えるための一文。 */
    fun nowText(now: ZonedDateTime): String =
        "現在の日時は${now.year}年${now.monthValue}月${now.dayOfMonth}日(${weekday(now.toLocalDate())}) " +
            "${"%02d".format(now.hour)}:${"%02d".format(now.minute)}（${now.zone.getDisplayName(TextStyle.SHORT, Locale.JAPAN)}）です。"

    fun parseDate(s: String?): LocalDate? = s?.trim()?.takeIf { it.isNotEmpty() }?.let {
        runCatching { LocalDate.parse(it.replace('/', '-')) }.getOrNull()
    }

    /** "9:30" "09:30" "9時30分" "9時" などを読む。 */
    fun parseTime(s: String?): LocalTime? {
        val t = s?.trim().orEmpty()
        if (t.isEmpty()) return null
        val m = Regex("^(\\d{1,2})(?:[:：時](\\d{1,2})?分?)?$").find(t) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        if (h !in 0..23 || min !in 0..59) return null
        return LocalTime.of(h, min)
    }

    /** 予定を探す期間。日付が読めなければ今日から。日数は 1〜31 に収める。 */
    fun range(startDate: String?, days: Int?, zone: ZoneId, today: LocalDate): Pair<Long, Long> {
        val d = parseDate(startDate) ?: today
        val n = (days ?: 1).coerceIn(1, MAX_DAYS)
        val start = d.atStartOfDay(zone)
        return start.toInstant().toEpochMilli() to start.plusDays(n.toLong()).toInstant().toEpochMilli()
    }

    sealed interface DraftResult {
        data class Ok(val draft: EventDraft) : DraftResult
        data class Error(val message: String) : DraftResult
    }

    /**
     * モデルが渡した文字列から登録用の予定を作る。
     * 開始時刻が無ければ終日、終了時刻が無ければ 1 時間。終日の予定は Android の決まりで UTC の 0 時で表す。
     */
    fun draft(
        title: String?,
        date: String?,
        startTime: String?,
        endTime: String?,
        location: String?,
        description: String?,
        zone: ZoneId,
    ): DraftResult {
        val t = title?.trim().orEmpty()
        if (t.isEmpty()) return DraftResult.Error("予定の名前がありません")
        val d = parseDate(date) ?: return DraftResult.Error("日付は YYYY-MM-DD の形で指定してください（受け取った値: $date）")
        val st = parseTime(startTime)
        if (!startTime.isNullOrBlank() && st == null) return DraftResult.Error("開始時刻が読めません: $startTime")
        val loc = location?.trim().orEmpty()
        val desc = description?.trim().orEmpty()
        if (st == null) {
            val utc = ZoneId.of("UTC")
            val s = d.atStartOfDay(utc).toInstant().toEpochMilli()
            val e = d.plusDays(1).atStartOfDay(utc).toInstant().toEpochMilli()
            return DraftResult.Ok(EventDraft(t, s, e, allDay = true, location = loc, description = desc))
        }
        val start = d.atTime(st).atZone(zone)
        var end = parseTime(endTime)?.let { d.atTime(it).atZone(zone) } ?: start.plusMinutes(DEFAULT_MINUTES.toLong())
        // 終了が開始より前なら翌日にまたがるとみなす
        if (!end.isAfter(start)) end = end.plusDays(1)
        if (Duration.between(start, end).toHours() > 24) end = start.plusMinutes(DEFAULT_MINUTES.toLong())
        return DraftResult.Ok(
            EventDraft(t, start.toInstant().toEpochMilli(), end.toInstant().toEpochMilli(), false, loc, desc),
        )
    }

    private val HM = DateTimeFormatter.ofPattern("H:mm")

    fun dayLabel(d: LocalDate): String = "${d.monthValue}/${d.dayOfMonth}(${weekday(d)})"

    /** 「11/12(水) 10:00〜11:00 打合せ ＠会議室」の形。 */
    fun describe(title: String, startMillis: Long, endMillis: Long, allDay: Boolean, location: String, zone: ZoneId): String {
        val z = if (allDay) ZoneId.of("UTC") else zone
        val s = Instant.ofEpochMilli(startMillis).atZone(z)
        val e = Instant.ofEpochMilli(endMillis).atZone(z)
        val time = if (allDay) {
            val lastDay = e.minusNanos(1).toLocalDate()
            if (lastDay == s.toLocalDate()) "${dayLabel(s.toLocalDate())} 終日" else "${dayLabel(s.toLocalDate())}〜${dayLabel(lastDay)} 終日"
        } else if (e.toLocalDate() == s.toLocalDate()) {
            "${dayLabel(s.toLocalDate())} ${s.format(HM)}〜${e.format(HM)}"
        } else {
            "${dayLabel(s.toLocalDate())} ${s.format(HM)}〜${dayLabel(e.toLocalDate())} ${e.format(HM)}"
        }
        return "$time $title" + if (location.isNotBlank()) " ＠$location" else ""
    }

    fun describe(e: CalendarEvent, zone: ZoneId) = describe(e.title, e.startMillis, e.endMillis, e.allDay, e.location, zone)
    fun describe(d: EventDraft, zone: ZoneId) = describe(d.title, d.startMillis, d.endMillis, d.allDay, d.location, zone)

    /** 予定一覧をモデルに返す文字列にする。 */
    fun listForModel(events: List<CalendarEvent>, from: Long, to: Long, zone: ZoneId): String {
        val period = describe("", from, to - 1, false, "", zone).trim()
        if (events.isEmpty()) return "期間（$period）に予定はありません。"
        return "期間（$period）の予定 ${events.size}件:\n" +
            events.sortedBy { it.startMillis }.take(50).joinToString("\n") { "- " + describe(it, zone) }
    }
}
