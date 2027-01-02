package com.example.looma.feature.agent.data.session

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.sqliteBusyTimeoutCallback
import com.example.looma.core.storage.storageIoDispatcher

@Entity(tableName = "agent_sessions", primaryKeys = ["appName", "userId", "sessionId"])
data class AgentSessionEntity(
    val appName: String,
    val userId: String,
    val sessionId: String,
    val stateJson: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "agent_events", primaryKeys = ["appName", "userId", "sessionId", "sequence"])
data class AgentEventEntity(
    val appName: String,
    val userId: String,
    val sessionId: String,
    val sequence: Long,
    val eventId: String,
    val timestampMillis: Long,
    val eventJson: String,
)

@Dao
interface AgentSessionDao {
    @Upsert
    suspend fun upsertSession(entity: AgentSessionEntity)

    @Query(
        """
        SELECT * FROM agent_sessions
        WHERE appName = :appName AND userId = :userId AND sessionId = :sessionId
        LIMIT 1
        """,
    )
    suspend fun getSession(appName: String, userId: String, sessionId: String): AgentSessionEntity?

    @Query(
        """
        SELECT * FROM agent_sessions
        WHERE appName = :appName AND userId = :userId
        ORDER BY updatedAtMillis DESC
        """,
    )
    suspend fun listSessions(appName: String, userId: String): List<AgentSessionEntity>

    @Query(
        """
        DELETE FROM agent_sessions
        WHERE appName = :appName AND userId = :userId AND sessionId = :sessionId
        """,
    )
    suspend fun deleteSession(appName: String, userId: String, sessionId: String)

    @Query(
        """
        DELETE FROM agent_events
        WHERE appName = :appName AND userId = :userId AND sessionId = :sessionId
        """,
    )
    suspend fun deleteEvents(appName: String, userId: String, sessionId: String)

    @Upsert
    suspend fun insertEvent(entity: AgentEventEntity)

    @Query(
        """
        SELECT COALESCE(MAX(sequence), 0) + 1 FROM agent_events
        WHERE appName = :appName AND userId = :userId AND sessionId = :sessionId
        """,
    )
    suspend fun nextSequence(appName: String, userId: String, sessionId: String): Long

    @Query(
        """
        SELECT * FROM agent_events
        WHERE appName = :appName AND userId = :userId AND sessionId = :sessionId
        ORDER BY sequence ASC
        """,
    )
    suspend fun listEvents(appName: String, userId: String, sessionId: String): List<AgentEventEntity>

    @Query(
        """
        UPDATE agent_sessions
        SET stateJson = :stateJson, updatedAtMillis = :updatedAtMillis
        WHERE appName = :appName AND userId = :userId AND sessionId = :sessionId
        """,
    )
    suspend fun updateSessionMetadata(
        appName: String,
        userId: String,
        sessionId: String,
        stateJson: String,
        updatedAtMillis: Long,
    )
}

@Database(
    entities = [AgentSessionEntity::class, AgentEventEntity::class],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(AgentSessionDatabaseConstructor::class)
abstract class AgentSessionDatabase : RoomDatabase() {
    abstract fun sessions(): AgentSessionDao

    companion object {
        const val DATABASE_NAME = "looma_agent_sessions.db"

        fun build(appPaths: AppPaths): AgentSessionDatabase =
            createAgentSessionDatabaseBuilder(appPaths)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(storageIoDispatcher)
                .addCallback(sqliteBusyTimeoutCallback())
                .build()
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object AgentSessionDatabaseConstructor : RoomDatabaseConstructor<AgentSessionDatabase> {
    override fun initialize(): AgentSessionDatabase
}

expect fun createAgentSessionDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<AgentSessionDatabase>
