package com.okamejiiya.localai.data

import com.okamejiiya.localai.domain.SearchHit
import com.okamejiiya.localai.domain.SearchProvider
import com.okamejiiya.localai.domain.WebSearchRules
import com.okamejiiya.localai.domain.WeatherDay
import com.okamejiiya.localai.domain.WeatherNow
import com.okamejiiya.localai.domain.WeatherRules
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import org.jsoup.Jsoup
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * オンライン検索とページの読み取り。端末の外に出るのは「検索する言葉」と「読むページの URL」だけ。
 * 会話の中身や記憶は送らない。
 */
class WebSearchClient {
    class SearchResult(val hits: List<SearchHit>, val via: String)

    /** 設定どおりに検索する。DuckDuckGo が使えないときは、Brave のキーがあれば Brave で探し直す。 */
    fun search(query: String, provider: SearchProvider, braveKey: String): SearchResult {
        val q = query.trim().take(200)
        require(q.isNotEmpty()) { "検索する言葉がありません" }
        return when (provider) {
            SearchProvider.OFF -> error("オンライン検索は設定でオフになっています")
            SearchProvider.BRAVE -> {
                require(braveKey.isNotBlank()) { "Brave Search の API キーが設定されていません" }
                SearchResult(brave(q, braveKey), "Brave Search")
            }
            SearchProvider.DUCKDUCKGO -> try {
                SearchResult(duckDuckGo(q), "DuckDuckGo")
            } catch (e: IOException) {
                if (braveKey.isBlank()) throw e
                SearchResult(brave(q, braveKey), "Brave Search（DuckDuckGoが使えなかったため）")
            }
        }
    }

