package com.example.looma.feature.search.domain

import com.example.looma.core.index.NoteIndex
import com.example.looma.core.markdown.MarkdownIndex
import com.example.looma.core.markdown.frontmatterEnd
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.model.wiki.wikiPathOf
import com.example.looma.feature.note.api.NoteInsertion
import com.example.looma.feature.note.api.NoteWeaveHost
import com.example.looma.feature.note.api.WeaveResult
import com.example.looma.feature.search.data.semantic.SemanticIndexMissingException
import com.example.looma.feature.search.data.semantic.SemanticModelMissingException
import com.example.looma.feature.search.data.semantic.SemanticSearchPort
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class WeaveMatchSource { Semantic, Lexical, Hybrid }

enum class WeaveSemanticStatus {
    Ready,
    Partial,
    ModelMissing,
    ModelDownloading,
    IndexMissing,
    Indexing,
    Unavailable,
    Failed,
}

data class WeaveSuggestion(
    val targetId: NoteId,
    val title: String,
    val reference: String,
    val excerpt: String,
    val section: String,
    val anchor: PassageAnchor?,
    val similarity: Double?,
    val tags: Set<String>,
    val keywords: List<String>,
    val matchedTitle: Boolean,
    val matchSource: WeaveMatchSource,
    val alreadyLinked: Boolean = false,
    val pinned: Boolean = false,
)

data class WeaveSuggestions(
    val items: List<WeaveSuggestion>,
    val semanticStatus: WeaveSemanticStatus,
    val hiddenCount: Int = 0,
)

data class ScoredWeaveSuggestion(
    val score: Double,
    val suggestion: WeaveSuggestion,
)

data class WeaveSuggestionPool(
    val scored: List<ScoredWeaveSuggestion>,
    val candidatePaths: Set<NotePath>,
    val semanticStatus: WeaveSemanticStatus,
) {
    fun filterAndRank(
        pinnedPaths: Set<NotePath>,
        hiddenPaths: Set<NotePath>,
        excludeLinked: Boolean,
    ): WeaveSuggestions {
        val hiddenCount = candidatePaths.count { it in hiddenPaths }
        val items = scored
            .asSequence()
            .filter { entry ->
                val path = entry.suggestion.targetId.path
                if (path in hiddenPaths) return@filter false
                if (excludeLinked && entry.suggestion.alreadyLinked) return@filter false
                true
            }
            .map { entry ->
                val pinned = entry.suggestion.targetId.path in pinnedPaths
                entry.score to entry.suggestion.copy(pinned = pinned)
            }
            .sortedWith(
                compareByDescending<Pair<Double, WeaveSuggestion>> { it.second.pinned }
                    .thenByDescending { it.first }
                    .thenBy { it.second.targetId.path.relativePath },
            )
            .map { it.second }
            .take(MAX_SUGGESTIONS)
            .toList()
        return WeaveSuggestions(
            items = items,
            semanticStatus = semanticStatus,
            hiddenCount = hiddenCount,
        )
    }
}

