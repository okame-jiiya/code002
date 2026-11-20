package com.okamejiiya.localai.llm

import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool
import com.okamejiiya.localai.data.WebSearchClient
import com.okamejiiya.localai.domain.PhotoIndexRules
import com.okamejiiya.localai.domain.CalendarRules
import com.okamejiiya.localai.domain.PhotoHit
import com.okamejiiya.localai.domain.SearchProvider
import com.okamejiiya.localai.domain.WebSearchRules
import com.okamejiiya.localai.data.PhotoIndexer
import org.json.JSONObject
import java.time.ZoneId

private fun params(json: String) = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
private fun JSONObject.str(key: String): String? = if (has(key) && !isNull(key)) optString(key).trim().ifEmpty { null } else null

/**
 * AI が使える「オンライン検索の道具」。
 * 道具はモデルの処理スレッドから呼ばれるので、通信はその場で（同期で）行う。
 */
class SearchTools(
    private val client: WebSearchClient,
    private val provider: () -> SearchProvider,
    private val braveKey: () -> String,
    private val homeArea: () -> String,
    private val onActivity: (String) -> Unit,
) {
    fun providers(): List<ToolProvider> = listOf(tool(SearchWeb()), tool(ReadPage()), tool(Weather()))

    private inner class Weather : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"get_weather",
             "description":"天気予報を調べる（今日から最大7日）。天気・気温・雨・傘について聞かれたら search_web ではなくこれを使う。",
             "parameters":{"type":"object","properties":{
               "location":{"type":"string","description":"地名（例: 札幌、横浜市、渋谷区）。言われていなければ空にする"},
               "location_en":{"type":"string","description":"地名のローマ字（例: Sapporo, Yokohama, Shibuya）"},
               "days":{"type":"integer","description":"何日分。1〜7。省略すると3"}
             }}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            val p = params(paramsJsonString)
            val loc = p.str("location")
            val en = p.str("location_en")
            val home = homeArea()
            val place = if (loc == null && en == null) home.takeIf { it.isNotBlank() } else loc
            if (place == null && en == null) {
                return "地名が分かりません。利用者にどこの天気か聞いてください（設定の「天気の地域」で既定の地域を決められます）。"
            }
            onActivity("☀ 天気を調べています")
            val days = if (p.has("days")) p.optInt("days", 3) else 3
            return runCatching { client.weather(place, en, days) }.getOrElse {
                "天気を取得できませんでした: ${it.message}。search_web で調べ直してください。"
            }
        }
    }

    private inner class SearchWeb : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"search_web",
             "description":"インターネットで検索する。最新の情報、ニュース、天気、値段、営業時間、知らない言葉など、自分の知識だけでは確かでないことを聞かれたら使う。",
             "parameters":{"type":"object","properties":{
               "query":{"type":"string","description":"検索する言葉。短いキーワードにする"}
             },"required":["query"]}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            val q = params(paramsJsonString).str("query") ?: return "検索する言葉を query に入れてください。"
            onActivity("🔎 検索中: $q")
            return runCatching { client.search(q, provider(), braveKey()) }.fold(
                onSuccess = {
                    onActivity("📄 上位のページを読んでいます")
                    val pages = runCatching { client.readTop(it.hits) }.getOrDefault("")
                    WebSearchRules.forModel(q, it.hits, it.via) + if (pages.isNotBlank()) "\n\n$pages" else ""
                },
                onFailure = { "検索できませんでした: ${it.message}。利用者にそのことを伝え、分かる範囲で答えてください。" },
            )
        }
    }

    private inner class ReadPage : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"read_web_page",
             "description":"Web ページの本文を読む。検索結果の説明だけでは足りないときや、利用者が URL を示したときに使う。",
             "parameters":{"type":"object","properties":{
               "url":{"type":"string","description":"読むページの URL（https:// から）"}
             },"required":["url"]}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            val url = params(paramsJsonString).str("url") ?: return "url を入れてください。"
            onActivity("📄 ページを読んでいます")
            return runCatching { client.readPage(url) }.fold(
                onSuccess = { (title, text) -> "ページ「$title」（$url）の本文:\n$text" },
                onFailure = { "ページを読めませんでした: ${it.message}" },
            )
        }
    }
}

