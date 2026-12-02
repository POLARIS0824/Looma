package com.example.looma.core.localmodel

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LocalModelSessionTest {
    @Test
    fun lowMemoryEvictsOtherModelAndNeverAllowsConcurrentResidency() = runBlocking {
        val session = LocalModelSession(lowMemory = { true })
        val activeModels = AtomicInteger(0)
        val maxObservedActive = AtomicInteger(0)
        val embeddingClosed = AtomicInteger(0)
        val generationClosed = AtomicInteger(0)

        fun recordActive(delta: Int) {
            val current = activeModels.addAndGet(delta)
            while (true) {
                val prev = maxObservedActive.get()
                if (current <= prev || maxObservedActive.compareAndSet(prev, current)) break
            }
        }

        val embeddingOpen = AtomicInteger(0)
        val generationOpen = AtomicInteger(0)

        coroutineScope {
            val jobs = (1..12).map { index ->
                async(Dispatchers.Default) {
                    if (index % 2 == 0) {
                        session.use(
                            model = LocalModelSession.Model.Embedding,
                            idleMillis = null,
                            onClose = {
                                if (embeddingOpen.compareAndSet(1, 0)) {
                                    embeddingClosed.incrementAndGet()
                                    recordActive(-1)
                                }
                            },
                        ) {
                            if (embeddingOpen.compareAndSet(0, 1)) recordActive(1)
                            delay(10)
                        }
                    } else {
                        session.use(
                            model = LocalModelSession.Model.Generation,
                            idleMillis = null,
                            onClose = {
                                if (generationOpen.compareAndSet(1, 0)) {
                                    generationClosed.incrementAndGet()
                                    recordActive(-1)
                                }
                            },
                        ) {
                            if (generationOpen.compareAndSet(0, 1)) recordActive(1)
                            delay(10)
                        }
                    }
                }
            }
            jobs.awaitAll()
        }

        assertEquals(1, maxObservedActive.get())
        assertTrue(embeddingClosed.get() + generationClosed.get() > 0)
        session.release(LocalModelSession.Model.Embedding)
        session.release(LocalModelSession.Model.Generation)
        assertEquals(0, activeModels.get())
    }

    @Test
    fun highMemoryAllowsBothModelsToStayResidentSimultaneously() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        var embeddingClosed = false
        var generationClosed = false

        session.use(
            model = LocalModelSession.Model.Embedding,
            idleMillis = null,
            onClose = { embeddingClosed = true },
        ) {}
        session.use(
            model = LocalModelSession.Model.Generation,
            idleMillis = null,
            onClose = { generationClosed = true },
        ) {}

        assertFalse(embeddingClosed)
        assertFalse(generationClosed)

        session.release(LocalModelSession.Model.Embedding)
        session.release(LocalModelSession.Model.Generation)
        assertTrue(embeddingClosed)
        assertTrue(generationClosed)
    }

    @Test
    fun leaseGenerationBlocksOrThrowsForEmbeddingAndSuppressesIdleCloseUntilOuterExit() = runBlocking {
        val session = LocalModelSession(lowMemory = { true })
        val generationClosed = CompletableDeferred<Unit>()
        val leaseEntered = CompletableDeferred<Unit>()
        val allowLeaseExit = CompletableDeferred<Unit>()

        val leaseJob = launch(Dispatchers.Default) {
            session.leaseGeneration {
                session.leaseGeneration {
                    session.use(
                        model = LocalModelSession.Model.Generation,
                        idleMillis = 120,
                        onClose = { generationClosed.complete(Unit) },
                    ) {}
                }
                leaseEntered.complete(Unit)
                allowLeaseExit.await()
            }
        }

        leaseEntered.await()

        try {
            session.use(
                model = LocalModelSession.Model.Embedding,
                idleMillis = null,
                onClose = {},
                waitForGeneration = false,
            ) {}
            fail("Expected LocalModelBusyException while generation lease is active on low memory")
        } catch (_: LocalModelBusyException) {
        }

        val waitingEmbeddingDone = CompletableDeferred<Unit>()
        val waitingJob = launch(Dispatchers.Default) {
            session.use(
                model = LocalModelSession.Model.Embedding,
                idleMillis = null,
                onClose = {},
                waitForGeneration = true,
            ) {
                waitingEmbeddingDone.complete(Unit)
            }
        }

        delay(250)
        assertFalse("Generation should not close while leased", generationClosed.isCompleted)
        assertFalse("Waiting embedding should stay suspended until lease ends", waitingEmbeddingDone.isCompleted)

        allowLeaseExit.complete(Unit)
        leaseJob.join()
        withTimeout(2_000) {
            waitingEmbeddingDone.await()
            generationClosed.await()
        }
        waitingJob.join()
    }

    @Test
    fun idleTimeoutClosesModelAndSubsequentUseCancelsPreviousTimer() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val closeCount = AtomicInteger(0)
        val closed = CompletableDeferred<Unit>()

        session.use(
            model = LocalModelSession.Model.Generation,
            idleMillis = 180,
            onClose = {
                closeCount.incrementAndGet()
                closed.complete(Unit)
            },
        ) {}

        delay(80)
        assertEquals(0, closeCount.get())

        session.use(
            model = LocalModelSession.Model.Generation,
            idleMillis = 180,
            onClose = {
                closeCount.incrementAndGet()
                closed.complete(Unit)
            },
        ) {}

        delay(120)
        assertEquals(0, closeCount.get())

        withTimeout(2_000) { closed.await() }
        assertEquals(1, closeCount.get())
    }

    @Test
    fun releaseClearsStaleIdleMillisSoEmptyLeaseDoesNotScheduleIdleClose() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val closeCount = AtomicInteger(0)

        session.use(
            model = LocalModelSession.Model.Generation,
            idleMillis = 80,
            onClose = { closeCount.incrementAndGet() },
        ) {}
        session.release(LocalModelSession.Model.Generation)
        assertEquals(1, closeCount.get())

        session.leaseGeneration {}
        session.use(
            model = LocalModelSession.Model.Generation,
            idleMillis = null,
            onClose = { closeCount.incrementAndGet() },
        ) {}

        delay(180)
        assertEquals(1, closeCount.get())
        session.release(LocalModelSession.Model.Generation)
        assertEquals(2, closeCount.get())
    }

    @Test
    fun useFailureClosesActiveOnceAttachesSuppressedExceptionAndDoesNotScheduleIdle() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val closeCount = AtomicInteger(0)

        try {
            session.use(
                model = LocalModelSession.Model.Embedding,
                idleMillis = 60,
                onClose = {
                    closeCount.incrementAndGet()
                    throw IllegalStateException("close failed")
                },
            ) {
                throw IllegalArgumentException("inference failed")
            }
            fail("Expected IllegalArgumentException")
        } catch (error: IllegalArgumentException) {
            assertEquals("inference failed", error.message)
            assertEquals(1, error.suppressedExceptions.size)
            assertTrue(error.suppressedExceptions.single() is IllegalStateException)
        }

        delay(150)
        assertEquals(1, closeCount.get())
    }

    @Test
    fun useCancellationPropagatesCancellationException() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val closeCount = AtomicInteger(0)

        try {
            session.use(
                model = LocalModelSession.Model.Embedding,
                idleMillis = 80,
                onClose = { closeCount.incrementAndGet() },
            ) {
                throw CancellationException("caller cancelled")
            }
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
        }

        delay(180)
        assertEquals(1, closeCount.get())
    }

    @Test
    fun releaseIdleDoesNotWaitForBusyEmbeddingAndSurvivesOnCloseException() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val embeddingEntered = CompletableDeferred<Unit>()
        val releaseEmbedding = CompletableDeferred<Unit>()
        val generationClosed = CompletableDeferred<Unit>()

        session.use(
            model = LocalModelSession.Model.Generation,
            idleMillis = null,
            onClose = {
                generationClosed.complete(Unit)
                throw IllegalStateException("generation close threw")
            },
        ) {}

        val embeddingJob = launch(Dispatchers.Default) {
            session.use(
                model = LocalModelSession.Model.Embedding,
                idleMillis = null,
                onClose = {},
            ) {
                embeddingEntered.complete(Unit)
                releaseEmbedding.await()
            }
        }

        embeddingEntered.await()
        session.releaseIdle()

        withTimeout(1_000) {
            generationClosed.await()
        }

        releaseEmbedding.complete(Unit)
        embeddingJob.join()

        val afterErrorClosed = CompletableDeferred<Unit>()
        session.use(
            model = LocalModelSession.Model.Generation,
            idleMillis = 60,
            onClose = { afterErrorClosed.complete(Unit) },
        ) {}
        withTimeout(2_000) { afterErrorClosed.await() }
    }

    @Test
    fun releaseIdleSkipsLeasedGeneration() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val generationClosed = AtomicInteger(0)
        val embeddingClosed = CompletableDeferred<Unit>()

        session.use(
            model = LocalModelSession.Model.Embedding,
            idleMillis = null,
            onClose = { embeddingClosed.complete(Unit) },
        ) {}

        session.leaseGeneration {
            session.use(
                model = LocalModelSession.Model.Generation,
                idleMillis = null,
                onClose = { generationClosed.incrementAndGet() },
            ) {}
            session.releaseIdle()
            withTimeout(1_000) { embeddingClosed.await() }
            delay(100)
            assertEquals(0, generationClosed.get())
        }

        session.release(LocalModelSession.Model.Generation)
        assertEquals(1, generationClosed.get())
    }
}