suspend fun computeWeaveSuggestions(
    sourceId: NoteId,
    sourceContent: String,
    semantic: SemanticSearchPort,
    noteIndex: NoteIndex,
): WeaveSuggestionPool {
    val allEntries = noteIndex.listing.value?.items ?: noteIndex.loadCached()?.items.orEmpty()
    val sourceEntry = allEntries.firstOrNull { it.id == sourceId }
    val candidates = allEntries.filter { it.id != sourceId }
    if (candidates.isEmpty()) {
        return WeaveSuggestionPool(
            scored = emptyList(),
            candidatePaths = emptySet(),
            semanticStatus = if (semantic.supported) WeaveSemanticStatus.Ready else WeaveSemanticStatus.Unavailable,
        )
    }
    val wiki = noteIndex.wikiContext(sourceId)
    val linkedTargets = withContext(Dispatchers.Default) { linkedIdsOf(sourceContent, wiki) }

    val bodyStart = frontmatterEnd(sourceContent)
    val bodyText = if (bodyStart in 0..sourceContent.length) sourceContent.substring(bodyStart) else sourceContent
    val query = bodyText.trim().cappedForModel(1024)

    var semanticStatus = WeaveSemanticStatus.Unavailable
    val semanticHits: List<SemanticResult> = if (!semantic.supported || query.isBlank()) {
        if (semantic.supported) semanticStatus = WeaveSemanticStatus.Ready
        emptyList()
    } else {
        try {
            val hits = semantic.search(query, candidates, limit = MAX_SUGGESTIONS)
            semanticStatus = when (semantic.indexState.first()) {
                SemanticWorkState.Queued, is SemanticWorkState.Running -> WeaveSemanticStatus.Indexing
                SemanticWorkState.Ready -> WeaveSemanticStatus.Ready
                else -> WeaveSemanticStatus.Partial
            }
            hits
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: SemanticModelMissingException) {
            val model = semantic.modelState.first()
            semanticStatus = if (model == SemanticWorkState.Queued || model is SemanticWorkState.Running) {
                WeaveSemanticStatus.ModelDownloading
            } else {
                WeaveSemanticStatus.ModelMissing
            }
            emptyList()
        } catch (_: SemanticIndexMissingException) {
            val index = semantic.indexState.first()
            semanticStatus = if (index == SemanticWorkState.Queued || index is SemanticWorkState.Running) {
                WeaveSemanticStatus.Indexing
            } else {
                WeaveSemanticStatus.IndexMissing
            }
            emptyList()
        } catch (_: Exception) {
            semanticStatus = WeaveSemanticStatus.Failed
            emptyList()
        } catch (_: LinkageError) {
            semanticStatus = WeaveSemanticStatus.Unavailable
            emptyList()
        }
    }

    return withContext(Dispatchers.Default) {
        val semanticById = semanticHits.associateBy { it.id }
        val sourceTerms = extractTerms(bodyText)
        val loweredSourceTerms = sourceTerms.map { it to it.lowercase(Locale.ROOT) }
        val sourceTags = sourceEntry?.tags.orEmpty()
        val candidatePaths = candidates.mapTo(HashSet(candidates.size)) { it.id.path }

        val loweredTitles = Array(candidates.size) { candidates[it].title.lowercase(Locale.ROOT) }
        val patternIds = HashMap<String, Int>(candidates.size)
        val candidatePatternIds = IntArray(candidates.size) { -1 }
        for (i in candidates.indices) {
            if (candidates[i].title.isNotBlank()) {
                val loweredTitle = loweredTitles[i]
                candidatePatternIds[i] = patternIds.getOrPut(loweredTitle) { patternIds.size }
            }
        }
        val matchedPatterns = if (patternIds.isNotEmpty() && bodyText.isNotEmpty()) {
            TitleAutomaton.build(patternIds).matchAll(bodyText.lowercase(Locale.ROOT))
        } else {
            BooleanArray(0)
        }

        val scored = mutableListOf<ScoredWeaveSuggestion>()
        for (i in candidates.indices) {
            val entry = candidates[i]
            val alreadyLinked = entry.id in linkedTargets
            val sem = semanticById[entry.id]
            val sharedTags = if (sourceTags.isNotEmpty()) entry.tags.intersect(sourceTags) else emptySet()
            val patternId = candidatePatternIds[i]
            val titleMatched = patternId >= 0 && patternId < matchedPatterns.size && matchedPatterns[patternId]
            val matchedKeywords = if (loweredSourceTerms.isEmpty()) {
                emptyList()
            } else {
                val loweredTitle = loweredTitles[i]
                val loweredSnippet = entry.markdownSnippet.lowercase(Locale.ROOT)
                loweredSourceTerms
                    .asSequence()
                    .filter { (_, loweredTerm) ->
                        loweredTitle.contains(loweredTerm) || loweredSnippet.contains(loweredTerm)
                    }
                    .map { (originalTerm, _) -> originalTerm }
                    .take(3)
                    .toList()
            }
            val lexicalScore = sharedTags.size * 2.0 +
                (if (titleMatched) 3.0 else 0.0) +
                matchedKeywords.size * 1.2
            val hasLexical = sharedTags.isNotEmpty() || titleMatched || matchedKeywords.size >= 2

            if (sem == null && !hasLexical) continue

            val source = when {
                sem != null && hasLexical -> WeaveMatchSource.Hybrid
                sem != null -> WeaveMatchSource.Semantic
                else -> WeaveMatchSource.Lexical
            }
            val score = (sem?.similarity ?: 0.0) * 10.0 + lexicalScore
            val reference = wikiPathOf(entry.id.path)
            scored += ScoredWeaveSuggestion(
                score = score,
                suggestion = WeaveSuggestion(
                    targetId = entry.id,
                    title = entry.title,
                    reference = reference,
                    excerpt = sem?.excerpt ?: entry.markdownSnippet,
                    section = sem?.section.orEmpty(),
                    anchor = sem?.anchor,
                    similarity = sem?.similarity,
                    tags = sharedTags,
                    keywords = matchedKeywords,
                    matchedTitle = titleMatched,
                    matchSource = source,
                    alreadyLinked = alreadyLinked,
                ),
            )
        }

        WeaveSuggestionPool(
            scored = scored,
            candidatePaths = candidatePaths,
            semanticStatus = semanticStatus,
        )
    }
}

