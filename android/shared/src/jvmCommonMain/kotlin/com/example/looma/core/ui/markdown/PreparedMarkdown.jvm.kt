package com.example.looma.core.ui.markdown

internal actual fun isStackOverflowError(error: Throwable): Boolean = error is StackOverflowError
