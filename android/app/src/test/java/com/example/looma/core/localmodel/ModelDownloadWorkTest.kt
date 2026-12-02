package com.example.looma.core.localmodel

import androidx.work.WorkInfo.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelDownloadWorkTest {
    private data class JobItem(val id: Int, val state: State)

    @Test
    fun selectWorkInfoPrioritizesRunningOverOtherUnfinishedThenFailedCancelledAndLastFinished() {
        assertNull(selectWorkInfo(emptyList<JobItem>()) { it.state })

        assertEquals(
            JobItem(2, State.RUNNING),
            selectWorkInfo(listOf(JobItem(1, State.ENQUEUED), JobItem(2, State.RUNNING))) { it.state },
        )
        assertEquals(
            JobItem(2, State.RUNNING),
            selectWorkInfo(listOf(JobItem(1, State.BLOCKED), JobItem(2, State.RUNNING), JobItem(3, State.FAILED))) { it.state },
        )
        assertEquals(
            JobItem(1, State.ENQUEUED),
            selectWorkInfo(listOf(JobItem(1, State.ENQUEUED), JobItem(2, State.FAILED), JobItem(3, State.SUCCEEDED))) { it.state },
        )
        assertEquals(
            JobItem(1, State.BLOCKED),
            selectWorkInfo(listOf(JobItem(1, State.BLOCKED), JobItem(2, State.CANCELLED))) { it.state },
        )
        assertEquals(
            JobItem(1, State.FAILED),
            selectWorkInfo(listOf(JobItem(1, State.FAILED), JobItem(2, State.CANCELLED), JobItem(3, State.SUCCEEDED))) { it.state },
        )
        assertEquals(
            JobItem(1, State.CANCELLED),
            selectWorkInfo(listOf(JobItem(1, State.CANCELLED), JobItem(2, State.SUCCEEDED))) { it.state },
        )
        assertEquals(
            JobItem(2, State.SUCCEEDED),
            selectWorkInfo(listOf(JobItem(1, State.SUCCEEDED), JobItem(2, State.SUCCEEDED))) { it.state },
        )
    }

    @Test
    fun selectWorkInfoBreaksTiesDeterministicallyWithinSamePriority() {
        assertEquals(
            JobItem(1, State.RUNNING),
            selectWorkInfo(listOf(JobItem(1, State.RUNNING), JobItem(2, State.RUNNING))) { it.state },
        )
        assertEquals(
            JobItem(1, State.FAILED),
            selectWorkInfo(listOf(JobItem(1, State.FAILED), JobItem(2, State.FAILED))) { it.state },
        )
    }
}
