package com.okamejiiya.localai.data

import com.okamejiiya.localai.domain.InfoRules
import com.okamejiiya.localai.domain.NewsItem
import com.okamejiiya.localai.domain.Quake
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale

/**
 * API キー不要の生活情報（ニュース・地震・警報・祝日・為替・Wikipedia）。
 * 送るのは検索語や地域コードだけで、会話の中身は送らない。
 */
class LifeInfoClient(private val http: WebSearchClient) {

    /** ニュース。query が空なら NHK の主要ニュース、あれば Google ニュースで検索。 */
    fun news(query: String?): List<NewsItem> {
        val q = query?.trim().orEmpty()
        return if (q.isEmpty()) {
            InfoRules.parseRss(http.get("https://www.nhk.or.jp/rss/news/cat0.xml"), "NHK")
        } else {
            val url = "https://news.google.com/rss/search?hl=ja&gl=JP&ceid=JP:ja&q=" + URLEncoder.encode(q, "UTF-8")
            InfoRules.parseRss(http.get(url), "Google ニュース")
        }
    }

    /** 最近の地震（P2P地震情報。気象庁の発表をそのまま配信している）。 */
    fun quakes(limit: Int = 5): List<Quake> {
        val arr = JSONArray(http.get("https://api.p2pquake.net/v2/history?codes=551&limit=$limit"))
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val eq = o.optJSONObject("earthquake") ?: return@mapNotNull null
            val hypo = eq.optJSONObject("hypocenter")
            val points = o.optJSONArray("points") ?: JSONArray()
            val tokyo = (0 until points.length()).mapNotNull { j ->
                points.optJSONObject(j)?.takeIf { it.optString("pref") == "東京都" }?.optInt("scale")
            }.maxOrNull()
            Quake(
                time = eq.optString("time").take(16),
                place = hypo?.optString("name").orEmpty().ifEmpty { "震源不明" },
                magnitude = hypo?.optDouble("magnitude"),
                maxIntensity = InfoRules.intensity(eq.optInt("maxScale", -1)),
                tsunami = InfoRules.tsunamiText(eq.optString("domesticTsunami")),
                tokyoIntensity = tokyo?.let { InfoRules.intensity(it) },
            )
        }
    }

    /** 気象庁の警報・注意報（都道府県コード。東京都は 130000）。 */
    fun warnings(prefCode: String = "130000"): String {
        val json = JSONObject(http.get("https://www.jma.go.jp/bosai/warning/data/warning/$prefCode.json"))
        val headline = json.optString("headlineText").trim()
        val at = json.optString("reportDatetime").take(16).replace("T", " ")
        val areas = json.optJSONArray("areaTypes")?.optJSONObject(0)?.optJSONArray("areas") ?: JSONArray()
        val lines = (0 until areas.length()).mapNotNull { i ->
            val a = areas.optJSONObject(i) ?: return@mapNotNull null
            val ws = a.optJSONArray("warnings") ?: return@mapNotNull null
            val names = (0 until ws.length()).mapNotNull { j ->
                val w = ws.optJSONObject(j) ?: return@mapNotNull null
                if (w.optString("status") in setOf("発表", "継続")) WARNING_NAMES[w.optString("code")] else null
            }.distinct()
            if (names.isEmpty()) null else "・${AREA_NAMES[a.optString("code")] ?: a.optString("code")}: ${names.joinToString("、")}"
        }
        return buildString {
            appendLine("気象庁の警報・注意報（$at 発表）:")
            if (headline.isNotEmpty()) appendLine(headline)
            if (lines.isEmpty()) append("発表中の警報・注意報はありません。") else append(lines.joinToString("\n"))
        }
    }

    fun disasterInfo(): String {
        val q = runCatching { InfoRules.quakesForModel(quakes()) }.getOrElse { "地震情報を取得できませんでした: ${it.message}" }
        val w = runCatching { warnings() }.getOrElse { "警報・注意報を取得できませんでした: ${it.message}" }
        return "$w\n\n$q"
    }

    /** 日本の祝日（内閣府の一覧をもとにした holidays-jp）。 */
    fun holidays(): Map<LocalDate, String> {
        val o = JSONObject(http.get("https://holidays-jp.github.io/api/v1/date.json"))
        return o.keys().asSequence().mapNotNull { k ->
            runCatching { LocalDate.parse(k) to o.getString(k) }.getOrNull()
        }.toMap()
    }

    /** 為替（欧州中央銀行の参考レート。平日1日1回更新）。 */
    fun exchange(from: String, to: String, amount: Double): String {
        val f = from.trim().uppercase(Locale.US)
        val t = to.trim().uppercase(Locale.US)
        require(Regex("[A-Z]{3}").matches(f) && Regex("[A-Z]{3}").matches(t)) { "通貨は USD・JPY のような3文字で指定してください" }
        val o = JSONObject(http.get("https://api.frankfurter.dev/v1/latest?base=$f&symbols=$t"))
        val rate = o.optJSONObject("rates")?.optDouble(t) ?: error("レートが見つかりません")
        val date = o.optString("date")
        return String.format(
            Locale.US, "%s %s = %,.2f %s（1 %s = %.4f %s、%s時点の欧州中央銀行の参考レート）",
            fmt(amount), f, amount * rate, t, f, rate, t, date,
        )
    }

    private fun fmt(v: Double) = if (v == Math.floor(v)) String.format(Locale.US, "%,.0f", v) else String.format(Locale.US, "%,.2f", v)

    /** 日本語版 Wikipedia で一番近い記事の要約。 */
    fun wikipedia(query: String): String {
        val q = query.trim()
        require(q.isNotEmpty()) { "調べる言葉がありません" }
        val search = JSONObject(
            http.get(
                "https://ja.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=3&srsearch=" +
                    URLEncoder.encode(q, "UTF-8"),
                userAgent = WIKI_UA,
            ),
        )
        val hits = search.optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
        if (hits.length() == 0) return "Wikipedia に「$q」の記事は見つかりませんでした。"
        val title = hits.getJSONObject(0).getString("title")
        val summary = JSONObject(
            http.get(
                "https://ja.wikipedia.org/api/rest_v1/page/summary/" + URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20"),
                userAgent = WIKI_UA,
            ),
        )
        val others = (1 until hits.length()).joinToString("、") { hits.getJSONObject(it).getString("title") }
        return buildString {
            appendLine("Wikipedia「$title」の要約:")
            appendLine(summary.optString("extract").take(1500))
            append("出典: https://ja.wikipedia.org/wiki/" + URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20"))
            if (others.isNotEmpty()) append("\nほかの候補: $others")
        }
    }

    companion object {
        private const val WIKI_UA = "LocalAiApp/0.5 (personal Android assistant)"

        private val AREA_NAMES = mapOf(
            "130010" to "東京地方", "130020" to "伊豆諸島北部", "130030" to "伊豆諸島南部", "130040" to "小笠原諸島",
        )

        private val WARNING_NAMES = mapOf(
            "02" to "暴風雪警報", "03" to "大雨警報", "04" to "洪水警報", "05" to "暴風警報", "06" to "大雪警報",
            "07" to "波浪警報", "08" to "高潮警報", "10" to "大雨注意報", "12" to "大雪注意報", "13" to "風雪注意報",
            "14" to "雷注意報", "15" to "強風注意報", "16" to "波浪注意報", "17" to "融雪注意報", "18" to "洪水注意報",
            "19" to "高潮注意報", "20" to "濃霧注意報", "21" to "乾燥注意報", "22" to "なだれ注意報", "23" to "低温注意報",
            "24" to "霜注意報", "25" to "着氷注意報", "26" to "着雪注意報", "32" to "暴風雪特別警報", "33" to "大雨特別警報",
            "35" to "暴風特別警報", "36" to "大雪特別警報", "37" to "波浪特別警報", "38" to "高潮特別警報",
        )
    }
}