/** AI が使える「写真検索の道具」。見つけた写真は onFound で画面に渡す。 */
class PhotoTools(
    private val indexer: PhotoIndexer,
    private val onActivity: (String) -> Unit,
    private val onFound: (List<PhotoHit>) -> Unit,
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun providers(): List<ToolProvider> = listOf(tool(SearchPhotos()))

    private inner class SearchPhotos : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"search_photos",
             "description":"利用者のスマホの写真を、写っているものや雰囲気、撮った日で探して画面に表示する。「〜の写真を見せて」「去年の夏の海の写真」などと頼まれたら使う。",
             "parameters":{"type":"object","properties":{
               "query":{"type":"string","description":"写っているものや場面を表す言葉（例: 海と夕日、猫、ラーメン、ホワイトボード）。日付だけで探すなら省略"},
               "start_date":{"type":"string","description":"この日以降に撮った写真だけ。YYYY-MM-DD（任意）"},
               "end_date":{"type":"string","description":"この日まで（その日を含む）に撮った写真だけ。YYYY-MM-DD（任意）"}
             }}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            if (!indexer.canRead()) return "写真を見る許可がありません。利用者に設定タブの「写真検索」で許可するよう伝えてください。"
            if (!indexer.modelReady()) return "写真検索用のモデルがまだありません。利用者に設定タブの「写真検索」で準備するよう伝えてください。"
            val p = params(paramsJsonString)
            val q = p.str("query")
            val from = CalendarRules.parseDate(p.str("start_date"))?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
            val to = CalendarRules.parseDate(p.str("end_date"))?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
            onActivity("🖼 写真を探しています")
            return runCatching { indexer.search(q, from, to, LIMIT) }.fold(
                onSuccess = { hits ->
                    if (hits.isNotEmpty()) onFound(hits)
                    PhotoIndexRules.forModel(q, hits, indexer.items.size, zone)
                },
                onFailure = { "写真を探せませんでした: ${it.message}" },
            )
        }
    }

    companion object {
        const val LIMIT = 8
    }
}

/** AI が使える「生活情報の道具」（API キー不要）。 */
class LifeTools(
    private val client: com.okamejiiya.localai.data.LifeInfoClient,
    private val onActivity: (String) -> Unit,
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun providers(): List<ToolProvider> = listOf(tool(News()), tool(Disaster()), tool(Holidays()), tool(Exchange()), tool(Wiki()))

    private fun run(activity: String, block: () -> String): String {
        onActivity(activity)
        return runCatching(block).getOrElse { "取得できませんでした: ${it.message}。search_web で調べ直してください。" }
    }

    private inner class News : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"get_news","description":"最新ニュースの見出しを取る。話題を指定するとその話題のニュース。",
             "parameters":{"type":"object","properties":{
               "query":{"type":"string","description":"話題（例: 円安、東京都 選挙）。主要ニュースなら空"}}}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            val q = params(paramsJsonString).str("query")
            return run("📰 ニュースを見ています") {
                com.okamejiiya.localai.domain.InfoRules.newsForModel(q?.let { "「$it」" } ?: "主要ニュース", client.news(q), zone)
            }
        }
    }

    private inner class Disaster : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"get_disaster_info","description":"東京都の気象警報・注意報と、最近の地震（震度・震源・津波）を調べる。","parameters":{"type":"object","properties":{}}}
        """.trimIndent()

        override fun execute(paramsJsonString: String) = run("⚠ 警報・地震を確認しています") { client.disasterInfo() }
    }

    private inner class Holidays : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"get_holidays","description":"日本の祝日・振替休日を調べる。",
             "parameters":{"type":"object","properties":{
               "start_date":{"type":"string","description":"調べ始める日。YYYY-MM-DD。省略すると今日"},
               "months":{"type":"integer","description":"何か月分。1〜12。省略すると3"}}}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            val p = params(paramsJsonString)
            val from = CalendarRules.parseDate(p.str("start_date")) ?: java.time.LocalDate.now(zone)
            val months = (if (p.has("months")) p.optInt("months", 3) else 3).coerceIn(1, 12)
            return run("📅 祝日を調べています") {
                com.okamejiiya.localai.domain.InfoRules.holidaysForModel(client.holidays(), from, from.plusMonths(months.toLong()))
            }
        }
    }

    private inner class Exchange : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"get_exchange_rate","description":"為替レートで金額を換算する（例: 100ドルは何円か）。",
             "parameters":{"type":"object","properties":{
               "from":{"type":"string","description":"元の通貨コード（USD, EUR, JPY など）"},
               "to":{"type":"string","description":"換算先の通貨コード"},
               "amount":{"type":"number","description":"金額。省略すると1"}},"required":["from","to"]}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            val p = params(paramsJsonString)
            val amount = if (p.has("amount")) p.optDouble("amount", 1.0) else 1.0
            return run("💱 為替を調べています") { client.exchange(p.str("from") ?: "USD", p.str("to") ?: "JPY", amount) }
        }
    }

    private inner class Wiki : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"search_wikipedia","description":"用語・人物・地名・歴史などを日本語版 Wikipedia で調べる。",
             "parameters":{"type":"object","properties":{
               "query":{"type":"string","description":"調べる言葉"}},"required":["query"]}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            val q = params(paramsJsonString).str("query") ?: return "query を入れてください。"
            return run("📖 Wikipedia を見ています") { client.wikipedia(q) }
        }
    }
}
