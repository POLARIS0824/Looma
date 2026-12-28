package com.example.looma.feature.agent.ui.components

import org.jetbrains.compose.resources.DrawableResource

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
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.agent_failure_authentication
import com.example.looma.shared.resources.agent_failure_empty
import com.example.looma.shared.resources.agent_failure_invalid_config
import com.example.looma.shared.resources.agent_failure_local_model
import com.example.looma.shared.resources.agent_failure_model_not_installed
import com.example.looma.shared.resources.agent_failure_network
import com.example.looma.shared.resources.agent_failure_oom
import com.example.looma.shared.resources.agent_failure_provider
import com.example.looma.shared.resources.agent_failure_rate_limited
import com.example.looma.shared.resources.agent_failure_request_rejected
import com.example.looma.shared.resources.agent_failure_server
import com.example.looma.shared.resources.agent_failure_timeout
import com.example.looma.shared.resources.agent_failure_unknown
import com.example.looma.shared.resources.agent_save_failed
import com.example.looma.shared.resources.agent_tool_list_skills
import com.example.looma.shared.resources.agent_tool_load_memory
import com.example.looma.shared.resources.agent_tool_load_skill
import com.example.looma.shared.resources.agent_tool_load_skill_resource
import com.example.looma.shared.resources.agent_tool_read_note
import com.example.looma.shared.resources.agent_tool_search_notes
import com.example.looma.shared.resources.agent_tool_semantic_search
import com.example.looma.shared.resources.provider_error_storage
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.AgentToolNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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
internal fun SwapIcon(iconRes: DrawableResource, contentDescription: String) {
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
    AgentToolNames.SEARCH_NOTES -> stringResource(Res.string.agent_tool_search_notes)
    AgentToolNames.READ_NOTE -> stringResource(Res.string.agent_tool_read_note)
    AgentToolNames.SEMANTIC_SEARCH -> stringResource(Res.string.agent_tool_semantic_search)
    AgentToolNames.LIST_SKILLS -> stringResource(Res.string.agent_tool_list_skills)
    AgentToolNames.LOAD_SKILL -> stringResource(Res.string.agent_tool_load_skill)
    AgentToolNames.LOAD_SKILL_RESOURCE -> stringResource(Res.string.agent_tool_load_skill_resource)
    AgentToolNames.LOAD_MEMORY -> stringResource(Res.string.agent_tool_load_memory)
    else -> toolName
}

internal fun extractToolPreview(argumentsJson: String): String {
    if (argumentsJson.isBlank() || argumentsJson == "{}") return ""
    return runCatching {
        val obj = Json.parseToJsonElement(argumentsJson) as? JsonObject ?: return ""
        val keys = listOf("query", "path", "title", "folder", "tag")
        for (key in keys) {
            val primitive = obj[key] as? JsonPrimitive ?: continue
            val value = primitive.contentOrNull?.trim().orEmpty()
            if (value.isNotEmpty()) return value
        }
        ""
    }.getOrDefault("")
}

@Composable
internal fun agentFailureText(failure: AgentFailure): String = stringResource(
    when (failure) {
        AgentFailure.INVALID_CONFIGURATION -> Res.string.agent_failure_invalid_config
        AgentFailure.MODEL_NOT_INSTALLED -> Res.string.agent_failure_model_not_installed
        AgentFailure.LOCAL_MODEL_ERROR -> Res.string.agent_failure_local_model
        AgentFailure.OUT_OF_MEMORY -> Res.string.agent_failure_oom
        AgentFailure.AUTHENTICATION -> Res.string.agent_failure_authentication
        AgentFailure.RATE_LIMITED -> Res.string.agent_failure_rate_limited
        AgentFailure.REQUEST_REJECTED -> Res.string.agent_failure_request_rejected
        AgentFailure.SERVER_ERROR -> Res.string.agent_failure_server
        AgentFailure.TIMEOUT -> Res.string.agent_failure_timeout
        AgentFailure.NETWORK -> Res.string.agent_failure_network
        AgentFailure.EMPTY_RESPONSE -> Res.string.agent_failure_empty
        AgentFailure.PROVIDER_ERROR -> Res.string.agent_failure_provider
        AgentFailure.STORAGE -> Res.string.provider_error_storage
        AgentFailure.SAVE_FAILED -> Res.string.agent_save_failed
        AgentFailure.UNKNOWN -> Res.string.agent_failure_unknown
    },
)
