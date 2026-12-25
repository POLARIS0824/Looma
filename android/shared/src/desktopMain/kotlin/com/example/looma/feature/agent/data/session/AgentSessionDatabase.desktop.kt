package com.example.looma.feature.agent.data.session

import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.looma.core.storage.AppPaths

actual fun createAgentSessionDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<AgentSessionDatabase> =
    Room.databaseBuilder<AgentSessionDatabase>(
        name = appPaths.databasePath(AgentSessionDatabase.DATABASE_NAME),
    )
