package com.okamejiiya.tabelogpc

/** URL まわりの処理。Android に依存しないので単体テストできる */
object TabelogUrls {
    const val HOME = "https://tabelog.com/"

    private val URL_IN_TEXT = Regex("""https?://[^\s<>"'「」『』（）()]+""")
    private val URL_PARTS = Regex("""^(https?)://([^/?#]+)(.*)$""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = charArrayOf('.', ',', '、', '。', '!', '！')

    /** 共有されたテキスト（「店名 - 食べログ https://...」など）から最初の URL を取り出す */
    fun extractUrl(text: String?): String? =
        text?.let { URL_IN_TEXT.find(it)?.value?.trimEnd(*TRAILING_PUNCTUATION) }?.takeIf { it.isNotEmpty() }

    fun hostOf(url: String): String? = URL_PARTS.find(url)?.groupValues?.get(2)?.substringBefore(':')?.lowercase()

    fun isTabelogHost(host: String?): Boolean =
        host != null && (host == "tabelog.com" || host.endsWith(".tabelog.com"))

    /** ログイン画面は食べログの親会社（カカクコム）のドメインに移ることがあるので、アプリ内で開く */
    fun opensInApp(host: String?): Boolean =
        isTabelogHost(host) || host == "kakaku.com" || host?.endsWith(".kakaku.com") == true

    /** スマホ版のホスト（s.tabelog.com）を PC 版（tabelog.com）に、http を https にそろえる */
    fun toPcUrl(url: String): String {
        val m = URL_PARTS.find(url) ?: return url
        val host = m.groupValues[2].lowercase()
        if (!isTabelogHost(host)) return url
        val pcHost = if (host == "s.tabelog.com") "tabelog.com" else host
        return "https://$pcHost${m.groupValues[3]}"
    }

    /**
     * お店の一覧ページ（地図・検索結果）を「ランキング順」に並べ替えた URL を返す。
     * 一覧ページでなければ null。食べログ PC 版では SrtT=rt がランキング順の指定。
     */
    fun withRankingSort(url: String): String? {
        val m = URL_PARTS.find(url) ?: return null
        if (!isTabelogHost(m.groupValues[2].lowercase())) return null
        val rest = m.groupValues[3]
        val fragment = rest.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
        val beforeFragment = rest.substringBefore('#')
        val path = beforeFragment.substringBefore('?')
        if (!path.contains("/rstLst") && !path.contains("/map")) return null
        val params = beforeFragment.substringAfter('?', "")
            .split('&')
            .filter { it.isNotEmpty() && !it.startsWith("SrtT=") && !it.startsWith("Srt=") && !it.startsWith("sort_mode=") }
        val query = (params + "SrtT=rt").joinToString("&")
        return "https://${m.groupValues[2]}$path?$query$fragment"
    }

    private val CHROME_VERSION = Regex("""Chrome/(\d+)""")

    /**
     * WebView 本来の UA（「Linux; Android 14; ...; wv ... Mobile Safari」）から、
     * Windows の Chrome を名乗る UA を作る。Chrome のメジャー版は端末のものを引き継ぐ。
     */
    fun desktopUserAgent(defaultUserAgent: String?): String {
        val major = defaultUserAgent?.let { CHROME_VERSION.find(it)?.groupValues?.get(1) } ?: "140"
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$major.0.0.0 Safari/537.36"
    }

    fun chromeMajorVersion(userAgent: String): String = CHROME_VERSION.find(userAgent)?.groupValues?.get(1) ?: "140"
}
