package com.okamejiiya.gyoseiquiz.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** 行政書士試験は例年 11月の第2日曜日に行われる */
object ExamDate {
    fun secondSundayOfNovember(year: Int): LocalDate =
        LocalDate.of(year, 11, 1).with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.SUNDAY))

    /** 今日以降でいちばん近い試験日 */
    fun next(today: LocalDate): LocalDate {
        val thisYear = secondSundayOfNovember(today.year)
        return if (today.isAfter(thisYear)) secondSundayOfNovember(today.year + 1) else thisYear
    }

    fun daysUntil(today: LocalDate): Long = ChronoUnit.DAYS.between(today, next(today))

    /** その年の試験の法令基準日（4月1日時点で施行されている法令から出題される） */
    fun lawBasisDate(examYear: Int): LocalDate = LocalDate.of(examYear, 4, 1)
}