private class CharIntMap(initialCapacity: Int = 4) {
    private var keys = CharArray(initialCapacity)
    private var values = IntArray(initialCapacity) { -1 }
    private var size = 0

    operator fun get(key: Char): Int {
        val mask = keys.size - 1
        var slot = mix(key) and mask
        while (true) {
            val value = values[slot]
            if (value == -1) return -1
            if (keys[slot] == key) return value
            slot = (slot + 1) and mask
        }
    }

    fun put(key: Char, value: Int) {
        if ((size + 1) * 4 >= keys.size * 3) {
            rehash(keys.size * 2)
        }
        if (insertInto(keys, values, key, value)) {
            size++
        }
    }

    inline fun forEach(action: (Char, Int) -> Unit) {
        for (i in values.indices) {
            val value = values[i]
            if (value != -1) {
                action(keys[i], value)
            }
        }
    }

    private fun rehash(newCapacity: Int) {
        val newKeys = CharArray(newCapacity)
        val newValues = IntArray(newCapacity) { -1 }
        for (i in values.indices) {
            val value = values[i]
            if (value != -1) {
                insertInto(newKeys, newValues, keys[i], value)
            }
        }
        keys = newKeys
        values = newValues
    }

    private fun insertInto(targetKeys: CharArray, targetValues: IntArray, key: Char, value: Int): Boolean {
        val mask = targetKeys.size - 1
        var slot = mix(key) and mask
        while (targetValues[slot] != -1) {
            if (targetKeys[slot] == key) {
                targetValues[slot] = value
                return false
            }
            slot = (slot + 1) and mask
        }
        targetKeys[slot] = key
        targetValues[slot] = value
        return true
    }

    private fun mix(c: Char): Int {
        var h = c.code
        h = h xor (h ushr 7)
        return h xor (h ushr 4)
    }
}

private class TitleAutomaton private constructor(
    private val transitions: Array<CharIntMap?>,
    private val rootAscii: IntArray,
    private val fail: IntArray,
    private val dictLink: IntArray,
    private val outputPattern: IntArray,
    private val patternCount: Int,
) {
    fun matchAll(loweredText: String): BooleanArray {
        val matched = BooleanArray(patternCount)
        if (patternCount == 0 || loweredText.isEmpty()) return matched

        var state = 0
        for (i in 0 until loweredText.length) {
            val ch = loweredText[i]
            while (state != 0) {
                val next = transitions[state]?.get(ch) ?: -1
                if (next != -1) {
                    state = next
                    break
                }
                state = fail[state]
            }
            if (state == 0) {
                val next = rootTransition(ch)
                if (next != -1) state = next
            }
            var out = if (outputPattern[state] != -1) state else dictLink[state]
            while (out != -1) {
                val pat = outputPattern[out]
                if (matched[pat]) break
                matched[pat] = true
                out = dictLink[out]
            }
        }
        return matched
    }

    private fun rootTransition(ch: Char): Int {
        val code = ch.code
        return if (code < 128) rootAscii[code] else transitions[0]?.get(ch) ?: -1
    }

    companion object {
        fun build(patterns: Map<String, Int>): TitleAutomaton {
            val transitionsList = ArrayList<CharIntMap?>(patterns.size * 4 + 1)
            val outputList = ArrayList<Int>(patterns.size * 4 + 1)
            transitionsList.add(null)
            outputList.add(-1)

            for ((pattern, patternId) in patterns) {
                if (pattern.isEmpty()) continue
                var state = 0
                for (i in 0 until pattern.length) {
                    val ch = pattern[i]
                    var map = transitionsList[state]
                    if (map == null) {
                        map = CharIntMap()
                        transitionsList[state] = map
                    }
                    var next = map[ch]
                    if (next == -1) {
                        next = transitionsList.size
                        transitionsList.add(null)
                        outputList.add(-1)
                        map.put(ch, next)
                    }
                    state = next
                }
                outputList[state] = patternId
            }

            val nodeCount = transitionsList.size
            val transitions = transitionsList.toTypedArray()
            val outputPattern = IntArray(nodeCount) { outputList[it] }
            val fail = IntArray(nodeCount)
            val dictLink = IntArray(nodeCount) { -1 }
            val rootAscii = IntArray(128) { -1 }

            val queue = IntArray(nodeCount)
            var head = 0
            var tail = 0

            transitions[0]?.forEach { ch, next ->
                if (ch.code < 128) rootAscii[ch.code] = next
                fail[next] = 0
                dictLink[next] = -1
                queue[tail++] = next
            }

            while (head < tail) {
                val u = queue[head++]
                transitions[u]?.forEach { ch, v ->
                    var f = fail[u]
                    var nextF = -1
                    while (f != 0) {
                        nextF = transitions[f]?.get(ch) ?: -1
                        if (nextF != -1) break
                        f = fail[f]
                    }
                    if (nextF == -1) {
                        nextF = if (ch.code < 128) rootAscii[ch.code] else transitions[0]?.get(ch) ?: -1
                    }
                    val resolvedFail = if (nextF != -1) nextF else 0
                    fail[v] = resolvedFail
                    dictLink[v] = if (outputPattern[resolvedFail] != -1) resolvedFail else dictLink[resolvedFail]
                    queue[tail++] = v
                }
            }

            return TitleAutomaton(
                transitions = transitions,
                rootAscii = rootAscii,
                fail = fail,
                dictLink = dictLink,
                outputPattern = outputPattern,
                patternCount = patterns.size,
            )
        }
    }
}

