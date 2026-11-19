package com.childpaint

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Test

class LatestOnlyTest {
    private class Cranked : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.addLast(command) }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    @Test
    fun threeSavesQueuedBehindOneWriteOnlyTheLastOne() {
        val ex = Cranked()
        val ran = mutableListOf<Int>()
        val slot = LatestOnly(ex)
        slot.submit { ran += 1 }
        slot.submit { ran += 2 }
        slot.submit { ran += 3 }
        assertEquals(1, ex.queue.size)
        ex.runAll()
        assertEquals(listOf(3), ran)
    }

    @Test
    fun aSaveAfterTheQueueDrainedRunsAgain() {
        val ex = Cranked()
        val ran = mutableListOf<Int>()
        val slot = LatestOnly(ex)
        slot.submit { ran += 1 }
        ex.runAll()
        slot.submit { ran += 2 }
        ex.runAll()
        assertEquals(listOf(1, 2), ran)
    }

    @Test
    fun aSaveSubmittedWhileOneIsRunningStillRunsAfterIt() {
        val ex = Cranked()
        val ran = mutableListOf<Int>()
        val slot = LatestOnly(ex)
        slot.submit { ran += 1; slot.submit { ran += 2 } }
        ex.runAll()
        assertEquals(listOf(1, 2), ran)
    }

    @Test
    fun aFailingSaveDoesNotBlockTheNextOne() {
        val ex = Cranked()
        val ran = mutableListOf<Int>()
        val slot = LatestOnly(ex)
        slot.submit { throw IllegalStateException("disk full") }
        ex.runAll()
        slot.submit { ran += 2 }
        ex.runAll()
        assertEquals(listOf(2), ran)
    }
}
