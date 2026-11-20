package com.okamejiiya.localai.domain

/** 利用者が貼り付けた URL やファイル名から、追加モデルの情報を作る。 */
object ModelUrls {
    const val EXTENSION = ".litertlm"

    sealed interface Parsed {
        data class Ok(val url: String, val fileName: String) : Parsed
        data class Error(val message: String) : Parsed
    }

    /**
     * Hugging Face の「blob」ページの URL はファイル本体ではないので「resolve」に直す。
     * 例: https://huggingface.co/a/b/blob/main/x.litertlm → https://huggingface.co/a/b/resolve/main/x.litertlm
     */
    fun parse(input: String): Parsed {
        val raw = input.trim()
        if (raw.isEmpty()) return Parsed.Error("URLを入力してください")
        if (!raw.startsWith("https://")) return Parsed.Error("https:// で始まるURLを入力してください")
        val url = if (raw.startsWith("https://huggingface.co/") && raw.contains("/blob/")) {
            raw.replaceFirst("/blob/", "/resolve/")
        } else {
            raw
        }
        val name = fileNameFromUrl(url)
            ?: return Parsed.Error("URLからファイル名が読み取れません")
        if (!name.endsWith(EXTENSION, ignoreCase = true)) {
            return Parsed.Error("$EXTENSION 形式のモデルだけ追加できます（いまは $name）")
        }
        return Parsed.Ok(url, name)
    }

    fun fileNameFromUrl(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        val last = path.substringAfterLast('/', "")
        val decoded = percentDecode(last)
        return safeFileName(decoded).takeIf { it.isNotEmpty() }
    }

    /** パス区切りや制御文字を取り除き、端末に保存できる名前にする。 */
    fun safeFileName(name: String): String =
        name.map { c -> if (c == '/' || c == '\\' || c == ':' || c.code < 0x20) '_' else c }
            .joinToString("")
            .trim()
            .trimStart('.')

    /** 追加モデルの id。拡張子を外したファイル名に印を付ける。 */
    fun customId(fileName: String): String = "custom:" + fileName.removeSuffix(EXTENSION)

    fun displayNameOf(fileName: String): String = fileName.removeSuffix(EXTENSION)

    fun customSpec(url: String, fileName: String, sizeBytes: Long = 0): ModelSpec = ModelSpec(
        id = customId(fileName),
        displayName = displayNameOf(fileName),
        description = if (url.isEmpty()) "端末から取り込んだモデル" else "URLから追加したモデル",
        url = url,
        fileName = fileName,
        sizeBytes = sizeBytes,
        minRamGb = 0,
        // 中身が分からないので、画像・音声は使わず文章のみで動かす
        defaultMaxTokens = 4096,
        builtIn = false,
    )

    private fun percentDecode(s: String): String {
        if (!s.contains('%')) return s
        val bytes = ArrayList<Byte>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && isHex(s[i + 1]) && isHex(s[i + 2])) {
                bytes.add(s.substring(i + 1, i + 3).toInt(16).toByte())
                i += 3
            } else {
                c.toString().toByteArray(Charsets.UTF_8).forEach { bytes.add(it) }
                i++
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
}
