package com.example.looma.feature.sync.domain

enum class SyncPhase {
    SCANNING_LOCAL,
    LISTING_REMOTE,
    SYNCING,
    UPDATING_INDEX,
}
