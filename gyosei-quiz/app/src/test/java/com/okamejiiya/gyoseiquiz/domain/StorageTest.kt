package com.okamejiiya.gyoseiquiz.domain

import com.okamejiiya.gyoseiquiz.data.Storage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class StorageTest {
    @Test
    fun statsSurviveSaveAndLoad() {
        val dir = Files.createTempDirectory("gyosei").toFile()
        val stats = mapOf(
            "a" to QuestionStat().record(Attempt(10, 2, correct = false)).copy(bookmarked = true),
            "b" to QuestionStat().record(Attempt(20, 0, correct = true)),
        )
        Storage(dir).saveStats(stats)
        assertEquals(stats, Storage(dir).loadStats())
        dir.deleteRecursively()
    }

    @Test
    fun brokenFileFallsBackToEmpty() {
        val dir = Files.createTempDirectory("gyosei").toFile()
        dir.resolve("progress.json").writeText("{壊れた")
        assertEquals(emptyMap<String, QuestionStat>(), Storage(dir).loadStats())
        dir.deleteRecursively()
    }
}
