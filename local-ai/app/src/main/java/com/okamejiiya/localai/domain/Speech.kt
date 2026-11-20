package com.okamejiiya.localai.domain

/**
 * 応答を少しずつ受け取りながら、文の区切りごとに読み上げへ渡すための入れ物。
 * 生成が終わるのを待たずに話し始められる。
 */
class SentenceSplitter(private val minLength: Int = 8) {
    private val buf = StringBuilder()

    /** 文字を足し、読み上げてよい文がそろったら返す。 */
    fun push(text: String): List<String> {
        buf.append(text)
        val out = mutableListOf<String>()
        var cut = -1
        for (i in buf.indices) {
            val c = buf[i]
            val isEnd = c == '。' || c == '！' || c == '？' || c == '!' || c == '?' || c == '\n'
            if (isEnd && i + 1 - (cut + 1) >= minLength) {
                out.add(buf.substring(cut + 1, i + 1))
                cut = i
            }
        }
        if (cut >= 0) buf.delete(0, cut + 1)
        return out.map { SpeechText.clean(it) }.filter { it.isNotBlank() }
    }

    /** 残りをすべて返す（生成が終わったとき）。 */
    fun flush(): List<String> {
        val rest = SpeechText.clean(buf.toString())
        buf.clear()
        return if (rest.isBlank()) emptyList() else listOf(rest)
    }
}

object SpeechText {
    /** 読み上げに向かない記号（Markdown の装飾、URL など）を取り除く。 */
    fun clean(s: String): String = s
        .replace(Regex("https?://\\S+"), "リンク")
        .replace(Regex("```[\\s\\S]*?```"), "")
        .replace(Regex("[*_`#>|]+"), "")
        .replace(Regex("^\\s*[-・]\\s*", RegexOption.MULTILINE), "")
        .replace(Regex("\\s+"), " ")
        .trim()
}
