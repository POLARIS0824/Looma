package com.example.looma.feature.agent.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.looma.R
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.AgentToolNames
import org.json.JSONException
import org.json.JSONObject

@Composable
internal fun SwapText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelLarge,
    textAlign: TextAlign? = null,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        contentAlignment = Alignment.Center,
        transitionSpec = {
            (slideInVertically(motion.fastSpatialSpec()) { it / 2 } + fadeIn(motion.fastEffectsSpec()))
                .togetherWith(slideOutVertically(motion.fastSpatialSpec()) { -it / 2 } + fadeOut(motion.fastEffectsSpec()))
                .using(SizeTransform(clip = false) { _, _ -> motion.fastSpatialSpec() })
        },
        label = "swapText",
    ) { value ->
        Text(value, style = style, textAlign = textAlign, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SwapIcon(@DrawableRes iconRes: Int, contentDescription: String) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = iconRes to contentDescription,
        transitionSpec = { fadeIn(motion.fastEffectsSpec()).togetherWith(fadeOut(motion.fastEffectsSpec())) },
        label = "swapIcon",
    ) { (icon, description) ->
        Icon(painter = painterResource(icon), contentDescription = description)
    }
}

@Composable
internal fun agentToolLabel(toolName: String): String = when (toolName.trim().lowercase().replace("-", "_")) {
    AgentToolNames.SEARCH_NOTES -> stringResource(R.string.agent_tool_search_notes)
    AgentToolNames.READ_NOTE -> stringResource(R.string.agent_tool_read_note)
    AgentToolNames.SEMANTIC_SEARCH -> stringResource(R.string.agent_tool_semantic_search)
    AgentToolNames.LIST_SKILLS -> stringResource(R.string.agent_tool_list_skills)
    AgentToolNames.LOAD_SKILL -> stringResource(R.string.agent_tool_load_skill)
    AgentToolNames.LOAD_SKILL_RESOURCE -> stringResource(R.string.agent_tool_load_skill_resource)
    AgentToolNames.LOAD_MEMORY -> stringResource(R.string.agent_tool_load_memory)
    else -> toolName
}

internal fun extractToolPreview(argumentsJson: String): String {
    if (argumentsJson.isBlank() || argumentsJson == "{}") return ""
    return try {
        val json = JSONObject(argumentsJson)
        val keys = listOf("query", "path", "title", "folder", "tag")
        for (key in keys) {
            if (!json.isNull(key)) {
                val value = json.optString(key, "").trim()
                if (value.isNotEmpty()) return value
            }
        }
        ""
    } catch (_: JSONException) {
        ""
    }
}

@Composable
internal fun agentFailureText(failure: AgentFailure): String = stringResource(
    when (failure) {
        AgentFailure.INVALID_CONFIGURATION -> R.string.agent_failure_invalid_config
        AgentFailure.MODEL_NOT_INSTALLED -> R.string.agent_failure_model_not_installed
        AgentFailure.LOCAL_MODEL_ERROR -> R.string.agent_failure_local_model
        AgentFailure.OUT_OF_MEMORY -> R.string.agent_failure_oom
        AgentFailure.AUTHENTICATION -> R.string.agent_failure_authentication
        AgentFailure.RATE_LIMITED -> R.string.agent_failure_rate_limited
        AgentFailure.REQUEST_REJECTED -> R.string.agent_failure_request_rejected
        AgentFailure.SERVER_ERROR -> R.string.agent_failure_server
        AgentFailure.TIMEOUT -> R.string.agent_failure_timeout
        AgentFailure.NETWORK -> R.string.agent_failure_network
        AgentFailure.EMPTY_RESPONSE -> R.string.agent_failure_empty
        AgentFailure.PROVIDER_ERROR -> R.string.agent_failure_provider
        AgentFailure.STORAGE -> R.string.provider_error_storage
        AgentFailure.SAVE_FAILED -> R.string.agent_save_failed
        AgentFailure.UNKNOWN -> R.string.agent_failure_unknown
    },
)
