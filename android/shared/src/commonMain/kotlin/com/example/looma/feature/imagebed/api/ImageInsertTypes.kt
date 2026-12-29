package com.example.looma.feature.imagebed.api

const val MAX_IMAGE_BYTES = 12 * 1024 * 1024

enum class ImageInsertFailure {
    NotConfigured,
    Unsupported,
    ImageTooLarge,
    Storage,
    Network,
    Rejected,
    Unknown,
}

sealed interface ImageInsertResult {
    data class Inserted(val snippet: String) : ImageInsertResult
    data class Failed(val failure: ImageInsertFailure, val detail: String? = null) : ImageInsertResult
}