    /** DuckDuckGo の HTML 版を使う（API キー不要。非公式の使い方なので、仕様が変わると使えなくなることがある）。 */
    private fun duckDuckGo(q: String): List<SearchHit> {
        val body = "q=" + URLEncoder.encode(q, "UTF-8") + "&kl=jp-jp"
        val conn = open("https://html.duckduckgo.com/html/").apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Referer", "https://html.duckduckgo.com/")
        }
        conn.outputStream.use { it.write(body.toByteArray()) }
        val html = readText(conn)
        if (WebSearchRules.looksBlocked(html)) {
            throw IOException("DuckDuckGo に機械的なアクセスと判断されました。少し時間をおくか、Brave Search を使ってください")
        }
        return WebSearchRules.parseDuckDuckGo(html)
    }

    /** Brave Search API（無料枠あり。キーは https://brave.com/search/api/ で取得）。 */
    private fun brave(q: String, key: String): List<SearchHit> {
        val url = "https://api.search.brave.com/res/v1/web/search?q=" + URLEncoder.encode(q, "UTF-8") +
            "&count=${WebSearchRules.MAX_HITS}&country=JP&search_lang=jp"
        val conn = open(url).apply {
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Subscription-Token", key.trim())
        }
        val json = JSONObject(readText(conn))
        val results = json.optJSONObject("web")?.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val r = results.optJSONObject(i) ?: return@mapNotNull null
            val u = r.optString("url")
            if (!u.startsWith("http")) return@mapNotNull null
            // 説明文には <strong> などのタグが入っている
            SearchHit(
                Jsoup.parse(r.optString("title")).text(),
                u,
                Jsoup.parse(r.optString("description")).text(),
            )
        }.take(WebSearchRules.MAX_HITS)
    }

    /**
     * 上位の結果のページを先に読んでおく（説明文だけでは答えにならないことが多いため）。
     * 読めたページの本文を、結果の番号つきで返す。
     */
    fun readTop(hits: List<SearchHit>, count: Int = 2, maxChars: Int = 1500): String = buildString {
        hits.withIndex().take(count + 2).asSequence()
            .mapNotNull { (i, h) ->
                runCatching { readPage(h.url, timeoutMs = 6_000) }.getOrNull()
                    ?.takeIf { it.second.length > 200 }
                    ?.let { i to it.second.take(maxChars) }
            }
            .take(count)
            .forEach { (i, text) -> appendLine("[${i + 1}] の本文（抜粋）: $text") }
    }

    /**
     * 天気予報（Open-Meteo。APIキー不要、非商用は無料）。地名から緯度経度を探して予報を取る。
     * @param days 1〜7 日分
     */
    fun weather(place: String?, placeEnglish: String?, days: Int): String {
        val candidates = WeatherRules.placeCandidates(place, placeEnglish)
        require(candidates.isNotEmpty()) { "地名がありません" }
        var found: JSONObject? = null
        for (c in candidates) {
            val url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=ja&format=json&name=" +
                URLEncoder.encode(c, "UTF-8")
            found = JSONObject(readText(open(url))).optJSONArray("results")?.optJSONObject(0)
            if (found != null) break
        }
        val geo = found ?: error("「${place ?: placeEnglish}」の場所が見つかりませんでした")
        val label = listOf(geo.optString("admin1"), geo.optString("name")).filter { it.isNotBlank() }.distinct()
            .joinToString(" ")
        val n = days.coerceIn(1, 7)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${geo.getDouble("latitude")}" +
            "&longitude=${geo.getDouble("longitude")}" +
            "&current=temperature_2m,weather_code,relative_humidity_2m,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=$n"
        val json = JSONObject(readText(open(url)))
        val now = json.optJSONObject("current")?.let {
            WeatherNow(it.num("temperature_2m"), it.num("weather_code")?.toInt(),
                it.num("relative_humidity_2m")?.toInt(), it.num("wind_speed_10m"))
        }
        val daily = json.optJSONObject("daily")
        val dates = daily?.optJSONArray("time") ?: JSONArray()
        val list = (0 until dates.length()).map { i ->
            WeatherDay(
                LocalDate.parse(dates.getString(i)),
                daily!!.optJSONArray("weather_code").at(i)?.toInt(),
                daily.optJSONArray("temperature_2m_max").at(i),
                daily.optJSONArray("temperature_2m_min").at(i),
                daily.optJSONArray("precipitation_probability_max").at(i)?.toInt(),
            )
        }
        return WeatherRules.forModel(label, now, list)
    }

    private fun JSONObject.num(key: String): Double? = if (has(key) && !isNull(key)) optDouble(key) else null
    private fun JSONArray?.at(i: Int): Double? = if (this == null || i >= length() || isNull(i)) null else optDouble(i)

    /** ページを取ってきて本文らしい文字だけ返す。 */
    fun readPage(url: String, timeoutMs: Int = 15_000): Pair<String, String> {
        require(WebSearchRules.isFetchable(url)) { "読めない URL です" }
        val conn = open(url.trim()).apply { readTimeout = timeoutMs; connectTimeout = minOf(connectTimeout, timeoutMs) }
        val type = conn.contentType.orEmpty()
        if (type.isNotEmpty() && !type.contains("html") && !type.contains("text")) {
            conn.disconnect()
            error("文章のページではありません（$type）")
        }
        return WebSearchRules.pageText(readText(conn, maxBytes = 2_000_000))
    }

    /** 単純な GET（生活情報の取得用）。 */
    fun get(url: String, userAgent: String = USER_AGENT): String = readText(open(url, userAgent))

    private fun open(url: String, userAgent: String = USER_AGENT): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept-Language", "ja,en;q=0.7")
        }

    private fun readText(conn: HttpURLConnection, maxBytes: Int = 1_000_000): String {
        try {
            val code = conn.responseCode
            if (code == 401 || (code == 403 && conn.url.host.contains("brave"))) throw IOException("API キーが正しくないようです（$code）")
            if (code == 429) throw IOException("検索の回数が多すぎます。少し待ってください（429）")
            if (code !in 200..299) throw IOException("通信に失敗しました（$code）")
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (out.size() < maxBytes) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            // 文字コードはヘッダー → ページ先頭の meta の順に探す（日本語サイトには Shift_JIS もある）
            val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
            val name = CHARSET.find(conn.contentType.orEmpty())?.groupValues?.get(1)
                ?: CHARSET.find(head)?.groupValues?.get(1)
            return String(bytes, runCatching { charset(name ?: "UTF-8") }.getOrDefault(Charsets.UTF_8))
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val CHARSET = Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE)
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16; Pixel 10 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Mobile Safari/537.36"
    }
}
