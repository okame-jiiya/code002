package com.okamejiiya.localai.domain

import java.time.LocalDate

data class WeatherNow(val temperature: Double?, val code: Int?, val humidity: Int?, val windSpeed: Double?)

data class WeatherDay(
    val date: LocalDate,
    val code: Int?,
    val max: Double?,
    val min: Double?,
    val rainChance: Int?,
)

/** 天気の取りまとめ（Open-Meteo の値を日本語にする）。 */
object WeatherRules {
    /** WMO の天気コードを日本語にする。 */
    fun codeText(code: Int?): String = when (code) {
        null -> "不明"
        0 -> "快晴"
        1 -> "晴れ"
        2 -> "晴れ時々くもり"
        3 -> "くもり"
        45, 48 -> "霧"
        51, 53, 55 -> "霧雨"
        56, 57 -> "着氷性の霧雨"
        61 -> "小雨"
        63 -> "雨"
        65 -> "強い雨"
        66, 67 -> "着氷性の雨"
        71 -> "小雪"
        73 -> "雪"
        75 -> "大雪"
        77 -> "霧雪"
        80 -> "にわか雨"
        81 -> "強いにわか雨"
        82 -> "激しいにわか雨"
        85, 86 -> "にわか雪"
        95 -> "雷雨"
        96, 99 -> "ひょうを伴う雷雨"
        else -> "天気コード$code"
    }

    /**
     * 地名の探し方の候補。「札幌市」「札幌」「Sapporo」のように順に試す。
     * 地名検索は 2 文字だと完全一致しか探さないため、「市」を付けた形も試す。
     */
    fun placeCandidates(name: String?, english: String?): List<String> {
        val out = LinkedHashSet<String>()
        val n = name?.trim().orEmpty().replace(Regex("[\\s　]+"), "")
        if (n.isNotEmpty()) {
            out.add(n)
            val stripped = n.replace(Regex("(都|道|府|県|市|区|町|村)$"), "")
            if (stripped.isNotEmpty()) {
                out.add(stripped)
                if (stripped.length <= 3) out.add(stripped + "市")
            }
        }
        english?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out.filter { it.length >= 2 }
    }

    private fun t(v: Double?) = v?.let { String.format(java.util.Locale.US, "%.0f℃", it) } ?: "-"

    fun forModel(place: String, now: WeatherNow?, days: List<WeatherDay>): String = buildString {
        appendLine("$place の天気（Open-Meteo の予報。気象庁などのモデルをもとにした値）:")
        if (now != null) {
            append("現在: ${codeText(now.code)}、気温 ${t(now.temperature)}")
            now.humidity?.let { append("、湿度 $it%") }
            now.windSpeed?.let { append("、風速 ${String.format(java.util.Locale.US, "%.1f", it / 3.6)}m/s") }
            appendLine()
        }
        days.forEach { d ->
            append("${CalendarRules.dayLabel(d.date)}: ${codeText(d.code)}、最高 ${t(d.max)} / 最低 ${t(d.min)}")
            d.rainChance?.let { append("、降水確率 $it%") }
            appendLine()
        }
        append("この数値をもとに、具体的に短く答えてください。")
    }
}

/** 文章の中の URL を探す（タップで開けるようにするため）。 */
object LinkText {
    private val URL = Regex("https?://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'*+,;=%]+")

    fun find(text: String): List<IntRange> = URL.findAll(text).map { m ->
        // 文末の句読点や閉じかっこは URL に含めない
        var end = m.range.last
        while (end > m.range.first && text[end] in ".,;:!?)]'") end--
        m.range.first..end
    }.toList()
}
