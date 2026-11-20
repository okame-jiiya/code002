package com.okamejiiya.localai.domain

/**
 * 端末で動かせる AI モデル 1 つ分の情報。
 *
 * ファイルは LiteRT-LM 形式（.litertlm）。Hugging Face の litert-community などで公開されている。
 */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val description: String,
    /** ダウンロード元。端末内のファイルを取り込んだモデルは空文字。 */
    val url: String,
    val fileName: String,
    /** 公開されているファイルサイズ（不明なら 0）。 */
    val sizeBytes: Long,
    /** 快適に動かすための目安 RAM（GB）。 */
    val minRamGb: Int,
    val supportsImage: Boolean = false,
    val supportsAudio: Boolean = false,
    /** 思考モード（考えてから答える）に対応しているか。 */
    val supportsThinking: Boolean = false,
    /** 道具（カレンダーなど）を呼び出せるか。 */
    val supportsTools: Boolean = false,
    /** 入力＋出力の合計トークン数の既定値（KV キャッシュの大きさ）。 */
    val defaultMaxTokens: Int = 4096,
    /** true なら最初に GPU を試す。 */
    val preferGpu: Boolean = true,
    /** アプリに最初から載っているおすすめか（false = 利用者が追加したもの）。 */
    val builtIn: Boolean = true,
    val license: String = "",
)

object ModelCatalog {
    const val DEFAULT_ID = "gemma-4-E4B-it"

    private fun hf(repo: String, file: String) =
        "https://huggingface.co/$repo/resolve/main/$file?download=true"

    /**
     * おすすめモデル。サイズと目安 RAM は Google AI Edge Gallery のモデル一覧（2026-11 時点）より。
     */
    /**
     * 写真検索に使う埋め込みモデル（会話には使わないので一覧には出さない）。
     * 写真と文章を同じ「意味の空間」に置けるので、「海で撮った写真」のような言葉で写真を探せる。
     */
    val EMBEDDING = ModelSpec(
        id = "embeddinggemma-2-740m",
        displayName = "EmbeddingGemma 2",
        description = "写真検索用。写真と言葉の意味を比べるモデル。",
        url = hf("litert-community/embeddinggemma-2-740m-litert-lm", "embeddinggemma-2-740m.litertlm"),
        fileName = "embeddinggemma-2-740m.litertlm",
        sizeBytes = 484_622_336,
        minRamGb = 4,
        license = "Gemma",
    )

    val builtIn: List<ModelSpec> = listOf(
        ModelSpec(
            id = "gemma-4-E4B-it",
            displayName = "Gemma 4 E4B",
            description = "標準。Gemma 4 のスマホ向け上位版。文章・画像・音声を理解できる。",
            url = hf("litert-community/gemma-4-E4B-it-litert-lm", "gemma-4-E4B-it.litertlm"),
            fileName = "gemma-4-E4B-it.litertlm",
            sizeBytes = 3_659_530_240,
            minRamGb = 12,
            supportsImage = true,
            supportsAudio = true,
            supportsThinking = true,
            supportsTools = true,
            defaultMaxTokens = 8192,
            license = "Apache 2.0",
        ),
        ModelSpec(
            id = "gemma-4-E2B-it",
            displayName = "Gemma 4 E2B",
            description = "軽快版。E4B より速く、メモリも少なくて済む。",
            url = hf("litert-community/gemma-4-E2B-it-litert-lm", "gemma-4-E2B-it.litertlm"),
            fileName = "gemma-4-E2B-it.litertlm",
            sizeBytes = 2_588_147_712,
            minRamGb = 8,
            supportsImage = true,
            supportsAudio = true,
            supportsThinking = true,
            supportsTools = true,
            defaultMaxTokens = 8192,
            license = "Apache 2.0",
        ),
        ModelSpec(
            id = "Gemma3-1B-IT",
            displayName = "Gemma 3 1B",
            description = "とても小さい試験用モデル。文章のみ。日本語は苦手。",
            url = hf("litert-community/Gemma3-1B-IT", "gemma3-1b-it-int4.litertlm"),
            fileName = "gemma3-1b-it-int4.litertlm",
            sizeBytes = 584_417_280,
            minRamGb = 6,
            defaultMaxTokens = 4096,
            preferGpu = false,
            license = "Gemma Terms of Use",
        ),
        ModelSpec(
            id = "Qwen2.5-1.5B-Instruct",
            displayName = "Qwen 2.5 1.5B",
            description = "Gemma 以外の比較用。文章のみ。",
            url = hf(
                "litert-community/Qwen2.5-1.5B-Instruct",
                "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            ),
            fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            sizeBytes = 1_597_922_856,
            minRamGb = 6,
            defaultMaxTokens = 4096,
            preferGpu = false,
            license = "Apache 2.0",
        ),
    )

    fun find(id: String, custom: List<ModelSpec>): ModelSpec? =
        builtIn.firstOrNull { it.id == id } ?: custom.firstOrNull { it.id == id }
}
