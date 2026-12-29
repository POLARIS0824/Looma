package com.example.looma.feature.note.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.components.MessagePage
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.note.ui.NoteMode

@Composable
internal fun NoteStatusScaffold(
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = LoomaTokens.colors.noteCanvas,
        topBar = {
            NoteTopBar(
                mode = NoteMode.Read,
                onNavigateUp = onNavigateUp,
                onToggleMode = null,
            )
        },
        content = content,
    )
}

@Composable
internal fun NoteLoadingScreen(
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NoteStatusScaffold(onNavigateUp = onNavigateUp, modifier = modifier) { innerPadding ->
        LoadingPage(modifier = Modifier.padding(innerPadding))
    }
}

@Composable
internal fun NoteLoadMessageScreen(
    title: String,
    onNavigateUp: () -> Unit,
    actionLabel: String,
    onAction: () -> Unit,
    isError: Boolean = true,
    modifier: Modifier = Modifier,
) {
    NoteStatusScaffold(onNavigateUp = onNavigateUp, modifier = modifier) { innerPadding ->
        MessagePage(
            title = title,
            isError = isError,
            actionLabel = actionLabel,
            onAction = onAction,
            modifier = Modifier.padding(innerPadding),
        )
    }
}
