package com.example.looma.feature.note.ui.read

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.looma.R
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.components.MessagePage
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.markdown.MarkdownBody
import com.example.looma.core.ui.markdown.WikiTargets
import com.example.looma.core.ui.markdown.PreparedMarkdown
import com.example.looma.feature.note.ui.components.NoteReadScrollbar
import com.example.looma.feature.note.ui.editor.NoteFormatBarHeight

@Composable
internal fun NoteReadBody(
    preview: PreparedMarkdown?,
    previewIsCurrent: Boolean,
    scrollState: LazyListState,
    wiki: WikiContext,
    onWikiLinkClick: (String) -> Unit,
    onOpenNote: (NoteId) -> Unit,
    onMissingLink: (String) -> Unit,
    title: (@Composable () -> Unit)?,
    onCheckboxToggle: (PreparedMarkdown.Ready, position: Int, checked: Boolean) -> Unit,
    contentPadding: PaddingValues = PaddingValues(horizontal = pageMargin(), vertical = 8.dp),
    modifier: Modifier = Modifier,
) {
    val ready = when (preview) {
        null -> {
            LoadingPage(modifier = modifier)
            return
        }
        is PreparedMarkdown.Failed -> {
            MessagePage(
                title = stringResource(R.string.editor_load_failed),
                isError = true,
                modifier = modifier,
            )
            return
        }
        is PreparedMarkdown.Opening -> preview.preview
        is PreparedMarkdown.Ready -> preview
    }
    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        val platform = LocalUriHandler.current
        val currentWiki = rememberUpdatedState(wiki)
        val currentOpenNote = rememberUpdatedState(onOpenNote)
        val currentMissingLink = rememberUpdatedState(onMissingLink)
        val currentPreview = rememberUpdatedState(preview)
        val currentPreviewIsCurrent = rememberUpdatedState(previewIsCurrent)
        val currentCheckboxToggle = rememberUpdatedState(onCheckboxToggle)
        val currentWikiLinkClick = rememberUpdatedState(onWikiLinkClick)
        val wikiTargets = remember(wiki) { WikiTargets { target -> wiki.resolve(target) != null } }
        val handler = remember(platform) {
            object : UriHandler {
                override fun openUri(uri: String) {
                    val target = currentWiki.value.localNote(uri)
                    when {
                        target != null -> currentOpenNote.value(target)
                        Uri.parse(uri).isRelative -> currentMissingLink.value(uri)
                        else -> try {
                            platform.openUri(uri)
                        } catch (_: IllegalArgumentException) {
                            currentMissingLink.value(uri)
                        }
                    }
                }
            }
        }
        CompositionLocalProvider(LocalUriHandler provides handler) {
            MarkdownBody(
                preview = ready,
                onCheckboxToggle = { position, checked ->
                    val current = currentPreview.value
                    if (currentPreviewIsCurrent.value && current is PreparedMarkdown.Ready) {
                        currentCheckboxToggle.value(current, position, checked)
                    }
                },
                modifier = Modifier
                    .testTag("note_read_body")
                    .widthIn(max = PageMaxWidth)
                    .fillMaxWidth(),
                wikiTargets = wikiTargets,
                onWikiLinkClick = { target ->
                    if (currentPreviewIsCurrent.value) {
                        currentWikiLinkClick.value(target)
                    }
                },
                scrollState = scrollState,
                contentPadding = contentPadding,
                header = title,
                footer = if (preview is PreparedMarkdown.Opening || wiki.backlinks.isEmpty()) null else {
                    {
                        BacklinksSection(
                            backlinks = wiki.backlinks,
                            onOpen = onOpenNote,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                },
            )
        }
        NoteReadScrollbar(
            state = scrollState,
            enabled = preview is PreparedMarkdown.Ready,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(bottom = NoteFormatBarHeight),
        )
    }
}
