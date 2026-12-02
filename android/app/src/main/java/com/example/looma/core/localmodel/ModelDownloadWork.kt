package com.example.looma.core.localmodel

import androidx.work.WorkInfo

fun <T> selectWorkInfo(jobs: List<T>, stateOf: (T) -> WorkInfo.State): T? =
    jobs.firstOrNull { stateOf(it) == WorkInfo.State.RUNNING }
        ?: jobs.firstOrNull { !stateOf(it).isFinished }
        ?: jobs.firstOrNull { stateOf(it) == WorkInfo.State.FAILED }
        ?: jobs.firstOrNull { stateOf(it) == WorkInfo.State.CANCELLED }
        ?: jobs.lastOrNull()
