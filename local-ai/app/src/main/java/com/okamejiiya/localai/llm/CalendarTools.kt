package com.okamejiiya.localai.llm

import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool
import com.okamejiiya.localai.data.CalendarRepo
import com.okamejiiya.localai.domain.CalendarRules
import com.okamejiiya.localai.domain.EventDraft
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * AI が使える「カレンダーの道具」。
 * 予定の確認はその場で答え、登録は確認画面に出すだけ（利用者がボタンで確定する）。
 */
class CalendarTools(
    private val repo: CalendarRepo,
    private val onDraft: (EventDraft) -> Unit,
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun providers(): List<ToolProvider> = listOf(tool(GetEvents()), tool(AddEvent()))

    private fun JSONObject.str(key: String): String? = if (has(key) && !isNull(key)) optString(key) else null

    private inner class GetEvents : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"get_calendar_events",
             "description":"利用者のGoogleカレンダー（端末のカレンダー）の予定を調べる。今日・明日・来週などの予定を聞かれたら使う。",
             "parameters":{"type":"object","properties":{
               "start_date":{"type":"string","description":"調べ始める日。YYYY-MM-DD。省略すると今日"},
               "days":{"type":"integer","description":"何日分調べるか。1〜31。省略すると1"}
             }}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            if (!repo.canRead()) return "カレンダーを読む許可がありません。利用者に設定タブでカレンダーを許可するよう伝えてください。"
            val p = runCatching { JSONObject(paramsJsonString) }.getOrDefault(JSONObject())
            val days = if (p.has("days")) p.optInt("days", 1) else 1
            val (from, to) = CalendarRules.range(p.str("start_date"), days, zone, LocalDate.now(zone))
            return CalendarRules.listForModel(repo.events(from, to), from, to, zone)
        }
    }

    private inner class AddEvent : OpenApiTool {
        override fun getToolDescriptionJsonString() = """
            {"name":"add_calendar_event",
             "description":"利用者のGoogleカレンダーに予定を登録する準備をする。画面に確認が出て、利用者が「登録」を押すと確定する。",
             "parameters":{"type":"object","properties":{
               "title":{"type":"string","description":"予定の名前"},
               "date":{"type":"string","description":"日付。YYYY-MM-DD"},
               "start_time":{"type":"string","description":"開始時刻。HH:MM（24時間）。終日の予定なら省略"},
               "end_time":{"type":"string","description":"終了時刻。HH:MM。省略すると開始の1時間後"},
               "location":{"type":"string","description":"場所（任意）"},
               "description":{"type":"string","description":"メモ（任意）"}
             },"required":["title","date"]}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String {
            if (!repo.canWrite()) return "カレンダーに書き込む許可がありません。利用者に設定タブでカレンダーを許可するよう伝えてください。"
            val p = runCatching { JSONObject(paramsJsonString) }.getOrDefault(JSONObject())
            return when (
                val r = CalendarRules.draft(
                    p.str("title"), p.str("date"), p.str("start_time"), p.str("end_time"),
                    p.str("location"), p.str("description"), zone,
                )
            ) {
                is CalendarRules.DraftResult.Error -> "登録できません: ${r.message}"
                is CalendarRules.DraftResult.Ok -> {
                    onDraft(r.draft)
                    "確認画面を出しました（${CalendarRules.describe(r.draft, zone)}）。" +
                        "まだ登録されていません。利用者に内容を確かめて「登録」を押すよう短く伝えてください。"
                }
            }
        }
    }
}
