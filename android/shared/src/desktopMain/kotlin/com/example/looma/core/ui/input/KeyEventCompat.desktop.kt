package com.example.looma.core.ui.input

import androidx.compose.ui.input.key.KeyEvent

actual val KeyEvent.isRepeatKeyEvent: Boolean
    get() = false
