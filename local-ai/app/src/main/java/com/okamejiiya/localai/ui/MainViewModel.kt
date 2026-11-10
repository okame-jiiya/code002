package com.okamejiiya.localai.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.okamejiiya.localai.data.AppSettings
import com.okamejiiya.localai.data.ChatStore
import com.okamejiiya.localai.data.MemoryStore
import com.okamejiiya.localai.data.DownloadProgress
import com.okamejiiya.localai.data.ModelStore
import com.okamejiiya.localai.data.SettingsStore
import com.okamejiiya.localai.domain.ChatMessage
import com.okamejiiya.localai.domain.ChatRules
import com.okamejiiya.localai.domain.ChatSession
import com.okamejiiya.localai.domain.Format
import com.okamejiiya.localai.domain.MemoryItem
import com.okamejiiya.localai.domain.MemoryRules
import com.okamejiiya.localai.domain.MemoryState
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
    val memory: MemoryState = MemoryState(),
    /** 会話から覚えることを書き出している最中。 */
    val learning: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val settingsStore = SettingsStore(app)
    private val chatStore = ChatStore(app)
    private val modelStore = ModelStore(app)
    private val memoryStore = MemoryStore(app)
    private val engine = LlmEngine(File(app.cacheDir, "litertlm").apply { mkdirs() })

    private val _state = MutableStateFlow(UiState(settings = settingsStore.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var generation: Job? = null
    private var importProgress: Map<String, Long> = emptyMap()

    init {
        refreshModels()
        _state.update { it.copy(sessions = chatStore.list(), memory = memoryStore.load()) }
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
                // 前回アプリを閉じる前の会話がまだ覚えられていなければ、ここで覚える
                _state.value.sessions.firstOrNull()?.let { last ->
                    if (_state.value.current == null) learnInBackground(last)
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _state.update { it.copy(engine = EngineState.Failed(e.message ?: "読み込みに失敗しました")) }
            }
        }
    }

    /**
     * 今の会話の履歴を引き継いで、モデル側の会話を作り直す。
     * 記憶（プロフィール・好み・関係しそうな過去の会話）を指示文に書き足す。
     * query は過去の会話を探すための言葉。省略時は今の会話の利用者の発言を使う。
     */
    private suspend fun restartConversation(query: String? = null) {
        val spec = activeSpec() ?: return
        val s = _state.value.settings
        val maxTokens = if (s.maxTokens > 0) s.maxTokens else spec.defaultMaxTokens
        val current = _state.value.current
        // 返答の分を残すため、履歴にはおよそ半分まで使う
        val history = ChatRules.historyForModel(current?.messages.orEmpty(), maxTokens / 2)
        val memory = _state.value.memory
        val q = query ?: current?.messages.orEmpty().filter { it.role == Role.USER }
            .takeLast(3).joinToString(" ") { it.text }
        val related = MemoryRules.relevantSummaries(memory, q, current?.id)
        val prompt = MemoryRules.buildSystemPrompt(s.systemPrompt, memory, related)
        engine.startConversation(s.copy(systemPrompt = prompt), history)
    }

    // ---------------- 記憶 ----------------

    /** 会話から覚えることを書き出し、記憶に足す。終わったら会話を作り直す。 */
    private suspend fun learnFrom(session: ChatSession, force: Boolean = false) {
        val mem = _state.value.memory
        if (!mem.enabled || _state.value.engine !is EngineState.Ready) return
        if (!force && !MemoryRules.needsLearning(mem, session)) return
        _state.update { it.copy(learning = true) }
        try {
            val raw = engine.oneShot(MemoryRules.extractionPrompt(session, mem.items))
            val ex = MemoryRules.parseExtraction(raw)
            val merged = MemoryRules.merge(
                _state.value.memory, session, ex, System.currentTimeMillis(),
            ) { UUID.randomUUID().toString() }
            setMemory(merged)
            val added = merged.items.size - mem.items.size
            if (added > 0) {
                toast(if (merged.autoApprove) "${added}件を覚えました" else "覚える候補が${added}件あります（記憶タブ）")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (force) toast("覚えられませんでした: ${t.message}")
        } finally {
            _state.update { it.copy(learning = false) }
            runCatching { restartConversation() }
        }
    }

    private fun learnInBackground(session: ChatSession, force: Boolean = false) {
        viewModelScope.launch { learnFrom(session, force) }
    }

    /** 今の会話から覚える（記憶ボタン）。 */
    fun learnNow() {
        val cur = _state.value.current ?: return
        if (_state.value.generating || _state.value.learning) return
        learnInBackground(cur, force = true)
    }

    private fun setMemory(m: MemoryState) {
        memoryStore.save(m)
        _state.update { it.copy(memory = m) }
    }

    private fun editMemory(change: (MemoryState) -> MemoryState) {
        setMemory(change(_state.value.memory))
        if (_state.value.engine is EngineState.Ready && !_state.value.generating) {
            viewModelScope.launch { runCatching { restartConversation() } }
        }
    }

    fun setMemoryEnabled(on: Boolean) = editMemory { it.copy(enabled = on) }
    fun setAutoApprove(on: Boolean) = editMemory { m ->
        m.copy(autoApprove = on, items = if (on) m.items.map { it.copy(approved = true) } else m.items)
    }
    fun approveMemory(id: String) = editMemory { m ->
        m.copy(items = m.items.map { if (it.id == id) it.copy(approved = true) else it })
    }
    fun approveAllMemory() = editMemory { m -> m.copy(items = m.items.map { it.copy(approved = true) }) }
    fun deleteMemory(id: String) = editMemory { m -> m.copy(items = m.items.filterNot { it.id == id }) }
    fun editMemoryText(id: String, text: String) = editMemory { m ->
        m.copy(items = m.items.map { if (it.id == id) it.copy(text = text.trim()) else it })
    }
    fun addMemory(kind: MemoryItem.Kind, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        editMemory { m ->
            m.copy(
                items = m.items + MemoryItem(
                    UUID.randomUUID().toString(), kind, t, System.currentTimeMillis(), approved = true, auto = false,
                ),
            )
        }
    }
    fun deleteSummary(sessionId: String) = editMemory { m ->
        m.copy(summaries = m.summaries.filterNot { it.sessionId == sessionId })
    }
    fun clearMemory() = editMemory { m -> MemoryState(enabled = m.enabled, autoApprove = m.autoApprove) }

    fun exportMemory(uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use {
                it.write(memoryStore.toJson(_state.value.memory).toByteArray())
            }
        }.onSuccess { toast("記憶を書き出しました") }
            .onFailure { toast("書き出せませんでした: ${it.message}") }
    }

    fun importMemory(uri: Uri) {
        runCatching {
            val text = getApplication<Application>().contentResolver.openInputStream(uri)!!.use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            memoryStore.fromJson(text)
        }.onSuccess { imported ->
            editMemory { cur ->
                // 今の記憶に足す（同じような事柄・同じ会話の要約は重ねない）
                val items = cur.items.toMutableList()
                imported.items.forEach { if (!MemoryRules.isDuplicate(it.text, items)) items.add(it) }
                val ids = cur.summaries.map { it.sessionId }.toSet()
                cur.copy(items = items, summaries = cur.summaries + imported.summaries.filterNot { it.sessionId in ids })
            }
            toast("記憶を読み込みました")
        }.onFailure { toast("読み込めませんでした: ${it.message}") }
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
        val previous = _state.value.current
        _state.update { it.copy(current = null, partial = "", partialThought = "") }
        afterSwitch(previous)
    }

    /** 会話を切り替えたら、前の会話から覚えてから新しい会話を用意する。 */
    private fun afterSwitch(previous: ChatSession?) {
        if (_state.value.engine !is EngineState.Ready) return
        viewModelScope.launch {
            val prev = previous?.let { p -> _state.value.sessions.firstOrNull { it.id == p.id } ?: p }
            if (prev != null && MemoryRules.needsLearning(_state.value.memory, prev)) {
                learnFrom(prev)
            } else {
                runCatching { restartConversation() }
            }
        }
    }

    fun openChat(id: String) {
        stop()
        val session = _state.value.sessions.firstOrNull { it.id == id } ?: return
        val previous = _state.value.current
        _state.update { it.copy(current = session, partial = "", partialThought = "") }
        afterSwitch(previous?.takeIf { it.id != id })
    }

    fun deleteChat(id: String) {
        chatStore.delete(id)
        // 会話を消したら、その要約も忘れる
        if (_state.value.memory.summaries.any { it.sessionId == id }) deleteSummary(id)
        _state.update {
            it.copy(
                sessions = chatStore.list(),
                current = it.current?.takeIf { c -> c.id != id },
            )
        }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _state.value.generating || _state.value.learning) return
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
        val isFirstTurn = base.messages.isEmpty()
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
                // 最初の発言で、関係しそうな過去の会話を探して指示文に入れ直す
                if (isFirstTurn && _state.value.memory.enabled && _state.value.memory.summaries.isNotEmpty()) {
                    val mem = _state.value.memory
                    val s = _state.value.settings
                    val related = MemoryRules.relevantSummaries(mem, trimmed, withUser.id)
                    if (related.isNotEmpty()) {
                        engine.startConversation(
                            s.copy(systemPrompt = MemoryRules.buildSystemPrompt(s.systemPrompt, mem, related)),
                            emptyList(),
                        )
                    }
                }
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

    /** 応答に 👍(1) / 👎(-1) を付ける。もう一度押すと取り消す。 */
    fun rate(index: Int, value: Int) {
        val cur = _state.value.current ?: return
        val m = cur.messages.getOrNull(index) ?: return
        if (m.role != Role.MODEL) return
        val updated = cur.copy(
            messages = cur.messages.toMutableList().also { it[index] = m.copy(rating = if (m.rating == value) 0 else value) },
        )
        saveSession(updated)
        _state.update { it.copy(current = updated) }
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
