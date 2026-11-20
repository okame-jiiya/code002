package com.okamejiiya.gyoseiquiz

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.okamejiiya.gyoseiquiz.data.Storage
import com.okamejiiya.gyoseiquiz.domain.Attempt
import com.okamejiiya.gyoseiquiz.domain.ChoiceOrder
import com.okamejiiya.gyoseiquiz.domain.Question
import com.okamejiiya.gyoseiquiz.domain.QuestionParser
import com.okamejiiya.gyoseiquiz.domain.QuestionStat
import com.okamejiiya.gyoseiquiz.domain.QuizBuilder
import com.okamejiiya.gyoseiquiz.domain.QuizMode
import com.okamejiiya.gyoseiquiz.domain.Subjects
import com.okamejiiya.gyoseiquiz.domain.TrueFalse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 解いている途中のセット */
data class Session(
    val mode: QuizMode,
    val ids: List<String>,
    val index: Int = 0,
    /** 問題 id → 選んだ肢 */
    val answers: Map<String, Int> = emptyMap(),
    /** 問題 id → 今回の肢の並び順（解答・正答は元の肢番号のまま扱う） */
    val orders: Map<String, ChoiceOrder> = emptyMap(),
    val finished: Boolean = false,
)

data class UiState(
    /** 5肢択一の問題 */
    val questions: List<Question> = emptyList(),
    /** 5肢の各肢から作った○×問題 */
    val trueFalse: List<Question> = emptyList(),
    val stats: Map<String, QuestionStat> = emptyMap(),
    val importedCount: Int = 0,
    val session: Session? = null,
) {
    /** 5肢と○×の両方 */
    val all: List<Question> by lazy { questions + trueFalse }
    val byId: Map<String, Question> by lazy { all.associateBy { it.id } }
    fun withQuestions(qs: List<Question>) = copy(questions = qs, trueFalse = TrueFalse.derive(qs))

    val reviewCount: Int get() = all.count { stats[it.id]?.inReview == true }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = Storage(app.filesDir)
    private val saveLock = Mutex()
    private val bundled: List<Question> = loadBundled()

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private fun loadBundled(): List<Question> {
        val assets = getApplication<Application>().assets
        val files = assets.list("questions").orEmpty().filter { it.endsWith(".json") }.sorted()
        return files.flatMap { name ->
            val text = assets.open("questions/$name").bufferedReader().use { it.readText() }
            QuestionParser.parse(text, imported = false).questions
        }
    }

    private fun imported(): List<Question> =
        storage.loadImported()?.let { QuestionParser.parse(it, imported = true).questions }.orEmpty()

    private fun merge(imported: List<Question>): List<Question> {
        // 取り込んだ問題と id が重なったら取り込んだほうを優先する（自分で直した版を使えるように）
        val ids = imported.map { it.id }.toSet()
        return (bundled.filterNot { it.id in ids } + imported).sortedBy { Subjects.sortKey(it.subject) }
    }

    private fun initialState(): UiState {
        val imp = imported()
        val qs = merge(imp)
        return UiState(questions = qs, trueFalse = TrueFalse.derive(qs), stats = storage.loadStats(), importedCount = imp.size)
    }

    private fun saveStats() {
        val snapshot = _state.value.stats
        viewModelScope.launch(Dispatchers.IO) {
            saveLock.withLock { if (_state.value.stats === snapshot) storage.saveStats(snapshot) }
        }
    }

    private fun newSession(mode: QuizMode, ids: List<String>): Session? {
        if (ids.isEmpty()) return null
        val byId = _state.value.byId
        val orders = ids.mapNotNull { id -> byId[id]?.let { id to ChoiceOrder.forQuestion(it, kotlin.random.Random.Default) } }.toMap()
        return Session(mode, ids, orders = orders)
    }

    fun start(mode: QuizMode) {
        val s = _state.value
        // 復習・ブックマーク・解き直しは5肢と○×の両方から、それ以外は出題形式ごとの問題から選ぶ
        val pool = when (mode) {
            is QuizMode.TrueFalseRandom -> s.trueFalse
            QuizMode.Review, QuizMode.Bookmarks, is QuizMode.Single -> s.all
            else -> s.questions
        }
        val ids = QuizBuilder.build(mode, pool, s.stats, kotlin.random.Random.Default)
        _state.update { it.copy(session = newSession(mode, ids)) }
    }

    /** 今回のセットで間違えた問題だけをもう一度 */
    fun retryWrong() {
        val s = _state.value
        val session = s.session ?: return
        val wrong = session.ids.filter { id -> session.answers[id]?.let { it != s.byId[id]?.answer } == true }
        if (wrong.isEmpty()) return
        _state.update { it.copy(session = newSession(QuizMode.Review, wrong)) }
    }

    fun answer(choice: Int) {
        val s = _state.value
        val session = s.session ?: return
        val id = session.ids.getOrNull(session.index) ?: return
        if (id in session.answers) return
        val q = s.byId[id] ?: return
        val stat = (s.stats[id] ?: QuestionStat()).record(Attempt(System.currentTimeMillis(), choice, choice == q.answer))
        _state.update {
            it.copy(
                stats = it.stats + (id to stat),
                session = session.copy(answers = session.answers + (id to choice)),
            )
        }
        saveStats()
    }

    fun next() = _state.update { s ->
        val session = s.session ?: return@update s
        if (session.index + 1 >= session.ids.size) s.copy(session = session.copy(finished = true))
        else s.copy(session = session.copy(index = session.index + 1))
    }

    fun previous() = _state.update { s ->
        val session = s.session ?: return@update s
        s.copy(session = session.copy(index = (session.index - 1).coerceAtLeast(0), finished = false))
    }

    fun closeSession() = _state.update { it.copy(session = null) }

    fun toggleBookmark(id: String) {
        _state.update { s ->
            val stat = s.stats[id] ?: QuestionStat()
            s.copy(stats = s.stats + (id to stat.copy(bookmarked = !stat.bookmarked)))
        }
        saveStats()
    }

    /** 自分で「もう大丈夫」と判断した問題を復習リストから外す */
    fun removeFromReview(id: String) {
        _state.update { s ->
            val stat = s.stats[id] ?: return@update s
            s.copy(stats = s.stats + (id to stat.copy(inReview = false, reviewStreak = 0)))
        }
        saveStats()
    }

    fun resetProgress() {
        _state.update { it.copy(stats = emptyMap(), session = null) }
        saveStats()
    }

    /** 問題ファイルを取り込む。戻り値は画面に出すメッセージ */
    fun importQuestions(text: String): String {
        val result = QuestionParser.parse(text, imported = true)
        if (result.questions.isEmpty()) {
            return "取り込める問題がありませんでした。\n" + result.errors.take(5).joinToString("\n")
        }
        // 既に取り込んだ問題に足す（同じ id は新しいほうで置き換える）
        val old = imported().filterNot { q -> result.questions.any { it.id == q.id } }
        val all = old + result.questions
        storage.saveImported(QuestionParser.encode(all))
        _state.update { it.withQuestions(merge(all)).copy(importedCount = all.size, session = null) }
        val skipped = if (result.errors.isEmpty()) "" else "\n読み飛ばした問題 ${result.errors.size}件:\n" + result.errors.take(5).joinToString("\n")
        return "${result.questions.size}問を取り込みました。$skipped"
    }

    fun clearImported() {
        storage.saveImported(null)
        _state.update { it.withQuestions(merge(emptyList())).copy(importedCount = 0, session = null) }
    }
}
