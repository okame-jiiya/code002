package com.okamejiiya.localai.data

import com.okamejiiya.localai.domain.SearchHit
import com.okamejiiya.localai.domain.SearchProvider
import com.okamejiiya.localai.domain.WebSearchRules
import org.json.JSONObject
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

    /** ページを取ってきて本文らしい文字だけ返す。 */
    fun readPage(url: String): Pair<String, String> {
        require(WebSearchRules.isFetchable(url)) { "読めない URL です" }
        val conn = open(url.trim())
        val type = conn.contentType.orEmpty()
        if (type.isNotEmpty() && !type.contains("html") && !type.contains("text")) {
            conn.disconnect()
            error("文章のページではありません（$type）")
        }
        return WebSearchRules.pageText(readText(conn, maxBytes = 2_000_000))
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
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
