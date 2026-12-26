package com.example.looma.feature.agent.data

import android.content.Context
import com.example.looma.core.storage.AppPaths

fun AgentProviderStore(context: Context): AgentProviderStore = AgentProviderStore(AppPaths(context))
