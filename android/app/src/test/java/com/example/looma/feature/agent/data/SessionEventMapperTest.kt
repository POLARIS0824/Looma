package com.example.looma.feature.agent.data

import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentToolStatus
import com.google.adk.kt.events.Event
import com.google.adk.kt.events.EventActions
import com.google.adk.kt.events.EventCompaction
import com.google.adk.kt.sessions.Session
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.sessions.State
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.FunctionResponse
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEventMapperTest {
    @Test
    fun deriveTitleUsesFirstNonBlankLineAndTruncatesTo72Chars() {
        assertEquals("First real line", SessionEventMapper.deriveTitle("\n   \n  First real line  \nSecond line"))
        assertEquals("", SessionEventMapper.deriveTitle("   \n\t\n  "))

        val longLine = "x".repeat(100)
        assertEquals(72, SessionEventMapper.deriveTitle(longLine).length)
        assertEquals("x".repeat(72), SessionEventMapper.deriveTitle(longLine))
    }

    @Test
    fun toSummaryPrefersStateTitleAndFallsBackToFirstNonCompactionUserEvent() {
        val key = SessionKey("looma_agent", "vault-1", "sess-1")
        val updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000L)

        val withStateTitle = Session(
            key = key,
            state = State(mapOf(SessionEventMapper.STATE_TITLE_KEY to "  Pinned Title  ")),
            events = mutableListOf(userEvent("e1", "Ignored user message")),
            lastUpdateTime = updatedAt,
        )
        val summaryFromState = SessionEventMapper.toSummary(withStateTitle)
        assertEquals("sess-1", summaryFromState.sessionId)
        assertEquals("Pinned Title", summaryFromState.title)
        assertEquals(1_700_000_000_000L, summaryFromState.updatedAtMillis)

        val compactionEvent = Event(
            id = "e-compact",
            author = "user",
            content = Content(role = Role.USER, parts = listOf(Part(text = "compacted summary"))),
            actions = EventActions(
                compaction = EventCompaction(
                    startTimestamp = 1L,
                    endTimestamp = 2L,
                    compactedContent = Content(role = Role.MODEL, parts = listOf(Part(text = "summary"))),
                ),
            ),
        )
        val withoutStateTitle = Session(
            key = key,
            state = State(mapOf(SessionEventMapper.STATE_TITLE_KEY to "   ")),
            events = mutableListOf(
                compactionEvent,
                assistantEvent("e-assistant", text = "Assistant first"),
                userEvent("e-user", "\n  Derived from event  \nmore"),
            ),
            lastUpdateTime = updatedAt,
        )
        assertEquals("Derived from event", SessionEventMapper.toSummary(withoutStateTitle).title)

        val emptyEventsSession = Session(
            key = key,
            state = State(),
            events = mutableListOf(),
            lastUpdateTime = updatedAt,
        )
        val fromFallback = SessionEventMapper.toSummary(
            emptyEventsSession,
            fallbackEvents = listOf(userEvent("e-fallback", "Fallback title")),
        )
        assertEquals("Fallback title", fromFallback.title)
    }

    @Test
    fun toMessagesMergesAssistantTurnsMapsToolStatusesAndSkipsPartialsAndCompactions() {
        val events = listOf(
            userEvent("u1", "Summarize my notes"),
            Event(
                id = "p1",
                author = "looma_notes_agent",
                content = Content(role = Role.MODEL, parts = listOf(Part(text = "partial chunk"))),
                partial = true,
            ),
            Event(
                id = "c1",
                author = "looma_notes_agent",
                content = Content(role = Role.MODEL, parts = listOf(Part(text = "compacted"))),
                actions = EventActions(
                    compaction = EventCompaction(
                        startTimestamp = 1L,
                        endTimestamp = 2L,
                        compactedContent = Content(role = Role.MODEL, parts = listOf(Part(text = "summary"))),
                    ),
                ),
            ),
            assistantEvent(
                id = "a1",
                thought = "Let me search first",
                text = "Looking up your notes.",
                calls = listOf(
                    FunctionCall(name = "search_notes", args = mapOf("query" to "plan"), id = "call-1"),
                    FunctionCall(name = "read_note", args = mapOf("path" to "missing.md"), id = null),
                ),
            ),
            toolResponseEvent(
                id = "r1",
                responses = listOf(
                    FunctionResponse(
                        name = "search_notes",
                        response = mapOf("matches" to listOf("plan.md")),
                        id = "call-1",
                    ),
                    FunctionResponse(
                        name = "read_note",
                        response = mapOf("error" to "Note not found"),
                        id = null,
                    ),
                ),
            ),
            assistantEvent(
                id = "a2",
                thought = "Got results",
                text = "Here is the summary.",
            ),
            userEvent("u2", "   "),
            userEvent("u3", "Thanks!"),
        )

        val messages = SessionEventMapper.toMessages(events, startId = 10L)

        assertEquals(3, messages.size)

        assertEquals(10L, messages[0].id)
        assertEquals(AgentMessageRole.USER, messages[0].role)
        assertEquals("Summarize my notes", messages[0].text)

        val assistant = messages[1]
        assertEquals(11L, assistant.id)
        assertEquals(AgentMessageRole.ASSISTANT, assistant.role)
        assertEquals("Let me search first\n\nGot results", assistant.thinking)
        assertEquals("Looking up your notes.\n\nHere is the summary.", assistant.text)
        assertEquals(2, assistant.tools.size)

        val searchCall = assistant.tools[0]
        assertEquals("call-1", searchCall.id)
        assertEquals("search_notes", searchCall.name)
        assertEquals(AgentToolStatus.SUCCEEDED, searchCall.status)
        assertTrue(searchCall.output.orEmpty().contains("plan.md"))

        val readCall = assistant.tools[1]
        assertEquals("a1:call:1", readCall.id)
        assertEquals("read_note", readCall.name)
        assertEquals(AgentToolStatus.FAILED, readCall.status)
        assertTrue(readCall.isError)
        assertTrue(readCall.output.orEmpty().contains("Note not found"))

        assertEquals(12L, messages[2].id)
        assertEquals(AgentMessageRole.USER, messages[2].role)
        assertEquals("Thanks!", messages[2].text)
    }

    @Test
    fun toMessagesFinalizesDanglingRunningToolCallsToSucceeded() {
        val events = listOf(
            userEvent("u1", "Check"),
            assistantEvent(
                id = "a1",
                text = "Running",
                calls = listOf(FunctionCall(name = "search_notes", args = mapOf("query" to "x"), id = "call-9")),
            ),
        )

        val messages = SessionEventMapper.toMessages(events)
        assertEquals(2, messages.size)
        val call = messages[1].tools.single()
        assertEquals(AgentToolStatus.SUCCEEDED, call.status)
    }

    private fun userEvent(id: String, text: String): Event = Event(
        id = id,
        author = "user",
        content = Content(role = Role.USER, parts = listOf(Part(text = text))),
    )

    private fun assistantEvent(
        id: String,
        text: String = "",
        thought: String = "",
        calls: List<FunctionCall> = emptyList(),
    ): Event = Event(
        id = id,
        author = "looma_notes_agent",
        content = Content(
            role = Role.MODEL,
            parts = buildList {
                if (thought.isNotEmpty()) add(Part(text = thought, thought = true))
                if (text.isNotEmpty()) add(Part(text = text))
                calls.forEach { add(Part(functionCall = it)) }
            },
        ),
    )

    private fun toolResponseEvent(id: String, responses: List<FunctionResponse>): Event = Event(
        id = id,
        author = "looma_notes_agent",
        content = Content(
            role = Role.USER,
            parts = responses.map { Part(functionResponse = it) },
        ),
    )
}