suspend fun applyWeaveInsertion(
    host: NoteWeaveHost,
    noteIndex: NoteIndex,
    proposal: WeaveSuggestion,
): Boolean {
    val snapshot = host.snapshot()
    val insertion = NoteInsertion(
        at = snapshot.content.length,
        text = WeaveLinks.linkAddition(snapshot.content, proposal.reference),
    )
    val wiki = noteIndex.wikiContext(host.currentNoteId)
    val valid = withContext(Dispatchers.Default) {
        WeaveLinks.linkStillValid(snapshot.content, insertion, proposal.targetId, wiki)
    }
    if (!valid) return false
    return host.commit(snapshot, insertion) == WeaveResult.Applied
}

fun linkedIdsOf(sourceContent: String, wiki: WikiContext): Set<NoteId> {
    val outgoing = MarkdownIndex.wikiLinks(sourceContent)
        .mapNotNull { wiki.resolve(it.target) }
    val incoming = wiki.backlinks.map { it.id }
    return (outgoing + incoming).toSet()
}

fun extractTerms(text: String): List<String> = WORDS
    .findAll(text)
    .flatMap { match ->
        val word = match.value
        if (word.length > 2 && Character.UnicodeScript.of(word.codePointAt(0)) == Character.UnicodeScript.HAN) {
            sequenceOf(word) + word.windowedSequence(2)
        } else {
            sequenceOf(word)
        }
    }
    .filter { it.length > 1 && it.lowercase() !in STOPWORDS }
    .distinct()
    .take(32)
    .toList()

fun trimExcerpt(text: String, limit: Int): String {
    val trimmed = text.trim()
    if (trimmed.length <= limit) return trimmed
    var end = limit
    if (end > 0 && trimmed[end - 1].isHighSurrogate() && trimmed[end].isLowSurrogate()) {
        end--
    }
    return trimmed.substring(0, end).trimEnd() + "…"
}

private const val MAX_SUGGESTIONS = 12
private val WORDS = Regex("""[\p{IsHan}]+|[\p{L}\p{N}_#./-]+""")
private val STOPWORDS = setOf(
    "the", "and", "for", "from", "with", "this", "that", "what", "how",
    "are", "was", "were", "have", "has", "had", "will", "would", "could", "should",
    "can", "not", "but", "you", "your", "our", "their", "they", "them", "its",
    "into", "about", "when", "where", "which", "while", "then", "than", "also",
    "just", "only", "more", "most", "some", "such", "very", "each", "other",
    "use", "using", "used", "note", "notes",
    "在这", "什么", "如何", "这个", "的是", "一个", "可以", "使用", "问题",
    "因为", "如果", "没有", "需要", "通过", "进行", "或者", "以及", "已经",
    "可能", "应该", "这样", "这里", "那里", "我们", "他们", "它们", "自己",
    "时候", "方式", "方法", "内容", "信息", "相关", "对应", "当前", "默认", "支持",
)
