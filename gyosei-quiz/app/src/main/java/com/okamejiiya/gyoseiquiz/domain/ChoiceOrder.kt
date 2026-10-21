package com.okamejiiya.gyoseiquiz.domain

import kotlin.random.Random

/**
 * 出題ごとの肢の並び順。positions[表示位置] = 元の肢の番号（0始まり）。
 * 正答や解答の記録は元の番号のまま持ち、画面に出すときだけこの並びに置き換える。
 */
data class ChoiceOrder(val positions: List<Int>) {
    /** 元の肢が何番目に表示されるか（0始まり） */
    fun displayOf(original: Int): Int = positions.indexOf(original)

    /** 解説文中の「肢N」（元の番号）を、表示している番号に書き換える */
    fun relabel(text: String): String = LABEL.replace(text) { m ->
        val original = m.groupValues[1].toInt() - 1
        if (original in positions.indices) "肢${displayOf(original) + 1}" else m.value
    }

    companion object {
        private val LABEL = Regex("肢([1-9])")

        fun identity(size: Int) = ChoiceOrder(List(size) { it })

        /** 選択肢の位置で正答を覚えてしまわないよう、出題のたびに並べ替える */
        fun shuffled(size: Int, random: Random) = ChoiceOrder(List(size) { it }.shuffled(random))

        fun forQuestion(q: Question, random: Random) =
            if (q.fixedOrder) identity(q.choices.size) else shuffled(q.choices.size, random)
    }
}
