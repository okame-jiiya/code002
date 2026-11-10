package com.okamejiiya.localai.domain

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import kotlin.math.sqrt

/** 写真 1 枚分の索引（埋め込みベクトル）。 */
class PhotoVector(val id: Long, val takenAt: Long, val vector: FloatArray)

data class PhotoHit(val id: Long, val takenAt: Long, val score: Float)

object PhotoIndexRules {
    private const val MAGIC = 0x50484958 // "PHIX"
    private const val VERSION = 1

    fun normalize(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x * x
        val n = sqrt(s).toFloat()
        if (n == 0f) return v
        return FloatArray(v.size) { v[it] / n }
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in 0 until minOf(a.size, b.size)) s += a[i] * b[i]
        return s
    }

    /**
     * 文章のベクトルに近い写真を選ぶ。期間を指定するとその間に撮った写真だけ。
     * minScore 未満は「関係なし」として外す。
     */
    fun search(
        index: List<PhotoVector>,
        query: FloatArray?,
        from: Long? = null,
        to: Long? = null,
        limit: Int = 12,
        minScore: Float = 0.0f,
    ): List<PhotoHit> {
        val q = query?.let { normalize(it) }
        return index.asSequence()
            .filter { (from == null || it.takenAt >= from) && (to == null || it.takenAt < to) }
            .map { PhotoHit(it.id, it.takenAt, if (q == null) 0f else dot(q, it.vector)) }
            .filter { q == null || it.score >= minScore }
            .sortedWith(if (q == null) compareByDescending { it.takenAt } else compareByDescending { it.score })
            .take(limit)
            .toList()
    }

    /** 見つかった写真をモデルに伝える文。写真そのものは画面に出すので、枚数と撮影日だけ渡す。 */
    fun forModel(query: String?, hits: List<PhotoHit>, indexed: Int, zone: ZoneId): String {
        val what = query?.takeIf { it.isNotBlank() }?.let { "「$it」に近い写真" } ?: "写真"
        if (indexed == 0) return "写真の索引がまだありません。利用者に設定タブの「写真検索」で索引を作るよう伝えてください。"
        if (hits.isEmpty()) return "${what}は見つかりませんでした（索引にある写真 ${indexed} 枚から探しました）。"
        val days = hits.map { Instant.ofEpochMilli(it.takenAt).atZone(zone).toLocalDate() }
            .groupingBy { it }.eachCount().entries.sortedBy { it.key }
            .joinToString("、") { "${CalendarRules.dayLabel(it.key)} ${it.value}枚" }
        return "${what}を ${hits.size} 枚見つけて、画面に表示しました（撮影日: $days）。" +
            "あなたには写真の中身は見えないので、内容を断定せず「見つかりました、画面で確認してください」のように短く伝えてください。"
    }

    fun write(out: OutputStream, items: List<PhotoVector>) {
        val d = DataOutputStream(out.buffered())
        d.writeInt(MAGIC)
        d.writeInt(VERSION)
        d.writeInt(items.size)
        for (p in items) {
            d.writeLong(p.id)
            d.writeLong(p.takenAt)
            d.writeInt(p.vector.size)
            for (x in p.vector) d.writeFloat(x)
        }
        d.flush()
    }

    fun read(input: InputStream): List<PhotoVector> {
        val d = DataInputStream(input.buffered())
        require(d.readInt() == MAGIC) { "写真の索引ファイルではありません" }
        require(d.readInt() == VERSION) { "索引の形式が古いので作り直してください" }
        val n = d.readInt()
        return List(n) {
            val id = d.readLong()
            val at = d.readLong()
            val size = d.readInt()
            PhotoVector(id, at, FloatArray(size) { d.readFloat() })
        }
    }
}
