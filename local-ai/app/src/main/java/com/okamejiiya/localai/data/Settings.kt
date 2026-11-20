package com.okamejiiya.localai.data

import android.content.Context
import androidx.core.content.edit
import com.okamejiiya.localai.domain.ModelCatalog
import com.okamejiiya.localai.domain.SearchProvider

enum class BackendChoice(val label: String) { GPU("GPU（速い）"), CPU("CPU（安定）") }

data class AppSettings(
    val activeModelId: String = ModelCatalog.DEFAULT_ID,
    val backend: BackendChoice = BackendChoice.GPU,
    val temperature: Float = 1.0f,
    val topK: Int = 64,
    val topP: Float = 0.95f,
    /** 0 = モデルの既定値を使う。 */
    val maxTokens: Int = 0,
    val thinking: Boolean = false,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    /** 文字で聞いたときも返答を読み上げる。 */
    val speakAllReplies: Boolean = false,
    val speechRate: Float = 1.0f,
    /** 音声会話で、読み上げが終わったら自動でまた聞き取る。 */
    val handsFree: Boolean = true,
    /** AI がカレンダーの道具を使えるようにする。 */
    val calendarEnabled: Boolean = true,
    /** オンライン検索の方法。検索する言葉だけが端末の外に出る。 */
    val searchProvider: SearchProvider = SearchProvider.DUCKDUCKGO,
    /** DuckDuckGo で失敗したら Brave（キーがあれば）で探し直す。 */
    val braveApiKey: String = "",
    /** AI が端末の写真を探せるようにする。 */
    val photoSearchEnabled: Boolean = true,
    /** 地名を言わずに天気を聞いたときの地域。 */
    val homeArea: String = "",
    /** true = Google の音声認識（高精度・通信あり）、false = 端末内（オフライン）を優先。 */
    val cloudRecognition: Boolean = false,
) {
    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "あなたは利用者のスマホの中だけで動くアシスタントです。日本語で、結論から簡潔に答えてください。" +
                "分からないことや確信のないことは、そうはっきり伝えてください。"
    }
}

/** 設定は端末内の SharedPreferences に保存する。 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            activeModelId = prefs.getString("activeModelId", d.activeModelId) ?: d.activeModelId,
            backend = runCatching { BackendChoice.valueOf(prefs.getString("backend", d.backend.name)!!) }
                .getOrDefault(d.backend),
            temperature = prefs.getFloat("temperature", d.temperature),
            topK = prefs.getInt("topK", d.topK),
            topP = prefs.getFloat("topP", d.topP),
            maxTokens = prefs.getInt("maxTokens", d.maxTokens),
            thinking = prefs.getBoolean("thinking", d.thinking),
            systemPrompt = prefs.getString("systemPrompt", d.systemPrompt) ?: d.systemPrompt,
            speakAllReplies = prefs.getBoolean("speakAllReplies", d.speakAllReplies),
            speechRate = prefs.getFloat("speechRate", d.speechRate),
            handsFree = prefs.getBoolean("handsFree", d.handsFree),
            calendarEnabled = prefs.getBoolean("calendarEnabled", d.calendarEnabled),
            searchProvider = runCatching { SearchProvider.valueOf(prefs.getString("searchProvider", d.searchProvider.name)!!) }
                .getOrDefault(d.searchProvider),
            braveApiKey = prefs.getString("braveApiKey", d.braveApiKey) ?: "",
            photoSearchEnabled = prefs.getBoolean("photoSearchEnabled", d.photoSearchEnabled),
            homeArea = prefs.getString("homeArea", d.homeArea) ?: "",
            cloudRecognition = prefs.getBoolean("cloudRecognition", d.cloudRecognition),
        )
    }

    fun save(s: AppSettings) = prefs.edit {
        putString("activeModelId", s.activeModelId)
        putString("backend", s.backend.name)
        putFloat("temperature", s.temperature)
        putInt("topK", s.topK)
        putFloat("topP", s.topP)
        putInt("maxTokens", s.maxTokens)
        putBoolean("thinking", s.thinking)
        putString("systemPrompt", s.systemPrompt)
        putBoolean("speakAllReplies", s.speakAllReplies)
        putFloat("speechRate", s.speechRate)
        putBoolean("handsFree", s.handsFree)
        putBoolean("calendarEnabled", s.calendarEnabled)
        putString("searchProvider", s.searchProvider.name)
        putString("braveApiKey", s.braveApiKey.trim())
        putBoolean("photoSearchEnabled", s.photoSearchEnabled)
        putString("homeArea", s.homeArea.trim())
        putBoolean("cloudRecognition", s.cloudRecognition)
    }
}
