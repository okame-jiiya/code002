package com.okamejiiya.localai.domain

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class NewsItem(val title: String, val url: String, val source: String, val published: ZonedDateTime?, val summary: String)

data class Quake(
    val time: String,
    val place: String,
    val magnitude: Double?,
    val maxIntensity: String,
    val tsunami: String,
    val tokyoIntensity: String?,
)

/** ニュース・地震・祝日など、生活の情報をモデルに渡す形にする。 */
object InfoRules {
    const val MAX_NEWS = 8

    /** RSS（NHK・Google ニュース）を読む。 */
    fun parseRss(xml: String, fallbackSource: String): List<NewsItem> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        return doc.select("item").mapNotNull { it ->
            val title = it.selectFirst("title")?.text()?.trim().orEmpty()
            val link = it.selectFirst("link")?.text()?.trim().orEmpty()
            if (title.isEmpty() || !link.startsWith("http")) return@mapNotNull null
            val source = it.selectFirst("source")?.text()?.trim()?.ifEmpty { null } ?: fallbackSource
            // Google ニュースの見出しは「見出し - 媒体名」の形
            val cleanTitle = if (source != fallbackSource) title.removeSuffix(" - $source") else title
            val desc = Jsoup.parse(it.selectFirst("description")?.text().orEmpty()).text().trim()
            NewsItem(
                cleanTitle,
                link,
                source,
                it.selectFirst("pubDate")?.text()?.let { d -> parseRfc822(d) },
                if (desc == cleanTitle || desc.startsWith(cleanTitle)) "" else desc,
            )
        }
    }

    fun parseRfc822(s: String): ZonedDateTime? =
        runCatching { ZonedDateTime.parse(s.trim(), DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
            ?: runCatching { ZonedDateTime.parse(s.trim(), DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US)) }.getOrNull()

    fun newsForModel(label: String, items: List<NewsItem>, zone: ZoneId): String {
        if (items.isEmpty()) return "$label のニュースは見つかりませんでした。"
        val fmt = DateTimeFormatter.ofPattern("M/d H:mm")
        return buildString {
            appendLine("$label（新しい順）:")
            items.sortedByDescending { it.published }.take(MAX_NEWS).forEachIndexed { i, n ->
                val at = n.published?.withZoneSameInstant(zone)?.format(fmt)?.let { " $it" }.orEmpty()
                appendLine("[${i + 1}] ${n.title}（${n.source}$at）")
                if (n.summary.isNotBlank()) appendLine("    ${n.summary.take(160)}")
                appendLine("    ${n.url}")
            }
            append("見出しをもとに要点を短くまとめ、最後に番号とURLを示してください。詳しく聞かれたら read_web_page で記事を読んでください。")
        }
    }

    /** P2P地震情報の震度コード（10=1 … 70=7）。 */
    fun intensity(code: Int?): String = when (code) {
        10 -> "1"; 20 -> "2"; 30 -> "3"; 40 -> "4"; 45 -> "5弱"; 50 -> "5強"
        55 -> "6弱"; 60 -> "6強"; 70 -> "7"; 46 -> "5弱以上（推定）"
        else -> "不明"
    }

    fun tsunamiText(code: String?): String = when (code) {
        "None" -> "津波の心配なし"
        "Unknown" -> "津波は不明"
        "Checking" -> "津波は調査中"
        "NonEffective" -> "若干の海面変動（被害の心配なし）"
        "Watch" -> "津波注意報"
        "Warning" -> "津波警報"
        else -> ""
    }

    fun quakesForModel(list: List<Quake>): String {
        if (list.isEmpty()) return "最近の地震情報はありません。"
        return buildString {
            appendLine("最近の地震（気象庁発表、P2P地震情報経由。新しい順）:")
            list.forEach { q ->
                append("・${q.time} ${q.place}")
                q.magnitude?.takeIf { it >= 0 }?.let { append(" M${String.format(Locale.US, "%.1f", it)}") }
                append(" 最大震度${q.maxIntensity}")
                q.tokyoIntensity?.let { append("（東京都内 震度$it）") }
                if (q.tsunami.isNotEmpty()) append("、${q.tsunami}")
                appendLine()
            }
        }.trimEnd()
    }

    /** 祝日の一覧から、期間内のものを文にする。 */
    fun holidaysForModel(all: Map<LocalDate, String>, from: LocalDate, to: LocalDate): String {
        val list = all.filterKeys { !it.isBefore(from) && !it.isAfter(to) }.toSortedMap()
        if (list.isEmpty()) return "${CalendarRules.dayLabel(from)}〜${CalendarRules.dayLabel(to)} に祝日はありません。"
        return "祝日（${from.year}年${from.monthValue}月〜）:\n" +
            list.entries.joinToString("\n") { "・${it.key.year}年${CalendarRules.dayLabel(it.key)} ${it.value}" }
    }
}
