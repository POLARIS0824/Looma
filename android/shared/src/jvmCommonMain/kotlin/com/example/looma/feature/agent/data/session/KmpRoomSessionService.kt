package com.example.looma.feature.agent.data.session

import com.example.looma.core.storage.checkpointAndCloseBestEffort
import com.google.adk.kt.annotations.SecretAccess
import com.google.adk.kt.events.Event
import com.google.adk.kt.sessions.GetSessionConfig
import com.google.adk.kt.sessions.ListEventsResponse
import com.google.adk.kt.sessions.ListSessionsResponse
import com.google.adk.kt.sessions.Session
import com.google.adk.kt.sessions.SessionJson
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.sessions.SessionService
import com.google.adk.kt.sessions.State
import java.util.UUID
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalTime::class, SecretAccess::class)
class KmpRoomSessionService(
    private val database: AgentSessionDatabase,
    private val closeDatabaseOnClose: Boolean = true,
) : SessionService, AutoCloseable {
    private val dao: AgentSessionDao get() = database.sessions()
    private val writeMutex = Mutex()

    override suspend fun createSession(key: SessionKey, state: Map<String, Any>?): Session = writeMutex.withLock {
        val nowMillis = System.currentTimeMillis()
        val sessionId = key.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val resolvedKey = SessionKey(key.appName, key.userId, sessionId)
        val persistedState = state.orEmpty().filterKeys { !it.startsWith(State.TEMP_PREFIX) }
        dao.upsertSession(
            AgentSessionEntity(
                appName = resolvedKey.appName,
                userId = resolvedKey.userId,
                sessionId = sessionId,
                stateJson = SessionJson.encodeState(persistedState),
                updatedAtMillis = nowMillis,
            ),
        )
        Session(
            key = resolvedKey,
            state = State(persistedState),
            events = mutableListOf(),
            lastUpdateTime = Instant.fromEpochMilliseconds(nowMillis),
        )
    }

    override suspend fun getSession(key: SessionKey, config: GetSessionConfig?): Session? {
        val sessionId = key.id ?: return null
        val entity = dao.getSession(key.appName, key.userId, sessionId) ?: return null
        val decodedState = runCatching { SessionJson.decodeState(entity.stateJson) }.getOrDefault(emptyMap())
        val afterMillis = config?.afterTimestamp?.toEpochMilliseconds()
        var rows = dao.listEvents(key.appName, key.userId, sessionId)
        if (afterMillis != null) {
            rows = rows.filter { it.timestampMillis >= afterMillis }
        }
        val limit = config?.numRecentEvents
        if (limit != null && limit >= 0 && rows.size > limit) {
            rows = rows.takeLast(limit)
        }
        val events = rows.mapNotNull { row -> runCatching { SessionJson.decodeEvent(row.eventJson) }.getOrNull() }
        return Session(
            key = key,
            state = State(decodedState),
            events = events.toMutableList(),
            lastUpdateTime = Instant.fromEpochMilliseconds(entity.updatedAtMillis),
        )
    }

    override suspend fun listSessions(appName: String, userId: String): ListSessionsResponse {
        val rows = dao.listSessions(appName, userId)
        val sessions = rows.map { row ->
            val decodedState = runCatching { SessionJson.decodeState(row.stateJson) }.getOrDefault(emptyMap())
            Session(
                key = SessionKey(row.appName, row.userId, row.sessionId),
                state = State(decodedState),
                events = mutableListOf(),
                lastUpdateTime = Instant.fromEpochMilliseconds(row.updatedAtMillis),
            )
        }
        return ListSessionsResponse(sessions = sessions)
    }

    override suspend fun deleteSession(key: SessionKey) = writeMutex.withLock {
        val sessionId = key.id ?: return@withLock
        dao.deleteEvents(key.appName, key.userId, sessionId)
        dao.deleteSession(key.appName, key.userId, sessionId)
    }

    override suspend fun listEvents(key: SessionKey): ListEventsResponse {
        val sessionId = key.id ?: return ListEventsResponse(events = emptyList())
        val events = dao.listEvents(key.appName, key.userId, sessionId)
            .mapNotNull { row -> runCatching { SessionJson.decodeEvent(row.eventJson) }.getOrNull() }
        return ListEventsResponse(events = events)
    }

    override suspend fun appendEvent(session: Session, event: Event): Event {
        if (event.partial) return event
        return writeMutex.withLock {
            val key = session.key
            val sessionId = key.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val nowMillis = maxOf(System.currentTimeMillis(), event.timestamp)
            val stateDelta = event.actions.stateDelta
            if (stateDelta.isNotEmpty()) {
                session.state.applyDelta(stateDelta)
            }
            val persistedState = buildMap<String, Any> {
                session.state.forEach { (k, v) ->
                    if (!k.startsWith(State.TEMP_PREFIX) && v !== State.REMOVED) {
                        put(k, v)
                    }
                }
            }
            val encodedState = SessionJson.encodeState(persistedState)
            val existing = dao.getSession(key.appName, key.userId, sessionId)
            if (existing == null) {
                dao.upsertSession(
                    AgentSessionEntity(
                        appName = key.appName,
                        userId = key.userId,
                        sessionId = sessionId,
                        stateJson = encodedState,
                        updatedAtMillis = nowMillis,
                    ),
                )
            } else {
                dao.updateSessionMetadata(
                    appName = key.appName,
                    userId = key.userId,
                    sessionId = sessionId,
                    stateJson = encodedState,
                    updatedAtMillis = nowMillis,
                )
            }
            val sequence = dao.nextSequence(key.appName, key.userId, sessionId)
            dao.insertEvent(
                AgentEventEntity(
                    appName = key.appName,
                    userId = key.userId,
                    sessionId = sessionId,
                    sequence = sequence,
                    eventId = event.id,
                    timestampMillis = event.timestamp,
                    eventJson = SessionJson.encodeEvent(event),
                ),
            )
            session.events.add(event)
            session.lastUpdateTime = Instant.fromEpochMilliseconds(nowMillis)
            event
        }
    }

    override fun close() {
        if (closeDatabaseOnClose) {
            database.checkpointAndCloseBestEffort()
        }
    }
}
