package com.okamejiiya.localai.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.okamejiiya.localai.data.AppSettings
import com.okamejiiya.localai.data.ChatStore
import com.okamejiiya.localai.data.DownloadProgress
import com.okamejiiya.localai.data.ModelStore
import com.okamejiiya.localai.data.SettingsStore
import com.okamejiiya.localai.domain.ChatMessage
import com.okamejiiya.localai.domain.ChatRules
import com.okamejiiya.localai.domain.ChatSession
import com.okamejiiya.localai.domain.Format
import com.okamejiiya.localai.domain.ModelCatalog
import com.okamejiiya.localai.domain.ModelSpec
import com.okamejiiya.localai.domain.ModelUrls
import com.okamejiiya.localai.domain.Role
import com.okamejiiya.localai.llm.LlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class ModelRow(
    val spec: ModelSpec,
    val installed: Boolean,
    val sizeOnDisk: Long,
    val download: DownloadProgress?,
    val importing: Long? = null,
)

sealed interface EngineState {
    data object NoModel : EngineState
    data object Idle : EngineState
    data class Loading(val modelName: String) : EngineState
    data class Ready(val modelName: String, val backend: String) : EngineState
    data class Failed(val message: String) : EngineState
}

data class UiState(
    val settings: AppSettings = AppSettings(),
    val models: List<ModelRow> = emptyList(),
    val freeBytes: Long = 0,
    val engine: EngineState = EngineState.Idle,
    val sessions: List<ChatSession> = emptyList(),
    val current: ChatSession? = null,
    val generating: Boolean = false,
    /** 生成中の応答（確定前）。 */
    val partial: String = "",
    val partialThought: String = "",
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val settingsStore = SettingsStore(app)
    private val chatStore = ChatStore(app)
    private val modelStore = ModelStore(app)
    private val engine = LlmEngine(File(app.cacheDir, "litertlm").apply { mkdirs() })

    private val _state = MutableStateFlow(UiState(settings = settingsStore.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var generation: Job? = null
    private var importProgress: Map<String, Long> = emptyMap()

    init {
        refreshModels()
        _state.update { it.copy(sessions = chatStore.list()) }
        // ダウンロードの進み具合を 1 秒ごとに見る
        viewModelScope.launch {
            while (isActive) {
                delay(1000)
                if (_state.value.models.any { it.download != null && !it.download.failed }) refreshModels()
            }
        }
        ensureLoaded()
    }

    // ---------------- モデル ----------------

    fun refreshModels() {
        val rows = modelStore.allModels().map { spec ->
            val dl = modelStore.poll(spec)
            ModelRow(
                spec = spec,
                installed = modelStore.isInstalled(spec),
                sizeOnDisk = modelStore.installedSize(spec),
                download = dl,
                importing = importProgress[spec.fileName],
            )
        }
        val before = _state.value.models.associate { it.spec.id to it.installed }
        _state.update { it.copy(models = rows, freeBytes = modelStore.freeBytes()) }
        // 使うモデルのダウンロードが終わったら自動で読み込む
        val active = _state.value.settings.activeModelId
        val nowInstalled = rows.firstOrNull { it.spec.id == active }?.installed == true
        if (nowInstalled && before[active] == false) ensureLoaded()
        if (!nowInstalled && _state.value.engine !is EngineState.Loading) {
            _state.update { it.copy(engine = EngineState.NoModel) }
        }
    }

    fun download(spec: ModelSpec) {
        val needed = spec.sizeBytes
        if (needed > 0 && modelStore.freeBytes() < needed + 500_000_000L) {
            toast("空き容量が足りません（必要: ${Format.bytes(needed)}＋余裕0.5GB）")
            return
        }
        runCatching { modelStore.startDownload(spec) }
            .onFailure { toast("ダウンロードを始められません: ${it.message}") }
        refreshModels()
    }

    fun cancelDownload(spec: ModelSpec) {
        modelStore.cancelDownload(spec)
        refreshModels()
    }

    fun deleteModel(spec: ModelSpec) {
        viewModelScope.launch {
            if (spec.id == _state.value.settings.activeModelId) engine.release()
            modelStore.delete(spec)
            refreshModels()
        }
    }

    fun addModelUrl(input: String): String? {
        return when (val parsed = ModelUrls.parse(input)) {
            is ModelUrls.Parsed.Error -> parsed.message
            is ModelUrls.Parsed.Ok -> {
                val spec = ModelUrls.customSpec(parsed.url, parsed.fileName)
                if (ModelCatalog.builtIn.any { it.fileName == spec.fileName }) {
                    return "このモデルはおすすめ一覧にあります"
                }
                modelStore.addCustom(spec)
                refreshModels()
                download(spec)
                null
            }
        }
    }

    fun importModel(uri: Uri) {
        val rawName = modelStore.displayNameOf(uri) ?: "imported${ModelUrls.EXTENSION}"
        val name = ModelUrls.safeFileName(rawName)
        if (!name.endsWith(ModelUrls.EXTENSION, ignoreCase = true)) {
            toast("${ModelUrls.EXTENSION} 形式のファイルを選んでください")
            return
        }
        val size = modelStore.sizeOf(uri)
        if (size > 0 && modelStore.freeBytes() < size + 500_000_000L) {
            toast("空き容量が足りません")
            return
        }
        // 取り込み中も一覧に出す
        modelStore.addCustom(ModelUrls.customSpec("", name, size))
        importProgress = importProgress + (name to 0L)
        refreshModels()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    modelStore.importFile(uri, name) { copied ->
                        importProgress = importProgress + (name to copied)
                        viewModelScope.launch { refreshModels() }
                    }
                }
            }
            importProgress = importProgress - name
            result.onSuccess { toast("${it.displayName} を取り込みました") }
                .onFailure { e ->
                    modelStore.delete(ModelUrls.customSpec("", name))
                    toast("取り込めませんでした: ${e.message}")
                }
            refreshModels()
        }
    }

    fun useModel(spec: ModelSpec) {
        updateSettings(_state.value.settings.copy(activeModelId = spec.id))
    }

    private fun activeSpec(): ModelSpec? =
        ModelCatalog.find(_state.value.settings.activeModelId, modelStore.customModels())

    /** 使うモデルを読み込む（読み込み済みなら何もしない）。 */
    fun ensureLoaded() {
        val spec = activeSpec()
        if (spec == null || !modelStore.isInstalled(spec)) {
            _state.update { it.copy(engine = EngineState.NoModel) }
            return
        }
        if (_state.value.generating) return
        val s = _state.value.settings
        val maxTokens = if (s.maxTokens > 0) s.maxTokens else spec.defaultMaxTokens
        _state.update { it.copy(engine = EngineState.Loading(spec.displayName)) }
        viewModelScope.launch {
            runCatching {
                val backend = engine.load(modelStore.fileOf(spec), s.backend, maxTokens)
                restartConversation()
                backend
            }.onSuccess { backend ->
                _state.update { it.copy(engine = EngineState.Ready(spec.displayName, backend.name)) }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _state.update { it.copy(engine = EngineState.Failed(e.message ?: "読み込みに失敗しました")) }
            }
        }
    }

    /** 今の会話の履歴を引き継いで、モデル側の会話を作り直す。 */
    private suspend fun restartConversation() {
        val spec = activeSpec() ?: return
        val s = _state.value.settings
        val maxTokens = if (s.maxTokens > 0) s.maxTokens else spec.defaultMaxTokens
        // 返答の分を残すため、履歴にはおよそ半分まで使う
        val history = ChatRules.historyForModel(_state.value.current?.messages.orEmpty(), maxTokens / 2)
        engine.startConversation(s, history)
    }

    // ---------------- 設定 ----------------

    fun updateSettings(new: AppSettings) {
        val old = _state.value.settings
        settingsStore.save(new)
        _state.update { it.copy(settings = new) }
        val needsReload = old.activeModelId != new.activeModelId || old.backend != new.backend ||
            old.maxTokens != new.maxTokens
        val needsNewConversation = old.systemPrompt != new.systemPrompt || old.temperature != new.temperature ||
            old.topK != new.topK || old.topP != new.topP
        when {
            needsReload -> ensureLoaded()
            needsNewConversation && _state.value.engine is EngineState.Ready ->
                viewModelScope.launch { runCatching { restartConversation() } }
        }
    }

    // ---------------- 会話 ----------------

    fun newChat() {
        stop()
        _state.update { it.copy(current = null, partial = "", partialThought = "") }
        if (_state.value.engine is EngineState.Ready) viewModelScope.launch { runCatching { restartConversation() } }
    }

    fun openChat(id: String) {
        stop()
        val session = _state.value.sessions.firstOrNull { it.id == id } ?: return
        _state.update { it.copy(current = session, partial = "", partialThought = "") }
        if (_state.value.engine is EngineState.Ready) viewModelScope.launch { runCatching { restartConversation() } }
    }

    fun deleteChat(id: String) {
        chatStore.delete(id)
        _state.update {
            it.copy(
                sessions = chatStore.list(),
                current = it.current?.takeIf { c -> c.id != id },
            )
        }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _state.value.generating) return
        if (_state.value.engine !is EngineState.Ready || !engine.hasConversation()) {
            toast("モデルの準備ができていません")
            return
        }
        val now = System.currentTimeMillis()
        val userMsg = ChatMessage(Role.USER, trimmed, createdAt = now)
        val base = _state.value.current ?: ChatSession(
            id = UUID.randomUUID().toString(),
            title = ChatRules.titleFrom(trimmed),
            createdAt = now,
            updatedAt = now,
            modelId = _state.value.settings.activeModelId,
            messages = emptyList(),
        )
        val withUser = base.copy(messages = base.messages + userMsg, updatedAt = now)
        saveSession(withUser)
        _state.update { it.copy(current = withUser, generating = true, partial = "", partialThought = "") }

        val thinking = _state.value.settings.thinking && activeSpec()?.supportsThinking == true
        generation = viewModelScope.launch {
            val started = System.currentTimeMillis()
            val answer = StringBuilder()
            val thought = StringBuilder()
            var failure: Throwable? = null
            try {
                engine.send(trimmed, thinking).collect { chunk ->
                    answer.append(chunk.text)
                    thought.append(chunk.thought)
                    _state.update { it.copy(partial = answer.toString(), partialThought = thought.toString()) }
                }
            } catch (e: CancellationException) {
                // 停止ボタン。ここまでの応答を残す
            } catch (t: Throwable) {
                failure = t
            }
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1)
            val reply = if (failure != null) {
                ChatMessage(
                    Role.MODEL,
                    "エラー: ${failure?.message ?: "応答できませんでした"}",
                    createdAt = System.currentTimeMillis(),
                    error = true,
                )
            } else {
                ChatMessage(
                    Role.MODEL,
                    answer.toString().trim().ifEmpty { "（応答が空でした）" },
                    thought = thought.toString().trim(),
                    createdAt = System.currentTimeMillis(),
                    charsPerSecond = answer.length * 1000.0 / elapsed,
                )
            }
            val done = withUser.copy(messages = withUser.messages + reply, updatedAt = System.currentTimeMillis())
            saveSession(done)
            _state.update {
                // 生成中に別の会話へ移っていたら、画面はそのままにして保存だけする
                val shown = if (it.current?.id == done.id) done else it.current
                it.copy(current = shown, generating = false, partial = "", partialThought = "")
            }
        }
    }

    fun stop() {
        if (!_state.value.generating) return
        engine.stop()
        generation?.cancel()
    }

    private fun saveSession(s: ChatSession) {
        chatStore.save(s)
        _state.update { it.copy(sessions = chatStore.list()) }
    }

    // ---------------- その他 ----------------

    fun toast(text: String) = _state.update { it.copy(message = text) }
    fun messageShown() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        engine.stop()
        // ViewModel が破棄されたらモデルのメモリを解放する
        kotlinx.coroutines.runBlocking { engine.release() }
    }
}
