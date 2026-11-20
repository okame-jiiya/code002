package com.okamejiiya.localai.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.okamejiiya.localai.domain.CalendarEvent
import com.okamejiiya.localai.domain.EventDraft
import java.util.TimeZone

/** 書き込める（予定を追加できる）カレンダー。 */
data class WritableCalendar(val id: Long, val name: String, val account: String, val primary: Boolean)

/**
 * 端末のカレンダー（Google カレンダーと同期しているもの）を読み書きする。
 * Google の API は使わず、Android のカレンダーに書けば Google カレンダーへは端末が同期する。
 */
class CalendarRepo(private val context: Context) {

    fun canRead() = granted(Manifest.permission.READ_CALENDAR)
    fun canWrite() = granted(Manifest.permission.WRITE_CALENDAR)

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    fun events(from: Long, to: Long): List<CalendarEvent> {
        if (!canRead()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.VISIBLE,
        )
        val out = mutableListOf<CalendarEvent>()
        context.contentResolver.query(uri, cols, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(6) == 0) continue
                out.add(
                    CalendarEvent(
                        title = c.getString(0) ?: "（無題）",
                        startMillis = c.getLong(1),
                        endMillis = c.getLong(2),
                        allDay = c.getInt(3) != 0,
                        location = c.getString(4).orEmpty(),
                        calendarName = c.getString(5).orEmpty(),
                    )
                )
            }
        }
        return out
    }

    fun writableCalendars(): List<WritableCalendar> {
        if (!canRead()) return emptyList()
        val cols = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.ACCOUNT_TYPE,
        )
        val sel = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${CalendarContract.Calendars.VISIBLE} = 1"
        val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        val out = mutableListOf<Pair<WritableCalendar, Boolean>>()
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, cols, sel, args, null)?.use { c ->
            while (c.moveToNext()) {
                val cal = WritableCalendar(
                    id = c.getLong(0),
                    name = c.getString(1).orEmpty(),
                    account = c.getString(2).orEmpty(),
                    primary = c.getInt(3) != 0,
                )
                out.add(cal to (c.getString(4) == "com.google"))
            }
        }
        // Google アカウントの主カレンダーを先頭に
        return out.sortedWith(compareByDescending<Pair<WritableCalendar, Boolean>> { it.second && it.first.primary }
            .thenByDescending { it.second }).map { it.first }
    }

    /** 予定を登録し、登録したカレンダー名を返す。 */
    fun insert(d: EventDraft, calendarId: Long): Long {
        check(canWrite()) { "カレンダーへの書き込みが許可されていません" }
        val v = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, d.title)
            put(CalendarContract.Events.DTSTART, d.startMillis)
            put(CalendarContract.Events.DTEND, d.endMillis)
            put(CalendarContract.Events.ALL_DAY, if (d.allDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (d.allDay) "UTC" else TimeZone.getDefault().id)
            if (d.location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, d.location)
            if (d.description.isNotBlank()) put(CalendarContract.Events.DESCRIPTION, d.description)
        }
        val uri = checkNotNull(context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)) {
            "予定を登録できませんでした"
        }
        return ContentUris.parseId(uri)
    }
}
