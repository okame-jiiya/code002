package com.okamejiiya.localai.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.edit
import com.okamejiiya.localai.domain.ModelCatalog
import com.okamejiiya.localai.domain.ModelSpec
import com.okamejiiya.localai.domain.ModelUrls
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** ダウンロード中の様子。 */
data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val failed: Boolean = false,
    val paused: Boolean = false,
    val reason: String = "",
)

/**
 * モデルファイルの置き場所・ダウンロード・取り込み・削除を受け持つ。
 *
 * 大きなファイル（数 GB）なので、ダウンロードは Android の DownloadManager に任せる。
 * アプリを閉じても続き、通信が切れても再開してくれる。
 */
class ModelStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("models", Context.MODE_PRIVATE)
    private val downloads = context.getSystemService(DownloadManager::class.java)

    val modelDir: File =
        (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }

    fun fileOf(spec: ModelSpec) = File(modelDir, spec.fileName)
    private fun partOf(spec: ModelSpec) = File(modelDir, spec.fileName + ".part")

    fun isInstalled(spec: ModelSpec): Boolean = fileOf(spec).let { it.isFile && it.length() > 0 }

    fun installedSize(spec: ModelSpec): Long = fileOf(spec).takeIf { it.isFile }?.length() ?: 0

    // ---- 追加モデル（URL や取り込み） ----

    fun customModels(): List<ModelSpec> {
        val raw = prefs.getString("custom", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ModelUrls.customSpec(o.getString("url"), o.getString("fileName"), o.optLong("size", 0))
            }
        }.getOrDefault(emptyList())
    }

    fun allModels(): List<ModelSpec> = ModelCatalog.builtIn + customModels()

    fun addCustom(spec: ModelSpec) {
        val list = customModels().filterNot { it.id == spec.id } + spec
        saveCustom(list)
    }

    private fun saveCustom(list: List<ModelSpec>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("url", it.url).put("fileName", it.fileName).put("size", it.sizeBytes))
        }
        prefs.edit { putString("custom", arr.toString()) }
    }

    // ---- ダウンロード ----

    fun startDownload(spec: ModelSpec) {
        if (spec.url.isEmpty() || isInstalled(spec) || downloadIdOf(spec) != null) return
        partOf(spec).delete()
        val request = DownloadManager.Request(Uri.parse(spec.url))
            .setTitle("${spec.displayName} をダウンロード中")
            .setDescription("ローカルAI のモデル")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setAllowedOverMetered(true)
            .setDestinationUri(Uri.fromFile(partOf(spec)))
        val id = downloads.enqueue(request)
        prefs.edit { putLong("dl:" + spec.id, id) }
    }

    fun cancelDownload(spec: ModelSpec) {
        downloadIdOf(spec)?.let { downloads.remove(it) }
        prefs.edit { remove("dl:" + spec.id) }
        partOf(spec).delete()
    }

    private fun downloadIdOf(spec: ModelSpec): Long? =
        prefs.getLong("dl:" + spec.id, -1L).takeIf { it >= 0 }

    /**
     * ダウンロードの進み具合を返す。終わっていれば .part を正式な名前に変えて null を返す。
     * ダウンロードしていなければ null。
     */
    fun poll(spec: ModelSpec): DownloadProgress? {
        val id = downloadIdOf(spec) ?: return null
        downloads.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) {
                prefs.edit { remove("dl:" + spec.id) }
                return null
            }
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                .takeIf { it > 0 } ?: spec.sizeBytes
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    prefs.edit { remove("dl:" + spec.id) }
                    val part = partOf(spec)
                    if (part.isFile) part.renameTo(fileOf(spec))
                    null
                }
                DownloadManager.STATUS_FAILED -> {
                    prefs.edit { remove("dl:" + spec.id) }
                    partOf(spec).delete()
                    DownloadProgress(done, total, failed = true, reason = "失敗しました（コード $reason）")
                }
                DownloadManager.STATUS_PAUSED -> DownloadProgress(done, total, paused = true, reason = pausedReason(reason))
                else -> DownloadProgress(done, total)
            }
        }
    }

    private fun pausedReason(code: Int) = when (code) {
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "通信を待っています"
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Wi-Fi を待っています"
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "再試行を待っています"
        else -> "一時停止中"
    }

    // ---- 端末内ファイルの取り込み ----

    fun displayNameOf(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    fun sizeOf(uri: Uri): Long =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        } ?: 0L

    /** 選ばれたファイルをモデル置き場にコピーする。数 GB あるので進み具合を知らせる。 */
    fun importFile(uri: Uri, fileName: String, onProgress: (Long) -> Unit): ModelSpec {
        val spec = ModelUrls.customSpec(url = "", fileName = fileName)
        val tmp = File(modelDir, "$fileName.importing")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "ファイルを開けませんでした" }
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 20)
                var copied = 0L
                var lastReport = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    copied += n
                    if (copied - lastReport >= 32L shl 20) {
                        onProgress(copied)
                        lastReport = copied
                    }
                }
                onProgress(copied)
            }
        }
        val dest = fileOf(spec)
        dest.delete()
        check(tmp.renameTo(dest)) { "ファイルを保存できませんでした" }
        val saved = spec.copy(sizeBytes = dest.length())
        addCustom(saved)
        return saved
    }

    // ---- 削除 ----

    /** モデルファイルを消す。追加モデルは一覧からも外す。 */
    fun delete(spec: ModelSpec) {
        cancelDownload(spec)
        fileOf(spec).delete()
        if (!spec.builtIn) saveCustom(customModels().filterNot { it.id == spec.id })
    }

    fun freeBytes(): Long = modelDir.usableSpace
}
