package com.example.looma.core.work

import com.example.looma.feature.sync.domain.SyncPhase
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkProgressThrottlerDesktopTest {

    @Test
    fun throttlesWithin400MsAndEmitsAt400Ms() {
        val timeSource = TestTimeSource()
        val throttler = WorkProgressThrottler<Unit>(timeSource = timeSource)

        assertTrue(throttler.shouldEmit(Unit, 0, 100))

        timeSource += 150.milliseconds
        assertFalse(throttler.shouldEmit(Unit, 10, 100))

        timeSource += 249.milliseconds
        assertFalse(throttler.shouldEmit(Unit, 20, 100))

        timeSource += 1.milliseconds
        assertTrue(throttler.shouldEmit(Unit, 30, 100))

        timeSource += 399.milliseconds
        assertFalse(throttler.shouldEmit(Unit, 40, 100))
    }

    @Test
    fun emitsImmediatelyOnPhaseChangeOrCompletion() {
        val timeSource = TestTimeSource()
        val throttler = WorkProgressThrottler<SyncPhase>(timeSource = timeSource)

        assertTrue(throttler.shouldEmit(SyncPhase.SCANNING_LOCAL, 0, 0))

        timeSource += 50.milliseconds
        assertFalse(throttler.shouldEmit(SyncPhase.SCANNING_LOCAL, 0, 0))

        timeSource += 10.milliseconds
        assertTrue(throttler.shouldEmit(SyncPhase.LISTING_REMOTE, 0, 0))

        timeSource += 10.milliseconds
        assertTrue(throttler.shouldEmit(SyncPhase.SYNCING, 1, 10))

        timeSource += 10.milliseconds
        assertFalse(throttler.shouldEmit(SyncPhase.SYNCING, 2, 10))

        timeSource += 10.milliseconds
        assertTrue(throttler.shouldEmit(SyncPhase.SYNCING, 10, 10))
    }
}
