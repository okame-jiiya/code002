package com.okamejiiya.localai.domain

import org.jsoup.Jsoup
import java.net.URLDecoder

/** 検索結果 1 件。 */
data class SearchHit(val title: String, val url: String, val snippet: String)

/** オンライン検索の方法。 */
enum class SearchProvider(val label: String, val short: String) {
    OFF("使わない", "使わない"),
    DUCKDUCKGO("DuckDuckGo（APIキー不要）", "DuckDuckGo"),
    BRAVE("Brave Search API", "Brave API"),
}

object WebSearchRules {
    const val MAX_HITS = 6
    const val PAGE_CHARS = 3500

    /**
     * DuckDuckGo の HTML 版（html.duckduckgo.com/html/）の結果ページを読む。
     * 公式の API ではないため、ページの作りが変わると読めなくなることがある。
     */
    fun parseDuckDuckGo(html: String): List<SearchHit> {
        val doc = Jsoup.parse(html)
        return doc.select("div.result").asSequence()
            .filterNot { it.hasClass("result--ad") }
            .mapNotNull { r ->
                val a = r.selectFirst("a.result__a") ?: return@mapNotNull null
                val url = unwrapDuckDuckGo(a.attr("href")) ?: return@mapNotNull null
                val snippet = r.selectFirst(".result__snippet")?.text().orEmpty()
                SearchHit(a.text().trim(), url, snippet.trim())
            }
            .filter { it.title.isNotEmpty() && it.url.startsWith("http") }
            .distinctBy { it.url }
            .take(MAX_HITS)
            .toList()
    }

    /** 「//duckduckgo.com/l/?uddg=https%3A...」の形のリンクから本来の URL を取り出す。 */
    fun unwrapDuckDuckGo(href: String): String? {
        if (href.isBlank()) return null
        val m = Regex("[?&]uddg=([^&]+)").find(href)
        if (m != null) return runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull()
        return when {
            href.startsWith("http") -> href
            href.startsWith("//") -> "https:$href"
            else -> null
        }
    }

    /** DuckDuckGo が機械的なアクセスと判断して確認画面を返したか。 */
    fun looksBlocked(html: String): Boolean =
        html.contains("anomaly-modal") || html.contains("Unfortunately, bots use DuckDuckGo too", ignoreCase = true)

    /** Web ページから本文らしい文字だけを取り出す。 */
    fun pageText(html: String, max: Int = PAGE_CHARS): Pair<String, String> {
        val doc = Jsoup.parse(html)
        doc.select("script, style, noscript, nav, header, footer, aside, form, iframe, svg").remove()
        val title = doc.title().trim()
        val main = doc.selectFirst("article") ?: doc.selectFirst("main") ?: doc.body()
        val text = main?.text().orEmpty().replace(Regex("\\s+"), " ").trim()
        return title to if (text.length > max) text.take(max) + "…（以下省略）" else text
    }

    /** 検索結果をモデルに渡す文字列にする。番号は回答で出典として使わせる。 */
    fun forModel(query: String, hits: List<SearchHit>, via: String): String {
        if (hits.isEmpty()) return "「$query」の検索結果はありませんでした（$via）。"
        return buildString {
            appendLine("「$query」の検索結果（$via）:")
            hits.forEachIndexed { i, h ->
                appendLine("[${i + 1}] ${h.title}")
                appendLine("    ${h.url}")
                if (h.snippet.isNotBlank()) appendLine("    ${h.snippet.take(300)}")
            }
            append("答えるときは使った結果の番号を [1] のように示し、最後に番号とURLを並べてください。")
            append("詳しく知る必要があれば read_web_page でページを読んでください。")
        }
    }

    /** 読みに行ってよい URL か（端末内や家庭内ネットワークの機器は読まない）。 */
    fun isFetchable(url: String): Boolean =
        Regex("^https?://[^\\s/]+\\.[^\\s/]+.*").matches(url.trim()) &&
            !Regex("^https?://(localhost|127\\.|10\\.|192\\.168\\.|169\\.254\\.)").containsMatchIn(url.trim())
}
