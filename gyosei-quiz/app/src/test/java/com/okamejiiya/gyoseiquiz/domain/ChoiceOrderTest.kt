package com.okamejiiya.gyoseiquiz.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChoiceOrderTest {
    @Test
    fun relabelsChoiceNumbersToDisplayedPositions() {
        // 元の肢3 → 表示1、元の肢1 → 表示2 …
        val order = ChoiceOrder(listOf(2, 0, 4, 1, 3))
        assertEquals(1, order.displayOf(0))
        assertEquals("改正前は肢5が正しく、肢1と肢4は誤り。肢ごとの解説", order.relabel("改正前は肢4が正しく、肢3と肢2は誤り。肢ごとの解説"))
        assertEquals("肢9", order.relabel("肢9"))
    }

    @Test
    fun shuffleIsAPermutationAndVaries() {
        val random = Random(42)
        val orders = List(30) { ChoiceOrder.shuffled(5, random) }
        orders.forEach { assertEquals((0..4).toList(), it.positions.sorted()) }
        assertTrue("毎回同じ並びになっています", orders.map { it.positions }.toSet().size > 10)
        // 正答（元の肢0）がいろいろな位置に出る
        assertEquals(5, orders.map { it.displayOf(0) }.toSet().size)
    }

    @Test
    fun fixedOrderQuestionsKeepTheirOrder() {
        val q = Question("x", "民法", "", "問", listOf("ア・イ", "ア・ウ", "イ・ウ"), 1, "", emptyList(), listOf("s"), null, "", true, fixedOrder = true)
        assertEquals(ChoiceOrder.identity(3), ChoiceOrder.forQuestion(q, Random(1)))
        assertNotEquals(ChoiceOrder.identity(5), ChoiceOrder.forQuestion(q.copy(choices = List(5) { "$it" }, fixedOrder = false), Random(3)))
    }
}
