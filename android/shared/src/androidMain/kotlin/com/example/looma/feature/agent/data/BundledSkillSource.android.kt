package com.example.looma.feature.agent.data

import com.example.looma.core.storage.AppPaths
import com.google.adk.kt.skills.AssetSkillSource
import com.google.adk.kt.skills.SkillSource

actual fun createBundledSkillSource(appPaths: AppPaths): SkillSource =
    AssetSkillSource.fromContext(appPaths.applicationContext, "skills")
