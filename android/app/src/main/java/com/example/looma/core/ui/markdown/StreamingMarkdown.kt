package com.example.looma.core.ui.markdown

import com.example.looma.core.markdown.LoomaMarkdownFlavour
import com.mikepenz.markdown.model.ReferenceLinkHandlerImpl
import com.mikepenz.markdown.model.State
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.EmptyStreamingMarkdownFile
import org.intellij.markdown.parser.StreamingMarkdownFile

sealed interface StreamingMarkdownResult {
    val source: String

    class Ready internal constructor(
        override val source: String,
        val state: State.Success,
        val stableChildren: List<ASTNode>,
        val unstableTail: List<ASTNode>,
        val isFinal: Boolean,
    ) : StreamingMarkdownResult

    class Failed internal constructor(override val source: String) : StreamingMarkdownResult
}

internal class StreamingMarkdownSession(
    private val parserFactory: (CancellationToken) -> StreamingMarkdownFile = { cancellation ->
        EmptyStreamingMarkdownFile(LoomaMarkdownFlavour, cancellation)
    },
) {
    private var file: StreamingMarkdownFile? = null
    private var currentSource: String = ""
    private var currentResult: StreamingMarkdownResult? = null
    private var stableCache: MutableList<ASTNode> = mutableListOf()
    private var failed: Boolean = false

    @Volatile
    private var activeCancellation: CancellationToken = CancellationToken.NonCancellable

    private val delegatingCancellation = object : CancellationToken {
        override fun checkCancelled() = activeCancellation.checkCancelled()
    }

    var totalParsedChars: Long = 0L
        private set

    var resetCount: Int = 0
        private set

    suspend fun update(source: String): StreamingMarkdownResult = withContext(Dispatchers.Default) {
        val cancellation = object : CancellationToken {
            override fun checkCancelled() = ensureActive()
        }
        updateOnCurrentThread(source, cancellation)
    }

    suspend fun finalize(source: String): StreamingMarkdownResult =
        when (val prepared = prepareMarkdown(source)) {
            is PreparedMarkdown.Ready -> prepared.toFinalStreamingResult()
            is PreparedMarkdown.Opening -> prepared.preview.toFinalStreamingResult()
            is PreparedMarkdown.Failed -> StreamingMarkdownResult.Failed(source)
        }

    internal fun finalizeOnCurrentThread(
        source: String,
        cancellation: CancellationToken = CancellationToken.NonCancellable,
    ): StreamingMarkdownResult = when (val prepared = prepareMarkdownOnCurrentThread(source, cancellation)) {
        is PreparedMarkdown.Ready -> prepared.toFinalStreamingResult()
        is PreparedMarkdown.Opening -> prepared.preview.toFinalStreamingResult()
        is PreparedMarkdown.Failed -> StreamingMarkdownResult.Failed(source)
    }

    internal fun updateOnCurrentThread(
        source: String,
        cancellation: CancellationToken = CancellationToken.NonCancellable,
    ): StreamingMarkdownResult {
        if (source == currentSource && currentResult != null) {
            return currentResult!!
        }
        activeCancellation = cancellation
        return try {
            val activeFile = file
            val canAppend = !failed &&
                activeFile != null &&
                currentSource.isNotEmpty() &&
                source.startsWith(currentSource)

            val streaming = if (canAppend) {
                val delta = source.subSequence(currentSource.length, source.length)
                totalParsedChars += delta.length
                activeFile.append(delta)
                activeFile
            } else {
                resetCount++
                failed = false
                stableCache = mutableListOf()
                val fresh = parserFactory(delegatingCancellation)
                if (source.isNotEmpty()) {
                    totalParsedChars += source.length
                    fresh.append(source)
                }
                file = fresh
                fresh
            }

            cancellation.checkCancelled()

            val currentStable = streaming.stableChildren
            if (currentStable.size > stableCache.size) {
                for (index in stableCache.size until currentStable.size) {
                    stableCache.add(currentStable[index])
                }
            } else if (currentStable.size < stableCache.size) {
                stableCache = currentStable.toMutableList()
            }

            val stableSnapshot = stableCache.toList()
            val unstableSnapshot = streaming.unstableTail.toList()
            val allChildren = ArrayList<ASTNode>(stableSnapshot.size + unstableSnapshot.size).apply {
                addAll(stableSnapshot)
                addAll(unstableSnapshot)
            }
            val root = StreamingDocumentNode(children = allChildren, endOffset = source.length)
            val state = State.Success(
                node = root,
                content = source,
                linksLookedUp = false,
                referenceLinkHandler = ReferenceLinkHandlerImpl(),
            )
            currentSource = source
            StreamingMarkdownResult.Ready(
                source = source,
                state = state,
                stableChildren = stableSnapshot,
                unstableTail = unstableSnapshot,
                isFinal = false,
            ).also { currentResult = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
            file = null
            stableCache = mutableListOf()
            currentSource = source
            StreamingMarkdownResult.Failed(source).also { currentResult = it }
        } catch (_: StackOverflowError) {
            failed = true
            file = null
            stableCache = mutableListOf()
            currentSource = source
            StreamingMarkdownResult.Failed(source).also { currentResult = it }
        } finally {
            activeCancellation = CancellationToken.NonCancellable
        }
    }

    private fun PreparedMarkdown.Ready.toFinalStreamingResult(): StreamingMarkdownResult.Ready {
        val children = state.node.children.toList()
        return StreamingMarkdownResult.Ready(
            source = source,
            state = state,
            stableChildren = children,
            unstableTail = emptyList(),
            isFinal = true,
        )
    }
}

private class StreamingDocumentNode(
    override val children: List<ASTNode>,
    override val endOffset: Int,
) : ASTNode {
    override val type: IElementType = MarkdownElementTypes.MARKDOWN_FILE
    override val startOffset: Int = 0
    override val parent: ASTNode? = null
}
