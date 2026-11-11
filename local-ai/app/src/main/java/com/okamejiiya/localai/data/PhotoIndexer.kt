package com.okamejiiya.localai.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.retrieval.universalembedder.UniversalEmbedder
import com.google.mediapipe.tasks.retrieval.universalembedder.UniversalEmbedderOptions
import com.okamejiiya.localai.domain.PhotoHit
import com.okamejiiya.localai.domain.PhotoIndexRules
import com.okamejiiya.localai.domain.PhotoVector
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 端末の写真に「意味のベクトル」を付けておき、言葉で探せるようにする。
 * 写真も索引も端末の外には出さない。索引は filesDir/photo_index.bin。
 */
class PhotoIndexer(private val context: Context, private val modelFile: () -> File) {
    private val indexFile = File(context.filesDir, "photo_index.bin")
    private val lock = Any()
    private var embedder: UniversalEmbedder? = null
    var backend: String = ""
        private set

    @Volatile
    var items: List<PhotoVector> = load()
        private set

    fun canRead(): Boolean {
        fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 33) {
            granted(Manifest.permission.READ_MEDIA_IMAGES) ||
                (Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        } else {
            granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun modelReady(): Boolean = modelFile().let { it.isFile && it.length() > 0 }

    fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    /** 端末の写真の一覧（新しい順）。id と撮影日時。 */
    fun listPhotos(): List<Pair<Long, Long>> {
        val cols = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
        )
        val out = ArrayList<Pair<Long, Long>>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val taken = c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                out.add(c.getLong(0) to taken)
            }
        }
        return out
    }

    /** 索引に入っていない写真の数と全体の数。 */
    fun pending(): Pair<Int, Int> {
        if (!canRead()) return 0 to 0
        val all = listPhotos()
        val known = items.mapTo(HashSet()) { it.id }
        return all.count { it.first !in known } to all.size
    }

    /**
     * 新しい写真を索引に足し、消えた写真を外す。途中で止めても、そこまでの分は残る。
     * @return 新しく足した枚数
     */
    fun update(onProgress: (done: Int, total: Int) -> Unit, keepGoing: () -> Boolean): Int {
        check(canRead()) { "写真を見る許可がありません" }
        check(modelReady()) { "写真検索用のモデルがまだありません" }
        val all = listPhotos()
        val alive = all.mapTo(HashSet()) { it.first }
        val current = items.filter { it.id in alive }.toMutableList()
        val known = current.mapTo(HashSet()) { it.id }
        val todo = all.filter { it.first !in known }
        var added = 0
        for ((i, p) in todo.withIndex()) {
            if (!keepGoing()) break
            onProgress(i, todo.size)
            val vec = runCatching { embedImage(p.first) }.getOrNull() ?: continue
            current.add(PhotoVector(p.first, p.second, vec))
            added++
            if (added % 50 == 0) save(current)
        }
        save(current)
        onProgress(todo.size, todo.size)
        return added
    }

    /** 言葉に近い写真を探す。query が空なら期間内の新しい順。削除済みの写真は索引から外してから探す。 */
    fun search(query: String?, from: Long?, to: Long?, limit: Int): List<PhotoHit> {
        prune()
        val q = query?.trim().orEmpty()
        val vec = if (q.isEmpty()) null else embedText(q)
        return PhotoIndexRules.search(items, vec, from, to, limit)
    }

    /**
     * 端末から消えた写真を索引から外す。
     * @return 外した枚数
     */
    fun prune(): Int {
        if (!canRead() || items.isEmpty()) return 0
        val alive = listPhotos().mapTo(HashSet()) { it.first }
        val kept = items.filter { it.id in alive }
        val removed = items.size - kept.size
        if (removed > 0) save(kept)
        return removed
    }

    fun clear() {
        synchronized(lock) {
            indexFile.delete()
            items = emptyList()
        }
    }

    fun close() {
        synchronized(lock) {
            runCatching { embedder?.close() }
            embedder = null
        }
    }

    private fun embedImage(id: Long): FloatArray? {
        val bmp = context.contentResolver.loadThumbnail(uriOf(id), Size(THUMB, THUMB), null)
        val jpeg = ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
        bmp.recycle()
        return embed { it.embedContent(listOf<Any>(jpeg)).embeddings().firstOrNull()?.floatEmbedding() }
    }

    private fun embedText(text: String): FloatArray? = embed { it.embedText(text).embeddings().firstOrNull()?.floatEmbedding() }

    private fun embed(run: (UniversalEmbedder) -> FloatArray?): FloatArray? =
        synchronized(lock) {
            val e = embedderLocked()
            val result = try {
                run(e)
            } catch (t: Throwable) {
                // GPU で失敗したら CPU で作り直してもう一度
                if (backend == "CPU") throw t
                runCatching { e.close() }
                embedder = create(Delegate.CPU)
                run(embedder!!)
            }
            result?.let { PhotoIndexRules.normalize(it) }
        }

    private fun embedderLocked(): UniversalEmbedder {
        embedder?.let { return it }
        val e = runCatching { create(Delegate.GPU) }.getOrElse { create(Delegate.CPU) }
        embedder = e
        return e
    }

    private fun create(delegate: Delegate): UniversalEmbedder {
        val base = BaseOptions.builder()
            .setModelAssetPath(modelFile().absolutePath)
            .setDelegate(delegate)
            .build()
        val options = UniversalEmbedderOptions.builder()
            .setBaseOptions(base)
            .setL2Normalize(true)
            .setMaxInputLength(MAX_INPUT)
            .setVisionTokensPerImage(VISION_TOKENS)
            .apply {
                if (delegate == Delegate.CPU) {
                    setTextDelegate(Delegate.CPU)
                    setVisionDelegate(Delegate.CPU)
                }
            }
            .build()
        val e = UniversalEmbedder.createFromOptions(context, options)
        backend = if (delegate == Delegate.CPU) "CPU" else "GPU"
        return e
    }

    private fun load(): List<PhotoVector> =
        runCatching { indexFile.inputStream().use { PhotoIndexRules.read(it) } }.getOrDefault(emptyList())

    private fun save(list: List<PhotoVector>) {
        val tmp = File(indexFile.path + ".tmp")
        tmp.outputStream().use { PhotoIndexRules.write(it, list) }
        tmp.renameTo(indexFile)
        items = list.toList()
    }

    companion object {
        private const val THUMB = 512
        /** Google AI Edge Gallery の「スマートアルバム」と同じ値。 */
        private const val MAX_INPUT = 256
        private const val VISION_TOKENS = 70
    }
}
