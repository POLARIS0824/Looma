package com.example.looma.core.ui.s3

import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.settings_sync_err_auth
import com.example.looma.shared.resources.settings_sync_err_bucket_not_found
import com.example.looma.shared.resources.settings_sync_err_clock_skew
import com.example.looma.shared.resources.settings_sync_err_generic
import com.example.looma.shared.resources.settings_sync_err_invalid_config
import com.example.looma.shared.resources.settings_sync_err_network
import org.jetbrains.compose.resources.StringResource

sealed interface S3ConnectionTestState {
    data object Idle : S3ConnectionTestState
    data object Testing : S3ConnectionTestState
    data object Succeeded : S3ConnectionTestState
    data class Failed(val messageRes: StringResource, val detail: String? = null) : S3ConnectionTestState
}

fun s3ErrorMessageRes(error: Throwable): StringResource = when (error) {
    is S3Exception -> when (error.kind) {
        S3ErrorKind.InvalidConfig -> Res.string.settings_sync_err_invalid_config
        S3ErrorKind.AuthFailed -> Res.string.settings_sync_err_auth
        S3ErrorKind.BucketNotFound -> Res.string.settings_sync_err_bucket_not_found
        S3ErrorKind.ClockSkew -> Res.string.settings_sync_err_clock_skew
        S3ErrorKind.Network -> Res.string.settings_sync_err_network
        else -> Res.string.settings_sync_err_generic
    }
    else -> Res.string.settings_sync_err_generic
}

fun s3ErrorDetailFor(error: Throwable, messageRes: StringResource): String? =
    if (messageRes == Res.string.settings_sync_err_generic) {
        error.message?.takeIf { it.isNotBlank() }
    } else {
        null
    }
