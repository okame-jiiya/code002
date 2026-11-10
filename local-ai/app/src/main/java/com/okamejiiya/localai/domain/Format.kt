package com.okamejiiya.localai.domain

import java.util.Locale

object Format {
    fun bytes(n: Long): String = when {
        n <= 0 -> "—"
        n >= 1_000_000_000 -> String.format(Locale.US, "%.2f GB", n / 1e9)
        n >= 1_000_000 -> String.format(Locale.US, "%.0f MB", n / 1e6)
        n >= 1_000 -> String.format(Locale.US, "%.0f KB", n / 1e3)
        else -> "$n B"
    }

    /** 0〜100 の整数。合計が分からないときは null。 */
    fun percent(done: Long, total: Long): Int? =
        if (total <= 0) null else ((done.coerceIn(0, total) * 100) / total).toInt()

    fun speed(charsPerSecond: Double): String =
        if (charsPerSecond <= 0) "" else String.format(Locale.US, "%.1f 文字/秒", charsPerSecond)
}
