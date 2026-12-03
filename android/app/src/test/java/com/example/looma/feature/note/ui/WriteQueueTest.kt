package com.example.looma.feature.note.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WriteQueueTest {

    @Test
    fun enqueueSerializesConcurrentCommandsInFifoOrder() = runTest {
        val queue = WriteQueue()
        val firstGate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        var inFlight = 0
        var maxConcurrent = 0

        val first = async {
            queue.enqueue {
                inFlight++
                maxConcurrent = maxOf(maxConcurrent, inFlight)
                events += "start-1"
                firstGate.await()
                events += "end-1"
                inFlight--
                1
            }
        }
        val second = async {
            queue.enqueue {
                inFlight++
                maxConcurrent = maxOf(maxConcurrent, inFlight)
                events += "start-2"
                events += "end-2"
                inFlight--
                2
            }
        }
        val third = async {
            queue.enqueue {
                inFlight++
                maxConcurrent = maxOf(maxConcurrent, inFlight)
                events += "start-3"
                events += "end-3"
                inFlight--
                3
            }
        }

        runCurrent()
        assertEquals(listOf("start-1"), events)

        firstGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, maxConcurrent)
        assertEquals(listOf("start-1", "end-1", "start-2", "end-2", "start-3", "end-3"), events)
        assertEquals(1, first.await())
        assertEquals(2, second.await())
        assertEquals(3, third.await())
    }

    @Test
    fun advanceEpochDropsStaleQueuedCommandsWithoutRunningBody() = runTest {
        val queue = WriteQueue()
        val initialEpoch = queue.epoch
        val firstGate = CompletableDeferred<Unit>()
        var staleExecuted = false

        val first = async {
            queue.enqueue {
                firstGate.await()
                "first"
            }
        }
        runCurrent()

        val stale = async {
            queue.enqueue {
                staleExecuted = true
                "stale"
            }
        }
        runCurrent()

        val nextEpoch = queue.advanceEpoch()
        assertTrue(nextEpoch > initialEpoch)
        assertEquals(nextEpoch, queue.epoch)

        firstGate.complete(Unit)
        advanceUntilIdle()

        assertEquals("first", first.await())
        assertNull(stale.await())
        assertFalse(staleExecuted)
    }

    @Test
    fun commandEnqueuedAfterAdvanceEpochRunsNormally() = runTest {
        val queue = WriteQueue()
        val firstGate = CompletableDeferred<Unit>()
        var staleExecuted = false

        val first = async {
            queue.enqueue {
                firstGate.await()
                "first"
            }
        }
        runCurrent()

        val stale = async {
            queue.enqueue {
                staleExecuted = true
                "stale"
            }
        }
        runCurrent()

        queue.advanceEpoch()

        val fresh = async {
            queue.enqueue {
                "fresh"
            }
        }
        runCurrent()

        firstGate.complete(Unit)
        advanceUntilIdle()

        assertEquals("first", first.await())
        assertNull(stale.await())
        assertFalse(staleExecuted)
        assertEquals("fresh", fresh.await())
    }

    @Test
    fun activeJobsIncrementsOnEnqueueAndDecrementsOnCompletionDropAndCancellation() = runTest {
        val queue = WriteQueue()
        assertEquals(0, queue.activeJobs)

        val firstGate = CompletableDeferred<Unit>()
        val first = launch {
            queue.enqueue {
                firstGate.await()
            }
        }
        runCurrent()
        assertEquals(1, queue.activeJobs)

        val dropped = launch {
            queue.enqueue { }
        }
        val cancelled = launch {
            queue.enqueue { }
        }
        runCurrent()
        assertEquals(3, queue.activeJobs)

        cancelled.cancel()
        runCurrent()
        assertEquals(2, queue.activeJobs)

        queue.advanceEpoch()
        firstGate.complete(Unit)
        advanceUntilIdle()

        assertTrue(first.isCompleted)
        assertTrue(dropped.isCompleted)
        assertEquals(0, queue.activeJobs)
    }

    @Test
    fun exceptionInOneCommandDoesNotBreakSubsequentCommands() = runTest {
        val queue = WriteQueue()
        var failure: Throwable? = null

        val failing = launch {
            failure = runCatching {
                queue.enqueue<Unit> {
                    throw IllegalStateException("boom")
                }
            }.exceptionOrNull()
        }
        val succeeding = async {
            queue.enqueue { "ok" }
        }

        advanceUntilIdle()

        assertTrue(failing.isCompleted)
        assertTrue(failure is IllegalStateException)
        assertEquals("ok", succeeding.await())
        assertEquals(0, queue.activeJobs)
    }
}
