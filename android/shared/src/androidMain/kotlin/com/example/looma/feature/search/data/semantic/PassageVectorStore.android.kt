package com.example.looma.feature.search.data.semantic

import android.content.Context
import java.io.File

@Suppress("UNUSED_PARAMETER")
fun PassageVectorStore(
    context: Context,
    file: File,
    maxCacheBytes: Long = PassageVectorStore.DEFAULT_MAX_CACHE_BYTES,
): PassageVectorStore = PassageVectorStore(file = file, maxCacheBytes = maxCacheBytes)
