package com.okamejiiya.localai.llm

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ToolProvider
import com.okamejiiya.localai.data.AppSettings
import com.okamejiiya.localai.data.BackendChoice
import com.okamejiiya.localai.domain.ChatMessage
import com.okamejiiya.localai.domain.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** 応答の断片。text と thought は前回からの増分。 */
data class Chunk(val text: String, val thought: String)

/**
 * LiteRT-LM（Google 公式の端末内 LLM ランタイム）を包むクラス。
 * 一度に読み込むモデルは 1 つだけ。切り替えるときは古いモデルを解放してから読み込む。
 */
class LlmEngine(private val cacheDir: File) {
    private val lock = Mutex()
    private var engine: Engine? = null
    private var loadedKey: String? = null
    private var conversation: Conversation? = null

    /** 実際に使われたバックエンド（GPU が失敗したら CPU になる）。 */
    var activeBackend: BackendChoice? = null
        private set

    /**
     * モデルを読み込む。同じモデル・同じ設定なら何もしない。
     * GPU で失敗したら自動で CPU に切り替える。
     */
    suspend fun load(modelFile: File, preferred: BackendChoice, maxTokens: Int): BackendChoice =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val key = "${modelFile.absolutePath}|$preferred|$maxTokens"
                val current = activeBackend
                if (key == loadedKey && engine != null && current != null) return@withLock current
                releaseLocked()
                val order = if (preferred == BackendChoice.GPU) {
                    listOf(BackendChoice.GPU, BackendChoice.CPU)
                } else {
                    listOf(BackendChoice.CPU)
                }
                var lastError: Throwable? = null
                for (choice in order) {
                    try {
                        val e = Engine(
                            EngineConfig(
                                modelPath = modelFile.absolutePath,
                                backend = if (choice == BackendChoice.GPU) Backend.GPU() else Backend.CPU(),
                                maxNumTokens = maxTokens,
                                cacheDir = cacheDir.absolutePath,
                            )
                        )
                        e.initialize()
                        engine = e
                        loadedKey = key
                        activeBackend = choice
                        return@withLock choice
                    } catch (t: Throwable) {
                        lastError = t
                    }
                }
                throw IllegalStateException(
                    "モデルを読み込めませんでした: ${lastError?.message ?: "原因不明"}",
                    lastError,
                )
            }
        }

    /**
     * 新しい会話を始める。過去のやり取り（history）を渡すと、その続きとして話せる。
     */
    suspend fun startConversation(
        settings: AppSettings,
        history: List<ChatMessage>,
        tools: List<ToolProvider> = emptyList(),
    ) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val e = checkNotNull(engine) { "モデルが読み込まれていません" }
                conversation?.close()
                conversation = null
                val initial = history.map {
                    if (it.role == Role.USER) Message.user(it.text) else Message.model(it.text)
                }
                conversation = e.createConversation(
                    ConversationConfig(
                        systemInstruction = settings.systemPrompt.takeIf { it.isNotBlank() }
                            ?.let { Contents.of(it) },
                        initialMessages = initial,
                        tools = tools,
                        samplerConfig = SamplerConfig(
                            topK = settings.topK,
                            topP = settings.topP.toDouble(),
                            temperature = settings.temperature.toDouble(),
                        ),
                    )
                )
            }
        }

    fun hasConversation(): Boolean = conversation != null

    /**
     * 会話とは別に 1 回だけ質問して答えを受け取る（記憶の書き出しなどに使う）。
     * 端末によっては会話を同時に 1 つしか持てないため、今の会話は閉じる。呼んだ側で会話を作り直すこと。
     */
    suspend fun oneShot(prompt: String, timeoutMs: Long = 120_000): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val e = checkNotNull(engine) { "モデルが読み込まれていません" }
            runCatching { conversation?.close() }
            conversation = null
            e.createConversation(
                ConversationConfig(
                    // 書き出しはぶれない方がよいので低めの温度
                    samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.3),
                )
            ).use { c ->
                oneShotConversation = c
                // 長くかかりすぎたら打ち切る（その間は会話ができないため）
                val timer = java.util.Timer(true)
                timer.schedule(object : java.util.TimerTask() {
                    override fun run() { runCatching { c.cancelProcess() } }
                }, timeoutMs)
                try {
                    c.sendMessage(prompt).toString()
                } finally {
                    timer.cancel()
                    oneShotConversation = null
                }
            }
        }
    }

    @Volatile
    private var oneShotConversation: com.google.ai.edge.litertlm.Conversation? = null

    /** 記憶の書き出しなど、裏で動いている 1 回だけの質問を止める。 */
    fun cancelOneShot() {
        runCatching { oneShotConversation?.cancelProcess() }
    }

    /** 利用者の発言を送り、応答を少しずつ受け取る。 */
    fun send(text: String, thinking: Boolean): Flow<Chunk> {
        val c = checkNotNull(conversation) { "会話が始まっていません" }
        val extra: Map<String, Any> = if (thinking) mapOf("enable_thinking" to true) else emptyMap()
        return c.sendMessageAsync(text, extra)
            .map { m -> Chunk(text = m.toString(), thought = m.channels["thought"].orEmpty()) }
            .flowOn(Dispatchers.IO)
    }

    /** 生成を途中で止める。 */
    fun stop() {
        runCatching { conversation?.cancelProcess() }
    }

    suspend fun release() = withContext(Dispatchers.IO) { lock.withLock { releaseLocked() } }

    private fun releaseLocked() {
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
        loadedKey = null
        activeBackend = null
    }
}
